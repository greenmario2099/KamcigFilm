"""Can a photo's sensor noise be measured from the photo itself? Noise = S * light + O. Real photos with known noise added, and the photos as they are.
In small blocks, second differences between pixels of one colour contain only noise where the picture is smooth. For every brightness the calmest tenth of all
blocks counts. Twin of film_noise in host/film.h."""
import sys, json, numpy as np; import demosaic_test as D, reference as ref
Q = .10
def flat_factor():                           # what the calmest tenth shows when there is nothing but noise
    r = np.random.default_rng(5).standard_normal((60000, 8, 10)); d = (r[..., :-2] - 2 * r[..., 1:-1] + r[..., 2:]) / np.sqrt(6); return np.quantile((d * d).mean((1, 2)), Q)
C = flat_factor()
def measure(x, step=1):
    """x: mosaic, black = 0, full = 1. Returns S, O and how many brightness classes were usable"""
    lev, var = [], []
    for y0, x0 in ((0, 0), (0, 1), (1, 0), (1, 1)):
        q = x[y0::2, x0::2]; h, w = q.shape[0] // 8 * 8, q.shape[1] // 10 * 10; b = q[:h, :w].reshape(h // 8, 8, w // 10, 10).transpose(0, 2, 1, 3).reshape(-1, 8, 10)[::step]; d = (b[..., :-2] - 2 * b[..., 1:-1] + b[..., 2:]); lev.append(b.mean((1, 2))); var.append((d * d).mean((1, 2)) / 6)
    lev, var = np.concatenate(lev), np.concatenate(var); cls = np.floor(np.log2(np.maximum(lev, 2.0 ** -12)) * 2).astype(int); L, V, N = [], [], []
    for c in np.unique(cls):
        k = (cls == c) & (lev < .85)
        if k.sum() >= 300: L.append(np.median(lev[k])); V.append(np.quantile(var[k], Q) / C); N.append(k.sum())
    L, V = np.array(L), np.array(V)
    if len(L) < 2: return None
    # the straight line through the classes that stays below them as far as possible: texture only ever adds
    best = None
    for i in range(len(L)):
        for j in range(i + 1, len(L)):
            s = (V[j] - V[i]) / (L[j] - L[i]); o = V[i] - s * L[i]
            if s <= 0 or o < 0: s, o = (V[i] / L[i], 0.) if s > 0 else (0., min(V[i], V[j]))
            e = np.log(V / (s * L + o)); cost = np.where(e > 0, np.minimum(e, 1.), -6 * e).sum()
            if best is None or cost < best[0]: best = (cost, s, o)
    return best[1], best[2], len(L)
if __name__ == "__main__":
    print(f"calmest tenth of pure noise shows {C:.3f} of the true variance")
    for n in ("pixel4a", "galaxys10", "pixel6pro"):
        t = D.truth(n).astype(np.float32); r, g, b = D.masks(*t.shape[:2]); v = np.where(r, t[..., 0], np.where(g, t[..., 1], t[..., 2])); rng = np.random.default_rng(0); row = []
        for iso in (100, 800, 3200): s, o = 1.75e-4 * iso / 800, 1.5e-6 * (iso / 800) ** 2 + 9e-8; m = measure(v + np.sqrt(s * v + o) * rng.standard_normal(v.shape).astype(np.float32)); row.append(f"ISO {iso}: S {m[0] / s:.2f}x O {m[1] / o:.2f}x, at 5 % light {np.sqrt((m[0] * .05 + m[1]) / (s * .05 + o)):.2f}x the true noise")
        print(f"  {n:10}", " | ".join(row))
    for n in ("long30s", "pixel4a", "galaxys10", "pixel6pro", "chart"):
        m = json.load(open(f"{ref.ROOT}/testdata/{n}/meta.json")); a = np.fromfile(f"{ref.ROOT}/testdata/{n}/raw.u16", np.uint16).reshape(m["h"], m["w"]).astype(np.float32); x = (a - np.mean(m["black"])) / (m["white"] - np.mean(m["black"])); e = measure(x, 3); T = m.get("noise") or [0, 0]; iso = m.get("iso") or 100
        print(f"  {n:10} ISO {iso:4d}: tag S {T[0]:.2e} O {T[1]:.2e} | measured S {e[0]:.2e} O {e[1]:.2e} ({e[2]} classes) | noise at 2 / 20 % light, measured over tag: " + " / ".join(f"{np.sqrt((e[0] * l + e[1]) / max(T[0] * l + T[1], 1e-12)):.2f}" for l in (.02, .2)))
