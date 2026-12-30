"""Film stock model for milestone M1.

Defines the crystal populations, builds the per-stock tables used by the GPU shader,
and contains the brute-force reference that visits every crystal.
All stock numbers here are placeholders chosen to be plausible, not measured film data.
"""
import numpy as np, struct
from math import factorial, log, pi, sqrt

LN10 = log(10.0)
FRAME_W_UM = 36000.0
TOTAL_CRYSTALS = 14.7e9                                  # per 36x24 mm, figure quoted by AaronFilm
LAM_LAYER = TOTAL_CRYSTALS / (36000.0 * 24000.0) / 3     # crystals per um^2 per colour layer
SHARE = np.array([0.55, 0.33, 0.12])                     # slow / mid / fast crystals
DIAM = np.array([[0.45, 0.70, 1.10],                     # red-sensitive layer, um
                 [0.45, 0.70, 1.05],                     # green
                 [0.55, 0.85, 1.30]])                    # blue
SPREAD = 0.20                                            # log-normal spread inside a class
CLOUD = 1.3                                              # dye cloud gaussian sigma, um
PHOTONS = 4                                              # absorbed photons needed to develop
DMAX = np.array([1.6, 1.6, 1.6])                         # layer density when everything develops
SCAN = np.array([[1.00, 0.08, 0.02],                     # scanner R,G,B density per C,M,Y dye
                 [0.22, 1.00, 0.06],
                 [0.10, 0.28, 1.00]])
LO, HI, LUTW = -8.0, 8.0, 512                            # log2 exposure range of the tables
XS = 256.0                                               # dye scale so 16-bit floats stay accurate

_z, _w = np.polynomial.hermite_e.hermegauss(31)
_w = _w / _w.sum()
DYE = np.array([DMAX[c] / (LAM_LAYER * (SHARE[:, None] * _w * pi / 4 *
       (DIAM[c][:, None] * np.exp(SPREAD * _z)) ** 2).sum()) for c in range(3)])


def p_dev(d, H):
    """probability that a crystal of diameter d (um) develops at exposure H (photons/um^2)"""
    q = H * pi * d ** 2 / 4
    return 1 - np.exp(-q) * sum(q ** i / factorial(i) for i in range(PHOTONS))


def kernel(pix, radius):
    """separable taps whose power spectrum equals (pixel box * dye cloud) aliased to pixels"""
    os_, L = 16, 64
    f = np.fft.fftfreq(L * os_, 1 / os_)
    S = np.sinc(f) * np.exp(-2 * pi ** 2 * (CLOUD / pix) ** 2 * f ** 2)
    k = np.fft.ifft(np.sqrt((S ** 2).reshape(os_, L).sum(0))).real
    t = np.array([k[0], k[1], k[2] if radius > 1 else 0.0])
    return t / (t[0] + 2 * t[1] + 2 * t[2])


def spill(pix, radius):
    """how the average dye of a cell spreads to its neighbours (box * box * cloud)"""
    os_, L = 16, 64
    f = np.fft.fftfreq(L * os_, 1 / os_)
    S = np.sinc(f) ** 2 * np.exp(-2 * pi ** 2 * (CLOUD / pix) ** 2 * f ** 2)
    k = np.fft.ifft(S.reshape(os_, L).sum(0)).real
    t = np.array([k[0], k[1], k[2] if radius > 1 else 0.0])
    return t / (t[0] + 2 * t[1] + 2 * t[2])


def tables(pix, radius=2):
    """3 rows per layer: (counts, S_R) (dye mean, S_G) (dye variance, S_B).

    S is the scanner density per unit of dye actually present, lowered so that the mean
    transmittance is exact: light leaks between clouds inside a cell, more so with more dye."""
    A = pix * pix
    k = kernel(pix, radius)
    k1 = np.array([k[2], k[1], k[0], k[1], k[2]])
    K2 = np.outer(k1, k1).ravel()
    u = (np.arange(200) + 0.5) * (6 * CLOUD / 200)                    # radial grid for one cloud
    g = np.exp(-u ** 2 / (2 * CLOUD ** 2)) / (2 * pi * CLOUD ** 2)
    ring = 2 * pi * u * (6 * CLOUD / 200)
    H = 2.0 ** np.linspace(LO, HI, LUTW)
    lut = np.zeros((9, LUTW, 4))
    for c in range(3):
        d = DIAM[c][:, None] * np.exp(SPREAD * _z)                    # class x size
        a = DYE[c] * pi * d ** 2 / 4                                  # density * um^2
        p = np.stack([p_dev(d, h) for h in H])                        # exposure x class x size
        wp = p * _w; rate = LAM_LAYER * SHARE[None, :, None] * wp
        r = np.maximum(wp.sum(2), 1e-30)
        m1 = (wp * a).sum(2) / r; m2 = (wp * a * a).sum(2) / r
        lut[3 * c, :, :3] = LAM_LAYER * SHARE * r * A
        lut[3 * c + 1, :, :3] = m1 / A * XS
        lut[3 * c + 2, :, :3] = np.maximum(m2 - m1 ** 2, 0) / A ** 2 * XS ** 2
        for s in range(3):
            M = SCAN[s, c]
            pt = (ring * np.expm1(-LN10 * M * a[..., None] * g)).sum(-1)                  # at a point
            px = lambda m: A * np.expm1(-LN10 * m * a[..., None] * K2 / A).sum(-1)        # cell average
            grid = np.linspace(0.5, 1.0, 65) * M
            F = np.stack([(rate * px(m)).sum((1, 2)) for m in grid], 1)                   # decreasing in m
            t = (rate * pt).sum((1, 2))
            lut[3 * c + s, :, 3] = [np.interp(-t[n], -F[n], grid) for n in range(LUTW)]
    return lut.astype(np.float32), k.astype(np.float32)


def write_stock(path, pix, radius=2):
    lut, k = tables(pix, radius)
    with open(path, "wb") as f:
        f.write(struct.pack("<4s3I", b"FLM1", LUTW, 9, radius))
        f.write(np.array([LO, HI, k[0], k[1], k[2], 1 / XS], np.float32).tobytes())
        f.write(np.concatenate([spill(pix, radius), np.zeros(6)]).astype(np.float32).tobytes())
        f.write(lut.tobytes())
    return lut, k


def brute(log2H, pix, sub, rng):
    """Visit every crystal. log2H: (N, N, 3) exposure per pixel. Returns (N, N, 3) scanner T."""
    N = log2H.shape[0]; M = N * sub; h = pix / sub
    fx = np.fft.fftfreq(M, h)[:, None]; fy = np.fft.rfftfreq(M, h)[None, :]
    G = np.exp(-2 * pi ** 2 * CLOUD ** 2 * (fx ** 2 + fy ** 2)).astype(np.float32)
    D = []
    for c in range(3):
        n = rng.poisson(LAM_LAYER * (N * pix) ** 2)
        cls = rng.choice(3, n, p=SHARE)
        d = DIAM[c][cls] * np.exp(SPREAD * rng.standard_normal(n))
        ij = rng.integers(0, M, (2, n))
        dev = rng.random(n) < p_dev(d, 2.0 ** log2H[ij[0] // sub, ij[1] // sub, c])
        ij = ij[:, dev]
        a = DYE[c] * pi * d[dev] ** 2 / 4 / h ** 2
        F = np.bincount(ij[0] * M + ij[1], a, M * M).reshape(M, M).astype(np.float32)
        D.append(np.fft.irfft2(np.fft.rfft2(F) * G, (M, M)))
    D = np.stack(D, -1)
    T = 10.0 ** -(D @ SCAN.T)
    return T.reshape(N, sub, N, sub, 3).mean((1, 3))
