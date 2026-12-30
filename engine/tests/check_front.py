"""Do the first four GPU steps match the exact NumPy versions? Then: how fast are they on the phone?"""
import sys, os, numpy as np
from chain import plain_tint
H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import reference as ref, stock as st, pack, gpu, demosaic_test as D, denoise_test as N
def front(m, r, P, rgb_out=1, g=32, out=("light",)):
    w, h = m["w"], m["h"]; c = gpu.Chain(); c.buf("P", len(P), P); c.buf("raw", w * h * 2, r); c.tab("shade", pack.gain_table(m)); c.buf("bayer", w * h * 2, out=(np.float16, (h, w)) if "bayer" in out else None); c.buf("gd", w * h * 4); c.buf("other", w * h * 2)
    c.buf("light", w * h * 8, out=(np.float16, (h, w, 4)) if "light" in out else None); q = gpu.groups(w, h, g)
    plain_tint(c, w, h); c.step("raw", gpu.groups(w // 2, h // 2, 16), ["P", "raw", "bayer", "shade", "tint"]); d = lambda k: None if g == k else dict(G=g); c.step("green", q, ["P", "bayer", "gd"], defs=d(32)); c.step("redblue", q, ["P", "bayer", "gd", "other"], defs=d(32)); c.step("expose", q, ["P", "bayer", "gd", "other", "light", "shade"], defs=d(16)); return c
if __name__ == "__main__":
    s = st.build()
    for n in (sys.argv[1:] or ["pixel4a"]):
        r, m = ref.load(n); c = front(m, r, pack.params(m, s, noise_filter=0.0)); o = c.run(reps=3)["light"][..., :3].astype(np.float32); v, clip = ref.linear(r, m)
        y0, x0 = 1000, 1200; q = v[y0:y0 + 512, x0:x0 + 512]; cf = np.array(m["cfa"]); rr = np.argwhere(cf == 0)[0][0]; dy, dx = divmod(rr, 2); q = v[y0 + dy:y0 + dy + 512, x0 + dx:x0 + dx + 512]; a = D.rcd(q, *D.masks(512, 512))[16:-16, 16:-16]; b = o[y0 + dy + 16:y0 + dy + 496, x0 + dx + 16:x0 + dx + 496]
        ok = (v[y0 + dy + 16:y0 + dy + 496, x0 + dx + 16:x0 + dx + 496] < .85); e = np.abs(a - b)[ok]; print(f"{n}: GPU vs exact RCD, mean difference {e.mean():.6f}, 99.9% below {np.percentile(e, 99.9):.5f} (signal mean {a.mean():.3f}) | PC ms: {c.times()}"); assert e.mean() < 5e-5 and np.percentile(e, 99.9) < 1e-3, "FAILED: too far from the exact calculation"
        if n == "galaxys10": m2 = dict(m, noise=[1.6e-3, 6e-6] * 3); c = front(m2, r, pack.params(m2, s), out=("bayer",)); b = c.run(reps=1)["bayer"].astype(np.float32); k = 1 / np.array(m["neutral"])[cf]; z = N.quads(v[:1024, :1024]); f = N.mosaic(N.bilateral(z, 1.6e-3 * k.astype(np.float32), 6e-6 * (k ** 2).astype(np.float32))); e = np.abs(f - b[:1024, :1024])[8:-8, 8:-8][v[8:1016, 8:1016] < .85]; print(f"   noise filter: mean difference {e.mean():.6f}, 99.9% below {np.percentile(e, 99.9):.5f}")
