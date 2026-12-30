"""Does the graphics chip remove the same hot pixels as the exact version? Uses the 30 s exposure of the S23 Ultra, noise filter off."""
from chain import *; import check_front as F, evidence_hotpixels as E
s = st.build(); r, m = ref.load("long30s"); S, O = 1.69e-4, 1.54e-6; m = dict(m, noise=[S, O] * 3); o = [F.front(m, r, pack.params(m, s, noise_filter=0.0, long=k), out=("bayer",)).run(reps=1)["bayer"].astype(np.float32) for k in (0, 1)]
q = [E.groups(v) for v in o]; gone = np.abs(q[1] - q[0]) > 1e-4 * np.maximum(q[0], .01); n = np.array(m["neutral"])[np.array(m["cfa"])]; x = (r.reshape(m["h"], m["w"]).astype(np.float32) - m["black"][0]) / (m["white"] - m["black"][0]); g = E.groups(x)
G = pack.gain_table(m); G = G[0] if G.ndim == 4 else G; H, W = g.shape[:2]; gy, gx = np.linspace(0, G.shape[0] - 1, H), np.linspace(0, G.shape[1] - 1, W); iy, ix = np.minimum(gy.astype(int), G.shape[0] - 2), np.minimum(gx.astype(int), G.shape[1] - 2); fy, fx = (gy - iy)[:, None, None], (gx - ix)[None, :, None]
L = (G[iy][:, ix] * (1 - fx) + G[iy][:, ix + 1] * fx) * (1 - fy) + (G[iy + 1][:, ix] * (1 - fx) + G[iy + 1][:, ix + 1] * fx) * fy; hot, _ = E.rule(g, S, O); ok = np.s_[4:-4, 4:-4]
a, b = gone[ok], hot[ok]; print(f"hot pixels removed: graphics chip {a.sum()}, exact version {b.sum()}, both {(a & b).sum()} ({100 * (a & b).sum() / max(b.sum(), 1):.0f} %; the lens shading, which the exact version leaves out, moves the borderline cases)")
assert (a & b).sum() > .85 * b.sum() and a.sum() < 1.2 * b.sum()
