"""The film matched to AaronFilm's look, as fitted by tests/fit_match.py (twilight.npz): overlapping layers, glow, tone curves.

Its "density" is simply the light in stops, so the grain can be given in stops as measured, equally strong in all tones."""
import os, numpy as np, stock as st, spectral as sp, punch
HERE = os.path.dirname(os.path.abspath(__file__)); STEP, N = 28.0, 64                    # glow pattern: um between points, number of points (host/film.h)
LO, HI, PER = -.15, 2.25, .15                                                             # table range in density, density per stop; middle grey sits at 1.2
SRGB = np.array([[.4124564, .3575761, .1804375], [.2126729, .7151522, .072175], [.0193339, .119192, .9503041]])
BR = np.array([[.8951, .2664, -.1614], [-.7502, 1.7135, .0367], [.0389, -.0685, 1.0296]]); D50 = np.array([.9642, 1, .8251])
# grain of each display colour in stops (one pixel, 8.8 um, before dye clouds spread it), read off AaronFilm's grey patches (tests/grain_spectrum.py)
GRAIN_AT = np.array([-9, -3.5, -3, -2, -1, 0, 1, 2, 4]); GRAIN = np.array([[.60, .60, .62, .87, .84, .95, 1.05, 1.06, 1.08], [.72, .72, .72, .66, .735, .94, 1.02, 1.02, 1.02], [.57, .57, .58, .55, .59, .78, .89, .88, .88]]); CLOUD = 3.0; COLOUR = 1.0
def cloud_kernels(um, pix):
    """how a speck of grain spreads over 3x3 pixels: brightness part and colour part (shaders/print.comp)"""
    a = np.exp(-.5 / ((um / pix) ** 2 + .09)); f = np.array([a, 1, a]) / (1 + 2 * a); s = np.array([.25, .5, .25]); return np.outer(f, f), np.outer(s, s)
def after_clouds(sig, pix=8.82, colour=None):
    """spread of the finished grain in stops at one pixel, for each display colour"""
    B = np.array([.35, .53, .12]); f, s = cloud_kernels(CLOUD, pix); k = COLOUR if colour is None else colour; sig = np.asarray(sig); v = [((k * s + B[c] * (f - k * s)) ** 2).sum() * sig[c] ** 2 + sum((B[j] * (f - k * s)) ** 2 @ np.ones(3) @ np.ones(3) * sig[j] ** 2 for j in range(3) if j != c) for c in range(3)]; return np.sqrt(np.array(v))
def film():
    """everything build_assets.py needs to write the film file"""
    m = np.load(os.path.join(HERE, "twilight.npz")); g = m["glow"].sum(0); T = np.linalg.inv(BR) @ np.diag((BR @ [.95047, 1, 1.08883]) / (BR @ D50)) @ BR; r = np.arange(N) * STEP
    ring = np.stack([sum(q[c] * np.exp(-r ** 2 / (2 * u * u)) / (2 * np.pi * u * u) for q, u in zip(m["glow"], m["glow_um"])) for c in range(3)], 1); return dict(xyz2exp=np.linalg.inv(SRGB) @ T, overlap=m["layers"], bleed=m["bleed"], halation=g, fog=m["floor"] / (1 + g), ring=ring, offset=np.log2(1 + g), knots=m["knots"], curves=m["curves"], burnt=m["boost"])
# What grey things look like in AaronFilm's Redscale, red / green / blue, from dark to bright: medians over its pictures (tests/redscale_palette.py; only these numbers were kept)
GREYS = np.array([(17, 6, 2), (29, 11, 3), (41, 18, 4), (53, 27, 5), (65, 36, 5), (77, 45, 6), (89, 55, 6), (102, 66, 6), (113, 77, 7), (126, 89, 7), (138, 102, 8), (150, 114, 9), (162, 127, 9), (174, 142, 10), (186, 155, 11), (196, 165, 13), (206, 173, 14), (220, 186, 18), (243, 212, 21)]) / 255
LATE = .8; FAINT = .0025, .003                                                            # stops the green layer lags behind the red one; red light that shows up in blue and in green
BEHIND = np.array([(1, .35, .5), (0, 1, .15), (0, 0, 1)])                                 # from behind no yellow filter protects the layers: the red one, first in line, also catches blue and some green light, the next one what is left of the blue
def redscale():
    """Film loaded back to front. AaronFilm's Redscale turned out to be its Twilight film with other exposures of the layers: red nearly all, green .8 stops less, blue almost nothing.
    Twilight's green curve is moved by up to a quarter stop so that greys run through exactly the colours of GREYS."""
    f = film(); q = np.linspace(-9.9, 6.9, 1700); red, green = (punch.pchip(f["knots"], f["curves"][c], q) for c in (0, 1)); up = q > -7
    x = np.interp(GREYS[:, 0], red[up], q[up]) - LATE; move = np.interp(GREYS[:, 1], green[up], q[up]) - x; fit = np.polynomial.Polynomial.fit(x, move, 3); k = f["knots"]; new = punch.pchip(k, f["curves"][1], np.clip(k + fit(np.clip(k, x[0], x[-1])), k[0], k[-1]))
    seen = BEHIND @ f["overlap"]; total = (1 + f["halation"]) * np.array([f["overlap"][0].sum(), 1, 1]); gain = np.array([1, 2.0 ** -LATE * total[0] / total[1], 2.0 ** -7]) * np.array([f["overlap"][0].sum(), 1, 1]) / seen.sum(1); rest = punch.lin(GREYS[:, 2]) - FAINT[0] * punch.lin(GREYS[:, 0])
    return dict(f, overlap=seen * gain[:, None], curves=np.stack([f["curves"][0], np.maximum.accumulate(new), 0 * new]), blue=(np.r_[0, punch.lin(GREYS[:, 1]), 1], np.maximum(np.r_[0, rest, .055], 0)), grain=1.4, error=np.abs(fit(x) - move).max())      # its grain is 1.4 times as strong, measured in skies
def mix(f, l):
    """the layers' light on the display: a faint bleed; in Redscale blue comes only from there"""
    if "blue" not in f: return l @ f["bleed"].T
    return np.stack([l[..., 0], l[..., 1] + FAINT[1] * l[..., 0], np.interp(l[..., 1], *f["blue"]) + FAINT[0] * l[..., 0]], -1)
def tone(f, x):
    """encoded sRGB of each display colour for light x (stops), as AaronFilm shows it on average, before the colour bleed"""
    return np.stack([punch.pchip(f["knots"], f["curves"][c], x[..., c] + f["offset"][c]) for c in range(3)], -1)
def bare(f, grain=1.0):
    """the curves before grain. Grain lifts blacks and dulls contrast a little, so they are sharpened until curve plus grain gives the target.
    Near-black is lifted by up to one level of 255, so that shadows keep at least the detail AaronFilm shows"""
    x = np.arange(-14, 12.001, .02); want = np.clip(tone(f, np.stack([x] * 3, -1)) * (1 + .09 * np.exp(-((x + 3.6) / .7) ** 2))[:, None], 0, 1); have = want.copy(); z = np.arange(-3, 3.001, .1); p = np.exp(-z * z / 2); p /= p.sum(); sg = np.stack([np.interp(x, GRAIN_AT, GRAIN[c]) for c in range(3)]); sd = grain * after_clouds(sg)
    for _ in range(6):
        mean = np.stack([sum(q * np.interp(x + v * sd[c], x, have[:, c]) for q, v in zip(p, z)) for c in range(3)], -1); have = np.clip(np.maximum.accumulate(have + .8 * (want - mean), 0), 0, 1)
    return x, have, want, mean
def srgb_to_p3(l): return st.encode(np.clip(l @ (st.P3 @ SRGB).T, 0, 1))
def table(f, n=33):
    """density -> encoded Display P3: the matched look, then the same with extra contrast and colour for the punch slider"""
    x, have, _, _ = bare(f, f.get("grain", 1.0)); a = (np.linspace(LO, HI, n) - 1.2) / PER; o = np.stack([np.interp(a, x, have[:, c]) for c in range(3)], -1); e = np.stack(np.meshgrid(o[:, 0], o[:, 1], o[:, 2], indexing="ij"), -1); e = st.encode(np.clip(mix(f, punch.lin(e)), 0, 1))
    s = e - .07 * np.sin(2 * np.pi * e); y = (s @ np.array([.2126, .7152, .0722]))[..., None]; s = np.clip(y + 1.2 * (s - y), 0, 1); return srgb_to_p3(punch.lin(e)), srgb_to_p3(punch.lin(s))
def scatter():
    """blur of the emulsion: Kodak's sharpness curve taken directly, because this film has no couplers that sharpen edges"""
    from fit import least_squares; f = np.array(st.KOD["mtf_f"]); out = []
    for k in "rgb":
        full = np.array(st.KOD["mtf"][k]) / st.KOD["mtf"][k][0]; S = lambda v: (1 - v[0]) * np.exp(-2 * np.pi ** 2 * (v[1] / 1000) ** 2 * f ** 2) + v[0] / (1 + (2 * np.pi * v[2] / 1000 * f) ** 2) ** 1.5; out.append(least_squares(lambda v: (S(v) - full) * (f <= 60), [.5, 1.5, 5], [0, .3, .5], [1, 12, 60]))
    return np.array(out)
if __name__ == "__main__":
    np.set_printoptions(precision=3, suppress=True, linewidth=170); f = film(); print("light in the layers per XYZ (D50)\n", f["xyz2exp"], "\nglow", f["halation"], "offset", f["offset"], "\ngrain at one pixel in stops", after_clouds(GRAIN[:, 5]), "\nscatter", scatter()); x, have, want, mean = bare(f); e = np.abs(mean - want).max(1) * 255
    print("tone error after grain, levels of 255: worst %.1f, above -3 stops %.2f" % (e.max(), e[(x > -3) & (x < 6)].max()))
