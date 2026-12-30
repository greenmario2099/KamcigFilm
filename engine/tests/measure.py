"""Measure any developed photo of the test chart: tone, grain, sharpness, colour, halation.

Everything is expressed relative to exposure, so results do not depend on an app's tone curve or colour style.
Usage: python measure.py result.jpg [more.jpg ...]"""
import json, os, sys, numpy as np
from PIL import Image
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.join(HERE, "..", "..")
C = json.load(open(os.path.join(ROOT, "testdata/chart/chart.json"))); R = C["regions"]; STEPS = np.array(C["steps"])
PIX = 36000 / 4080                                          # um per pixel on a 36 mm wide frame
K = json.load(open(os.path.join(ROOT, "engine/data/kodak/kodak_5219_curves.json")))

def load(p):
    if p.endswith(".npy"): return np.load(p).astype(np.float32) / 255
    im = Image.open(p); a = np.asarray(im.convert("RGB")).astype(np.float32) / 255
    if a.shape[:2] == (4080, 3060): a = np.rot90(a, 1)
    return a
def lin(v): return np.where(v <= .04045, v / 12.92, ((v + .055) / 1.055) ** 2.4)
def patch(a, n, m=24): x, y, w, h = R[n]; return a[y + m:y + h - m, x + m:x + w - m]
def disc_kernel(d_um):
    """circular microdensitometer aperture, area weighted"""
    r = d_um / 2 / PIX; n = int(np.ceil(r)) + 1; s = 16; o = (np.arange((2 * n + 1) * s) + .5) / s - n - .5
    k = ((o[:, None] ** 2 + o[None] ** 2) <= r * r).reshape(2 * n + 1, s, 2 * n + 1, s).mean((1, 3)); return k / k.sum()
def aperture_std(p, d_um=48):
    """standard deviation of readings through a circular aperture, slow gradients removed"""
    k = disc_kernel(d_um); q = p - p.mean((0, 1)); out = []
    y, x = np.mgrid[-1:1:p.shape[0] * 1j, -1:1:p.shape[1] * 1j]; B = np.stack([np.ones_like(x), x, y, x * x, y * y, x * y], -1).reshape(-1, 6)
    for c in range(p.shape[2]):
        z = q[..., c] - (B @ np.linalg.lstsq(B, q[..., c].ravel(), rcond=None)[0]).reshape(x.shape)
        F = np.fft.rfft2(z) * np.conj(np.fft.rfft2(k, z.shape)); r = np.fft.irfft2(F, z.shape)[:-k.shape[0], :-k.shape[1]]; out.append(r.std())
    return np.array(out)

def tone(a, kind="grey", n=24):
    st = STEPS if kind == "grey" else -0.02 - np.arange(12.); P = [patch(a, f"{kind}{i}") for i in range(n)]
    m = np.array([p.mean((0, 1)) for p in P]); s48 = np.array([aperture_std(p) for p in P]); s1 = np.array([p.std((0, 1)) for p in P])
    slope = np.abs(np.gradient(m, st, axis=0)); return st, m, slope, s48, s1, P

def mtf(a, n, ch, st, m):
    """Sharpness from a slanted edge of known position, in cycles per pixel.

    The averaged edge is converted back to exposure with the app's own measured tone curve, so
    contrast settings do not count as sharpness."""
    x, y, w, h = R[n]; yy, xx = np.mgrid[:h, :w]; s5, c5 = np.sin(np.radians(5)), np.cos(np.radians(5))
    d = (xx - 330) * c5 + (yy - 330) * s5 if n == "edgeV" else (yy - 330) * c5 + (xx - 330) * s5
    e = a[y:y + h, x:x + w, ch].astype(float); inn = np.zeros(e.shape, bool); inn[40:-40, 40:-40] = True
    o, L = 4, 200; b = np.round(d * o).astype(int); ok = inn & (np.abs(b) <= L); esf = np.bincount(b[ok] + L, e[ok], 2 * L + 1) / np.maximum(np.bincount(b[ok] + L, minlength=2 * L + 1), 1)
    k = np.argsort(m[:, ch]); use = np.r_[True, np.diff(m[k, ch]) > 1e-4]; ex = 2.0 ** np.interp(esf, m[k, ch][use], st[k][use])
    lsf = np.gradient(ex) * np.hanning(2 * L + 1) ** .5; M = np.abs(np.fft.rfft(lsf, 4096)); f = np.fft.rfftfreq(4096, 1 / o); M = M / (np.pi * f / o / np.maximum(np.sin(np.pi * f / o), 1e-9) ** 1 if False else 1)
    return f, M / M[0], ex

def srgb2lab(v):
    X = lin(v) @ np.array([[.4124564, .3575761, .1804375], [.2126729, .7151522, .072175], [.0193339, .119192, .9503041]]).T / np.array([.95047, 1, 1.08883])
    f = np.where(X > (6 / 29) ** 3, np.cbrt(X), X / (3 * (6 / 29) ** 2) + 4 / 29); return np.stack([116 * f[..., 1] - 16, 500 * (f[..., 0] - f[..., 1]), 200 * (f[..., 1] - f[..., 2])], -1)

def report(path):
    a = load(path); st, m, slope, s48, s1, P = tone(a); out = {}
    ok = (slope > .012) & (m > .02) & (m < .98)
    nee = np.where(ok, s48 / np.maximum(slope, 1e-6), np.nan)           # grain as exposure uncertainty in stops
    out["tone"] = m; out["nee"] = nee; out["st"] = st
    lab = np.array([srgb2lab(p.reshape(-1, 3).mean(0)[None])[0] for p in P]); out["lab"] = lab
    lum = [srgb2lab(p) for p in P]; out["noiseL"] = np.array([q[..., 0].std() for q in lum]); out["noiseC"] = np.array([np.hypot(q[..., 1].std(), q[..., 2].std()) for q in lum])
    ac = []                                                             # how "pixelated" the grain is: likeness of neighbouring pixels
    for p in P: z = p - p.mean((0, 1)); ac.append([(z[:, 1:, c] * z[:, :-1, c]).mean() / max((z[..., c] ** 2).mean(), 1e-12) for c in range(3)])
    out["ac"] = np.array(ac); out["mtf"] = {}
    for e in ("edgeV", "edgeH"):
        for c in range(3): f, M, k = mtf(a, e, c, st, m); out["mtf"][e, c] = (f, M); out["esf" + e, c] = k
    return out
if __name__ == "__main__":
    np.set_printoptions(precision=3, suppress=True, linewidth=170)
    for p in sys.argv[1:]:
        o = report(p); print("=====", p); print("stops | mean R G B | L a b | grain in stops @48um R G B | pixel noise L, chroma | neighbour likeness")
        for i in range(24): print(f"{o['st'][i]:6.2f}", o["tone"][i], o["lab"][i].round(1), o["nee"][i], round(float(o["noiseL"][i]), 2), round(float(o["noiseC"][i]), 2), o["ac"][i].round(2))
        f = o["mtf"]["edgeV", 1][0]; ix = [np.argmin(abs(f - x)) for x in (.05, .1, .15, .2, .25, .3, .35, .4, .45, .5)]
        for e in ("edgeV", "edgeH"): print(e, "MTF at .05...5 cyc/px  R", o["mtf"][e, 0][1][ix], " G", o["mtf"][e, 1][1][ix], " B", o["mtf"][e, 2][1][ix])
