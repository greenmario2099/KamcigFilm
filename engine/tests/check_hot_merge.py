"""Pixels that are always too bright, in a merged photo: 400 of them on fixed places of the sensor, a moving hand, 12 frames. How many leave a visible dot? Usage: check_hot_merge.py [EXE...]"""
import sys, os, subprocess, numpy as np; sys.path[:0] = [os.path.dirname(os.path.abspath(__file__))]; import night_sim as S
h = S.Hand("church"); H, W = 1152, 1536; r = np.random.default_rng(8); n = 400; hy, hx = r.integers(40, H - 40, n), r.integers(40, W - 40, n); amp = np.exp(r.uniform(np.log(20), np.log(900), n)) / 959; keep = S.record; iso = 1067; env = dict(os.environ, PATH=r"C:\cygwin\bin;" + os.environ["PATH"]); F = {}
for hot in (0, 1):
    S.record = lambda x, i, rng: keep(x + hot * np.bincount(hy * W + hx, amp, H * W).reshape(H, W).astype(np.float32), i, rng); F[hot], true, f = h.burst(12, iso, .006); S.record = keep
noise = np.sqrt(S.S23.noise(iso)[0] * np.clip(true, 0, 1) + S.S23.noise(iso)[1]); worst = 0
for e in sys.argv[1:] or ["mergetest"]:
    M = {}
    for hot in (0, 1):
        p = os.path.join(S.D, f"hot{os.getpid()}.u16"); F[hot].tofile(p); t = subprocess.run([os.path.join(S.E, "build", e + ".exe"), p, str(W), str(H), "12", p + "o", str(S.S23.noise(iso)[0]), str(S.S23.noise(iso)[1]), str(f)], env=env, capture_output=True, text=True); assert t.returncode == 0, t.stderr; M[hot] = np.fromfile(p + "o", np.uint16).reshape(H, W).astype(float); os.remove(p); os.remove(p + "o")
    d = (M[1] - M[0]) / 16 / 959 / noise; seen = np.array([d[y - 1:y + 2, x - 1:x + 2].max() for y, x in zip(hy, hx)]); share = lambda k: 100 * float((seen > k).mean()); print(f"{e}: of {n} such pixels {share(1):.1f} % leave a dot brighter than the noise of one frame, {share(3):.1f} % one three times as bright; brightest {seen.max():.1f} times"); worst = share(3)
print("ok" if worst < 5 else "FAILED: too many dots are left"); sys.exit(worst >= 5)
