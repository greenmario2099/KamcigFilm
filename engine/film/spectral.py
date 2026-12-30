"""Spectral helpers used when a film stock is built. Runs on the PC only; the phone gets finished tables."""
import json, math, os, numpy as np
HERE = os.path.dirname(os.path.abspath(__file__)); DATA = os.path.join(HERE, "..", "data")
WL = np.arange(380.0, 781.0, 5.0)

def cmf(w=WL):
    """CIE 1931 colour matching functions, multi-lobe fit by Wyman, Sloan and Shirley (2013)"""
    g = lambda m, a, b: np.exp(-.5 * ((w - m) / np.where(w < m, a, b)) ** 2)
    return np.stack([1.056 * g(599.8, 37.9, 31.0) + .362 * g(442.0, 16.0, 26.7) - .065 * g(501.1, 20.4, 26.2),
                     .821 * g(568.8, 46.9, 40.5) + .286 * g(530.9, 16.3, 31.1), 1.217 * g(437.0, 11.8, 36.0) + .681 * g(459.0, 26.0, 13.8)], 1)

def planck(T, w=WL):
    """blackbody spectrum, 1.0 at 560 nm"""
    f = lambda x: x ** -5.0 / (np.exp(1.438777e7 / (x * T)) - 1); return f(w) / f(560.0)

PAPERS = json.load(open(os.path.join(DATA, "papers.json")))
FILMS = json.load(open(os.path.join(DATA, "films.json")))      # films read from their makers' data sheets, in the same form as the profiles
def profile(name):
    """a Spektrafilm profile as arrays; gaps in the published spectra are filled from the nearest value. The papers in data/papers.json have curves of their own (read from the makers' data sheets,
    see results/evidence/film_physics.txt); dyes and sensitivity are those of their sister paper"""
    if name in FILMS:
        q = {k: np.array(v, float) for k, v in FILMS[name].items() if k != "source"}; x = np.linspace(-4, 4, 257); D = np.stack([sum(a * np.array([.5 * (1 + math.erf((v - c) / s / 2 ** .5)) for v in x]) for c, s, a in zip(q["centers"][i], q["sigmas"][i], q["amps"][i])) for i in range(3)], 1)
        return dict(sens=10 ** q["sens"], dye=q["dye"], base=q["base"], centers=q["centers"], sigmas=q["sigmas"], amps=q["amps"], logE=x, D=D)
    if name in PAPERS and PAPERS[name]["like"]: q = PAPERS[name]; return dict(profile(q["like"]), logE=np.array(q["logE"]), D=np.array(q["D"]))
    d = json.load(open(os.path.join(DATA, "spektrafilm", name + ".json")))["data"]; o = {}
    def fill(a):
        a = np.array([[np.nan if v is None else v for v in np.atleast_1d(r)] for r in a], float)
        for c in range(a.shape[1]):
            ok = np.isfinite(a[:, c]); a[:, c] = np.interp(np.arange(len(a)), np.flatnonzero(ok), a[ok, c])
        return a
    o["sens"] = 10 ** fill(d["log_sensitivity"]); o["dye"] = fill(d["channel_density"]); o["base"] = fill(d["base_density"])[:, 0]
    o["logE"] = np.array(d["log_exposure"]); o["D"] = np.array(d["density_curves"], float); m = d["density_curves_model"]
    o["centers"], o["amps"], o["sigmas"] = (np.array(m[k]) for k in ("centers", "amplitudes", "sigmas"))
    o["layers"] = np.array(d["density_curves_layers"], float); return o

def smooth_reflectance_basis(light):
    """Matrix turning XYZ (under `light`, Y=1 for white) into the smoothest reflectance with that colour.

    Least slope squared (Burns 2015): minimise the sum of squared steps between neighbouring wavelengths,
    subject to matching XYZ. The solution is linear in XYZ, so whole film exposures become one 3x3 matrix."""
    A = cmf() * light[:, None]; A = A / A[:, 1].sum(); n = len(WL); D = np.diff(np.eye(n), axis=0); Q = 2 * D.T @ D
    K = np.block([[Q, A], [A.T, np.zeros((3, 3))]]); return np.linalg.solve(K, np.vstack([np.zeros((n, 3)), np.eye(3)]))[:n]

def bounded_reflectance(xyz, light, it=60):
    """the same, but limited to 0..1, solved iteratively; the slow reference for saturated colours"""
    A = cmf() * light[:, None]; A = A / A[:, 1].sum(); n = len(WL); D = np.diff(np.eye(n), axis=0); Q = 2 * D.T @ D; fix = np.zeros(n, bool); val = np.zeros(n)
    for _ in range(it):
        fr = ~fix; k = fr.sum(); K = np.block([[Q[np.ix_(fr, fr)], A[fr]], [A[fr].T, np.zeros((3, 3))]]); b = np.r_[-Q[np.ix_(fr, fix)] @ val[fix], xyz - A[fix].T @ val[fix]]
        r = val.copy(); r[fr] = np.linalg.lstsq(K, b, rcond=None)[0][:k]; bad = (r < -1e-6) | (r > 1 + 1e-6)
        if not bad.any(): break
        val[bad] = np.clip(r[bad], 0, 1); fix |= bad
    return np.clip(r, 0, 1)

D50 = np.array([0.9642, 1, 0.8251])
# the 24 ColorChecker colours, CIE Lab under D50 (X-Rite, after November 2014)
CHECKER = np.array([[37.54,14.37,14.92],[64.66,19.27,17.5],[49.32,-3.82,-22.54],[43.46,-12.74,22.72],[54.94,9.61,-24.79],[70.48,-32.26,-0.37],[62.73,35.83,56.5],[39.43,10.75,-45.17],[50.57,48.64,16.67],[30.1,22.54,-20.87],[71.77,-24.13,58.19],[71.51,18.24,67.37],[28.37,15.42,-49.8],[54.38,-39.72,32.27],[42.43,51.05,28.62],[81.8,2.67,80.41],[50.63,51.28,-14.12],[49.57,-29.71,-28.32],[95.19,-1.03,2.93],[81.29,-0.57,0.44],[66.89,-0.75,-0.06],[50.76,-0.13,0.14],[35.63,-0.46,-0.48],[20.64,0.07,-0.46]])
def lab2xyz(L):
    fy = (L[..., 0] + 16) / 116; f = np.stack([fy + L[..., 1] / 500, fy, fy - L[..., 2] / 200], -1); return np.where(f > 6 / 29, f**3, (f - 4 / 29) * 3 * (6 / 29)**2) * D50
