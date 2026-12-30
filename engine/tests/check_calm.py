"""Colour clean-up on photos with known answers, in daylight and in the dark, in neutral light and in lamp light: without the wide filter, with two passes as up to version 0.4, with
four as in 0.5, and as today, when colour that flips from pixel to pixel within the noise goes as well."""
from chain import *; import demosaic_test as D
def raw_of(t, S0=0, O=0, wb=(1, 1, 1)):
    t = t * np.array(wb, np.float32); H, W = t.shape[:2]; r, g, b = D.masks(H, W); v = np.where(r, t[..., 0], np.where(g, t[..., 1], t[..., 2])); v = v + np.sqrt(S0 * v + O) * np.random.default_rng(0).standard_normal(v.shape); return np.clip(np.round(1024 + v * 15359), 0, 16383).astype(np.uint16)
def blotch(o, t):
    """coarse colour error in the darkest third of the picture: colour differences averaged over 8x8 pixels, relative to brightness"""
    f = lambda a: a[:a.shape[0] // 8 * 8, :a.shape[1] // 8 * 8].reshape(a.shape[0] // 8, 8, a.shape[1] // 8, 8, 3).mean((1, 3)); a, b = f(o), f(t); Y = b[..., 1]; k = Y < np.percentile(Y, 33); e = ((a - a[..., 1:2]) - (b - b[..., 1:2]))[k] / np.maximum(Y[k], 1e-3)[:, None]; return 100 * np.sqrt((e[:, [0, 2]] ** 2).mean())
def cleaned(t, a, b, s, wide, tol, steps, fine=None, wb=(1, 1, 1)):
    """the engine's colour steps on photo t (values 0 to 1) with sensor noise a x light + b"""
    h, w = t.shape[:2]; I = np.eye(3).ravel().tolist(); m = dict(w=w, h=h, cfa=[0, 1, 1, 2], black=[1024] * 4, white=16383, neutral=list(wb), gm=[0, 0], noise=[a, b] * 3, cm1=I, cm2=I, cc1=I, cc2=I, fm1=I, fm2=I, ab=[1, 1, 1], ill=[21, 17], has_fm=1)
    P = pack.params(m, s); c = gpu.Chain(); c.buf("P", len(P), P); c.buf("raw", w * h * 2, raw_of(t, a, b, wb)); c.tab("shade", pack.gain_table(m)); c.buf("bayer", w * h * 2); c.buf("gd", w * h * 4); c.buf("other", w * h * 2); c.buf("light", w * h * 8, out=(np.float16, (h, w, 4))); c.buf("inhib", (w // 4) * (h // 4) * 8); raw_steps(c, w, h, tol, wide, steps, fine); return c.run(reps=1)["light"][..., :3].astype(np.float32)
if __name__ == "__main__":
    s = st.build(); T = {}; F = (.15, .15, .02, .005); WAYS = {"none": (False, .15, (1,), 0), "two passes": (True, .15, (1, 2), 0), "four passes": (True, F, (1, 2, 4, 8), 0), "today": (True, F, (1, 2, 4, 8), None)}; print("overall dB / colour dB / coarse colour error in shadows (%)")
    for n in ("pixel4a", "galaxys10", "pixel6pro"):
        t = D.truth(n).astype(np.float32); E, L = (1, 1, 1), (.72, 1, .36)
        for lab, k, a, b, wb in (("ISO 400", 1, 4e-4, 8e-7, E), ("ISO 3200", 1, 3.2e-3, 2e-5, E), ("dark", .1, 7e-4, 2.35e-5, E), ("very dark", .02, 7e-4, 2.35e-5, E), ("ISO 400, lamps", .8, 4e-4, 8e-7, L), ("dark, lamps", .1, 7e-4, 2.35e-5, L)):      # the dark ones: 10 and 50 times less light at high ISO
            for w, (on, tol, steps, fine) in WAYS.items(): o = cleaned(t * k, a, b, s, on, tol, steps, fine, wb) / k; T[n, lab, w] = (*D.score(np.maximum(o, 0), t), blotch(o, t))
            print(f"{n:10} {lab:14}", "  ".join("%s: %.2f/%.2f/%.1f" % (w, *T[n, lab, w]) for w in WAYS), flush=True); x, y, z, q = (T[n, lab, w] for w in WAYS); assert y[1] >= x[1] and z[1] > y[1] - .05 and z[2] < y[2] * 1.05, "FAILED: four passes are worse than two"
            assert q[0] > z[0] - .1 and q[1] > z[1] - .1 and q[2] < z[2] * 1.12, "FAILED: taking away the finest colour noise costs too much"
            if "dark" in lab: assert z[2] < y[2] * (.95 if "very" not in lab else .8) and z[1] > x[1] + 2 and q[0] > z[0] and q[1] > z[1] + 1, "FAILED: too little gained in the dark"
