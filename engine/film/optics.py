"""Filters in front of the lens that act on polarised light, as seen by each film layer.

Light has a total S0 and a polarised part (S1, S2). Every filter here, turned by the angle a, follows one rule per film layer:
    P S0  +  C * N (S1 cos 2a + S2 sin 2a)          grey, unpolarised light stays as it is
  plain polariser      P = N = the film itself, C = 1
  plastic + polariser  the plastic (at 45 degrees to the polariser) holds one half of the light back by `delay` nanometres. Behind the polariser that
                       leaves cos(2 pi delay / wavelength) of the polarised part: a different share for every colour, hence the rainbow. C = its mean
                       over everything a layer sees
  two-colour           a polariser that dims one band of colours in one direction and another band across it. P = mean of both, N = half the difference
"""
import numpy as np, spectral as sp
DELAY, STEPS = 4800.0, 768                     # range of the delay table in nm, and its entries; must match shaders/filter.comp and host/film.h
D50 = sp.planck(5003)

def seen(p, light, special=""):
    """what each film layer sees, per wavelength: 81 x 3, each column adding up to its light from a white surface"""
    S = p["sens"] * sp.planck(light)[:, None]; S = S / S.sum(0)
    if special == "inverse": S = S[:, ::-1]
    if special == "mono": w = np.where((sp.WL >= 390) & (sp.WL <= 650), 1.0, 0) * sp.planck(light); S = np.repeat((w / w.sum())[:, None], 3, 1)
    return S

def seen_by_matrix(xyz2exp):
    """the same for a film that is only known by its matrix from XYZ: the eye's curves, mixed by that matrix"""
    A = sp.cmf() * D50[:, None]; return A / A[:, 1].sum() @ np.asarray(xyz2exp).T

def matrix(S, T=1.0):
    """XYZ -> light in the layers behind a filter that lets through the share T of every wavelength; the smoothest spectrum of each colour is assumed"""
    return (S * np.reshape(T, (-1, 1))).T @ sp.smooth_reflectance_basis(D50)

def rainbow(S, n=STEPS):
    """C per layer for delays 0 .. DELAY nm. Very thick plastic mixes all colours to white; the last quarter of the table fades there, so that no edge shows"""
    d = np.linspace(0, DELAY, n); x = np.clip((d / DELAY - .75) * 4, 0, 1); return np.cos(2 * np.pi * d[:, None] / sp.WL[None]) @ S / S.sum(0) * (1 - x * x * (3 - 2 * x))[:, None]

# What the two-colour filters let through in one direction and in the other, for blue, green and red light. No maker publishes curves. Red/green is set
# after the video (the sky swings between mint green and red, land turns brown); the others after the colours in their names. The real red/green filter
# lets even less blue through, but then the blue layer would show little more than noise.
TWO = {"red/green": ((.20, .62, .35), (.07, .05, .95)), "red/blue": ((.80, .25, .15), (.08, .12, .85)), "pink/orange": ((.70, .25, .85), (.06, .40, .90)),
       "blue/yellow": ((.85, .45, .20), (.06, .75, .80)), "blue/lime": ((.85, .40, .12), (.08, .80, .35))}
EDGE = (492.0, 585.0, 12.0)                    # borders between blue, green and red in nm, and how soft they are
def bands(v):
    a, b = (1 / (1 + np.exp(-(sp.WL - e) / EDGE[2])) for e in EDGE[:2]); return v[0] * (1 - a) + v[1] * a * (1 - b) + v[2] * b
def two_colour(S):
    """P and N for each two-colour filter: 5 x 2 x 3 x 3. Not yet balanced: that depends on how much of the filter's own tint is wanted"""
    o = []
    for along, across in TWO.values(): a, b = bands(along), bands(across); o.append([matrix(S, (a + b) / 2), matrix(S, (a - b) / 2)])
    return np.array(o)

if __name__ == "__main__":
    import build_assets as ba, twilight as tw
    np.set_printoptions(precision=2, suppress=True, linewidth=170)
    for file, name, prof, paper, light, *_, special in ba.STOCKS:
        S = seen(sp.profile(prof), light, special); have = ba.make(prof, paper, light, special)[0]["xyz2exp"]; print("%-14s matrix off by %.1e at most" % (name, np.abs(matrix(S) - have).max()), " C at 590, 830, 1100 nm:", *(rainbow(S)[int(round(d / DELAY * (STEPS - 1)))] for d in (590, 830, 1100)))
    X = tw.film()["xyz2exp"]; S = seen_by_matrix(X); print("Twilight       matrix off by %.1e at most" % np.abs(matrix(S) - X).max(), " C:", *(rainbow(S)[int(round(d / DELAY * (STEPS - 1)))] for d in (590, 830, 1100)))
    c = rainbow(S); fine = rainbow(S, 10 * (STEPS - 1) + 1); x = np.linspace(0, STEPS - 1, len(fine)); print("table of %d entries, largest error between them: %.4f of the polarised light" % (STEPS, max(np.abs(np.interp(x, np.arange(STEPS), c[:, k]) - fine[:, k]).max() for k in range(3))))
    W = np.array([.9642, 1, .8251])
    for k, (P, N) in zip(TWO, two_colour(S)): print("%-12s grey turns to" % k, P @ W, " swing of polarised light per layer", (N @ W) / (P @ W))
