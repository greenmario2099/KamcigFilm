"""Which demosaicing method is best? Real photos are shrunk so the true colour of every pixel is known, turned
back into a sensor mosaic (with and without sensor noise) and rebuilt by each method."""
import sys, os, numpy as np
R = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(R, "..", "film")); import reference as ref
eps, e2 = 1e-5, 1e-10
def S(a, y, x): return np.roll(a, (-y, -x), (0, 1))
def masks(H, W): y, x = np.mgrid[:H, :W]; r = (y % 2 == 0) & (x % 2 == 0); b = (y % 2 == 1) & (x % 2 == 1); return r, ~(r | b), b          # RGGB
def bilinear(v, r, g, b):
    d = (S(v, 1, 1) + S(v, 1, -1) + S(v, -1, 1) + S(v, -1, -1)) / 4; h = (S(v, 0, 1) + S(v, 0, -1)) / 2; u = (S(v, 1, 0) + S(v, -1, 0)) / 2; rr = np.arange(v.shape[0])[:, None] % 2 == 0
    return np.stack([np.where(r, v, np.where(b, d, np.where(rr, h, u))), np.where(g, v, (h + u) / 2), np.where(b, v, np.where(r, d, np.where(rr, u, h)))], -1)
def malvar(v, r, g, b): return ref.malvar(v, [0, 1, 1, 2])
def chroma_fill(v, G, r, g, b):
    """red and blue from smoothly interpolated colour differences"""
    o = [None, G, None]; d = v - G
    for k, m in ((0, r), (2, b)):
        q = np.where(m, d, 0); q = q + (S(q, 0, 1) + S(q, 0, -1) + S(q, 1, 0) + S(q, -1, 0)) / 2 + (S(q, 1, 1) + S(q, 1, -1) + S(q, -1, 1) + S(q, -1, -1)) / 4; o[k] = np.where(m, v, G + q)
    return np.stack(o, -1)
def hamilton(v, r, g, b):
    lx = 2 * v - S(v, 0, 2) - S(v, 0, -2); ly = 2 * v - S(v, 2, 0) - S(v, -2, 0); dx = np.abs(S(v, 0, 1) - S(v, 0, -1)) + np.abs(lx); dy = np.abs(S(v, 1, 0) - S(v, -1, 0)) + np.abs(ly)
    gx = (S(v, 0, 1) + S(v, 0, -1)) / 2 + lx / 4; gy = (S(v, 1, 0) + S(v, -1, 0)) / 2 + ly / 4; return chroma_fill(v, np.where(g, v, np.where(dx < dy, gx, np.where(dy < dx, gy, (gx + gy) / 2))), r, g, b)
def rcd_green(v, r, g, b):
    def hp(dy, dx): t = lambda k: S(v, k * dy, k * dx); return (t(-3) - t(-1) - t(1) + t(3) - 3 * (t(-2) + t(2)) + 6 * v) ** 2
    V, H = hp(1, 0), hp(0, 1); Vs = np.maximum(e2, S(V, -1, 0) + V + S(V, 1, 0)); Hs = np.maximum(e2, S(H, 0, -1) + H + S(H, 0, 1)); D = Vs / (Vs + Hs)
    n = (S(D, -1, -1) + S(D, -1, 1) + S(D, 1, -1) + S(D, 1, 1)) / 4; D = np.where(np.abs(.5 - D) < np.abs(.5 - n), n, D)
    L = v + (S(v, 1, 0) + S(v, -1, 0) + S(v, 0, 1) + S(v, 0, -1)) / 2 + (S(v, 1, 1) + S(v, 1, -1) + S(v, -1, 1) + S(v, -1, -1)) / 4
    def side(dy, dx): t = lambda k: S(v, k * dy, k * dx); G = eps + np.abs(t(1) - t(-1)) + np.abs(v - t(2)) + np.abs(t(1) - t(3)) + np.abs(t(2) - t(4)); l2 = S(L, 2 * dy, 2 * dx); return G, t(1) * (1 + (L - l2) / (eps + L + l2))
    (gn, en), (gs, es), (gw, ew), (ge, ee) = side(-1, 0), side(1, 0), side(0, -1), side(0, 1); ve = (gs * en + gn * es) / (gn + gs); he = (gw * ee + ge * ew) / (gw + ge)
    return np.where(g, v, D * he + (1 - D) * ve), D
def rcd_simple(v, r, g, b): return chroma_fill(v, rcd_green(v, r, g, b)[0], r, g, b)
def rcd(v, r, g, b):
    G, D = rcd_green(v, r, g, b)
    def hp(dy, dx): t = lambda k: S(v, k * dy, k * dx); return (t(-3) - t(-1) - t(1) + t(3) - 3 * (t(-2) + t(2)) + 6 * v) ** 2
    P, Q = hp(1, 1), hp(1, -1); Ps = np.maximum(e2, S(P, -1, -1) + P + S(P, 1, 1)); Qs = np.maximum(e2, S(Q, -1, 1) + Q + S(Q, 1, -1)); K = Ps / (Ps + Qs); n = (S(K, -1, -1) + S(K, -1, 1) + S(K, 1, -1) + S(K, 1, 1)) / 4; K = np.where(np.abs(.5 - K) < np.abs(.5 - n), n, K); o = [None, G, None]
    for k, m, op in ((0, r, b), (2, b, r)):
        def side(dy, dx): return eps + np.abs(S(v, dy, dx) - S(v, -dy, -dx)) + np.abs(S(v, dy, dx) - S(v, 3 * dy, 3 * dx)) + np.abs(G - S(G, 2 * dy, 2 * dx)), S(v - G, dy, dx)
        (a, A), (c, C), (d, E), (f, F) = side(-1, -1), side(1, 1), side(-1, 1), side(1, -1); pe = (a * C + c * A) / (a + c); qe = (d * F + f * E) / (d + f); o[k] = np.where(m, v, np.where(op, G + (1 - K) * pe + K * qe, 0))
    for k in (0, 2):
        c = o[k]; d = c - G
        def side(dy, dx): return eps + np.abs(G - S(G, 2 * dy, 2 * dx)) + np.abs(S(c, dy, dx) - S(c, -dy, -dx)) + np.abs(S(c, dy, dx) - S(c, 3 * dy, 3 * dx)), S(d, dy, dx)
        (a, A), (e, E), (w, W), (f, F) = side(-1, 0), side(1, 0), side(0, -1), side(0, 1); ve = (a * E + e * A) / (a + e); he = (w * F + f * W) / (w + f); o[k] = np.where(g, G + (1 - D) * ve + D * he, c)
    return np.stack(o, -1)
METHODS = dict(bilinear=bilinear, malvar=malvar, hamilton=hamilton, rcd_simple=rcd_simple, rcd=rcd)
def truth(name, size=(1024, 1344)):
    r, m = ref.load(name); v, _ = ref.linear(r, m); f = ref.malvar(v, m["cfa"]); H, W = (x // 4 * 4 for x in f.shape[:2]); f = f[:H, :W].reshape(H // 2, 2, W // 2, 2, 3).mean((1, 3)); y, x = (f.shape[0] - size[0]) // 2, (f.shape[1] - size[1]) // 2; return np.clip(f[y:y + size[0], x:x + size[1]], 0, 1)
def score(o, t):
    c = np.s_[16:-16, 16:-16]; q = lambda a: np.sqrt(np.clip(a[c], 0, 1)); a, b = q(o), q(t); ch = lambda z: z - z.mean(-1, keepdims=True); return -10 * np.log10(((a - b) ** 2).mean()), -10 * np.log10(((ch(a) - ch(b)) ** 2).mean())
if __name__ == "__main__":
    n = sys.argv[1]; t = truth(n).astype(np.float32); H, W = t.shape[:2]; r, g, b = masks(H, W); v = np.where(r, t[..., 0], np.where(g, t[..., 1], t[..., 2])); rng = np.random.default_rng(0)
    for lab, S0, O in (("clean", 0, 0), ("ISO 400", 4e-4, 8e-7), ("ISO 1600", 1.6e-3, 6e-6)):
        z = np.maximum(v + np.sqrt(S0 * v + O) * rng.standard_normal(v.shape), 0).astype(np.float32); print(f"{n:10} {lab:9}", "  ".join(f"{k} {score(f(z, r, g, b), t)[0]:.2f}/{score(f(z, r, g, b), t)[1]:.2f}" for k, f in METHODS.items()))
