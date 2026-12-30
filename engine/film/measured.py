"""What the makers published about each film, read from their data sheets by eye (about 5 % accurate): Kodak H-1-5207t (250D), H-1-5203t (50D), F-4017 (Tri-X); Fujifilm AF3-0249E (C200), AF3-176E (Pro 400H).
Marked "estimate" where nothing is published. Layers in the order red, green, blue; grain = spread of density through a 48 um hole, by density above the clear film."""
import numpy as np, copy; import maker as m, stock as st, spectral as sp
F = [2.5, 5, 10, 15, 20, 30, 40, 50, 60, 70, 80]
MTF = {"day250": dict(r=[1, 1, .98, .89, .78, .58, .42, .31, .24, .195, .16], g=[1, 1, 1.02, 1.0, .95, .77, .63, .52, .46, .41, .37], b=[1, 1, 1.04, 1.04, 1.02, .85, .74, .63, .52, .44, .38]),
       "day50": dict(r=[1, 1, .98, .90, .78, .58, .42, .30, .20, .14, .10], g=[1, 1, 1.0, .95, .86, .66, .50, .38, .27, .20, .15], b=[1, 1, 1.0, .95, .88, .69, .53, .41, .31, .25, .20]),
       "fuji400h": dict.fromkeys("rgb", [1.08, 1.08, 1.04, .98, .90, .76, .65, .53, .45, .38, .31]), "fuji200": dict.fromkeys("rgb", [1.15, 1.15, 1.12, 1.07, .99, .83, .70, .58, .48, .40, .33]),      # Fujifilm publishes one curve for all layers
       "mono400": dict.fromkeys("rgb", [1.06, 1.08, 1.10, 1.08, 1.02, .87, .72, .54, .39, .26, .17])}
GRAIN = {"day250": [([0, .02, .16, .41, .68, .94, 1.2, 1.45, 1.79], [.0049, .0059, .0102, .0079, .0061, .0055, .0053, .0047, .0042]), ([0, .02, .16, .32, .48, .80, 1.10, 1.42, 1.73, 1.97, 2.10], [.0050, .0068, .0108, .0094, .0080, .0061, .0065, .0072, .0062, .0053, .0047]), ([0, .04, .10, .20, .35, .49, .65, 1.10, 1.41, 1.68, 1.88, 2.0], [.0113, .0146, .0166, .0158, .0158, .0135, .0125, .0139, .0127, .0110, .0087, .0060])],
         "day50": [([0, .02, .09, .22, .50, .76, 1.04, 1.3, 1.55, 1.82], [.0020, .0040, .0066, .0059, .0049, .0047, .0046, .0039, .0032, .0025]), ([0, .02, .18, .32, .55, .85, 1.16, 1.44, 1.75, 2.01], [.0020, .0040, .0068, .0060, .0047, .0043, .0045, .0048, .0044, .0031]), ([0, .10, .20, .35, .58, .90, 1.18, 1.45, 1.74, 1.90, 1.98], [.0034, .0123, .0116, .0093, .0104, .0088, .0088, .0083, .0066, .0056, .0047])]}
EYE = np.array([.25, .65, .10])      # what red, green and blue layers add to the visual density that a single granularity value describes
def value(g, d=1.0): return 1000 * np.sqrt(sum((w * np.interp(d, *c)) ** 2 for w, c in zip(EYE, g)))
# Fujifilm states one value, 4 at density 1.0 for both films; how it divides among the layers is an estimate after 250D
for k in ("fuji200", "fuji400h"): GRAIN[k] = [(d, list(np.array(s) * 4 / value(GRAIN["day250"]))) for d, s in GRAIN["day250"]]
TRIX = 10 ** np.interp(sp.WL, [380, 400, 425, 450, 475, 500, 525, 550, 575, 600, 620, 630, 640, 650, 660, 668, 690], [2.70, 2.69, 2.65, 2.56, 2.40, 2.22, 2.30, 2.41, 2.45, 2.37, 2.42, 2.38, 2.10, 1.10, .40, 0, -3])
CYAN = 10 ** np.interp(sp.WL, [455, 475, 490, 500, 520, 535, 545, 553, 575], [-3, -1.48, -1.18, -1.04, -.93, -1.02, -1.16, -1.38, -3])      # Pro 400H's fourth layer, below the green layer's peak
def scatter(profile, file):
    keep = st.KOD["mtf"], st.KOD["mtf_f"]
    if file in MTF: st.KOD["mtf"], st.KOD["mtf_f"] = MTF[file], F
    v, _ = st.fit_scatter(sp.profile(profile)); st.KOD["mtf"], st.KOD["mtf_f"] = keep; return v
def film(file, profile, paper, light, hal, special=""):
    r = m.copy_of(profile, paper, light, 400, 1., hal); v = scatter(profile, file); L = r["layers"]
    for i, l in enumerate(L): l.update(tail_share=float(v[i][0]), core=float(v[i][1]), tail=float(v[i][2])); l["grain"] = GRAIN[file][i] if file in GRAIN else None
    if file.startswith("fuji"): r["base_um"] = 122.      # cellulose triacetate, as published
    if file == "fuji400h":      # sensitivity published; that it holds the red layer back is its purpose, how strongly is an estimate
        m.add_layer(r, "cyan", start=1, inhibit_to=[.25, 0, 0], sees=CYAN, speed=-1., density=.25)
    if special == "inverse": a, b = L[0]["like"], L[2]["like"]; L[0]["like"], L[2]["like"] = b, a
    if special == "mono":      # Tri-X 400. Contrast index 0.56 and speed as published: density 0.1 lies 1.05 (log) below middle grey
        x = m.FINE; d = .58 * .25 * np.log1p(np.exp((x + 1.0) / .25)); d = 2.6 * (1 - np.exp(-(d / 2.6) ** 1.0 - .5 * (d / 2.6) ** 2)); l = L[1]
        q = np.array(F); w = np.array(MTF[file]["g"]) / MTF[file]["g"][0]; S = lambda v: (1 - v[0]) * np.exp(-2 * np.pi ** 2 * (v[1] / 1e3) ** 2 * q ** 2) + v[0] / (1 + (2 * np.pi * v[2] / 1e3 * q) ** 2) ** 1.5
        u = st.least_squares(lambda v: S(v) - np.minimum(w, 1), [.1, 3., 6.], [0, .3, 1], [1, 12, 60]); v = np.tile(u, (3, 1)); l.update(tail_share=float(u[0]), core=float(u[1]), tail=float(u[2]))      # no inhibitor between layers, so the scatter alone has to give the curve
        l.update(name="silver", sees=TRIX, curve=d, grain=([0, .05, .25, 1., 2., 3.], [.004, .0055, .0095, .017, .023, .027]), dye_peak=560., dye_width=6000., halation=.02, core=float(v[1][1]), cloud=1.5); r["layers"] = [l]; r["inhibit"] = [[0.]]; r["silver"] = True
    return r
