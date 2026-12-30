"""Works out the film that turns the shared RAW files into AaronFilm's colours, and stores it as film/twilight.npz.

Chain: camera values through the plain DNG colour matrix at 3200 K -> linear sRGB (Bradford), negatives cut off -> three layers that
overlap a little (3x3) -> fully burnt-out pixels made brighter and whiter -> glow, a sum of blurs per layer -> one rising curve per layer ->
a faint bleed between the display colours in linear light (3x3).
Everything else that was tried is listed in results/evidence/match.txt.
Usage: fit_match.py          fit on all four photos and save
       fit_match.py test k   the k-th third of the evidence: leave one photo out, other glow widths, other colour spaces"""
import sys, os, json, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import colour as C, punch, chart, stock as st, reference as ref, twilight as tw
from match_data import SIG, S as BLOCK
R3 = lambda a: np.array(a, float).reshape(3, 3); NS = len(SIG); KN = np.arange(-10., 8.); NK = len(KN); FLOOR = 2.0 ** -10; CW = 9; CY = CW + 3 * NS; CB = CY + 3 * NK; CX = CB + 3; NP = CX + 6
COUNT = dict(pixel4a=9000, galaxys10=3500, chart=3500, pixel6pro=3500); NAMES = tuple(COUNT); CACHE = {}
W32 = chart.planck_xyz(3200.); D65 = np.array([.95047, 1, 1.08883]); adapt = lambda a, b: np.linalg.inv(tw.BR) @ np.diag((tw.BR @ b) / (tw.BR @ a)) @ tw.BR
SPACES = {"sRGB": C.SRX, "Display P3": C.P3X, "Rec.2020": R3([.6369580, .1446169, .1688810, .2627002, .6779981, .0593017, 0, .0280727, 1.0609851])}
def camera_matrix(n, T=3200.):
    """camera values -> XYZ under light T by the inverse of the camera's own colour matrix, scaled so that white has Y = 1. No forward matrix"""
    m = json.load(open(f"{ref.ROOT}/testdata/{n}/meta.json")); t = {21: 6504., 17: 2856.}; t1, t2 = t[m["ill"][0]], t[m["ill"][1]]; u = float(np.clip((1 / T - 1 / t2) / (1 / t1 - 1 / t2), 0, 1)); mix = lambda k: u * R3(m[k + "1"]) + (1 - u) * R3(m[k + "2"]); K = np.linalg.inv(mix("cc") @ mix("cm")); w = np.linalg.solve(K, chart.planck_xyz(T)); return K * w.max(), 2 ** m["ev"] / .18
def pairs(n, space="sRGB"):
    """light at every 8x8 block (middle grey = 1) and the same for burnt-out pixels only, both also blurred, AaronFilm's colour, and how uneven the block is"""
    if (n, space) not in CACHE: d = np.load(f"{ref.ROOT}/engine/build/pairs_{n}.npz"); K, e = camera_matrix(n); K = np.linalg.inv(SPACES[space]) @ adapt(W32, D65) @ K @ np.diag(d["n1"]) * e; f = lambda a, b: np.concatenate([np.maximum(d[a] @ K.T, 0), np.maximum(d[b] @ K.T, 0)], -1); CACHE[n, space] = f("q", "full"), f("blur", "full_blur"), d["out"], d["spread"]
    return CACHE[n, space]
def flat(s): ok = s < .3; ok[:2] = ok[-2:] = False; ok[:, :2] = ok[:, -2:] = False; return ok
def pick(X, s, k, rng):
    """flat blocks, with rare colours and brightnesses nearly as likely as common ones"""
    i = np.flatnonzero((flat(s) & (X[..., 1] > 1e-3)).ravel()); l = np.floor(np.log2(np.maximum(X.reshape(-1, 6)[i, :3], 1e-3)) * 1.5).astype(int) + 40; _, inv, cnt = np.unique(l @ [1, 100, 10000], return_inverse=True, return_counts=True); w = cnt[inv] ** -.6; return rng.choice(i, min(k, len(i)), replace=False, p=w / w.sum())
def unpack(p): return p[:9].reshape(3, 3), np.exp(np.clip(p[CW:CY], -30, 3)).reshape(NS, 3), np.cumsum(np.exp(np.clip(p[CY:CB].reshape(3, NK), -14, 1)), 1), p[CB:CX]
def bleed(p): a = p[CX:NP].reshape(3, 2); return np.array([[1 - a[0].sum(), a[0, 0], a[0, 1]], [a[1, 0], 1 - a[1].sum(), a[1, 1]], [a[2, 0], a[2, 1], 1 - a[2].sum()]])
def light(p, X, B): S, w, _, b = unpack(p); g = lambda v: np.maximum(v[..., :3] @ S.T + b * (v[..., 3:] @ S.T), 0); return g(X) + np.einsum('...kc,kc->...c', g(B), w)
def tone(p, E): Y = unpack(p)[2]; x = np.log2(E + FLOOR); return st.encode(np.maximum(punch.lin(np.stack([punch.pchip(KN, Y[c], x[..., c]) for c in range(3)], -1)) @ bleed(p).T, 0))
def lm(f, x, free, it=40, lam=1e-2):
    """Levenberg-Marquardt over the unknowns listed in `free`"""
    r = f(x)
    for _ in range(it):
        J = np.empty((len(r), len(free)))
        for j, i in enumerate(free): h = 1e-4 * max(abs(x[i]), .1); y = x.copy(); y[i] += h; J[:, j] = (f(y) - r) / h
        H = J.T @ J; g = J.T @ r
        for _ in range(8):
            y = x.copy(); y[free] -= np.linalg.solve(H + lam * np.diag(np.diag(H) + 1e-6), g); q = f(y)
            if q @ q < r @ r: break
            lam *= 5
        else: break
        d = (r @ r - q @ q) / (r @ r); x, r, lam = y, q, max(lam / 6, 1e-9)
        if d < 3e-5: break
    return x
def fit(names=NAMES, reach=90, it=40, boost=True, space="sRGB", mix=True):
    """reach: widest blur in pixels the glow may use. Starts from hardly overlapping layers, a faint glow and a plain S-curve"""
    rng = np.random.default_rng(0); D = [pairs(n, space) for n in names]; I = [pick(d[0], d[3], COUNT[n], rng) for d, n in zip(D, names)]; X, T = (np.concatenate([d[k].reshape(-1, z)[i] for d, i in zip(D, I)]) for k, z in ((0, 6), (2, 3))); B = np.concatenate([d[1].reshape(-1, NS, 6)[i] for d, i in zip(D, I)])
    y0 = np.interp(KN, [-10, -5, -4, -3, -2, -1, 0, 1, 2, 3, 4, 8], [1e-6, .001, .006, .04, .18, .34, .50, .62, .74, .85, .93, 1.0]); p = np.r_[np.array([.9, .09, .01, .06, .9, .04, .01, .09, .9]), np.log(np.tile([.02, .005, .002], NS)), np.tile(np.log(np.maximum(np.diff(np.r_[0, y0]), 1e-6)), 3), np.zeros(9)]
    fixed = [CW + 3 * k + c for k in range(NS) for c in range(3) if SIG[k] * BLOCK > reach]; p[fixed] = -30; fixed += ([] if boost else list(range(CB, CX))) + ([] if mix else list(range(CX, NP))); free = np.array([i for i in range(NP) if i not in fixed])
    def f(p): r = (tone(p, light(p, X, B)) - T).ravel(); a = np.abs(r); return np.r_[np.sign(r) * np.where(a < .06, a, np.sqrt(np.maximum(.12 * a - .0036, 0))), .06 * np.diff(p[CY:CB].reshape(3, NK), 2, axis=1).ravel()]      # large misses (edges, dust) count less
    return lm(f, p, free, it)
def dE(a, b): return np.linalg.norm(C.lab(np.clip(a, 0, 1), False) - C.lab(b, False), axis=-1)
def left(p, n, space="sRGB"):
    """colour difference once AaronFilm's grain is averaged away: inside groups of alike colours, and on 64x64 pixel areas"""
    X, B, T, s = pairs(n, space); o = np.clip(tone(p, light(p, X, B)), 0, 1); ok = flat(s); l = np.floor(np.log2(np.maximum(X[ok][:, :3], 1e-3)) * 2).astype(int) + 40; _, inv, cnt = np.unique(l @ [1, 100, 10000], return_inverse=True, return_counts=True); m = lambda v: np.stack([np.bincount(inv, v[ok][:, c]) / cnt for c in range(3)], 1); g = cnt >= 12; H, W = (x // 8 * 8 for x in s.shape); q = lambda v: v[:H, :W].reshape(H // 8, 8, W // 8, 8, 3).mean((1, 3)); return np.average(dE(m(o)[g], m(T)[g]), weights=cnt[g]), np.median(dE(q(o), q(T)))
if __name__ == "__main__":
    np.set_printoptions(precision=3, suppress=True, linewidth=190); show = lambda p, out="", space="sRGB": "  ".join(f"{n} {a:.2f} / {b:.2f}" + (" (left out)" if n == out else "") for n in NAMES for a, b in [left(p, n, space)])
    if len(sys.argv) > 2:
        jobs = [("left out", n) for n in NAMES] + [("glow up to", r) for r in (45, 170, 400)] + [("no boost for", "burnt-out"), ("light in", "Display P3"), ("light in", "Rec.2020"), ("no", "colour bleed"), ("all of it,", "all photos")]
        for k, v in jobs[int(sys.argv[2])::3]: p = fit(tuple(n for n in NAMES if n != v)) if k == "left out" else fit(reach=v) if k == "glow up to" else fit(boost=False) if v == "burnt-out" else fit(mix=False) if v == "colour bleed" else fit(space=v if k == "light in" else "sRGB"); print(f"{k + ' ' + str(v):23}", show(p, v, v if k == "light in" else "sRGB"), flush=True)
    else:
        p = fit(); S, w, Y, b = unpack(p); print("all four photos        ", show(p)); print("overlap of the layers\n", S / S.sum(1, keepdims=True), " sensitivity", S.sum(1), "\nglow per blur width (px)", [round(s * BLOCK) for s in SIG], "\n", w.T, "\nfully burnt-out pixels count as", (1 + b).round(2), "times as bright in the three layers\ncolour bleed\n", bleed(p))
        keep = np.array(SIG) * BLOCK <= 90; np.savez(f"{ref.ROOT}/engine/film/twilight.npz", layers=S, glow_um=np.array(SIG)[keep] * BLOCK * 36000 / 4032, glow=w[keep], knots=KN, curves=Y, floor=FLOOR, boost=b, bleed=bleed(p), p=p)
