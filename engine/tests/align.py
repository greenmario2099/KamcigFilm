"""Are AaronFilm's pictures lined up with the RAW files, and does it correct lens shading? Compares block averages."""
import sys, os, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import reference as ref, measure as M
from PIL import Image
def blocks(a, s): h, w = (n // s * s for n in a.shape[:2]); return a[:h, :w].reshape(h // s, s, w // s, s, *a.shape[2:]).mean((1, 3))
def camera(n, s=16, shading=True):
    """average camera colour (as shot balanced, 1 = green clipping) for every s x s block of the RAW file"""
    r, m = ref.load(n); m = dict(m); 
    if not shading: m["gm"] = [0, 0]; m["gain"] = [[], [], [], []]
    v, _ = ref.linear(r, m); c = m["cfa"]; h, w = (x // 2 * 2 for x in v.shape); q = np.zeros((h // 2, w // 2, 3), np.float32); k = np.zeros(3)
    for i in range(4): q[..., c[i]] += v[i // 2:h:2, i % 2:w:2]; k[c[i]] += 1
    return blocks(q / k, s // 2), m
def aaron(n, s=16):
    a = np.asarray(Image.open(f"{ref.ROOT}/testdata/aaronfilm/{n}.jpg").convert("RGB")).astype(np.float32) / 255; r = {"galaxys10": 1}.get(n, 0); a = np.rot90(a, r); return blocks(a, s)
if __name__ == "__main__":
    for n in ("pixel4a", "galaxys10", "pixel6pro"):
        c, m = camera(n); d, _ = camera(n, shading=False); a = aaron(n); H, W = min(c.shape[0], a.shape[0]), min(c.shape[1], a.shape[1]); g = lambda x: np.log2(np.maximum(x[:H, :W, 1], 1e-4)); A = M.lin(a[:H, :W]).mean(-1)
        z = lambda x: (x - x.mean()) / x.std(); best = max(((z(np.sqrt(A)) * z(np.roll(g(c), (dy, dx), (0, 1))))[3:-3, 3:-3].mean(), dy, dx) for dy in (-1, 0, 1) for dx in (-1, 0, 1)); y, x = np.mgrid[:H, :W]; r = np.hypot((y - H / 2) / (H / 2), (x - W / 2) / (W / 2)); L = np.log2(np.maximum(A, 1e-3))
        print(n, "best match %.3f at shift %d,%d" % best, "| similarity with lens shading corrected %.4f, uncorrected %.4f" % ((z(L) * z(g(c))).mean(), (z(L) * z(g(d))).mean()), "| shading map used:", m["gm"])
