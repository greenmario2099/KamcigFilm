"""Films that have to look like a given one, made of real parts only: light-sensitive layers, developer inhibitor, dyes, a lamp with filters and print paper.

How a layer's density grows with light is free in a real film: the maker mixes crystals of several sizes. So the curves are not fitted but solved: for every brightness of a grey card there is
exactly one density in each of three layers whose print has the wanted colour. What remains to be fitted are the properties that decide about colours: which light the layers see, how strongly they
hold each other back, what their dyes absorb, how hard the paper is. Usage: physical.py fit twilight640|redscale|night500, results in physical.json."""
import json, os, sys, time, numpy as np
import maker as m, stock as st, spectral as sp, twilight as tw, punch
HERE = os.path.dirname(os.path.abspath(__file__)); FILE = os.path.join(HERE, "physical.json"); STOPS = np.arange(-9, 7.01, .25); LN10 = np.log(10); SMOOTH = 3e4

# ---- what is to be matched: light of a photo (XYZ, middle grey = 1) -> colour of the finished picture (Lab), without grain and glow
GLOW = dict(twilight640=(.47, .13, .004), redscale=(.47, .13, .004), night500=(.11, .03, .001))      # first reflection per layer; the green one is fitted below
def target(name):
    """`H`: light that comes back from the film base there, for places beside something bright"""
    if name in ("twilight640", "redscale"):
        T = tw.film() if name == "twilight640" else tw.redscale(); g = T["halation"]
        def see(X, H=None): L = X @ T["xyz2exp"].T @ T["overlap"].T; L = (L if H is None else (L + g * (H @ T["xyz2exp"].T @ T["overlap"].T)) / (1 + g)) + T["fog"]; return punch.lab(tw.srgb_to_p3(np.clip(tw.mix(T, punch.lin(tw.tone(T, np.log2(np.maximum(L, 1e-6))))), 0, 1)))
        return see
    import build_assets as b; k = next(s for s in b.STOCKS if s[0] == name); s, _, _ = b.make(k[2], k[3], k[4], k[7]); g = np.array(k[6]); layers = lambda X: X @ s["xyz2exp"].T * 2. ** -.3;      # as dark as the punchy print of version 0.7
    return lambda X, H=None: punch.lab(punch.look(punch.print_of(np.maximum(layers(X) if H is None else (layers(X) + g * layers(H)) / (1 + g), 1e-6), s), s))

def lab_linear(v): X = v @ punch.XYZ.T / punch.WHITE; f = np.where(X > (6 / 29) ** 3, np.cbrt(np.maximum(X, 1e-9)), X / (3 * (6 / 29) ** 2) + 4 / 29); return np.stack([116 * f[..., 1] - 16, 500 * (f[..., 0] - f[..., 1]), 200 * (f[..., 1] - f[..., 2])], -1)

# ---- grain. The eye averages it, but the print is not linear: grain lifts blacks and dulls colours. So what has to match is the average over the grain, at the size of one pixel of 12 MP
GRAIN = dict(twilight640=(2.95, 2.95, 2.35), redscale=(4.3, 5.6, 3.2), night500=(1., 1., 1.))      # times the grain of real 35 mm film; Twilight and Redscale as strong as measured in AaronFilm's pictures
PIX = 8.82; _z = np.random.default_rng(11).standard_normal((9, 3)); _z = np.concatenate([_z, -_z]); _z = _z @ np.linalg.inv(np.linalg.cholesky(_z.T @ _z / len(_z))).T
def spread(D, dmax=None):
    """how much one pixel's density varies, per layer: Kodak's measurement through a 48 um hole, scaled to a pixel and blurred by the dye clouds"""
    o = np.empty_like(D)
    for c, k in enumerate("rgb"): kd = np.array(st.KOD["D"][k]); kd = np.maximum.accumulate(kd - kd[0]) + 1e-6 * np.arange(len(kd)); u = (3., 3., 5.)[c] / PIX; a = np.exp(-.5 / (u * u + .09)); o[..., c] = np.interp(D[..., c], kd, st.KOD["sigma48"][k]) * np.sqrt(st.A48) / PIX * (1 + 2 * a * a) / (1 + 2 * a) ** 2
    return o

# ---- the film
NAMES = ["K%d%d" % (i, j) for i in range(3) for j in range(3)] + ["shift%d" % i for i in range(3)] + ["dye shift%d" % i for i in range(3)] + ["lamp%d" % i for i in range(3)] + ["hard", "glow green"]
STEP = np.array([.05] * 9 + [2.] * 3 + [2.] * 3 + [.03] * 3 + [.03, .02]); LOW = np.array([.15, 0, 0, 0, .15, 0, 0, 0, .15] + [-40.] * 3 + [-40.] * 3 + [-1.5] * 3 + [.7, .02]); HIGH = np.array([1.2] * 9 + [40.] * 3 + [40.] * 3 + [1.5] * 3 + [1.8, .3])
class Film:
    """base = (profile, paper, light, mid). turned: absorb, yellow, blue of a film loaded back to front, see maker.turned"""
    def __init__(s, base, turned=False, grain=(0., 0., 0.)):
        s.grain = np.array(grain, float)
        s.base, s.turned = base, turned; s.p = sp.profile(base[0]); s.print = m.Print(base[1], base[3], s.p["base"]); s.T = sp.planck(base[2]); s.names = NAMES + (["absorb", "yellow", "blue"] if turned else []); s.step = np.r_[STEP, [.05, .1, .05][:3 * turned]]; s.low = np.r_[LOW, [0, .8, 0][:3 * turned]]; s.high = np.r_[HIGH, [2, 3, 2][:3 * turned]]
        d0 = s.p["base"] * 0 + 1; s.start = np.r_[(st.COUPLER * 1.0).ravel(), np.zeros(6), np.zeros(3), 1., .12, [.8, 2, .7][:3 * turned]]; s.lamp0 = s.print.middle - s.print.light(np.full((1, 3), .75), s.p["dye"])[0]
    def parts(s, v):
        K = v[:9].reshape(3, 3); dye = np.stack([m.moved(s.p["dye"][:, c], v[12 + c]) for c in range(3)], 1); L = [dict(like=(s.base[0], c)) for c in range(3)]; r = dict(layers=L, base_of=s.base[0])
        if s.turned: r["turned"] = dict(absorb=v[20], yellow=v[21], blue=v[22])
        S = np.stack([(lambda q: q * m.through(r, c) / q.sum())(m.moved(s.p["sens"][:, c], v[9 + c]) * s.T) for c in range(3)]); return K, S, dye, s.lamp0 + v[15:18], v[18]
    def seen(s, D, dye, lamp, hard):
        """Lab of the print of densities D, averaged over the grain"""
        if not s.grain.any(): return punch.lab(st.encode(st.soft_gamut(s.print.screen(D, dye, lamp, hard))))
        sd = spread(D) * s.grain; q = (D[None] + _z[:, None] * sd[None]).reshape(-1, 3); return punch.lab(st.encode(st.soft_gamut(s.print.screen(q, dye, lamp, hard))).reshape(len(_z), *D.shape).mean(0))
    def curves(s, v, want):
        """the density of each layer for greys STOPS whose print has the colours `want` (Lab); second result: how far the best print stays away"""
        K, S, dye, lamp, hard = s.parts(v); D = np.linspace(.0, 1.6, len(STOPS))[:, None] * np.ones(3); plain = lambda D: lab_linear(s.print.screen(D, dye, lamp, hard)); lift = 0.; f = lambda D: plain(D) + lift; e = f(D) - want; h = 1e-3; mu = np.full(len(D), 1e-2)
        for turn in range(34):
            J = np.stack([(f(D + h * np.eye(3)[i]) - f(D)) / h for i in range(3)], -1); A = np.einsum("nki,nkj->nij", J, J); g = np.einsum("nki,nk->ni", J, e); step = np.linalg.solve(A + (mu * np.trace(A, axis1=1, axis2=2))[:, None, None] * np.eye(3) + 1e-6 * np.eye(3), g[..., None])[..., 0]; N = np.clip(D - np.clip(step, -.3, .3), 0, 3.3); q = f(N) - want; ok = (q ** 2).sum(1) < (e ** 2).sum(1); D[ok], e[ok] = N[ok], q[ok]; mu = np.where(ok, mu / 4, mu * 4)
            if turn % 8 == 7 and s.grain.any(): lift = s.seen(D, dye, lamp, hard) - punch.lab(st.encode(st.soft_gamut(s.print.screen(D, dye, lamp, hard)))); e = f(D) - want; mu[:] = 1e-2; continue      # what grain does at these densities; a few rounds are enough
            if np.abs(step).max() < 1e-4 and turn > 26: break
        # Where the print hardly changes any more, almost any density would do. A real layer has a smooth curve: the more the print depends on a density, the closer the curve keeps to it
        J = np.stack([(f(D + h * np.eye(3)[i]) - f(D)) / h for i in range(3)], -1); w = (J ** 2).sum(1); n = len(D); B = np.diff(np.eye(n), 3, axis=0); D = np.stack([np.linalg.solve(np.diag(w[:, i] + 1e-3) + SMOOTH * B.T @ B, w[:, i] * D[:, i] + 1e-3 * D[:, i]) for i in range(3)], 1); D = np.maximum.accumulate(np.clip(D, 0, 3.3)); return D, f(D) - want
    def tables(s, v, want):
        """for each layer: density by light, and by light minus what the inhibitor takes away (both log10, on m.GRID)"""
        K, S, dye, lamp, hard = s.parts(v); D, e = s.curves(v, want); grey = np.log10(np.maximum(S @ m.BASIS @ sp.D50, 1e-9)); x = STOPS * np.log10(2); F = np.stack([np.interp(m.FINE - grey[c], x, D[:, c]) for c in range(3)], 1); x0 = np.maximum.accumulate(m.FINE[:, None] - F @ K) + 1e-9 * np.arange(len(F))[:, None]
        return (K, S @ m.BASIS, dye, lamp, hard), F, np.stack([np.interp(m.GRID, x0[:, c], F[:, c]) for c in range(3)], 1), D, e
    def see(s, v, want, X, H=None, glow=None):
        """Lab of the finished picture for light X (XYZ, middle grey = 1)"""
        (K, M, dye, lamp, hard), F, B, D, e = s.tables(v, want); E = X @ M.T
        if H is not None: a = st.glow_total(np.array([glow[0], v[19], glow[2]])); E = (E + a * (H @ M.T)) / (1 + a)
        x = np.log10(np.maximum(E, 1e-7)); d = np.stack([np.interp(x[:, c], m.FINE, F[:, c]) for c in range(3)], 1); y = x - d @ K; d = np.stack([np.interp(y[:, c], m.GRID, B[:, c]) for c in range(3)], 1)
        return s.seen(d, dye, lamp, hard), D, e

def colours(root, light):
    """light to compare: ColorChecker at five exposures, greys, and what is in four test photos"""
    import samples, reference as ref; rng = np.random.default_rng(3); C = sp.lab2xyz(sp.CHECKER) / .18; X = [C * 2. ** s for s in (-3, -1.5, 0, 1)] + [sp.D50 * 2. ** STOPS[8:-4:2, None]]; W = [np.ones(len(np.concatenate(X)))]
    for n in ("pixel4a", "galaxys10", "pixel6pro", "church"):
        for mood in (0, 1):      # in neutral light, and as this film sees the scene without any white balance: daylight on tungsten film is very blue, and that is how AaronFilm shows it
            try: P = samples.photo(root, n, 300, light, mood)
            except Exception as x: print("without", n, x); break
            P = P.reshape(-1, 3); a = np.median(P[:, 1]); Y = P / a * .5; q = Y[rng.choice(len(Y), 220, replace=False)]; X.append(q); W.append(np.full(len(q), .8))
    G = sp.D50 * 2. ** rng.uniform(-5, 0, (150, 1)); X.append(G); W.append(np.full(150, 1.)); X = np.maximum(np.concatenate(X), 1e-6); H = X.copy(); H[-150:] = sp.D50 * 2. ** rng.uniform(0, 4, (150, 1)) * rng.uniform(.05, .6, (150, 1)); return X, H, np.concatenate(W)      # last: dark places beside bright ones, lit by the glow
ULTRA, PREMIER, PRINT = "kodak_ultra_endura", "kodak_2393", "kodak_2383"      # real papers, used exactly as they are: hard photo paper, hard and normal cinema print film
BASES = {"twilight640": [("kodak_vision3_500t", ULTRA, 3200, .17), ("kodak_vision3_500t", PREMIER, 3200, .12), ("kodak_vision3_500t", PRINT, 3200, .12)], "night500": [("kodak_vision3_500t", ULTRA, 3200, .17), ("kodak_vision3_500t", PREMIER, 3200, .12), ("kodak_vision3_500t", PRINT, 3200, .12)], "redscale": [("kodak_portra_400", PRINT, 5500, .12), ("kodak_portra_400", ULTRA, 5500, .17), ("kodak_gold_200", PRINT, 5500, .12)]}
def fit(name, root, seconds=45, bases=None):
    see = target(name); X, H, W = colours(root, (bases or BASES[name])[0][2]); glow = GLOW[name]; goal = see(X, H); greys = see(sp.D50 * 2. ** STOPS[:, None]); best = None
    for base in bases or BASES[name]:
        F = Film(base, name == "redscale", GRAIN[name]); old = json.load(open(FILE)).get(name) if os.path.exists(FILE) else None; v = np.array(old["v"]) if old and tuple(old["base"]) == tuple(base) and len(old["v"]) == len(F.start) else F.start.copy()      # goes on from the last result
        v = np.clip(v, F.low, F.high); lock = np.zeros(len(v), bool); lock[18] = True      # the paper is taken as it is
        if name == "night500": lock[9:15] = lock[19] = True; v[19] = glow[1]      # its layers and dyes are those of the real film; only development, paper and lamp are not
        def res(v):
            q, D, e = F.see(v, greys, X, H, glow); keep = np.r_[2 * (v[9:12] / 40), 2 * (v[12:15] / 40), .5 * (v[:9] - st.COUPLER.ravel()), .3 * v[15:18]]; return np.r_[((q - goal) * W[:, None]).ravel(), .5 * np.clip(e, -20, 20).ravel(), keep * 4]
        t = time.time(); r = res(v); c = (r ** 2).sum(); first = np.sqrt(((r[:3 * len(X)].reshape(-1, 3)) ** 2).sum(1)).mean(); mu = 1e-2
        while time.time() - t < seconds:
            J = np.stack([np.zeros(len(r)) if lock[k] else (res(np.clip(v + F.step * (np.arange(len(v)) == k), F.low - F.step, F.high + F.step)) - r) / F.step[k] for k in range(len(v))], 1); A = J.T @ J; g = J.T @ r; ok = False
            for _ in range(8):
                n = np.clip(v - np.linalg.solve(A + mu * np.diag(np.diag(A) + 1e-6), g), F.low, F.high); q = res(n); z = (q ** 2).sum()
                if z < c: ok = True; break
                mu *= 5
            if not ok: break
            gain = 1 - z / c; v, r, c = n, q, z; mu = max(mu / 5, 1e-6)
            if gain < 1e-4: break
        q, D, e = F.see(v, greys, X, H, glow); d = np.sqrt(((q - goal) ** 2).sum(1)); print(f"{name} on {base[0]}, {base[1]}: {first:.1f} -> mean {d.mean():.2f}, 95% below {np.quantile(d, .95):.1f}; checker {d[:96].mean():.2f}, greys {d[96:96 + 27].mean():.2f}, glow {d[-150:].mean():.2f} ({time.time() - t:.0f} s)", flush=True); print("  ", {n: round(float(a), 2) for n, a in zip(F.names, v)}, "density", D.min(0).round(2), D.max(0).round(2))
        if name == "redscale": w = greys[4:-4:4]; g = F.see(v, greys, sp.D50 * 2. ** STOPS[4:-4:4, None])[0]; print("   greys, wanted | got\n", np.c_[STOPS[4:-4:4], w, g].round(1), flush=True)
        if best is None or d.mean() < best["miss"]: best = dict(base=list(base), v=v.tolist(), miss=float(d.mean()))
    a = json.load(open(FILE)) if os.path.exists(FILE) else {}; a[name] = best; json.dump(a, open(FILE, "w"), indent=1); return best
if __name__ == "__main__": fit(sys.argv[2], sys.argv[3] if len(sys.argv) > 3 else os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
