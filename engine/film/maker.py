"""Films people make themselves: one to six layers, every physical property free. PC prototype; it defines what engine/host/maker.h will have to match.

A recipe is a plain dictionary. `copy_of` turns a built-in film into one, so editing always starts from a copy. The light goes through all dyes at every wavelength and exposes the three
layers of the print paper; only from there on a table is used. That is why the number of layers is free (a table over the layers themselves would need 33^6 entries)."""
import copy, os, sys, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import stock as st, spectral as sp
MOST = 6; WL = sp.WL; BASIS = sp.smooth_reflectance_basis(sp.planck(5003)); GRID = np.linspace(st.LE0, st.LE1, st.NT); FINE = np.linspace(st.LE0, st.LE1, 4096)

def copy_of(profile="kodak_portra_400", paper="kodak_portra_endura", light=5500, speed=400, grain=.8, halation=(.022, .006, .002)):
    """a built-in film as a recipe"""
    v, _ = st.fit_scatter(sp.profile(profile)); size = .14 * np.cbrt(speed); cinema = paper.startswith("kodak_23")
    layers = [dict(name=n, like=(profile, c), peak=None, width=60., shift=0.,        # what light it sees: like a real layer (moved by `shift` nm), or a bell curve around `peak`
                   speed=0., contrast=1., density=1.,                                 # stops faster, steepness, how much dye at most
                   dye_like=(profile, c), dye_peak=None, dye_width=80., dye_shift=0., dye=1.,      # the colour its dye absorbs in the negative
                   crystal=float(size), crystal0=float(size), coverage=1., spread=.35, roughness=float(grain), cloud=float((3., 3., 5.)[c] * grain ** .5),      # crystal width (um), how densely packed, spread of their sizes, measured graininess, dye cloud (um)
                   core=float(v[c][1]), tail=float(v[c][2]), tail_share=float(v[c][0]), halation=halation[c]) for c, n in enumerate(("red", "green", "blue"))]
    return dict(name="Copy", light=light, paper=paper, mid=.12 if cinema else .17, print_contrast=.9 if cinema else 1., base_of=profile, layers=layers, inhibit=st.COUPLER.tolist(), inhibit_um=st.INHIB_UM,
                base_um=125., plate=st.PLATE, width_mm=36.)      # film base thickness, light sent back by the camera's back, width of the picture on film

def add_layer(r, name, inhibit_to=None, inhibit_from=None, start=1, **change):
    """one more layer, copied from layer `start` and then changed. inhibit_to: how strongly it holds the others back, inhibit_from: how strongly they do that to it"""
    n = len(r["layers"]); assert n < MOST, "six layers at most"; l = copy.deepcopy(r["layers"][start]); l.update(name=name, **change); r["layers"].append(l); K = np.zeros((n + 1, n + 1)); K[:n, :n] = r["inhibit"]
    if inhibit_to is not None: K[n, :n] = inhibit_to
    if inhibit_from is not None: K[:n, n] = inhibit_from
    r["inhibit"] = K.tolist(); return r

def bell(peak, width): return np.exp(-4 * np.log(2) * ((WL - peak) / width) ** 2)
def moved(a, nm): return np.interp(WL - nm, WL, a)

def turned(r, absorb=1.2, yellow=1.2, blue=.35, **more):
    """the film loaded back to front, as for redscale. Light meets the orange base, then the red layer; each layer holds back `absorb` (density) of the light it sees and of blue, which every
    crystal sees; the yellow filter (density `yellow`) now protects the blue layer instead of the others, so these see `blue` as much blue light as their own colour. Printed like the normal film"""
    r = copy.deepcopy(r); r["turned"] = dict(absorb=absorb, yellow=yellow, blue=blue); r["neutral"] = False; r.update(more); return r
def through(r, i):
    """share of every wavelength that reaches layer i, times what the layer catches besides its own colour (only for a film turned around)"""
    t = r.get("turned"); L = r["layers"]
    if not t: return 1.
    d = sp.profile(r["base_of"])["base"].copy(); d -= d.min(); own = [sp.profile(l["like"][0])["sens"][:, l["like"][1]] for l in L]; blue = 1 / (1 + np.exp((WL - 495) / 10))
    for k in range(i): d += t["absorb"] * np.maximum(own[k] / own[k].max(), blue)
    if i >= 2: d += t["yellow"] * blue
    s = own[i]; return 10 ** -d * (1 + (t["blue"] * blue * s.sum() / blue.sum() / np.maximum(s, 1e-9) if i < 2 else 0))

def build(r):
    """every table the pipeline needs"""
    L = r["layers"]; n = len(L); K = np.array(r["inhibit"]); light = sp.planck(r["light"]); S = []; dye = []; frac = np.zeros((len(FINE), n)); base = sp.profile(r["base_of"])["base"]; top = np.zeros(n); sg_ = []
    for i, l in enumerate(L):
        p = sp.profile(l["like"][0]); c = l["like"][1]; s = (l["sees"] if l.get("sees") is not None else bell(l["peak"], l["width"]) if l["peak"] else moved(p["sens"][:, c], l["shift"])) * light; S.append(s * through(r, i) / s.sum())
        q = sp.profile(l["dye_like"][0]); d = q["dye"][:, l["dye_like"][1]]; dye.append(l["dye"] * (d.max() * bell(l["dye_peak"], l["dye_width"]) if l["dye_peak"] else moved(d, l["dye_shift"])))
        x = (FINE + (l["speed"] + 2 * np.log2(l["crystal"] / l["crystal0"])) * np.log10(2)) * l["contrast"]; frac[:, i] = l["density"] * (st.ndtr((x[:, None] - p["centers"][c]) / p["sigmas"][c]) @ p["amps"][c])
        if l.get("curve") is not None: frac[:, i] = np.interp(x, FINE, l["curve"]) * l["density"]
        if l.get("grain"): sg_.append(tuple(np.array(a) for a in l["grain"])); continue
        k = "rgb"[c]; kd = np.array(st.KOD["D"][k]); kd = np.maximum.accumulate(kd - kd[0]) + 1e-6 * np.arange(len(kd)); sg_.append((kd, np.array(st.KOD["sigma48"][k])))
    x0 = FINE[:, None] - frac @ K; D = np.stack([np.interp(GRID, FINE, frac[:, i]) for i in range(n)], 1); before = np.stack([np.interp(GRID, x0[:, i], frac[:, i]) for i in range(n)], 1)
    # Graininess: a density made of N equal grains varies by 1 / sqrt(N), and N per area = coverage / width^2. A wider spread of sizes means fewer, larger grains do the work.
    sigma = np.stack([np.interp(before[:, i] / max(l["density"], 1e-6), *sg_[i]) * np.sqrt(l["density"]) * l["roughness"] * l["crystal"] / l["crystal0"] / np.sqrt(l["coverage"]) * np.sqrt((1 + l["spread"]) / 1.35) for i, l in enumerate(L)], 1)
    f = dict(n=n, sees=np.array(S).T, xyz2exp=np.array(S) @ BASIS, D=D, before=before, sigma=sigma, K=K, dye=np.array(dye).T, base=base, top=frac[-1], recipe=r); f.update(printing(f)); return f

# A film scanner instead of paper. Its light sources are narrow: red, green, blue, 20 nm each. Which wavelengths exactly makes about 1 degree of hue (tests/evidence_scan.py). It answers with one S-shaped curve, the same for all colours:
# `slope` at middle grey, deepest black at density SCAN_TOP. Its colours are sRGB, as files from photo labs are: in Display P3 they came out 1.7 times too strong
SCAN_BANDS, SCAN_TOP, SCAN_MID = (645., 540., 450.), 2.2, .184
S2P = np.array([[.8224621, .177538, 0], [.0331941, .9668058, 0], [.0170827, .0723974, .9105199]])
def scanner(name):
    """the scanner in the form of a paper: more light through the negative makes it darker, which is just what turns a negative around"""
    slope = 1.7 if name.endswith("hard") else 1.4; mid = -np.log10(SCAN_MID); k = slope / (mid * (1 - mid / SCAN_TOP)); c = np.log(SCAN_TOP / mid - 1); e = np.linspace(-3, 3, 128); lamp = sp.planck(3000.)
    band = np.stack([bell(SCAN_BANDS[1 if "mono" in name else i], 20.) for i in range(3)], 1); return dict(logE=e, D=np.repeat((SCAN_TOP / (1 + np.exp(c - k * e)))[:, None], 3, 1), base=np.zeros(len(WL)), sens=band / lamp[:, None], dye=np.zeros((len(WL), 3)))
def scan_of(r, hard=False, **set):
    """the same film, scanned. Films whose print has a colour of its own keep it: the scan's middle grey gets the print's tint.
    set: mid (brightness of middle grey), filter (three offsets, as in an enlarger), top (deepest black), black (share of the film's own black that stays), wide (Display P3 instead of sRGB), neutral (no tint from the print)"""
    q = copy.deepcopy(r); q.update(paper="scanner" + ("_mono" if r["paper"].startswith("ilford") else "") + ("_hard" if hard else ""), mid=set.get("mid", SCAN_MID), print_contrast=1., printed=r, scan=set)
    if set.get("neutral"): q.pop("lamp", None); q.pop("tint", None); q["printed"] = None
    return q

LUMA = np.array([.2289746, .6917385, .0792869])
class Print:
    """paper `paper`, printed so that its own middle exposure gives grey `mid`; harder paper turns around that point"""
    def __init__(s, paper, mid, base, veil=0.):
        s.slide = paper.startswith("slide"); s.scan = paper.startswith("scanner"); s.gain = np.ones(3)
        if s.scan: s.silver, s.cinema, s.pr = False, False, scanner(paper); s.W = 10 ** -base[:, None] * sp.planck(3000.)[:, None] * s.pr["sens"]; s.curve({}); s.hard = paper.endswith("hard"); s.curve({}); return
        if s.slide:      # no paper: you look at the film itself. Its layers count the silver of the first developer; dye forms where none was left, so there is `veil` (all the dye) less that much. "Exposure" is the light that reaches the eye, X Y Z
            s.silver, s.cinema = False, paper == "slide_projector"; s.pr = dict(logE=np.array([0., 1.]), D=np.zeros((2, 3)), base=np.zeros(len(WL)), sens=np.zeros((len(WL), 3)), dye=np.zeros((len(WL), 3)))
            white = np.array([.95047, 1, 1.08883]); cm = sp.cmf() * sp.planck(5400.)[:, None]; clear = 10 ** -base[:, None]; s.W = clear * cm / (clear * cm).sum(0) * white * 10 ** -np.reshape(veil, (-1, 1)); s.middle = np.log10(white * mid); return
        s.silver = paper.startswith("ilford"); s.cinema = paper.startswith(("kodak_23", "fujifilm_fcp")); pr = sp.profile(paper) if not s.silver else dict(sp.PAPERS[paper], base=np.full(len(WL), .05), sens=np.repeat(bell(480., 130.)[:, None], 3, 1), dye=np.eye(3)[np.r_[[0] * 27, [1] * 27, [2] * 27]] * 0 + 1 / 3); pr = {k: np.array(v) if k in ("logE", "D") else v for k, v in pr.items()}; s.pr = pr      # black-and-white paper holds silver, which is neutral, and sees blue and green
        lamp = sp.planck(3200. if paper == "kodak_2383" else 3000.); cm = sp.cmf() * sp.planck(5400.)[:, None]; s.pb = 10 ** -pr["base"]; white = np.array([.95047, 1, 1.08883]); s.cm = cm / (cm * s.pb[:, None]).sum(0) * white
        s.W = 10 ** -base[:, None] * lamp[:, None] * pr["sens"]; s.middle = st.least_squares(lambda e: (s.look(s.dev(e)) - white * mid) / (white * mid), np.array([np.interp(.75, pr["D"][:, c] + 1e-6 * np.arange(len(pr["logE"])), pr["logE"]) for c in range(3)])) if not s.silver else np.full(3, np.interp(-np.log10(mid), pr["D"][:, 0] + 1e-9 * np.arange(len(pr["logE"])), pr["logE"]))
    def curve(s, o): s.top = o.get("top", SCAN_TOP); g = -np.log10(SCAN_MID); s.k = (1.7 if getattr(s, "hard", False) else 1.4) / (g * (1 - g / s.top)); s.c = np.log(s.top / g - 1); s.keep = o.get("black", 0.); s.M = np.eye(3) if o.get("wide") else S2P
    def at(s, v): return s.gain * (s.c - np.log(s.top / np.minimum(-np.log10(np.asarray(v, float)), .995 * s.top) - 1)) / s.k      # exposure for which the scanner gives v
    def dev(s, le):
        return le if s.slide else np.stack([np.interp(le[..., c], s.pr["logE"], s.pr["D"][:, c]) for c in range(3)], -1)
    def look(s, d): return 10 ** d if s.slide else (s.pb * 10 ** -(d @ s.pr["dye"].T)) @ s.cm
    def light(s, D, dye): return np.log10(np.maximum(np.exp((1 if s.slide else -1) * np.log(10) * (D @ dye.T)) @ s.W, 1e-30))
    def show(s, le):
        if s.scan: return 10 ** -(s.top / (1 + np.exp(s.c - s.k * le / s.gain))) @ s.M.T
        v = s.look(s.dev(le)) @ st.P3.T; return st.for_screen(v, .6) if s.cinema else v
    def screen(s, D, dye, lamp, hard):
        """colour on the screen, not limited yet: linear Display P3"""
        at = lambda D: s.middle + hard * (s.light(D, dye) + lamp - s.middle); black = float(s.show(at(np.full((1, dye.shape[1]), -.05)))[0] @ LUMA); return (s.show(at(D)) - black) / (1 - black)

def scan_balance(q, f, r):
    """each colour is stretched by its own steepness from 1.5 stops below to 1.5 above middle grey, so that greys stay grey; the film's soft ends remain. A film whose print is coloured on purpose keeps that:
    middle grey gets the tint of the print"""
    o_ = r.get("scan") or {}; q.curve(o_); at = lambda e: q.light(np.array([[np.interp(e, GRID, f["D"][:, i]) for i in range(f["n"])]]), f["dye"])[0]; q.gain = (at(-.45) - at(.45)) / .9; p = r.get("printed"); want = np.full(3, r["mid"])
    if p and (p.get("lamp") is not None or p.get("tint") is not None):
        z = dict(f, recipe=p); z.update(printing(z)); o = Print(p["paper"], p["mid"], f["base"], f["dye"] @ f["top"]); D = np.array([[np.interp(0, GRID, f["D"][:, i]) for i in range(f["n"])]]); v = o.show(z["paper_at"](D))[0] @ np.linalg.inv(q.M).T; want = np.clip(r["mid"] * v / (v @ q.M.T @ LUMA), .004, .9)
    black = 0.      # the film's own black is taken off at the end; middle grey must be right after that
    for _ in range(4):
        q.middle = q.at(np.clip(want * (1 - black) + black, .004, .9)); lamp = q.middle - at(0.) + (np.array(r["tint"]) if r.get("tint") is not None and not p else 0) + np.array(o_.get("filter", (0, 0, 0))); q.off = np.array(o_.get("filter", (0, 0, 0))); black = (1 - q.keep) * float(q.show(q.light(np.full((1, f["n"]), -.05), f["dye"]) + lamp)[0] @ LUMA)
def printing(f):
    """the paper: light through all dyes -> exposure of its three layers -> colour on the screen. The lamp's filters make middle grey neutral, unless the recipe gives them (`lamp`)"""
    r = f["recipe"]; q = Print(r["paper"], r["mid"], f["base"], f["dye"] @ f["top"]); hard = r["print_contrast"]; Dm = np.array([np.interp(0, GRID, f["D"][:, i]) for i in range(f["n"])])
    if q.scan: scan_balance(q, f, r)
    g = np.array(r["lamp"]) if r.get("lamp") is not None and not q.scan else q.middle - q.light(Dm[None], f["dye"])[0] + np.array(r.get("tint", (0, 0, 0)) if not (q.scan and r.get("printed")) else (0, 0, 0)) + (q.off if q.scan else 0); at = lambda D: q.middle + hard * (q.light(np.asarray(D, float), f["dye"]) + g - q.middle)
    black = float(q.show(at(np.full((1, f["n"]), -.05)))[0] @ LUMA) * (1 - q.keep if q.scan else 1); return dict(paper_at=at, screen=lambda le: st.encode(st.soft_gamut((q.show(le) - black) / (1 - black))), W=q.W, lamp_gain=g, middle=q.middle)

def develop(E, f, pix=None, seed=None):
    """light (..., n), middle grey = 1 -> encoded Display P3. pix (um) and seed: with grain, inhibitor and halation in space for a picture (h, w, n)"""
    import reference as ref
    r = f["recipe"]; n = f["n"]; blur = lambda a, um: ref.conv(a.astype(np.float32), gauss(um / pix)) if um / pix > .2 else a
    if pix:
        y, x = np.mgrid[-(q := int(1200 / pix)):q + 1, -q:q + 1]; keep = st.PLATE; st.PLATE = r["plate"]; turn = [st.halo(np.hypot(y, x) * pix, r["base_um"], l["halation"]) for l in r["layers"]]; st.PLATE = keep; turn = [h / h.sum() for h in turn]; glow = [st.glow_total(l["halation"]) for l in r["layers"]]
        E = np.stack([(lambda a, l: (((1 - l["tail_share"]) * blur(a, l["core"]) + l["tail_share"] * blur(a, 1.6 * l["tail"])) + glow[i] * ref.conv(a.astype(np.float32), turn[i].astype(np.float32))) / (1 + glow[i]))(E[..., i], l) for i, l in enumerate(r["layers"])], -1)
    e = np.log10(np.maximum(E, 1e-6)); D = np.stack([np.interp(e[..., i], GRID, f["D"][:, i]) for i in range(n)], -1)
    if pix: D = np.stack([blur(D[..., i], r["inhibit_um"]) for i in range(n)], -1)
    x = e - D @ f["K"]; d = np.stack([np.interp(x[..., i], GRID, f["before"][:, i]) for i in range(n)], -1)
    if pix and seed is not None:
        rng = np.random.default_rng(seed)
        for i, l in enumerate(r["layers"]): k = gauss(max(l["cloud"] / pix, .2)); z = ref.conv(rng.standard_normal(d.shape[:-1], np.float32), k); d[..., i] += np.interp(x[..., i], GRID, f["sigma"][:, i]) * np.sqrt(st.A48) / pix * z
    s = d.reshape(-1, n); return np.concatenate([f["screen"](f["paper_at"](s[i:i + 65536])) for i in range(0, len(s), 65536)]).reshape(*d.shape[:-1], 3)

def gauss(s): m = max(1, int(np.ceil(3.5 * s))); q = np.arange(-m, m + 1); k = np.exp(-(q[:, None] ** 2 + q[None] ** 2) / (2 * s * s)); return (k / k.sum()).astype(np.float32)

def few(f, limit=1.5):
    """the light sum for the graphics chip: weight for each paper layer, dye colours. Neighbouring wavelengths in pairs if that stays within `limit` of 255 on light as photos have it, otherwise every one"""
    rng = np.random.default_rng(7); n = f["n"]; e = rng.uniform(-2.5, 1.5, (3000, 1)) + rng.normal(0, .35, (3000, n)); d = np.stack([np.interp(e[:, i], GRID, f["before"][:, i]) for i in range(n)], 1); w, y = grouped(f, 2); far = 255 * np.abs(f["screen"](few_at(f, d, w, y)) - f["screen"](f["paper_at"](d))).max(); return (w, y) if far <= limit else grouped(f, 1)
def few_at(f, d, w, y): return f["middle"] + f["recipe"]["print_contrast"] * (np.log10(np.exp(-np.log(10) * d @ y.T) @ w) + f["lamp_gain"] - f["middle"])
def grouped(f, step):
    n = len(WL) // step; W = f["W"][:n * step].reshape(n, step, 3); d = f["dye"][:n * step].reshape(n, step, -1); return W.sum(1), (d * W.sum(2)[..., None]).sum(1) / W.sum((1, 2))[:, None]

# A dye in the negative holds light back from the paper, so the picture shows the opposite: these are the dyes that give a colour in the finished picture.
SEEN = dict(red=(690., 110.), green=(545., 70.), blue=(445., 70.), yellow=(620., 230.))
