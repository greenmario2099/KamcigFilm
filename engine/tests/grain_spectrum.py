"""Grain per colour channel in stops of exposure: strength at several sizes, and how much the three channels move together.
Dividing by each app's own tone slope makes the numbers independent of its contrast. Usage: grain_spectrum.py picture.jpg [...]"""
import sys, os, numpy as np; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import measure as M
from grain_look import flat
def table(path, S=(1, 2, 4, 8, 16)):
    a = M.load(path); m = np.array([M.patch(a, f"grey{i}").mean((0, 1)) for i in range(24)]); st = M.STEPS; slope = np.abs(np.gradient(m, st, axis=0)); out = {}
    for i in range(0, 14):
        p = M.patch(a, f"grey{i}") / np.maximum(slope[i], 1e-3); r = []
        for s in S: h, w = (n // s * s for n in p.shape[:2]); q = flat(p[:h, :w].reshape(h // s, s, w // s, s, 3).mean((1, 3))); C = np.cov(q.reshape(-1, 3).T); r.append((np.sqrt(np.diag(C)), C[0, 1] / np.sqrt(C[0, 0] * C[1, 1]), C[0, 2] / np.sqrt(C[0, 0] * C[2, 2]), C[1, 2] / np.sqrt(C[1, 1] * C[2, 2])))
        out[i] = r
    return out, S
if __name__ == "__main__":
    np.set_printoptions(precision=3, suppress=True, linewidth=170); print("patch size", M.patch(M.load(sys.argv[1]), "grey5").shape)
    for p in sys.argv[1:]:
        T, S = table(p); print("==", p, "\nstops | per size: grain in stops R G B (times size, so white noise stays constant) | likeness RG RB GB")
        for i in (1, 3, 5, 7, 9, 11):
            print(f"{2.5 - .5 * i:+.1f}")
            for s, r in zip(S, T[i]): print(f"    {s:2d} px", (r[0] * s).round(3), " likeness", np.array(r[1:]).round(2))
