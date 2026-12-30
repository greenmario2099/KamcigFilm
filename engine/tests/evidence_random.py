"""Random numbers: quality of the generator and of the step to normal numbers."""
import numpy as np, sys, os
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "film")); from fit import ndtr
np.seterr(over="ignore"); U = np.uint32; n = 1024; Y, X = (a.astype(U) for a in np.mgrid[:n, :n])
def pcg4d(x, y, z, w):
    a, b, c, d = ((np.broadcast_to(np.asarray(q, U), x.shape) * U(1664525) + U(1013904223)) for q in (x, y, z, w)); 
    for r in range(2):
        a = a + b * d; b = b + c * a; c = c + a * b; d = d + b * c
        if r == 0: a, b, c, d = (q ^ (q >> U(16)) for q in (a, b, c, d))
    return a, b, c, d
def pcg3d(x, y, z):
    a, b, c = ((np.broadcast_to(np.asarray(q, U), x.shape) * U(1664525) + U(1013904223)) for q in (x, y, z))
    for r in range(2):
        a = a + b * c; b = b + c * a; c = c + a * b
        if r == 0: a, b, c = (q ^ (q >> U(16)) for q in (a, b, c))
    return a, b, c
def sinhash(x, y): return np.modf(np.sin((x * np.float32(12.9898) + y * np.float32(78.233)).astype(np.float32)).astype(np.float32) * np.float32(43758.5453))[0] % 1
unit = lambda h: ((h >> U(8)).astype(float) + .5) / 2 ** 24
def quality(u):
    c = np.histogram(u, 256, (0, 1))[0]; chi = ((c - u.size / 256) ** 2 / (u.size / 256)).sum(); z = u - .5; cc = max(abs((z * np.roll(z, s, a)).mean() / z.var()) for s in (1, 2, 3, 8, 16) for a in (0, 1)); F = np.abs(np.fft.fft2(z)) ** 2 / z.size / z.var(); F[0, 0] = 0; return f"even spread {chi:.0f} (ideal 255 +- 23), strongest neighbour link {cc:.4f} (chance {4/n:.4f}), strongest hidden pattern x{F.max():.1f} (chance about x{np.log(z.size)+2:.0f})"
print("[random generator] over a 1024x1024 picture"); a = pcg4d(X, Y, 1, 77); print("  pcg4d (used):      ", quality(unit(a[0]))); print("  pcg3d:             ", quality(unit(pcg3d(X, Y, 1)[0]))); print("  sine trick (common in shaders):", quality(sinhash(X, Y)))
print("  link between the four numbers of one call: %.4f; between two seeds: %.4f" % (max(abs(np.corrcoef(unit(a[i]).ravel(), unit(a[j]).ravel())[0, 1]) for i in range(4) for j in range(i)), abs(np.corrcoef(unit(a[0]).ravel(), unit(pcg4d(X, Y, 2, 77)[0]).ravel())[0, 1])))
u = [unit(q) for q in a]; bm = np.sqrt(-2 * np.log(u[0])) * np.cos(2 * np.pi * u[1]); four = (sum(u) - 2) * np.sqrt(3); 
def inv(p):
    q = np.minimum(p, 1 - p); t = np.sqrt(-2 * np.log(q)); return np.sign(p - .5) * (t - (2.515517 + .802853 * t + .010328 * t * t) / (1 + 1.432788 * t + .189269 * t * t + .001308 * t ** 3))
print("[uniform to normal] largest distribution error, kurtosis (0 = ideal), values beyond 4 sigma per million (ideal 63)")
for k, z in (("Box-Muller (used)", bm), ("inverse curve, rational fit", inv(u[0])), ("sum of four uniforms", four)): q = np.sort(z.ravel()); print(f"  {k:28} {np.abs(ndtr(q) - (np.arange(q.size) + .5) / q.size).max()*100:.3f}%  {(z**4).mean()/z.var()**2-3:+.3f}  {(np.abs(z) > 4).mean()*1e6:.0f}")
