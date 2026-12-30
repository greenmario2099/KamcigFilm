"""A night scene as a phone records it, frame by frame, with known truth: real photos made dark and contrasty, camera rotation between frames, rows read one after another, a little
blur within each frame, somebody walking through, shot and read noise, 10-bit steps. Then the frames are merged (host/merge.h) and compared with the truth.
Fails if merging has become worse than it was on 29 December 2026 (0.33 / 0.44 / 0.80 / 0.67 with 8 frames of the church).
Usage: night_sim.py scene [frames= iso= shake= roll= seed= level= walk= keep=1]     scene: church, lake, sunset, bridge (unpacked in build/raw_*), pixel4a, galaxys10, pixel6pro"""
import sys, os, subprocess, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import reference as ref; E = os.path.abspath(os.path.join(H0, "..")); D = os.path.join(E, "build", "night"); os.makedirs(D, exist_ok=True)
CFA = [1, 0, 2, 1]; BLACK, WHITE = 64, 1023
class Sensor:
    """light noise per ISO; read noise = a + b x ISO, full = 1; where black lies. A sensor with black at 0 cuts off everything below.
    odd: for an ISO, how much noisier each colour is than that, and by how much of the noise its black is missed (red, green, blue)"""
    def __init__(self, light, a, b, black, odd=lambda iso: ((1, 1, 1), (0, 0, 0))): self.light, self.a, self.b, self.black, self.odd = light, a, b, black, odd
    def noise(self, iso, frames=1.): return self.light * iso / frames, (self.a + self.b * iso) ** 2 / frames
S23 = Sensor(1.77e-7, .48 / 959, 3.73e-4 / 959, 64); TELE = Sensor(4.6e-6, .42 / 959, 6.33e-3 / 959, 64); S22 = Sensor(1.6e-6, 1.56e-3, 3.42e-6, 0, lambda iso: ((.985, 1.02, .98), (.05, -.024, .002)) if iso < 1000 else ((.94, 1.07, .94), (-.041, -.021, -.121))); S22_TELE = Sensor(5.5e-6, 1.1e-3, 9.6e-6, 0, lambda iso: ((1, 1.01, .98), (-.115, -.14, -.135)))      # main lens and 3x lens of the S23 Ultra, main lens of the S22, as measured (results/evidence/phones.txt)
def scene(name, W=1536, H=1152, level=.012):
    """light per colour on the sensor (1 = full), made from a photo's 2x2 groups: twice the contrast, dark, with lamps beyond the limit"""
    a, b = parts(name, W, H); return a * level + b
def parts(name, W=1536, H=1152):
    """the same in two parts: the scene at level 1, and its lamps, which stay as bright as they are however dark the rest is"""
    if name == "windows": y, x = np.mgrid[0:H, 0:W]; s = (.6 + 14. * ((x % 48 < 20) & (y % 64 < 30)))[..., None].astype(np.float32) * np.array([1, .8, .4], np.float32); return blur(s), np.zeros_like(s)      # a house at night: nothing but lit windows, all alike
    r, m = ref.load(name if os.path.exists(f"{ref.ROOT}/testdata/{name}/meta.json") else "../engine/build/raw_" + name); v = r.astype(np.float32); c = m["cfa"]; h, w = (x // 2 for x in v.shape); s = np.zeros((h, w, 3), np.float32); n = [0, 0, 0]
    for i in range(4): y, x = divmod(i, 2); s[..., c[i]] += np.clip((v[y:2 * h:2, x:2 * w:2] - m["black"][i]) / (m["white"] - m["black"][i]), 0, 1); n[c[i]] += 1
    s /= n; y0, x0 = (h - H) // 2, (w - W) // 2; s = s[max(y0, 0):max(y0, 0) + H, max(x0, 0):max(x0, 0) + W]; l = s.mean(-1, keepdims=True); g = np.maximum(l, 1e-4) / np.median(l); s = s / np.median(l) * g ** .6
    rng = np.random.default_rng(5); y, x = np.mgrid[0:s.shape[0], 0:s.shape[1]]; o = np.zeros_like(s)
    for _ in range(9): cy, cx, q = rng.integers(60, s.shape[0] - 60), rng.integers(60, s.shape[1] - 60), rng.uniform(2, 7); d = np.hypot(y - cy, x - cx); o += (3 / (1 + np.exp(np.minimum((d - q) * 2, 60))) + .02 / (1 + (d / (3 * q)) ** 2))[..., None].astype(np.float32) * np.array([[.8, 1, .45], [.55, 1, .7]][rng.integers(2)], np.float32)
    return blur(s), blur(o)
def blur(s):      # the lens: nothing is sharper than about 0.6 pixels
    for ax in (0, 1): s = .2 * np.roll(s, 1, ax) + .6 * s + .2 * np.roll(s, -1, ax)
    return s.astype(np.float32)
def cubic(s, y, x):
    """values of picture s at any place, Catmull-Rom"""
    H, W = s.shape; i, j = np.floor(y), np.floor(x); u, v = (y - i).astype(np.float32), (x - j).astype(np.float32); at = np.clip(i, 1, H - 3).astype(np.intp) * W + np.clip(j, 1, W - 3).astype(np.intp) - W - 1; k = lambda t: (((-.5 * t + 1) * t - .5) * t, (1.5 * t - 2.5) * t * t + 1, ((-1.5 * t + 2) * t + .5) * t, (.5 * t - .5) * t * t); a, b = k(u), k(v); s = s.ravel(); o = 0
    for p in range(4): o = o + a[p] * sum(b[z] * s.take(at + (p * W + z)) for z in range(4))
    return o
def turn(w): t = np.linalg.norm(w); K = np.array([[0, -w[2], w[1]], [w[2], 0, -w[0]], [-w[1], w[0], 0]]); return np.eye(3) + (np.sin(t) / t if t > 1e-9 else 1) * K + ((1 - np.cos(t)) / t ** 2 if t > 1e-9 else .5) * K @ K
def place(y, x, w, sway, f, H, W):
    """which place of the scene falls on pixels y, x when the camera has turned by w (first frame: 0) and the picture sways (x, y) while the rows are read"""
    X, Y = (x - W / 2 + .5) / f, (y - H / 2 + .5) / f; R = turn(-np.array(w)); z = R[2, 0] * X + R[2, 1] * Y + R[2, 2]; return f * (R[0, 0] * X + R[0, 1] * Y + R[0, 2]) / z + W / 2 - .5 - sway(y / H)[0], f * (R[1, 0] * X + R[1, 1] * Y + R[1, 2]) / z + H / 2 - .5 - sway(y / H)[1]
def smear(blur): return [(-.5, .5), (.5, .5)] if blur[0] ** 2 + blur[1] ** 2 > .01 else [(0, 1)]
def expose(s, w, sway, blur, f):
    """what the sensor sees of the scene s (three planes), without noise, smeared by blur pixels"""
    H, W = s[0].shape; y, x = np.mgrid[0:H, 0:W].astype(np.float32); u, v = place(y, x, w, sway, f, H, W); raw = np.zeros((H, W), np.float32)
    for i, c in enumerate(CFA):
        a, b = divmod(i, 2)
        for t, g in smear(blur): raw[a::2, b::2] += g * cubic(s[c], v[a::2, b::2] + t * blur[1], u[a::2, b::2] + t * blur[0])
    return raw
def walker(raw, w, sway, blur, f, x0, y0, glow):
    """somebody in a patterned coat stands at x0, y0"""
    H, W = raw.shape; m = 40 + int(np.abs(w).max() * f * 1.5); t0, t1, l0, l1 = (int(np.clip(q, 0, n)) // 2 * 2 for q, n in ((y0 - 170 - m, H), (y0 + 170 + m, H), (x0 - 70 - m, W), (x0 + 70 + m, W))); y, x = np.mgrid[t0:t1, l0:l1].astype(np.float32); u, v = place(y, x, w, sway, f, H, W); o = raw[t0:t1, l0:l1]
    for i, c in enumerate(CFA):
        a, b = divmod(i, 2); was = o[a::2, b::2].copy(); new = 0
        for t, g in smear(blur): U, V = u[a::2, b::2] + t * blur[0], v[a::2, b::2] + t * blur[1]; new = new + g * np.where((np.abs(U - x0) < 70) & (np.abs(V - y0) < 170), glow * [.5, .9, .6][c] * (1.2 + np.sin(U * .35) * np.sin(V * .27)), was)
        o[a::2, b::2] = new
def record(x, iso, rng, s=S23):
    S, O = s.noise(iso); uneven, missed = s.odd(iso); own, miss = np.full((2, 2), O, np.float32), np.zeros((2, 2), np.float32)
    for p, c in enumerate(CFA): own[p // 2, p % 2] *= uneven[c] ** 2; miss[p // 2, p % 2] = missed[c] * O ** .5
    over = lambda q: np.tile(q, (x.shape[0] // 2, x.shape[1] // 2)); n = x + over(miss) + np.sqrt(S * np.maximum(x, 0) + over(own)) * rng.standard_normal(x.shape); return np.clip(np.round(s.black + n * (WHITE - s.black)), 0, WHITE).astype(np.uint16)
class Hand:
    """a shaking hand in front of one scene. What each frame sees is worked out once and serves every brightness, phone and number of frames. steady: how much of the movement a
    stabiliser takes away. It shifts the lens, so it holds the middle of the picture still, but not the corners"""
    def __init__(self, name, shake=6., roll=.05, seed=1, steady=0.): self.parts = [[np.ascontiguousarray(q[..., c]) for c in range(3)] for q in parts(name)]; self.steady = steady; self.shake, self.roll, self.rng, self.w, self.seen = shake, roll, np.random.default_rng(seed), np.zeros(3), []
    def frame(self, k):
        H, W = self.parts[0][0].shape; f = .643 * W; r = self.rng
        while len(self.seen) <= k:
            if self.seen: self.w = self.w * .7 + np.r_[r.normal(0, self.shake / f, 2), r.normal(0, np.radians(self.roll))]; a, b, p, blur = r.normal(0, 1.2), .5, r.uniform(0, 6), r.uniform(-1, 1, 2) * .8
            else: a, b, p, blur = 0, 0, 0, np.array([.3, .2])
            u, v = place(H / 2 - .5, W / 2 - .5, self.w, lambda y: (0, 0), f, H, W); ox, oy = self.steady * (u - W / 2 + .5), self.steady * (v - H / 2 + .5)
            how = (self.w, lambda y, a=a, b=b, p=p, ox=ox, oy=oy: (a * (y - .5) + b * np.sin(9 * y + p) + ox, oy), blur, f); self.seen.append((how, [expose(q, *how) for q in self.parts]))
        return self.seen[k]
    def burst(self, frames, iso, level=.012, gain=1., walk=7., seed=1, sensor=None):
        """frames as the sensor records them, the first one without noise, and the focal length in pixels"""
        H, W = self.parts[0][0].shape; rng = np.random.default_rng(1000 + seed); out = []; glow = 2.5 * level * float(np.median(self.parts[0]))
        for k in range(frames):
            how, (a, b) = self.frame(k); x = a * level + b
            if walk: walker(x, *how, W * .3 + walk * k, H * .6, glow)
            x *= gain; out.append(record(x, iso, rng) if sensor is None else record(x, iso, rng, sensor)); true = x if k == 0 else true
        return np.stack(out), true, .643 * W
def merge(fr, iso, f, tag="m", stated=0, sensor=S23):      # stated: how wrong a lens is about its light noise that we have not measured (film_known in host/film.h); read noise both phones state as 0. With a sensor that cuts at 0, black is 1024 afterwards
    N, H, W = fr.shape; tag += str(os.getpid()); p, o = os.path.join(D, tag + ".u16"), os.path.join(D, tag + "_out.u16"); fr.tofile(p); env = dict(os.environ, PATH=r"C:\cygwin\bin;" + os.environ["PATH"]); t = subprocess.run([os.path.join(E, "build", "mergetest.exe"), p, str(W), str(H), str(N), o, str((stated or 1) * sensor.noise(iso)[0]), "0" if stated else str(sensor.noise(iso)[1]), str(f), str(sensor.black), str(WHITE)], env=env, capture_output=True, text=True); os.remove(p); assert t.returncode == 0, t.stderr; r = np.fromfile(o, np.uint16).reshape(H, W); os.remove(o); return r, t.stdout
def judge(m, fr, true, iso, walk=7, sensor=S23):
    """noise left in a merged picture, noise of one frame = 1: in even parts, in detail, at strong edges, where somebody walks; then a single frame at strong edges, and the share of even parts"""
    N = len(fr); x = (m / 16 - BLACK) / (WHITE - BLACK); t = np.clip(true, 0, 1); one = (fr[0].astype(np.float32) - BLACK) / (WHITE - BLACK); H, W = t.shape; y, X = np.mgrid[0:H, 0:W]; moving = (X > W * .3 - 90) & (X < W * .3 + 90 + walk * N) & (np.abs(y - H * .6) < 190) if walk else np.zeros((H, W), bool)
    still = ~moving; still[:24] = still[-24:] = False; still[:, :24] = still[:, -24:] = False; ok = still & (t < .9); noise = np.sqrt(sensor.noise(iso)[0] * t + sensor.noise(iso)[1]); g = np.hypot(np.gradient(t[::2, ::2], axis=1), np.gradient(t[::2, ::2], axis=0)); g = np.repeat(np.repeat(g, 2, 0), 2, 1)[:H, :W]; flat = ok & (g < .5 * noise); edge = ok & (g > 3 * noise)
    rms = lambda e, k: float(np.sqrt((e[k] ** 2 / noise[k] ** 2).mean())) if k.any() else 0.; return rms(x - t, flat), rms(x - t, ok & ~flat & ~edge), rms(x - t, edge), rms(x - t, moving & (t < .9)), rms(one - t, edge), float(flat.mean())
if __name__ == "__main__":
    o = dict(frames=8, iso=1600, shake=6, roll=.05, seed=1, level=.012, walk=7, steady=0); o.update({k: float(v) for k, v in (a.split("=") for a in sys.argv[2:])}); N = int(o["frames"]); hand = Hand(sys.argv[1], o["shake"], o["roll"], int(o["seed"]), o["steady"]); fr, true, f = hand.burst(N, o["iso"], o["level"], walk=o["walk"]); m, log = merge(fr, o["iso"], f); print(log.strip().split("\n")[-1]); v = judge(m, fr, true, o["iso"], o["walk"])
    print(f"[{sys.argv[1]}] left over, noise of one frame = 1 (ideal {N ** -.5:.2f}): even parts {v[0]:.2f} ({100 * v[5]:.0f} %), detail {v[1]:.2f}, strong edges {v[2]:.2f} (one frame {v[4]:.2f}), somebody walks {v[3]:.2f}")
    if N == 8 and len(sys.argv) == 2 and (v[0] > .42 or v[1] > .55 or v[2] > 1 or v[3] > .8): sys.exit("FAILED: too much noise or detail lost")
