"""Which sensor-noise filter is best before demosaicing? Works on 2x2 colour groups so every method sees all four samples.
Scores the final demosaiced picture against the known truth."""
import sys, os, numpy as np
R = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, R); import demosaic_test as D
def quads(v): return np.stack([v[0::2, 0::2], v[0::2, 1::2], v[1::2, 0::2], v[1::2, 1::2]], -1)
def mosaic(q): v = np.zeros((q.shape[0] * 2, q.shape[1] * 2), q.dtype); v[0::2, 0::2], v[0::2, 1::2], v[1::2, 0::2], v[1::2, 1::2] = (q[..., i] for i in range(4)); return v
def S(a, y, x): return np.roll(a, (-y, -x), (0, 1))
def box3(a): return (a + S(a, 0, 1) + S(a, 0, -1) + S(a, 1, 0) + S(a, -1, 0) + S(a, 1, 1) + S(a, 1, -1) + S(a, -1, 1) + S(a, -1, -1)) / 9
def none(q, s, o): return q
def bilateral(q, s, o, r=2, k=1.8):      # 1.8 = 0.6 x 3: see evidence_noise_strength.py
    """neighbours count according to how plausible their difference is as noise"""
    var = s * np.maximum(box3(q), 0) + o; n = q.copy(); w = np.ones(q.shape[:2] + (1,), q.dtype)
    for y in range(-r, r + 1):
        for x in range(-r, r + 1):
            if y or x: p = S(q, y, x); a = np.exp(-((p - q) ** 2 / (2 * var)).mean(-1, keepdims=True) / k) ; n += a * p; w += a
    return n / w
def nlm(q, s, o, r=2, h=0.55):
    """non-local means: neighbours count by how alike their whole 3x3 surroundings are, with the expected noise removed"""
    var = s * np.maximum(box3(q), 0) + o; n = np.zeros_like(q); w = np.zeros(q.shape[:2] + (1,), q.dtype); m = w.copy()
    for y in range(-r, r + 1):
        for x in range(-r, r + 1):
            if y or x: p = S(q, y, x); d = box3(((p - q) ** 2 / (2 * var)).mean(-1))[..., None]; a = np.exp(-np.maximum(d - 1, 0) / (h * h)) ; n += a * p; w += a; m = np.maximum(m, a)
    m = np.maximum(m, 1e-3); return (n + m * q) / (w + m)
def wavelet(q, s, o, k=1.4, levels=3):
    """a-trous wavelet shrinkage on variance-stabilised samples"""
    g = lambda v: 2 / s * np.sqrt(np.maximum(s * v + .375 * s * s + o, 0)); z = g(q); out = np.zeros_like(z); sg = [.80, .27, .12]
    for l in range(levels):
        t = 1 << l; b = z
        for ax in (0, 1): b = (6 * b + 4 * (np.roll(b, t, ax) + np.roll(b, -t, ax)) + np.roll(b, 2 * t, ax) + np.roll(b, -2 * t, ax)) / 16
        d = z - b; out += np.sign(d) * np.maximum(np.abs(d) - k * sg[l], 0); z = b
    z = z + out; return np.maximum((z * s / 2) ** 2 / s - .375 * s - o / s, 0)
M = {"none": none, "bilateral 5x5": bilateral, "bilateral 7x7": lambda q, s, o: bilateral(q, s, o, 3), "wavelet": wavelet, "nlm 5x5": nlm, "nlm 7x7": lambda q, s, o: nlm(q, s, o, 3), "nlm 9x9": lambda q, s, o: nlm(q, s, o, 4)}
if __name__ == "__main__":
    n = sys.argv[1]; t = D.truth(n).astype(np.float32); r, g, b = D.masks(*t.shape[:2]); v = np.where(r, t[..., 0], np.where(g, t[..., 1], t[..., 2])); rng = np.random.default_rng(0)
    for lab, s, o in (("ISO 400", 4e-4, 8e-7), ("ISO 1600", 1.6e-3, 6e-6), ("ISO 3200", 3.2e-3, 2e-5)):
        z = np.maximum(v + np.sqrt(s * v + o) * rng.standard_normal(v.shape), 0).astype(np.float32); q = quads(z); row = []
        for k, f in M.items(): a = D.score(D.rcd(mosaic(f(q, s, o)).astype(np.float32), r, g, b), t); row.append(f"{k} {a[0]:.2f}/{a[1]:.2f}")
        print(f"{n:10} {lab:9}", "  ".join(row))
