"""How strong should the RAW noise filter be when the noise is known? Whole RAW chain on the PC's graphics chip, real photos with known noise added.
Numbers: picture quality overall / colour only (dB, higher is better) / coarse colour blotches in the shadows (%, lower is better). 1 = strength used until now."""
from check_calm import *
s = st.build(); I = np.eye(3).ravel().tolist(); T = {}
for n in ("pixel4a", "galaxys10", "pixel6pro"):
    t = D.truth(n).astype(np.float32); h, w = t.shape[:2]
    for iso in (50, 200, 800, 3200):
        a, b = 2.2e-7 * iso, 2.3e-12 * iso * iso + 9e-8; r = raw_of(t, a, b); row = []
        for k in (1, .7, .5, .35, .2):
            m = dict(w=w, h=h, cfa=[0, 1, 1, 2], black=[1024] * 4, white=16383, neutral=[1, 1, 1], gm=[0, 0], noise=[a, b] * 3, cm1=I, cm2=I, cc1=I, cc2=I, fm1=I, fm2=I, ab=[1, 1, 1], ill=[21, 17], has_fm=1)
            P = pack.params(m, s, noise_filter=k); c = gpu.Chain(); c.buf("P", len(P), P); c.buf("raw", w * h * 2, r); c.tab("shade", pack.gain_table(m)); c.buf("bayer", w * h * 2); c.buf("gd", w * h * 4); c.buf("other", w * h * 2); c.buf("light", w * h * 8, out=(np.float16, (h, w, 4))); c.buf("inhib", (w // 4) * (h // 4) * 8)
            raw_steps(c, w, h); o = c.run(reps=1)["light"][..., :3].astype(np.float32); q = (*D.score(o, t), blotch(o, t)); row.append("%s: %.2f/%.2f/%.1f" % (k, *q)); T.setdefault((iso, k), []).append(q)
        print(f"{n:10} ISO {iso:4d}  " + "  ".join(row), flush=True)
print("average of the three photos")
for iso in (50, 200, 800, 3200): print(f"  ISO {iso:4d}  " + "  ".join("%s: %.2f/%.2f/%.2f" % (k, *np.mean(T[iso, k], 0)) for k in (1, .7, .5, .35, .2)))
