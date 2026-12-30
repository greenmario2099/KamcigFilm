"""Colour accuracy on the chart's 24 ColorChecker patches. Reports lightness, chroma and hue against the true surface colours."""
import sys, os, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import measure as M, chart as C
P3X = np.array([[.4865709, .2656677, .1982173], [.2289746, .6917385, .0792869], [0, .0451134, 1.0439444]]); SRX = np.array([[.4124564, .3575761, .1804375], [.2126729, .7151522, .072175], [.0193339, .119192, .9503041]])
def lab(v, p3): X = M.lin(v) @ (P3X if p3 else SRX).T / np.array([.95047, 1, 1.08883]); f = np.where(X > (6 / 29) ** 3, np.cbrt(X), X / (3 * (6 / 29) ** 2) + 4 / 29); return np.stack([116 * f[..., 1] - 16, 500 * (f[..., 0] - f[..., 1]), 200 * (f[..., 1] - f[..., 2])], -1)
def score(a, p3):
    L = np.array([lab(M.lin(M.patch(a, f"cc{k}", 20)).mean((0, 1))[None] if False else M.patch(a, f"cc{k}", 20).mean((0, 1))[None], p3)[0] for k in range(24)]); T = C.CC
    c, t = np.hypot(L[:, 1], L[:, 2]), np.hypot(T[:, 1], T[:, 2]); h = np.degrees(np.arctan2(L[:, 2], L[:, 1]) - np.arctan2(T[:, 2], T[:, 1])); h = (h + 180) % 360 - 180; return L, c, t, h
if __name__ == "__main__":
    np.set_printoptions(precision=1, suppress=True, linewidth=170)
    for p in sys.argv[1:]:
        a = np.load(p).astype(np.float32) / 255 if p.endswith(".npy") else M.load(p); L, c, t, h = score(a, p.endswith(".npy") or "ours" in p); k = np.arange(18)
        print("==", p, "\n chroma ratio to the real colour: median %.2f, range %.2f-%.2f | hue shift: median %.0f deg, worst %.0f deg | grey tint (chroma of the 6 greys): max %.1f" % (np.median(c[k] / t[k]), (c[k] / t[k]).min(), (c[k] / t[k]).max(), np.median(np.abs(h[k])), np.abs(h[k]).max(), c[18:].max()))
        for n, i in (("foliage", 3), ("blue sky", 2), ("skin", 1), ("orange", 6), ("blue", 12), ("green", 13), ("red", 14), ("yellow", 15), ("white", 18), ("mid grey", 21)): print("   %-9s" % n, "true", C.CC[i], "got", L[i])
