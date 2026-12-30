"""Three small numerical routines, so the film builder needs nothing beyond NumPy."""
import numpy as np
from math import erf
_x = np.linspace(-9, 9, 36001); _p = np.array([.5 * (1 + erf(v / 2 ** .5)) for v in _x])

def ndtr(x):
    """normal cumulative distribution; table lookup, error below 1e-8"""
    return np.interp(x, _x, _p)

def nnls(A, b, it=20000):
    """least squares with non-negative unknowns, by cyclic coordinate descent (converges for these tiny problems)"""
    G = A.T @ A; h = A.T @ b; x = np.zeros(A.shape[1])
    for _ in range(it):
        old = x.copy()
        for j in range(len(x)): x[j] = max(0, x[j] + (h[j] - G[j] @ x) / max(G[j, j], 1e-300))
        if np.abs(x - old).max() <= 1e-12 * max(x.max(), 1e-30): break
    return x, np.linalg.norm(A @ x - b)

def least_squares(f, x0, lo=None, hi=None, it=300):
    """Levenberg-Marquardt with optional limits; returns the best parameters"""
    x = np.array(x0, float); lo = np.full(len(x), -np.inf) if lo is None else np.array(lo, float); hi = np.full(len(x), np.inf) if hi is None else np.array(hi, float); r = f(x); lam = 1e-3
    for _ in range(it):
        h = 1e-6 * np.maximum(np.abs(x), 1e-3); J = np.stack([(f(x + h[i] * (np.arange(len(x)) == i)) - r) / h[i] for i in range(len(x))], 1); H = J.T @ J
        y = np.clip(x - np.linalg.solve(H + lam * np.diag(np.diag(H) + 1e-12), J.T @ r), lo, hi); q = f(y)
        if q @ q < r @ r:
            done = r @ r - q @ q < 1e-14 * (r @ r + 1e-30); x, r, lam = y, q, max(lam / 3, 1e-12)
            if done: break
        else:
            lam *= 4
            if lam > 1e12: break
    return x
