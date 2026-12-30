"""Does the film half match the exact reference? Uses a 1024x1024 cut of a real photo plus a synthetic lamp."""
import sys, os, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from chain import *
s = st.build(); r, m = ref.load("pixel4a"); v, _ = ref.linear(r, m); M, _ = ref.camera_to_xyz(m); E = np.maximum(ref.malvar(v, m["cfa"])[1000:2024, 1500:2524] @ (s["xyz2exp"] @ M).T.astype(np.float32), 1e-4) / .18 * 1.8
y, x = np.mgrid[:1024, :1024]; lamp = np.hypot(y - 300, x - 700) < 30; E[lamp] = 60; E = E.astype(np.float32); m = dict(m, w=1024, h=1024)
P = pack.params(m, s, grain=0.0, matrix=np.eye(3)); F = ref.expose(E, s); d = ref.develop(F, s, grain=0); k = np.s_[8:-8, 8:-8]
c = full(m, None, s, P, outs=("px", "film"), test=1, light=E); o = c.run(reps=1); f = o["film"][..., :3].astype(np.float32); e = np.log2(np.maximum(f, 1e-4)) - np.log2(np.maximum(F, 1e-4)); q = np.abs(o["px"][..., :3] - d)[k]
print("[film steps against the exact calculation] light: mean error %.4f stops, 99%% below %.3f | dye density: mean error %.4f, 99%% below %.4f (one pixel of grain: about .038)" % (np.abs(e[k]).mean(), np.percentile(np.abs(e[k]), 99), q.mean(), np.percentile(q, 99)))
assert np.abs(e[k]).mean() < .004 and np.percentile(np.abs(e[k]), 99) < .03 and q.mean() < .005 and np.percentile(q, 99) < .025, "FAILED: too far from the exact calculation"      # has been .0019, .013, .0027, .0135
# how coarse may the inhibitor map be? exact NumPy version with the map shrunk by 1, 2, 4, 8, 16
le = np.log10(F); g = s["logE"]; D = np.stack([np.interp(le[..., c], g, s["D"][:, c]) for c in range(3)], -1); sg = st.INHIB_UM / s["pix"]
def fin(B): x = le - B @ st.COUPLER; return np.stack([np.interp(x[..., c], g, s["before"][:, c] @ s["amps"][c]) for c in range(3)], -1)
print("[inhibitor map] density error against a full-size 20 um blur:", end=" ")
for z in (2, 4, 8, 16):
    a = D.reshape(1024 // z, z, 1024 // z, z, 3).mean((1, 3)); u = (np.arange(1024) + .5) / z - .5; b = np.floor(u).astype(int); w = (u - b)[:, None]; N = 1024 // z; G = lambda i: np.clip(i, 0, N - 1); y = a[G(b)] * (1 - w)[..., None] + a[G(b + 1)] * w[..., None]; y = y[:, G(b)] * (1 - w)[None] + y[:, G(b + 1)] * w[None]; print(f"1/{z} size {np.abs(fin(y) - d)[k].mean():.4f}", end="  ")
print("| no coupler spread at all %.4f" % np.abs(fin(D) - d)[k].mean())
