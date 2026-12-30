"""The filter step on the graphics chip against exact sums over the whole spectrum, for every film and all nine filters. Random colours, random maps."""
import sys, os, struct, numpy as np
H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import gpu, pack, spectral as sp, stock as st, optics, build_assets as ba, twilight as tw
W, H = 256, 192; rng = np.random.default_rng(5); CAM = np.array([[.62, .22, .12], [.25, .85, -.10], [.02, -.18, .98]]); E = 1 / .18       # a camera matrix like those of the phones
GW, GH = 16, 12; c = (np.exp(rng.normal(-1.6, 1.0, (H, W, 1))) * np.exp(rng.normal(0, .5, (H, W, 3)))).clip(1e-3, 1.4).astype(np.float16).astype(float)
k = np.exp(rng.normal(-1, .3, (GH, GW, 1))) * np.array([.7, 1, 1.5]); part = rng.uniform(0, .6, (GH, GW)); M = np.zeros((GH, GW, 12), np.float32); M[..., 8] = .7 * (rng.random((GH, GW)) < .3); M[..., :3], M[..., 3], M[..., 4], M[..., 5], M[..., 6], M[..., 7] = k, part, .05, rng.uniform(0, .9, (GH, GW)) * (rng.random((GH, GW)) < .3), rng.uniform(-1, 1, (GH, GW)) * (rng.random((GH, GW)) < .3), rng.uniform(0, 1, (GH, GW))
Y, X = np.mgrid[:H, :W] + .5; WHITE = np.array([.5, .58, .64]); WHITE /= np.linalg.norm(WHITE)
def bilinear(m):
    qx, qy = X / W * GW - .5, Y / H * GH - .5; ax, ay = np.floor(qx).astype(int), np.floor(qy).astype(int); fx, fy = (qx - ax)[..., None], (qy - ay)[..., None]; C = lambda y, x: m[np.clip(y, 0, GH - 1), np.clip(x, 0, GW - 1)].astype(float)
    return (C(ay, ax) * (1 - fx) + C(ay, ax + 1) * fx) * (1 - fy) + (C(ay + 1, ax) * (1 - fx) + C(ay + 1, ax + 1) * fx) * fy
def smooth(a, b, x): t = np.clip((x - a) / (b - a), 0, 1); return t * t * (3 - 2 * t)
def estimated(strength):
    """the polarised light the map asks for, as in filter.comp"""
    m = bilinear(M); k = m[..., :3]; kb, cb = k @ WHITE, c @ WHITE; e = .00083 * kb * kb; kc = k - kb[..., None] * WHITE; s = np.clip(((c * kc).sum(-1) + e * np.minimum(cb / kb, 1)) / ((kc * kc).sum(-1) + e), 0, 1); d = s - m[..., 7]; s = m[..., 7] + np.sign(d) * np.maximum(np.abs(d) - .06, 0); l = m[..., 8]; s = np.where(l > 0, s * smooth(.88 * l, 1.12 * l + 1e-9, cb / kb), s)
    p = np.minimum((s * smooth(.2, .65, s) * m[..., 3])[..., None] * k, .97 * c) + (np.maximum(c.min(-1) - m[..., 4], 0) * m[..., 5])[..., None]; b = m[..., 6:7]; p = np.where(b < 0, p * (1 + b), p + (np.maximum(p, .75 * c) - p) * b); return -np.minimum(p * strength, .97 * c)
def run(S, kind, turn, delay, strength=1.0, tint=.3):
    a = np.radians(turn); base = (S.T @ sp.smooth_reflectance_basis(optics.D50)) @ CAM * E; A = P = base
    if kind == "two":
        name, i = delay; p, n = optics.two_colour(S)[i]; g = np.maximum(p @ [.9642, 1, .8251], .02); q = g ** (tint - 1); q = q / (np.array([.35, .53, .12]) @ (g * q)) * E; A, P = p @ CAM * q[:, None], n @ CAM * q[:, None]
    f = np.zeros((13, 4), np.float32); f[0:3, :3], f[3:6, :3] = A, P; f[6] = [0, 0, 1 / W, 1 / H]; f[9] = [np.cos(2 * a), np.sin(2 * a), strength, kind == "plastic"]; f[11] = [0, 0, GW / W, GH / H]
    if kind == "plastic": f[7], f[8, :2] = delay[:4], delay[4:]
    head = bytearray(PAR); struct.pack_into("<4i", head, 0, W, H, 512, 1); blob = bytes(head[:-16 * 16]) + f[:12].tobytes() + struct.pack("<4i", GW, GH, 0, 16) + np.r_[WHITE, 0].astype(np.float32).tobytes() + bytes(32)
    g = gpu.Chain(); g.buf("P", len(blob), blob); L = np.zeros((H, W, 4), np.float16); L[..., :3] = c; g.buf("light", W * H * 8, L); g.buf("map", M.nbytes, M); g.tab("rainbow", np.c_[optics.rainbow(S), np.ones(optics.STEPS)].astype(np.float16).astype(np.float32)[None]); g.buf("front", W * H * 8, out=(np.float16, (H, W, 4))); g.step("filter", gpu.groups(W, H, 16), ["P", "light", "map", "rainbow", "front"]); got = g.run(reps=1)["front"].astype(float)
    t = estimated(strength) * np.cos(2 * a); want = c @ A.T; w = t @ P.T
    if kind == "plastic":
        x, y = X / W, Y / H; d = np.clip(delay[0] + delay[1] * x + delay[2] * y + delay[3] * x * x + delay[4] * x * y + delay[5] * y * y, 0, optics.DELAY); fade = 1 - smooth(.75, 1, d / optics.DELAY); n = S / S.sum(0); w = w * np.stack([(np.cos(2 * np.pi * d[..., None] / sp.WL) @ n[:, j]) * fade for j in range(3)], -1)
    want = np.maximum(want + w, 0); mark = np.abs(got[..., 3] - 2 * (c[..., 1] >= .97)).max(); ok = want > .02 * E * .18; e = np.abs(np.log2(np.maximum(got[..., :3], 1e-4) / np.maximum(want, 1e-4)))[ok]; return e, mark
import json
r = json.load(open(os.path.join(H0, "../../testdata/chart/meta.json"))); PAR = pack.params(r, st.build("kodak_vision3_500t", 3200.0))
CASES = [("plastic", "CD case", (938 - 400, 799, 300, -535, 700, 224)), ("plastic", "screen protector", (420, 1500, 2700, 1500, 0, 2900)), ("plastic", "sleeve", (800, 90, 0, 0, 0, 0)), ("plain", "polariser", None)] + [("two", n, (n, i)) for i, n in enumerate(optics.TWO)]
import films as recipes, maker, check_recipes
RECIPE = {name: (id_, maker.build(r)["sees"]) for id_, name, r in recipes.all()}; films = [(k[1], optics.seen(sp.profile(k[2]), k[4], k[7])) for k in ba.STOCKS if k[0] in recipes.REST]; worst = 0
for name, (id_, S) in RECIPE.items():      # the first three layers, then those behind them; and the tables that host/maker.h has calculated for them
    f = check_recipes.read(os.path.join(H0, "..", "assets", "stocks", id_ + ".film"))
    for g in range((S.shape[1] + 2) // 3):
        T = S[:, 3 * g:3 * g + 3]; k = T.shape[1]; T = np.concatenate([T, np.repeat(S[:, :1], 3 - k, 1)], 1); films.append((name if not g else name + ", layer 4", T)); a = np.abs(f["groups"][g]["rain"] - optics.rainbow(T)).max(), np.abs(f["groups"][g]["two"] - optics.two_colour(T)).max(); assert max(a) < 2e-3, (name, a)
pick = films if "all" in sys.argv else films[-4:]
def steepest():
    """how many of 255 steps one stop of light changes at most, for each film, read from the finished film files: grey, both prints"""
    import glob; out = {}
    for f in glob.glob(os.path.join(H0, "..", "assets", "stocks", "*.film")):
        if open(f, "rb").read(8)[4] == 7:
            q = check_recipes.read(f); X_ = sp.D50 * 2. ** np.arange(-7, 6, .05)[:, None]; name = next(n for n, v in RECIPE.items() if v[0] == os.path.basename(f)[:-5]); out[name] = out[name + ", layer 4"] = max(np.abs(np.diff(check_recipes.colour(q, X_, w)[w], axis=0)).max() for w in (0, 1)) * 255 / .05; continue
        b = open(f, "rb").read(); nt, ln, _, mono = struct.unpack_from("<4I", b, 8); lo, hi, x0, x1 = struct.unpack_from("<4f", b, 68 + 4 * 27); end = len(b) - 90 * 4 - optics.STEPS * 8; L = np.frombuffer(b[end - 2 * ln ** 3 * 8:end], np.float16).reshape(2, ln, ln, ln, 4).astype(float); C = np.frombuffer(b[end - 2 * ln ** 3 * 8 - 3 * nt * 8:end - 2 * ln ** 3 * 8], np.float16).reshape(3, nt, 4).astype(float)
        i = np.clip((C[1, :, :3] - lo) / (hi - lo), 0, 1) * (ln - 1); g = np.stack([[np.interp(i[:, j], np.arange(ln), L[p][np.arange(ln), np.arange(ln), np.arange(ln), j]) for j in range(3)] for p in (0, 1)]); out[b[28:68].split(b"\0")[0].decode()] = np.abs(np.diff(g, axis=-1)).max() * 255 / ((x1 - x0) / (nt - 1))
    return out
SLOPE = steepest()
for name, S in pick:
    t = []
    for kind, label, d in (CASES if name in ("Night 500T", "Twilight 640T") else CASES[:1] + CASES[4:5]): e, mark = run(S, kind, 20.0, d, 1.2); t.append((label, np.median(e), np.percentile(e, 99.9))); assert mark < 1e-3
    b = max(x[2] for x in t); worst = max(worst, b * SLOPE[name]); print("%-14s %.2f steps  " % (name, b * SLOPE[name]), "  ".join("%s %.4f" % (l, q) for l, m, q in t))
print("largest difference (99.9 %% of all values): %.2f of 255 steps in the finished picture; the steepest prints change %s steps per stop" % (worst, ", ".join("%.0f (%s)" % (v, k) for k, v in sorted(SLOPE.items(), key=lambda q: -q[1])[:3]))); sys.exit(int(worst > .5))
