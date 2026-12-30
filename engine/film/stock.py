"""Builds a film stock: every table the phone needs, derived from published film data.

Sources: Spektrafilm profile (spectral sensitivity, dye spectra, characteristic curves), Kodak H-1-5219t
(granularity, sharpness) and optics (halation). Nothing here runs on the phone."""
import json, os, sys, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import spectral as sp
from fit import nnls, least_squares, ndtr

KOD = json.load(open(os.path.join(sp.DATA, "kodak", "kodak_5219_curves.json")))
# Kodak's sharpness chart labels red as the sharpest layer and blue as the softest. That contradicts the film's own build
# (light meets the blue layer first and the red layer last, spreading on the way) and gives lamps a blue rim that real film
# never shows, so the two labels are taken as swapped.
KOD["mtf"]["r"], KOD["mtf"]["b"] = KOD["mtf"]["b"], KOD["mtf"]["r"]
A48 = np.pi * 24 ** 2                                 # um^2, Kodak's measuring aperture
CV2 = 0.35                                            # spread of dye per crystal inside a class (variance / mean^2)
LE0, LE1, NT = -4.0, 4.0, 256                         # log10 exposure range of the curve tables; 0 = 18 % grey
# coupler strengths (donor layer, receiver layer), Spektrafilm defaults, density -> log10 exposure
COUPLER = np.array([[.341, .355, .305], [.154, .324, .358], [.171, .225, .273]])
INHIB_UM = 20.0                                       # how far inhibitor diffuses (gaussian sigma)

def fresnel_unpolarised(cos_i, n1=1.48, n2=1.0):
    s2 = (n1 / n2) ** 2 * (1 - cos_i ** 2); t = np.sqrt(np.maximum(1 - s2, 0)); rs = (n1 * cos_i - n2 * t) / (n1 * cos_i + n2 * t); rp = (n1 * t - n2 * cos_i) / (n1 * t + n2 * cos_i)
    return np.where(s2 >= 1, 1.0, (rs ** 2 + rp ** 2) / 2)

PLATE = 0.9                 # how much light the camera's pressure plate sends back through film without an anti-halation layer
def halation_psf(r_um, base_um=130.0):
    """Light that scatters into the film base, reflects at its back surface and returns, per unit of light entering.

    For a diffuse source the angle t to the normal gives distance r = 2 d tan t and density R(t) cos^4 t / (4 pi d^2).
    Beyond 42.5 degrees reflection at the base is total. Steeper light leaves the base, hits the pressure plate and mostly
    comes back too, which fills the centre; without the plate a small lamp would get a dark gap inside its halo."""
    c = 1 / np.sqrt(1 + (r_um / (2 * base_um)) ** 2); F = fresnel_unpolarised(c); return (F + (1 - F) ** 2 * PLATE) * c ** 4 / (4 * np.pi * base_um ** 2)

AGAIN, EMULSION = .65, 25.      # Light that came back is reflected again and again: of a share a, .65 a^2 comes back a second time, then .65^2 a^3 and so on. Every turn spreads it further. The way through the
                                # film is its base plus 25 um of emulsion (sum of all layers in Kodak's EP 0969318). Measured at bright edges in AaronFilm's pictures: 6 % off from 30 to 900 um
def glow_total(a): return a + AGAIN * a ** 2 + AGAIN ** 2 * a ** 3 + AGAIN ** 3 * a ** 4
def halo(r_um, base_um, share):
    """the whole halo of a layer that gets `share` of its light from the first reflection"""
    b = base_um + EMULSION; q = np.arange(1., 3000., 2.); h = halation_psf(q, b) * 2 * np.pi * q * 2; v = (h * q ** 2).sum() / h.sum(); return halation_psf(r_um, b) / h.sum() + sum((AGAIN * share) ** (k - 1) * np.exp(-r_um ** 2 / (k * v)) / (k * np.pi * v) for k in (2, 3, 4))

def curves(p):
    """characteristic curves as developed fraction of each crystal class, before and after coupler action"""
    x = np.linspace(LE0, LE1, 4096); frac = ndtr((x[:, None, None] - p["centers"]) / p["sigmas"])     # exposure x layer x class
    D = (frac * p["amps"]).sum(2); x0 = x[:, None] - D @ COUPLER                                        # exposure once inhibitor has acted on a grey scene
    g = np.linspace(LE0, LE1, NT); before = np.zeros((NT, 3, 3))
    for c in range(3):
        for i in range(3): before[:, c, i] = np.interp(g, x0[:, c], frac[:, c, i])
    return g, np.stack([np.interp(g, x, D[:, c]) for c in range(3)], 1), before

def grain_curves(p, g, D):
    """Kodak's measured granularity for each point of the curve tables.

    The datasheet defines granularity as a function of density, so it is looked up by density, not exposure."""
    out = np.zeros_like(D)
    for c, k in enumerate("rgb"):
        d = np.array(KOD["D"][k]); d = np.maximum.accumulate(d - d[0]) + 1e-6 * np.arange(len(d)); out[:, c] = np.interp(D[:, c], d, KOD["sigma48"][k])
    return out

def fit_scatter(p):
    """Emulsion scatter per layer such that scatter times coupler edge effects reproduces Kodak's MTF.

    Returns (tail share, core um, tail um) for each layer, and (model, Kodak) curves for the record."""
    g = np.gradient(np.stack([np.interp(np.linspace(-1, 1, 201), np.linspace(LE0, LE1, 4096), d) for d in curves_total(p).T], 1), .01, axis=0)[100]
    s = COUPLER.T @ g; f = np.array(KOD["mtf_f"]); G = np.exp(-2 * np.pi ** 2 * (INHIB_UM / 1000) ** 2 * f ** 2); fit = []; net = []
    for c, k in enumerate("rgb"):
        A = (1 - G * s[c]) / (1 - s[c]); full = np.array(KOD["mtf"][k]) / KOD["mtf"][k][0]
        S = lambda v: (1 - v[0]) * np.exp(-2 * np.pi ** 2 * (v[1] / 1000) ** 2 * f ** 2) + v[0] / (1 + (2 * np.pi * v[2] / 1000 * f) ** 2) ** 1.5
        v = least_squares(lambda v: (S(v) - full / A) * (f <= 60), [.7, 2, 9], [0, .3, 1], [1, 12, 60]); fit.append(v); net.append((v, S(v) * A, full))
    return np.array(fit), net

def scatter_kernel(v, pix, halfw=4):
    """the scatter pattern (gaussian core plus exponential tail) averaged over each pixel of a 9x9 window"""
    n = 2 * halfw + 1; o = 9; q = (np.arange(n * o) + .5) / o - n / 2; r = np.hypot(q[:, None], q[None]) * pix
    k = (1 - v[0]) * np.exp(-r ** 2 / (2 * v[1] ** 2)) / (2 * np.pi * v[1] ** 2) + v[0] * np.exp(-r / v[2]) / (2 * np.pi * v[2] ** 2); k = k.reshape(n, o, n, o).mean((1, 3)); return k / k.sum()

def curves_total(p):
    x = np.linspace(LE0, LE1, 4096); return (ndtr((x[:, None, None] - p["centers"]) / p["sigmas"]) * p["amps"]).sum(2)

P3 = np.array([[2.4934969, -.9313836, -.4027108], [-.8294890, 1.7626641, .0236247], [.0358458, -.0761724, .9568845]])      # XYZ D65 -> linear Display P3
def encode(v): v = np.clip(v, 0, 1); return np.where(v <= .0031308, 12.92 * v, 1.055 * v ** (1 / 2.4) - .055)

def soft_gamut(rgb):
    """bring colours outside the display range back by lowering saturation smoothly, keeping brightness"""
    Y = (rgb * [.2289746, .6917385, .0792869]).sum(-1, keepdims=True); d = rgb - Y; lo = np.where(d < 0, -d / np.maximum(Y, 1e-6), 0).max(-1, keepdims=True)
    hi = np.where(d > 0, d / np.maximum(1 - Y, 1e-6), 0).max(-1, keepdims=True); m = np.maximum(lo, hi); t = .8; k = np.where(m > t, t + (1 - t) * (1 - np.exp(-(m - t) / (1 - t))), m) / np.maximum(m, 1e-9)
    return np.clip(Y + d * k, 0, 1)

SURROUND = .525 / .69       # CIECAM02 surround constants: cinema print seen in a dark theatre -> screen in a normal room

def for_screen(rgb, keep=.6):
    """adapt projected-print contrast to a screen in ordinary light; `keep` = how much of the original saturation survives"""
    Y = np.maximum((rgb * [.2289746, .6917385, .0792869]).sum(-1, keepdims=True), 1e-7); a = rgb * Y ** (SURROUND - 1); b = np.sign(rgb) * np.abs(rgb) ** SURROUND; return keep * a + (1 - keep) * b

def printer(neg, paper="kodak_2383", mid=0.10, light=3200.0, view=5400.0, keep=.6, contrast=1.0):
    """returns f(D) -> linear Display P3 for negative densities D (..., 3), printed optically on real print film"""
    pr = sp.profile(paper); Lp = sp.planck(light) if paper == "kodak_2383" else sp.planck(3000.0); V = sp.planck(view); cm = sp.cmf() * V[:, None]
    base = 10 ** -pr["base"]; W = (cm * base[:, None]).sum(0); cm = cm / W * np.array([.95047, 1, 1.08883])         # clear print = display white
    def expose(D): return np.log10(np.maximum((10 ** -(neg["base"] + D @ neg["dye"].T) * Lp) @ pr["sens"], 1e-30))
    def dev(le): return np.stack([np.interp(le[..., c], pr["logE"], pr["D"][:, c]) for c in range(3)], -1)
    def look(d): return (base * 10 ** -(d @ pr["dye"].T)) @ cm
    Dm = np.array([np.interp(0, np.linspace(LE0, LE1, 4096), t) for t in curves_total(neg).T]); le0 = expose(Dm); tgt = np.array([.95047, 1, 1.08883]) * mid
    g = least_squares(lambda g: (look(dev(le0 + g)) - tgt) / tgt, -le0)                                  # printer lights: middle grey prints neutral
    cinema = paper.startswith("kodak_23"); ref_le = le0 + g                                                             # photo paper is already made for normal room light
    raw = lambda D: look(dev(ref_le + contrast * (expose(np.asarray(D, float)) + g - ref_le))) @ P3.T; show = lambda D: for_screen(raw(D), keep) if cinema else raw(D)
    black = float((show(np.full((1, 3), -.05))[0] * [.2289746, .6917385, .0792869]).sum())                                # the print's own black becomes the screen's black
    f = lambda D: (show(D) - black) / (1 - black)
    f.neg2print = np.stack([(expose(Dm + .2 * np.eye(3)[i]) - expose(Dm - .2 * np.eye(3)[i])) / .4 for i in range(3)], 1); return f

def build(name="kodak_vision3_500t", light=3200.0, pix=36000 / 4080, paper="kodak_2383", mid=.12, keep=.6, contrast=.9):
    p = sp.profile(name); B = sp.smooth_reflectance_basis(sp.planck(5003)); S = p["sens"] * sp.planck(light)[:, None]; S = S / S.sum(0)
    g, D, before = curves(p); v, net = fit_scatter(p); K = np.array([scatter_kernel(q, pix) for q in v]); f = printer(p, paper, mid, keep=keep, contrast=contrast)
    return dict(p=p, xyz2exp=S.T @ B, true_colour=S.T @ B, logE=g, D=D, before=before, amps=p["amps"], sigma48=grain_curves(p, g, D), scatter=K, scatter_fit=v, net=net, look=f, pix=pix, name=name, hal=np.array([.11, .03, .012]), neg2print=f.neg2print)

if __name__ == "__main__":
    np.set_printoptions(precision=4, suppress=True, linewidth=160); s = build()
    print("sharpness, lines/mm", np.array(KOD["mtf_f"]))
    for c, (v, m, t) in enumerate(s["net"]): print("rgb"[c], "scatter (tail share, core um, tail um)", v, "\n  model", m, "\n  Kodak", t, "\n  kernel centre row", s["scatter"][c][4])
    r = np.linspace(0, 3000, 30001); print("halation: share of diffuse light returned", (halation_psf(r) * 2 * np.pi * r).sum() * .1, "ring starts at um", r[np.argmax(np.gradient(halation_psf(r)))])
    st = np.arange(-7, 8); E = 10 ** 0 * 2.0 ** st; D = np.stack([np.interp(np.log10(E), s["logE"], s["D"][:, c]) for c in range(3)], 1); out = s["look"](D)
    print("grey scale: stops from middle grey -> linear display P3"); [print(a, b.round(4), encode(b).round(3)) for a, b in zip(st, out)]
