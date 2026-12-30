"""Pairs of (light recorded by the camera, AaronFilm's colour) for every flat 8x8 block of the shared photos and every chart patch.

The camera side stays as recorded: white balance fixed at 3200 K, lens shading corrected, burnt-out pixels left alone. For halation it
also holds the same light blurred by several amounts, so a glow of any shape can be put together from them afterwards. The light of
fully burnt-out pixels, where all colours hit the sensor's limit, is kept separately as well."""
import sys, os, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import reference as ref, align, match as X, measure as M
S = 8; SIG = (1.2, 2.5, 5., 10., 20., 40.)                  # block size in pixels; blur widths in blocks
EDGE = 0.0 if "mirror" not in sys.argv else 1.0              # what the glow sees outside the frame: 0 = black, 1 = the edge pixels repeated
def gauss(a, s):
    n = int(4 * s) + 1; k = np.exp(-np.arange(-n, n + 1) ** 2 / (2 * s * s)); k /= k.sum(); o = a
    for ax in (0, 1):
        N = o.shape[ax]; P = N + 2 * n; at = np.arange(-n, N + n); q = np.take(o, np.clip(at, 0, N - 1), ax) * np.where((at < 0) | (at >= N), EDGE, 1).reshape((-1, 1, 1) if ax == 0 else (1, -1, 1)); f = np.fft.irfft(np.fft.rfft(q, P + 2 * n, ax) * np.fft.rfft(k, P + 2 * n).reshape((-1, 1, 1) if ax == 0 else (1, -1, 1)), P + 2 * n, ax); o = np.take(f, np.arange(2 * n, 2 * n + N), ax)
    return o
def camera(n, shading=True, s=S):
    """as recorded, balanced for 3200 K (1 = green clipping), block averages and their relative spread, plus matrix to XYZ and exposure hint"""
    r, m = ref.load(n); v = r.astype(np.float32); c = m["cfa"]; h, w = (x // 2 * 2 for x in v.shape); q = np.zeros((h // 2, w // 2, 3), np.float32); k = np.zeros(3)
    for i in range(4): q[..., c[i]] += np.minimum((v[i // 2:h:2, i % 2:w:2] - m["black"][i]) / (m["white"] - m["black"][i]), 1); k[c[i]] += 1
    q /= k; top = np.min([v[i // 2:h:2, i % 2:w:2] >= m["white"] - .02 * (m["white"] - m["black"][i]) for i in range(4)], 0)
    if m["gm"][0] and shading:
        Y = np.clip(((np.arange(h // 2) + .5) * 2 / h - m["gm_org"][0]) / m["gm_step"][0], 0, m["gm"][1] - 1.001); Z = np.clip(((np.arange(w // 2) + .5) * 2 / w - m["gm_org"][1]) / m["gm_step"][1], 0, m["gm"][0] - 1.001); a, d = Y.astype(int), Z.astype(int); fy, fx = (Y - a)[:, None], (Z - d)[None]; g = np.zeros_like(q)
        for i in range(4): t = np.array(m["gain"][i], np.float32).reshape(m["gm"][1], m["gm"][0]); g[..., c[i]] += ((t[a][:, d] * (1 - fx) + t[a][:, d + 1] * fx) * (1 - fy) + (t[a + 1][:, d] * (1 - fx) + t[a + 1][:, d + 1] * fx) * fy) / k[c[i]]
        q = q * g
    n1 = X.neutral_at(m, 3200.); q = q / n1.astype(np.float32); B = align.blocks(q, s // 2); V = np.sqrt(np.maximum(align.blocks(q ** 2, s // 2) - B ** 2, 0)); return B, V / np.maximum(B, 1e-4), align.blocks(q * top[..., None], s // 2), m, n1
def photo(n, **kw):
    B, V, F, m, n1 = camera(n, **kw); A = align.aaron(n, S); H, W = min(B.shape[0], A.shape[0]), min(B.shape[1], A.shape[1]); B, V, F, A = B[:H, :W], V[:H, :W], F[:H, :W], A[:H, :W]; return dict(q=B, blur=np.stack([gauss(B, s) for s in SIG], 2), full=F, full_blur=np.stack([gauss(F, s) for s in SIG], 2), spread=V.max(-1), out=A, m=m, n1=n1, xyz=ref.camera_to_xyz(dict(m, neutral=n1.tolist()))[0])
def save():
    for n in ("pixel4a", "galaxys10", "pixel6pro", "chart"):
        d = photo(n, shading=n != "pixel6pro"); np.savez(os.path.join(ref.ROOT, "engine/build", f"pairs_{n}.npz"), q=d["q"].astype(np.float32), blur=d["blur"].astype(np.float32), full=d["full"].astype(np.float32), full_blur=d["full_blur"].astype(np.float32), spread=d["spread"].astype(np.float32), out=d["out"].astype(np.float32), xyz=d["xyz"], n1=d["n1"], ev=d["m"]["ev"]); print(n, d["q"].shape, "exposure hint", d["m"]["ev"], "neutral", d["n1"].round(3))
if __name__ == "__main__": save()
