"""Can false colour in very fine detail be removed without hurting real photos? Tests filters on the colour differences after RCD."""
import sys, os, numpy as np
R = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, R); import demosaic_test as D
from demosaic_test import S
def box(a, r):
    for ax in (0, 1): a = sum(np.roll(a, k, ax) for k in range(-r, r + 1)) / (2 * r + 1)
    return a
def median(a, r): return np.median(np.stack([S(a, y, x) for y in range(-r, r + 1) for x in range(-r, r + 1)]), 0)
def split(o): G = o[..., 1]; return G, o[..., 0] - G, o[..., 2] - G
def join(G, a, b): return np.stack([G + a, G, G + b], -1)
def med(r): return lambda o: join(split(o)[0], *(median(c, r) for c in split(o)[1:]))
def coherent(r, k):
    """keep colour where it is consistent; where it flips sign from pixel to pixel next to strong fine detail, use the local average"""
    def f(o):
        G, a, b = split(o); t = box(np.abs(4 * G - S(G, 0, 1) - S(G, 0, -1) - S(G, 1, 0) - S(G, -1, 0)), 2) / 4 / np.maximum(box(G, 2), 1e-3)          # how much of the brightness is pixel-scale detail
        A, B = box(a, r), box(b, r); inc = 1 - np.hypot(A, B) / np.maximum(box(np.hypot(a, b), r), 1e-6); w = np.clip(k * t * np.clip(inc * 2, 0, 1), 0, 1); return join(G, a + w * (A - a), b + w * (B - b))
    return f
F = {"none": lambda o: o, "median 3x3": med(1), "median 5x5": med(2), "coherence 5x5": coherent(2, 3), "coherence 9x9": coherent(4, 3), "coherence 13x13": coherent(6, 3), "coherence 13x13 strong": coherent(6, 8), "coherence 17x17": coherent(8, 5)}
def zone(n=768):
    y, x = np.mgrid[:n, :n] - n / 2; r2 = x * x + y * y; return np.repeat((.15 + .12 * np.cos(np.pi * r2 / n))[..., None], 3, -1).astype(np.float32), np.sqrt(r2) / n      # frequency in cycles per pixel
def false(o, f, lim):
    c = np.hypot(*(z / np.maximum(box(o[..., 1], 3), 1e-3) for z in split(o)[1:])); b = lambda q: q.reshape(96, 8, 96, 8).mean((1, 3)); a = np.hypot(*(np.abs(b(z)) for z in split(o)[1:])) / .15; return np.percentile(a[b(f) < lim], 99)
if __name__ == "__main__":
    Z, f = zone(); r, g, b = D.masks(*Z.shape[:2]); z = D.rcd(np.where(r, Z[..., 0], np.where(g, Z[..., 1], Z[..., 2])), r, g, b); names = sys.argv[1:] or ["pixel4a", "galaxys10"]; T = []
    for n in names: t = D.truth(n).astype(np.float32)[:768, :1024]; r, g, b = D.masks(*t.shape[:2]); T.append((t, D.rcd(np.where(r, t[..., 0], np.where(g, t[..., 1], t[..., 2])), r, g, b)))
    print("method                  false colour up to 0.5 / all | real photos, overall dB / colour dB:", *names)
    for k, m in F.items(): q = m(z); print(f"{k:24} {false(q, f, .5):.3f} / {false(q, f, 1):.3f}          |", "   ".join("%.2f / %.2f" % D.score(m(o), t) for t, o in T))
