"""Evidence for table sizes, halation, colour temperature and the one-draw-per-layer grain. Prints one block per question."""
import sys, os, numpy as np
H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import stock as st, spectral as sp, reference as ref, colour as C, pack
s = st.build(); rng = np.random.default_rng(1); dE = lambda a, b: np.linalg.norm(C.lab(a, True) - C.lab(b, True), axis=-1)
def tables():
    D = rng.uniform(-.05, 1.9, (60000, 3)); t = st.encode(st.soft_gamut(s["look"](D))); print("[look table size] colour error against the full spectral calculation (dE, 1 = just visible)")
    for n in (9, 17, 25, 33, 49, 65): e = dE(ref.look3d(D, ref.table3d(s["look"], n)), t); print(f"  {n}^3 ({n**3*8//1024} KB): mean {e.mean():.3f}, 99% below {np.percentile(e, 99):.2f}, worst {e.max():.2f}")
    near = rng.uniform(.2, 1.4, (60000, 1)) + rng.normal(0, .12, (60000, 3)); e = dE(ref.look3d(near, ref.table3d(s["look"], 33)), st.encode(st.soft_gamut(s["look"](near)))); print(f"  33^3 on ordinary, not very saturated colours: mean {e.mean():.3f}, 99% below {np.percentile(e, 99):.2f}")
    print("[curve table size] largest density error with linear interpolation, compared with one pixel of grain (about .038)"); x = rng.uniform(-3.5, 3.5, 200000); f = lambda v: (st.ndtr((v[:, None] - s["p"]["centers"][1]) / s["p"]["sigmas"][1]) * s["amps"][1]).sum(1)
    for n in (64, 128, 256, 512, 1024, 2048): g = np.linspace(st.LE0, st.LE1, n); print(f"  {n}: {np.abs(np.interp(x, g, f(g)) - f(x)).max():.6f}", end="")
    print()
def halation():
    pix = s["pix"]; n = 512; img = np.zeros((n, n)); y, x = np.mgrid[:n, :n]; img[np.hypot(y - 200, x - 220) < 6] = 1; img[330:360, 100:420] = .5; k = ref.halation_kernel(pix); k /= k.sum(); pad = n
    F = np.fft.rfft2(img, (2 * n, 2 * n)); z = np.zeros((2 * n, 2 * n)); m = k.shape[0]; z[:m, :m] = k; z = np.roll(z, (-(m // 2),) * 2, (0, 1)); exact = np.fft.irfft2(F * np.fft.rfft2(z))[:n, :n]; print("[halation] error of the glow, as a share of its brightest point (mean / worst)")
    def spline(c, d):
        q = (np.arange(n) + .5) / d - .5; b = np.floor(q).astype(int) - 1; f = q - np.floor(q); w = [(1 - 3 * f + 3 * f * f - f ** 3) / 6, (4 - 6 * f * f + 3 * f ** 3) / 6, (1 + 3 * f + 3 * f * f - 3 * f ** 3) / 6, f ** 3 / 6]; N = c.shape[0]; a = sum(w[i][:, None] * c[np.clip(b + i, 0, N - 1)] for i in range(4)); return sum(w[i][None] * a[:, np.clip(b + i, 0, N - 1)] for i in range(4))
    def linear(c, d): q = (np.arange(n) + .5) / d - .5; b = np.floor(q).astype(int); f = q - b; N = c.shape[0]; g = lambda i: np.clip(i, 0, N - 1); a = c[g(b)] * (1 - f)[:, None] + c[g(b + 1)] * f[:, None]; return a[:, g(b)] * (1 - f) + a[:, g(b + 1)] * f
    for d in (4, 8, 16):
        r = int(1715 / (pix * d)) + 1; o = (np.arange((2 * r + 1) * 8) + .5) / 8 - r - .5; kk = st.halation_psf(np.hypot(o[:, None], o[None]) * pix * d).reshape(2 * r + 1, 8, 2 * r + 1, 8).mean((1, 3)); kk /= kk.sum(); c = img.reshape(n // d, d, n // d, d).mean((1, 3)); N = n // d + 2 * r; q = np.fft.irfft2(np.fft.rfft2(c, (N + 1, N + 1)) * np.fft.rfft2(kk, (N + 1, N + 1)), (N + 1, N + 1))[r:r + n // d, r:r + n // d]
        for lab, up in (("smooth", spline), ("linear", linear)): e = np.abs(up(q, d) - exact) / exact.max(); g = up(q, d); lap = np.abs(np.diff(g[200, 230:330], 2)).max() / np.abs(np.diff(exact[200, 230:330], 2)).max(); print(f"  1/{d} size, {lab} enlargement: {e.mean()*100:.2f}% / {e.max()*100:.1f}%, kernel reads per pixel {(2*r+1)**2/d**2:.1f}, kinks x{lap:.1f}")
    best = min(((np.abs((g := np.exp(-(np.hypot(*np.mgrid[-190:191, -190:191]) * pix) ** 2 / (2 * w * w))) / g.sum() - k[k.shape[0] // 2 - 190:k.shape[0] // 2 + 191, k.shape[0] // 2 - 190:k.shape[0] // 2 + 191]).sum() / 2, w) for w in range(60, 900, 20))); print(f"  a gaussian glow, as most film filters use: even the best width ({best[1]} um) puts {best[0]*100:.0f}% of the light in the wrong place")
def kelvin():
    print("[light colour] error of the fast formula against integrating the blackbody spectrum (CIE xy)")
    for T in (2000, 2856, 3200, 4000, 5000, 6500): W = (sp.cmf() * sp.planck(T)[:, None]).sum(0); a = W[:2] / W.sum(); x = -0.2661239e9 / T**3 - 0.2343589e6 / T**2 + 0.8776956e3 / T + 0.179910 if T < 4000 else -4.6070e9 / T**3 + 2.9678e6 / T**2 + 0.09911e3 / T + 0.244063; y = (-1.1063814 * x**3 - 1.34811020 * x**2 + 2.18555832 * x - 0.20219683 if T < 2222 else -0.9549476 * x**3 - 1.37418593 * x**2 + 2.09137015 * x - 0.16748867) if T < 4000 else -3 * x * x + 2.87 * x - .275; print(f"  {T} K: {np.hypot(a[0]-x, a[1]-y):.4f}" + (" (daylight formula; differs from a blackbody on purpose)" if T >= 4000 else ""), end="")
    print()
def onedraw():
    print("[grain, one draw per layer] distribution of dye in one pixel: thousands of single crystals against one normal number"); n = 200000
    for lab, per in (("middle grey", 1400 / 3), ("4 stops darker", 1400 / 3 * .06), ("7 stops darker", 1400 / 3 * .008)):
        v = .35; q = np.sqrt(np.log(1 + v)); N = rng.poisson(per, n); a = np.exp(q * rng.standard_normal(N.sum() if N.sum() < 2e7 else 1) - q * q / 2) if N.sum() < 2e7 else None
        X = np.bincount(np.repeat(np.arange(n), N), a, n) if a is not None else np.array([np.exp(q * rng.standard_normal(k) - q * q / 2).sum() for k in N[:20000]]); m = len(X); z = np.sort((X - per) / np.sqrt(per * (1 + v))); g = 1.35 * np.sqrt((1 + v) / per); w = rng.standard_normal(400000); y = np.sort(w + g / 6 * (w * w - 1))
        D = np.abs(st.ndtr(z) - (np.arange(m) + .5) / m).max(); E = np.abs(np.searchsorted(y, z) / len(y) - (np.arange(m) + .5) / m).max(); print(f"  {lab}: {per:.0f} developed crystals per layer, largest difference {D*100:.1f}% without and {E*100:.1f}% with the skew term (sampling noise about {1.2/np.sqrt(m)*100:.1f}%)")
{"tables": tables, "halation": halation, "kelvin": kelvin, "onedraw": onedraw}[sys.argv[1]]()
