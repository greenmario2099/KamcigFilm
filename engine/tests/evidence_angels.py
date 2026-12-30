"""Angels 500T against Fallen Angels: what do grey things look like on this film, without any white balance, under the lamps of Hong Kong at night? Measured in 59 colour frames (numbers only):
neon-tube rooms hue 88 to 119, tunnels and restaurant 139 to 166, lamps 33 to 68; middle tones b +12 (L 10-20), +19 (20-35), +24 (35-50)."""
import os, sys, numpy as np
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "film")); import maker as m, films, spectral as sp, punch
# CIE illuminant F2, a cool white fluorescent tube, 380 to 780 nm; and F11, one with three narrow bands
from measured import F2
line = lambda *a: sum(h * np.exp(-.5 * ((sp.WL - w) / 3) ** 2) for w, h in a) + .01; LAMPS = {"lamp 2700 K": sp.planck(2700), "film light 3200 K": sp.planck(3200), "neon tube, cool white": F2, "tube, three bands": line((436, 35), (488, 9), (545, 60), (585, 12), (611, 50)), "mercury lamp": line((405, 20), (436, 38), (546, 60), (578, 55)), "half lamp, half tube": sp.planck(2700) / sp.planck(2700).sum() + F2 / F2.sum()}
def grey(f, light, stops):
    r = f["recipe"]; S = f["sees"] / sp.planck(r["light"])[:, None]; v = light @ S; Y = light @ sp.cmf()[:, 1]; W = sp.planck(r["light"]); v = v / Y * (W @ sp.cmf()[:, 1]) / (W @ S); return punch.lab(m.develop(v[None] * 2. ** np.asarray(stops)[:, None], f))
if __name__ == "__main__":
    np.set_printoptions(precision=0, suppress=True)
    base = films.angels_base()      # before the light of a neon tube becomes its neutral: that would count the tube twice here
    for name, r in (("neutral print for film light", dict(base, light=3200)), ("print of the finished film", dict(base, tint=films.NEON))):
        f = m.build(r); print(f"{name}: a grey wall 2.5, 1.5, .5 stops below and .5 above middle grey: L a b hue")
        for n, l in LAMPS.items(): q = grey(f, l, (-2.5, -1.5, -.5, .5)); print(f"  {n:24s}", "  ".join("%3d %3d %3d %4d" % (*v, np.degrees(np.arctan2(v[2], v[1])) % 360) for v in q))
    # What the frames show at a given lightness, for surfaces that are grey or nearly so (tubes, tunnels) or mixed objects (lamps, counted less)
    SEEN = dict(tube=[(43, -6.7, 19.2), (18.9, -3.1, 15.4), (39.3, .7, 16), (67.2, -3.2, 28.3), (31.5, .5, 19.1), (24.2, -7.3, 13.4)], tunnel=[(30.7, -16.2, 11.9), (36.8, -21.1, 5.4), (8.1, -7.4, 4.6), (5.9, -5.3, 4.5)], lamp=[(21, -.5, 16.1), (19, 8.4, 19.9), (45.2, 14.2, 23.2), (22.7, 13, 17.3), (25.6, 8.5, 21.4), (33.6, 14.1, 13.9)]); LIGHT = dict(tube=[("neon tube, cool white", 1.)], tunnel=[("mercury lamp", 1.)], lamp=[("lamp 2700 K", .4)])
    steps = np.arange(-5, 3, .25)
    def off(v, say=False):
        f = m.build(dict(base, light=float(v[2]), tint=(0., float(v[0]), float(v[1])))); e = []
        for g, L in LIGHT.items():
            q = grey(f, LAMPS[L[0][0]], steps); 
            for l, a, b in SEEN[g]: p = [np.interp(l, q[:, 0], q[:, k]) for k in (1, 2)]; e += [(p[0] - a) * L[0][1], (p[1] - b) * L[0][1]]; say and print(f"  {g:7s} L {l:4.0f} frames {a:4.0f} {b:4.0f}   film {p[0]:4.0f} {p[1]:4.0f}")
        return np.array(e)
    import stock as st
    for k in (2900, 3200, 3700, 4200, 5000): v = st.least_squares(lambda v: off(np.r_[v, k]), [0., -.1]); e = off(np.r_[v, k]); print("balanced for %d K: filter green %+.3f blue %+.3f, off by %.1f (without any filter %.1f)" % (k, *v, np.sqrt((e ** 2).mean()), np.sqrt((off(np.array([0, 0, k])) ** 2).mean())))
    print("in use: 4200 K, filter", films.NEON); off(np.r_[films.NEON[1:], 4200], True)
