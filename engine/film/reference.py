"""Slow, exact version of the whole photo pipeline in NumPy. It defines what the phone version has to match."""
import json, os, sys, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import stock as st, spectral as sp
ROOT = os.path.join(sp.HERE, "..", "..")

def load(name):
    m = json.load(open(f"{ROOT}/testdata/{name}/meta.json")); r = np.fromfile(f"{ROOT}/testdata/{name}/raw.u16", np.uint16).reshape(m["h"], m["w"]); return r, m

def kelvin_xyz(T):
    """white point of light with colour temperature T: blackbody below 4000 K, daylight above, as in host/film.h"""
    if T < 4000: x = -.2661239e9 / T ** 3 - .2343589e6 / T ** 2 + .8776956e3 / T + .179910; y = -1.1063814 * x ** 3 - 1.34811020 * x * x + 2.18555832 * x - .20219683 if T < 2222 else -.9549476 * x ** 3 - 1.37418593 * x * x + 2.09137015 * x - .16748867
    else: x = -4.6070e9 / T ** 3 + 2.9678e6 / T ** 2 + .09911e3 / T + .244063 if T <= 7000 else -2.0064e9 / T ** 3 + 1.9018e6 / T ** 2 + .24748e3 / T + .237040; y = -3 * x * x + 2.87 * x - .275
    return np.array([x / y, 1, (1 - x - y) / y])
def camera_to_xyz(m, mood=0., film=None):
    """DNG specification, chapter 6: white balance point, light temperature and matrix to XYZ (D50). mood: share of the light's own colour that a film balanced for `film` kelvin gets to see"""
    I = lambda k: np.array(m[k], float).reshape(3, 3); T = {21: 6504, 17: 2856, 23: 5003, 20: 5503, 1: 5500, 2: 4200, 3: 2856, 24: 3200}; t1, t2 = T.get(m["ill"][0], 6504), T.get(m["ill"][1], 2856)
    AB = np.diag(m["ab"]); n = np.array(m["neutral"]); xy = np.array([.3457, .3585]); XA = {21: [.9505, 1, 1.0888], 17: [1.0985, 1, .3558]}
    # Some phones write faulty calibration tags. Keep them only if the photo's own white point fits them at least as well as it fits none.
    def misfit(c1, c2):
        a, b = (np.log(np.maximum(x / x[1], 1e-3)) for x in (AB @ c1 @ I("cm1") @ XA.get(m["ill"][0], XA[21]), AB @ c2 @ I("cm2") @ XA.get(m["ill"][1], XA[17]))); q = np.log(n / n[1]); u = np.clip((q - a) @ (b - a) / max((b - a) @ (b - a), 1e-9), 0, 1); return np.linalg.norm(q - a - u * (b - a))
    if misfit(I("cc1"), I("cc2")) > misfit(np.eye(3), np.eye(3)) + .05: m = dict(m, cc1=np.eye(3).ravel().tolist(), cc2=np.eye(3).ravel().tolist())
    def mix(t, a, b): g = np.clip((1 / t - 1 / t2) / (1 / t1 - 1 / t2), 0, 1); return g * a + (1 - g) * b
    def cct(xy): k = (xy[0] - .3320) / (.1858 - xy[1]); return 449 * k ** 3 + 3525 * k ** 2 + 6823.3 * k + 5520.33
    for _ in range(30):
        t = np.clip(cct(xy), 1800, 15000); X = np.linalg.solve(AB @ mix(t, I("cc1"), I("cc2")) @ mix(t, I("cm1"), I("cm2")), n); xy = X[:2] / X.sum()
    CC = AB @ mix(t, I("cc1"), I("cc2")); D50 = np.array([.9642, 1, .8251]); n0 = n
    if mood and film: C = CC @ mix(t, I("cm1"), I("cm2")); K = 1 / (1 / t + mood * (1 / film - 1 / t)); n = n * (C @ kelvin_xyz(K)) / (C @ kelvin_xyz(t)); n = np.maximum(n / n.max(), .02); X = np.linalg.solve(C, n)
    if m["has_fm"]: ref = np.linalg.solve(CC, n); M = mix(t, I("fm1"), I("fm2")) @ np.diag(1 / ref) @ np.linalg.inv(CC)
    else:
        BR = np.array([[.8951, .2664, -.1614], [-.7502, 1.7135, .0367], [.0389, -.0685, 1.0296]]); w = X / X[1]
        M = np.linalg.inv(BR) @ np.diag((BR @ D50) / (BR @ w)) @ BR @ np.linalg.inv(CC @ mix(t, I("cm1"), I("cm2")))
    M = M @ np.diag(n0); return M / (M @ (n / n0))[1], t                        # for white-balanced camera values; white gives Y = 1

def linear(r, m):
    """black level, lens shading and white balance; 1.0 = green at sensor clipping"""
    v = r.astype(np.float32); b = np.array(m["black"], np.float32); n = np.array(m["neutral"], np.float32); clip = np.zeros_like(v)
    for i, c in enumerate(m["cfa"]):
        y, x = divmod(i, 2); q = np.maximum(v[y::2, x::2] - b[i], 0) / (m["white"] - b[i])
        if m["gain"][i]:
            g = np.array(m["gain"][i], np.float32).reshape(m["gm"][1], m["gm"][0]); Y = (np.arange(y, r.shape[0], 2) / r.shape[0] - m["gm_org"][0]) / m["gm_step"][0]; X = (np.arange(x, r.shape[1], 2) / r.shape[1] - m["gm_org"][1]) / m["gm_step"][1]
            Y = np.clip(Y, 0, g.shape[0] - 1.001); X = np.clip(X, 0, g.shape[1] - 1.001); y0, x0 = Y.astype(int), X.astype(int); fy, fx = (Y - y0)[:, None], (X - x0)[None]
            g = (g[y0][:, x0] * (1 - fy) + g[y0 + 1][:, x0] * fy) * (1 - fx) + (g[y0][:, x0 + 1] * (1 - fy) + g[y0 + 1][:, x0 + 1] * fy) * fx; clip[y::2, x::2] = g / n[c]; q = q * g
        else: clip[y::2, x::2] = 1 / n[c]
        v[y::2, x::2] = q / n[c]
    return v, clip

def shift(a, dy, dx): return np.roll(a, (dy, dx), (0, 1))
def malvar(v, cfa):
    """Malvar-He-Cutler 5x5 linear demosaicing"""
    H, W = v.shape; col = np.array(cfa)[(np.arange(H)[:, None] % 2) * 2 + np.arange(W)[None] % 2]; S = lambda y, x: shift(v, -y, -x)
    ax = S(0, 1) + S(0, -1); ay = S(1, 0) + S(-1, 0); ax2 = S(0, 2) + S(0, -2); ay2 = S(2, 0) + S(-2, 0); dg = S(1, 1) + S(1, -1) + S(-1, 1) + S(-1, -1)
    G = (4 * v + 2 * (ax + ay) - ax2 - ay2) / 8; H1 = (5 * v + 4 * ax - dg - ax2 + .5 * ay2) / 8; V1 = (5 * v + 4 * ay - dg - ay2 + .5 * ax2) / 8; X1 = (6 * v + 2 * dg - 1.5 * (ax2 + ay2)) / 8
    row_r = (col == 0).any(1)[:, None]; o = np.zeros((H, W, 3), np.float32); g = col == 1
    o[..., 1] = np.where(g, v, G); o[..., 0] = np.where(col == 0, v, np.where(g, np.where(row_r, H1, V1), X1)); o[..., 2] = np.where(col == 2, v, np.where(g, np.where(row_r, V1, H1), X1)); return o

def conv(a, k):
    """exact convolution through the Fourier transform with edge pixels repeated outwards; k centred, odd size"""
    n, w = k.shape; q = np.pad(a, ((n // 2,) * 2, (w // 2,) * 2), "edge"); z = np.zeros(q.shape, np.float32); z[:n, :w] = k
    F = np.fft.rfft2(q).astype(np.complex64); F *= np.fft.rfft2(z).astype(np.complex64); return np.fft.irfft2(F, q.shape)[n - 1:, w - 1:].astype(np.float32)

def halation_kernel(pix, reach=1715):
    n = int(reach / pix); y, x = np.mgrid[-n:n + 1, -n:n + 1]; o = [(i + .5) / 3 - .5 for i in range(3)]
    return sum(st.halation_psf(np.hypot(y + a, x + b) * pix) for a in o for b in o) / 9 * pix ** 2

def expose(E, s, halation=1.0, scatter=True):
    """light inside the emulsion: scatter in each layer plus light returned by the film base"""
    o = E.copy()
    if scatter:
        for c in range(3): o[..., c] = conv(E[..., c], s["scatter"][c])
    if halation:
        k = halation_kernel(s["pix"])
        for c in range(3):
            if s["hal"][c]: h = halation * s["hal"][c]; o[..., c] = (o[..., c] + h / k.sum() * conv(E[..., c], k)) / (1 + h)      # flat areas keep their published balance
    return np.maximum(o, 1e-6)

def slabs(f, *a, rows=128):
    """apply a per-pixel function in strips, so 12 MP photos fit in memory"""
    return np.concatenate([np.asarray(f(*(x[i:i + rows] for x in a)), np.float32) for i in range(0, a[0].shape[0], rows)])
def per_layer(x, f): return np.stack([f(x[..., c], c) for c in range(3)], -1)

def develop(E, s, grain=1.0, seed=1, spatial=True):
    """exposure relative to middle grey -> dye density of the three layers"""
    g = s["logE"]; D = slabs(lambda e: per_layer(np.log10(e), lambda v, c: np.interp(v, g, s["D"][:, c])), E)
    if spatial:
        sg = st.INHIB_UM / s["pix"]; n = int(4 * sg) + 1; q = np.arange(-n, n + 1); k = np.exp(-(q[:, None] ** 2 + q[None] ** 2) / (2 * sg * sg)); k /= k.sum()
        for c in range(3): D[..., c] = conv(D[..., c], k)
    rng = np.random.default_rng(seed); up = np.sqrt(st.A48) / s["pix"]
    def f(e, d):
        x = np.log10(e) - d @ st.COUPLER; o = per_layer(x, lambda v, c: np.interp(v, g, s["before"][:, c] @ s["amps"][c]))
        if grain: o = o + grain * up * per_layer(o, lambda v, c: np.interp(v, s["D"][:, c], s["sigma48"][:, c])) * rng.standard_normal(o.shape, np.float32)
        return o
    return slabs(f, E, D)

def table3d(f, n=33, lo=-.15, hi=2.25):
    a = np.linspace(lo, hi, n); g = np.stack(np.meshgrid(a, a, a, indexing="ij"), -1); return st.encode(st.soft_gamut(f(g.reshape(-1, 3)))).reshape(n, n, n, 3).astype(np.float32), lo, hi
def look3d(d, T):
    t, lo, hi = T; n = t.shape[0]; q = np.clip((d - lo) / (hi - lo), 0, 1) * (n - 1); i = np.minimum(q.astype(int), n - 2); f = (q - i).astype(np.float32); o = 0
    for a in (0, 1):
        for b in (0, 1):
            for c in (0, 1): o = o + t[i[..., 0] + a, i[..., 1] + b, i[..., 2] + c] * (np.where(a, f[..., 0], 1 - f[..., 0]) * np.where(b, f[..., 1], 1 - f[..., 1]) * np.where(c, f[..., 2], 1 - f[..., 2]))[..., None]
    return o

def auto_exposure(E):
    """Reinhard's key estimate: how bright middle grey should be for this scene, from the spread of its brightness"""
    L = np.log2(np.maximum(E[::8, ::8] @ [.25, .55, .2], 2 ** -12)); lo, hi = np.percentile(L, [1, 99]); av = L.mean(); return .18 * 4 ** ((2 * av - lo - hi) / max(hi - lo, 1)) / 2 ** av

if __name__ == "__main__":
    from PIL import Image
    name = sys.argv[1]; paper = sys.argv[2] if len(sys.argv) > 2 else "kodak_2383"; s = st.build(paper=paper); r, m = load(name); v, clip = linear(r, m); M, t = camera_to_xyz(m); rgb = malvar(v, m["cfa"]); rgb = np.minimum(rgb, 1.0 if m["ev"] == 0 else 1.0) if False else rgb
    E = np.maximum(rgb @ (s["xyz2exp"] @ M).T.astype(np.float32), 0); ae = 1 / .18 if name == "chart" else auto_exposure(E) / .18
    d = develop(expose(E * ae, s), s); T3 = table3d(s["look"]); o = slabs(lambda q: look3d(q, T3), d); print(name, "light", round(t), "K, exposure x%.2f" % (ae * .18), "output", o.min().round(3), o.max().round(3))
    a = (np.clip(o, 0, 1) * 255 + .5).astype(np.uint8); os.makedirs(f"{ROOT}/results/ref", exist_ok=True); np.save(f"{ROOT}/results/ref/{name}.npy", a)
