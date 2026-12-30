"""Glow around the chart's lamps as light on the film: stops from middle grey for each colour, by distance in pixels.
The app's own grey scale converts picture values back to light, so contrast does not matter. Usage: halo_profile.py picture.jpg [...]"""
import sys, os, numpy as np; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import measure as M
R = (1, 4, 8, 15, 25, 40, 60, 90, 130, 180)
def profile(path, lamp):
    a = M.load(path); m = np.array([M.patch(a, f"grey{i}").mean((0, 1)) for i in range(24)]); st = M.STEPS + 2.5; cx, cy, r = M.R[lamp]; n = r + R[-1] + 12; y, x = np.mgrid[-n:n + 1, -n:n + 1]; d = np.hypot(x, y) - r; q = a[cy - n:cy + n + 1, cx - n:cx + n + 1]; out = []
    for k in R:
        s = (d >= k - max(1, k * .12)) & (d < k + max(1, k * .12)); v = q[s[:q.shape[0], :q.shape[1]]].mean(0); e = []
        for c in range(3): o = np.argsort(m[:, c]); e.append(np.interp(v[c], m[o, c], st[o]))
        out.append(e + list(v))
    return np.array(out)
if __name__ == "__main__":
    np.set_printoptions(precision=2, suppress=True, linewidth=170)
    for lamp in [k for k in M.R if k.startswith("lamp")]:
        print("==", lamp, "distance from the edge:", R)
        for p in sys.argv[1:]:
            o = profile(p, lamp); print(" ", os.path.basename(p)); [print(f"     {n}", o[:, i].round(1).tolist(), "  picture value", o[:, i + 3].round(2).tolist()) for i, n in enumerate("RGB")]
