"""Does sampling developed-crystal COUNTS per pixel cell reproduce brute-force
per-crystal film grain? One colour layer, 24 MP on a 36x24 mm frame (6 um pixels)."""
import numpy as np, time
from math import factorial, log
rng = np.random.default_rng(1)

FRAME_UM2 = 36000 * 24000
TOTAL = 14.7e9                      # figure quoted by the AaronFilm developer
LAM = TOTAL / FRAME_UM2 / 3         # crystals per um^2 in one of 3 colour layers
PIX = 6.0                           # um, 6000x4000 output
SUB = 12                            # brute-force subgrid: 0.5 um
N = 96                              # pixels per side of test patch
h = PIX / SUB
# three sub-emulsions (slow/mid/fast): diameter um, share of crystals (assumed values)
DIAM = np.array([0.45, 0.7, 1.1]); SHARE = np.array([0.55, 0.33, 0.12])
SPREAD = 0.20                       # log-normal size spread inside each class
CLOUD = 1.3                         # um, gaussian sigma of a dye cloud (assumed)
K = 4                               # photons needed to make a crystal developable
DYE = 0.055                         # density*um^2 per um^2 of crystal area
ln10 = log(10)

def p_dev(d, H):
    q = H * np.pi * d**2 / 4        # mean absorbed photons
    return 1 - np.exp(-q) * sum(q**i / factorial(i) for i in range(K))

M = N * SUB
f = np.fft.fftfreq(M, h); fx, fy = np.meshgrid(f, np.fft.rfftfreq(M, h), indexing="ij")
G = np.exp(-2 * np.pi**2 * CLOUD**2 * (fx**2 + fy**2))

def brute(H):
    """visit every crystal"""
    n = rng.poisson(LAM * (N * PIX) ** 2)
    c = rng.choice(3, n, p=SHARE)
    d = DIAM[c] * np.exp(SPREAD * rng.standard_normal(n))
    dev = rng.random(n) < p_dev(d, H)
    xy = rng.integers(0, M, (2, n))[:, dev]
    a = DYE * np.pi * d[dev] ** 2 / 4 * 100
    D = np.bincount(xy[0] * M + xy[1], a, M * M).reshape(M, M) / h**2 / 100
    D = np.fft.irfft2(np.fft.rfft2(D) * G, (M, M))
    return (10 ** -D).reshape(N, SUB, N, SUB).mean((1, 3)), n

# ---- precomputed once per stock ----
z, w = np.polynomial.hermite_e.hermegauss(41); w = w / w.sum()
def moments(H):
    """per class: developed rate, mean and 2nd moment of dye amount per developed crystal"""
    d = DIAM[:, None] * np.exp(SPREAD * z); a = DYE * np.pi * d**2 / 4; p = p_dev(d, H)
    r = (w * p).sum(1); m1 = (w * p * a).sum(1) / r; m2 = (w * p * a * a).sum(1) / r
    return LAM * SHARE * r, m1, m2
# pixel kernel whose power spectrum equals that of (pixel box * dye cloud), aliased to pixel grid
os_ = 16; L = 32
ff = np.fft.fftfreq(L * os_, 1 / os_)
S1 = np.sinc(ff) * np.exp(-2 * np.pi**2 * (CLOUD / PIX) ** 2 * ff**2)
k1 = np.fft.ifft(np.sqrt((S1**2).reshape(os_, L).sum(0))).real
k1 = np.array([k1[-2], k1[-1], k1[0], k1[1], k1[2]]); k1 /= k1.sum()   # separable 5-tap

def cells(H):
    """one draw per size class per pixel"""
    r, m1, m2 = moments(H)
    X = np.zeros((N, N))
    for i in range(3):
        c = rng.poisson(r[i] * PIX**2, (N, N))
        X += m1[i] * c + np.sqrt(np.maximum(m2[i] - m1[i]**2, 0) * c) * rng.standard_normal((N, N))
    X /= PIX**2
    for ax in (0, 1):
        X = sum(k1[j + 2] * np.roll(X, j, ax) for j in range(-2, 3))
    varD = (r * m2).sum() / (4 * np.pi * CLOUD**2)          # Campbell's theorem, point variance
    varP = (r * m2).sum() / PIX**2 * (k1 @ k1) ** 2
    return 10 ** -X * np.exp(ln10**2 * max(varD - varP, 0) / 2)

def stats(t):
    e = t - t.mean(); s = e.std()
    return np.array([t.mean(), s, (e**3).mean() / s**3,
                     (e * np.roll(e, 1, 0)).mean() / s**2, (e * np.roll(e, (1, 1), (0, 1))).mean() / s**2])

if __name__ == "__main__":
    print(f"crystals/pixel all layers @24MP: {TOTAL/24e6:.0f}; @12MP(4000x2667): {TOTAL/(4000*2667):.0f}; this layer: {LAM*36:.0f}")
    print("kernel", np.round(k1, 4))
    print("   H   |        mean T        |        std T         |      skew      |     lag(1,0)   |    lag(1,1)")
    tb = tc = 0; R = 12
    for H in (1, 2, 4, 8, 16, 40):
        A = []; B = []
        for _ in range(R):
            t = time.perf_counter(); a, n = brute(H); tb += time.perf_counter() - t
            t = time.perf_counter(); b = cells(H); tc += time.perf_counter() - t
            A.append(stats(a)); B.append(stats(b))
        A = np.array(A); B = np.array(B); a = A.mean(0); b = B.mean(0); se = A.std(0) / R**.5
        print(f"{H:5} | {a[0]:.5f} {b[0]:.5f} | {a[1]:.5f} {b[1]:.5f} ({100*(b[1]/a[1]-1):+.1f}%) | " +
              " | ".join(f"{a[i]:+.3f} {b[i]:+.3f}" for i in (2, 3, 4)) + f" | se(std) {100*se[1]/a[1]:.1f}%")
    print(f"numpy time per patch: brute {tb/6/R*1e3:.1f} ms, cells {tc/6/R*1e3:.2f} ms, ratio {tb/tc:.0f}x; crystals visited per patch {n:,} vs draws {N*N*6:,}")
