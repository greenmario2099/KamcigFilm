"""How exactly does merging find the movement between two frames? The simulation knows the truth. A calm hand, a violent one, a stabiliser that holds only the middle still, and a house front with nothing but equal windows, where a
frame fits almost as well one window further on. Usage: check_align.py [EXE...] (default: mergetest). Fails above the limits."""
import sys, os, subprocess, numpy as np; sys.path[:0] = [os.path.dirname(os.path.abspath(__file__))]; import night_sim as S
CASES = [("church", 6, .05, 1, 0, .2, .45), ("church", 25, .8, 2, 0, .4, .8), ("windows", 5, .05, 1, 0, .3, .6), ("galaxys10", 6, .05, 1, 0, .3, .7), ("church", 12, .05, 1, .95, .25, .5)]; exes = sys.argv[1:] or ["mergetest"]; env = dict(os.environ, PATH=r"C:\cygwin\bin;" + os.environ["PATH"]); bad = 0
def one(name, shake, roll, seed, steady, most, worst):
    h = S.Hand(name, shake, roll, seed, steady); fr, true, f = h.burst(5, 1600, .012, walk=0); N, H, W = fr.shape; th, tw = (H + 7) // 8, (W + 7) // 8; y, x = np.mgrid[0:th, 0:tw] * 8 + 3.5; truth = []; out = []
    for k in range(1, N):      # frame() draws place p of the scene on pixel q. What was at q in the first frame is now where place() gives q
        how = h.frame(k)[0]; u, v = x.copy(), y.copy()
        for _ in range(12): U, V = S.place(v, u, how[0], how[1], f, H, W); u += x - U; v += y - V
        truth.append(np.stack([u - x, v - y], -1))
    t = np.clip(true, 0, 1)[::2, ::2]; g = np.hypot(np.gradient(t, axis=1), np.gradient(t, axis=0)) / np.sqrt(S.S23.noise(1600)[0] * t + S.S23.noise(1600)[1]); fine = np.zeros((th, tw), bool); q = g[:H // 8 * 4, :W // 8 * 4].reshape(H // 8, 4, -1, 4); fine[:H // 8, :W // 8] = np.sqrt((q ** 2).mean((1, 3))) > 1; fine[:4] = fine[-4:] = False; fine[:, :4] = fine[:, -4:] = False
    p = os.path.join(S.D, f"align_{name}_{shake}.u16"); fr.tofile(p); ok = True
    for e in exes:
        r = subprocess.run([os.path.join(S.E, "build", e + ".exe"), p, str(W), str(H), str(N), p + "o", str(S.S23.noise(1600)[0]), str(S.S23.noise(1600)[1]), str(f)], env=dict(env, MOVES=os.path.relpath(p, os.getcwd()).replace(os.sep, "/") + "m"), capture_output=True, text=True); assert r.returncode == 0, r.stderr; a = np.fromfile(p + "m", np.float32).reshape(N - 1, th, tw, 2); d = np.stack([np.hypot(*np.moveaxis(a[k] - truth[k], -1, 0))[fine] for k in range(N - 1)]); os.remove(p + "m"); os.remove(p + "o")
        a, b = np.median(d), max(np.median(v) for v in d); ok &= bool(a < most and b < worst); out.append(f"{name:10s} hand shakes {shake:2d} px{', stabiliser on' if steady else '':15s}, moved by up to {max(np.abs(v).max() for v in truth):3.0f} px   {e}: off by {a:.2f} px, in the worst frame {b:.2f}   {r.stdout.strip().splitlines()[-1].split(',')[0]}")
    os.remove(p); return ok, out
if __name__ == "__main__":
    from concurrent.futures import ProcessPoolExecutor
    with ProcessPoolExecutor(2) as pool: R = list(pool.map(one, *zip(*CASES)))
    print("\n".join(l for _, o in R for l in o)); good = all(ok for ok, _ in R); print("ok" if good else "FAILED: the movement is not found exactly enough"); sys.exit(not good)
