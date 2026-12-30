"""The punchy print: deep blacks, clean greys and rich colour, above all in the shadows.

It is what a lab does with a scan. Each film's own grey scale, as it comes out of the natural print, is placed on one target
scale with three curves, one per display colour. Where the curves get steeper towards black they also pull the colours apart,
which is exactly where a plain print looks dull. A little extra colour in the darkest tones completes it. Last, hues move most of the way towards
the real ones: the plain chain turns skin too yellow and leaves too olive."""
import numpy as np, stock as st, spectral as sp
W = np.array([.2289746, .6917385, .0792869])                                                       # brightness of Display P3 colours
STOP = np.array([-9, -7, -6, -5, -4, -3.5, -3, -2.5, -2, -1.5, -1, -.5, 0, .5, 1, 1.5, 2, 2.5, 3, 4, 5, 7])          # exposure from middle grey
TARGET = np.array([0, .02, .1, .35, 1.1, 2.2, 4.4, 9.4, 17.2, 26, 35.6, 45.2, 54.4, 62.8, 70.2, 76.5, 81.3, 85.1, 88, 92.2, 95.3, 99])        # L* of the punchy grey scale
FILM500 = np.array([0, .3, .6, 1.4, 3.2, 5, 8.2, 13.3, 19.9, 27.3, 35, 43.3, 51.8, 59.8, 67.2, 74, 79.9, 84.9, 88.9, 94.3, 97.3, 99.5])       # L* of the natural 500T print, the yardstick for how other films differ
COOL = np.array([0, 0, -.3, -.6, -1, -1.4, -1.8, -2.1, -2.3, -2.2, -1.8, -1, 0, .5, .9, 1.2, 1.4, 1.4, 1.3, 1, .6, 0])                        # b*: shadows slightly cool, highlights slightly warm
OWN = .35                                               # how much of a film's own contrast, tint and hue errors survives
SHADOW, SAT = .5, 1.1                                   # extra colour in the darkest tones, overall colour

def pchip(x, y, q):
    """smooth curve through points that never overshoots (Fritsch-Carlson)"""
    h = np.diff(x); d = np.diff(y) / h; m = np.zeros_like(y); w1, w2 = 2 * h[1:] + h[:-1], h[1:] + 2 * h[:-1]; same = d[:-1] * d[1:] > 0; a, b = (np.where(same, np.abs(v), 1) for v in (d[:-1], d[1:])); m[1:-1] = np.where(same, np.sign(d[1:]) * (w1 + w2) / (w1 / a + w2 / b), 0); m[0], m[-1] = d[0], d[-1]
    q = np.clip(q, x[0], x[-1]); i = np.clip(np.searchsorted(x, q) - 1, 0, len(h) - 1); t = (q - x[i]) / h[i]; return y[i] * (1 + 2 * t) * (1 - t) ** 2 + y[i + 1] * t * t * (3 - 2 * t) + h[i] * (m[i] * t * (1 - t) ** 2 - m[i + 1] * t * t * (1 - t))
def lin(e): return np.where(e <= .04045, e / 12.92, ((np.maximum(e, 0) + .055) / 1.055) ** 2.4)
XYZ = np.linalg.inv(st.P3); WHITE = np.array([.95047, 1, 1.08883])
def lab(e): X = lin(e) @ XYZ.T / WHITE; f = np.where(X > (6 / 29) ** 3, np.cbrt(X), X / (3 * (6 / 29) ** 2) + 4 / 29); return np.stack([116 * f[..., 1] - 16, 500 * (f[..., 0] - f[..., 1]), 200 * (f[..., 1] - f[..., 2])], -1)
def unlab(L): y = (L[..., 0] + 16) / 116; f = np.stack([y + L[..., 1] / 500, y, y - L[..., 2] / 200], -1); X = np.where(f > 6 / 29, f ** 3, 3 * (6 / 29) ** 2 * (f - 4 / 29)) * WHITE; return st.encode(X @ st.P3.T)

GRID = np.arange(-9, 7.001, .05)
def greys(s):
    """the natural print of a grey scale: equal light in all three layers, one row per GRID step"""
    x = GRID * np.log10(2); C = st.COUPLER * (0 if "mono_look" in s else 1); D = np.stack([np.interp(x, s["logE"], s["D"][:, c]) for c in range(3)], 1); y = x[:, None] - D @ C
    d = np.stack([np.interp(y[:, c], s["logE"], s["before"][:, c] @ s["amps"][c]) for c in range(3)], 1); return np.repeat(s["mono_look"](d)[:, None], 3, 1) if "mono_look" in s else st.encode(st.soft_gamut(s["look"](d)))
def curves(s):
    """natural -> punchy value for each display colour, as (points in, points out)"""
    n = greys(s); a = lab(n); t = np.stack([pchip(STOP, TARGET, GRID) + OWN * (a[:, 0] - pchip(STOP, FILM500, GRID)), OWN * a[:, 1], OWN * a[:, 2] + (pchip(STOP, COOL, GRID) if "mono_look" not in s else 0)], 1); t[:, 0] = np.clip(t[:, 0], 0, 100); o = unlab(t)
    rise = lambda v: np.maximum.accumulate(v, 0) + np.arange(len(v))[:, None] * 1e-7; return rise(n), rise(o)                             # both must only rise, or tones would swap places
def print_of(E, s):
    """natural print of light E in the three layers, middle grey = 1"""
    x = np.log10(E); D = np.stack([np.interp(x[:, c], s["logE"], s["D"][:, c]) for c in range(3)], 1); y = x - D @ st.COUPLER; return st.encode(st.soft_gamut(s["look"](np.stack([np.interp(y[:, c], s["logE"], s["before"][:, c] @ s["amps"][c]) for c in range(3)], 1))))
def hue_error(s, n, o, L):
    """how far (degrees) this film turns colours like L (Lab, any shape) from the real hue: the average over 18 ColorChecker colours at
    seven exposures, each counting by how near it is; zero where nothing is near"""
    P, H = [], []; R = np.degrees(np.arctan2(sp.CHECKER[:18, 2], sp.CHECKER[:18, 1]))
    for ev in (-3, -2, -1.5, -1, -.5, 0, 1): q = lab(tones(print_of(np.maximum(sp.lab2xyz(sp.CHECKER[:18]) @ s["true_colour"].T, 1e-5) / .18 * 2.0 ** ev, s), n, o)); P.append(q); H.append(np.clip((np.degrees(np.arctan2(q[:, 2], q[:, 1])) - R + 180) % 360 - 180, -45, 45))
    P, H = np.concatenate(P) / [12, 16, 16], np.concatenate(H); X = L.reshape(-1, 3) / [12, 16, 16]; out = np.empty(len(X))
    for i in range(0, len(X), 4096): k = np.exp(-.5 * ((X[i:i + 4096, None] - P) ** 2).sum(-1)); out[i:i + 4096] = (k @ H) / (k.sum(1) + .15)
    return out.reshape(L.shape[:-1])
def tones(v, n, o, shadow=SHADOW, sat=SAT):
    q = np.stack([np.interp(v[..., c], np.r_[0, n[:, c], 1.001], np.r_[0, o[:, c], 1]) for c in range(3)], -1); g = (q * W).sum(-1, keepdims=True); return np.clip(g + sat * (1 + shadow * np.exp(-(g / .22) ** 2)) * (q - g), -.5, 1.5)
def look(v, s, shadow=SHADOW, sat=SAT):
    """encoded natural print colours (..., 3) -> encoded punchy ones, brought back inside Display P3 without a hard edge"""
    n, o = curves(s); z = tones(np.clip(np.asarray(v, float), 0, 1), n, o, shadow, sat); l = np.sign(z) * lin(np.abs(z))
    if "mono_look" not in s:
        X = l @ XYZ.T / WHITE; t = (6 / 29) ** 3; f = np.where(X > t, np.cbrt(np.maximum(X, t)), X / (3 * (6 / 29) ** 2) + 4 / 29); a, b = 500 * (f[..., 0] - f[..., 1]), 200 * (f[..., 1] - f[..., 2]); r = np.arctan2(b, a) - np.radians((1 - OWN) * hue_error(s, n, o, np.stack([116 * f[..., 1] - 16, a, b], -1))); c = np.hypot(a, b)
        f = np.stack([f[..., 1] + c * np.cos(r) / 500, f[..., 1], f[..., 1] - c * np.sin(r) / 200], -1); l = (np.where(f > 6 / 29, f ** 3, 3 * (6 / 29) ** 2 * (f - 4 / 29)) * WHITE) @ st.P3.T
    return st.encode(st.soft_gamut(l))
