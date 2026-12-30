"""Clipped highlights: real photos are clipped on purpose at a lower level, repaired by each method and compared with the original. Then a smooth glow around lamps of
three colours, whose true light is known (glow_scene.py). Usage: evidence_highlights.py [detail]"""
import sys, os, numpy as np
H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import reference as ref, denoise_test as N
def ss(a, b, x): t = np.clip((x - a) / (b - a), 0, 1); return t * t * (3 - 2 * t)
def three(q, c, f=np.mean): return np.stack([f(q[..., [i for i in range(4) if c[i] == k]], -1) for k in range(3)], -1)
def before(q, lim, c):      # up to version 0.3: the average of the colours that still hold detail
    w = ss(.92, .99, q / lim); s = three(q, c); u = three(w, c, np.max); top = s.max(-1); o = q.copy()
    for i in range(4): a, b = (c[i] + 1) % 3, (c[i] + 2) % 3; ok = (1 - u[..., a]) + (1 - u[..., b]); e = np.where(ok > .01, top + (np.divide(s[..., a] * (1 - u[..., a]) + s[..., b] * (1 - u[..., b]), ok, out=np.zeros_like(ok), where=ok > .01) - top) * np.minimum(ok, 1), top); o[..., i] = q[..., i] + w[..., i] * (np.maximum(q[..., i], e) - q[..., i])
    return o
def flatten(q, lim, c): return np.minimum(q, lim.min())
def opposed(q, lim, c):     # as in the RAW converter darktable: average of the other colours on a cube-root scale, plus one colour offset for the whole photo
    s = np.cbrt(np.maximum(three(q, c), 0)); r = three(q / lim, c, np.max); hit = r >= .987; opp = np.stack([(s[..., (k + 1) % 3] + s[..., (k + 2) % 3]) / 2 for k in range(3)], -1); o = q.copy()
    near = np.zeros(hit.shape[:2], bool); m = hit.any(-1)
    for d in range(1, 5): 
        for a in (0, 1): near |= np.roll(m, d, a) | np.roll(m, -d, a)
    for i in range(4):
        k = c[i]; b = near & ~hit[..., k] & (r[..., k] > .2); off = (s[..., k] - opp[..., k])[b].mean() if b.any() else 0; o[..., i] = np.where(q[..., i] >= .987 * lim[i], np.maximum(q[..., i], (opp[..., k] + off) ** 3), q[..., i])
    return o
def down(a): h, w = (x + x % 2 for x in a.shape[:2]); b = np.zeros((h, w) + a.shape[2:], a.dtype); b[:a.shape[0], :a.shape[1]] = a; return b.reshape(h // 2, 2, w // 2, 2, *a.shape[2:]).sum((1, 3))
def zoom(a, h, w):          # bilinear, cell centres on cell centres
    y = np.clip((np.arange(h) + .5) * .5 - .5, 0, a.shape[0] - 1); x = np.clip((np.arange(w) + .5) * .5 - .5, 0, a.shape[1] - 1); i, j = np.minimum(y.astype(int), max(a.shape[0] - 2, 0)), np.minimum(x.astype(int), max(a.shape[1] - 2, 0)); u, v = (y - i)[:, None, None], (x - j)[None, :, None]; I, J = np.minimum(i + 1, a.shape[0] - 1), np.minimum(j + 1, a.shape[1] - 1); return (a[i][:, j] * (1 - v) + a[i][:, J] * v) * (1 - u) + (a[I][:, j] * (1 - v) + a[I][:, J] * v) * u
def tint(q, lim, c, cell=8, trust=1., low=.65, high=.95, even=.08, little=.01):          # colour of the light beside clipped areas: from pixels that are bright but not clipped, spread into the areas over ever coarser cells
    s = three(q, c); z = q / lim; r = z.max(-1); a, b = [i for i in range(4) if c[i] == 1]; g = ss(low, high, r) * (r < .97) * np.where(np.abs(z[..., a] - z[..., b]) < even, 1, little); t = np.concatenate([s / np.maximum(s.sum(-1, keepdims=True), 1e-6) * g[..., None], g[..., None]], -1); h, w = t.shape[:2]; h, w = h // cell * cell, w // cell * cell; L = [t[:h, :w].reshape(h // cell, cell, w // cell, cell, 4).sum((1, 3))]
    while max(L[-1].shape[:2]) > 1: L.append(down(L[-1]))
    k = np.full((1, 1, 3), 1 / 3)
    for l in reversed(L): u = zoom(k, *l.shape[:2]) if k.shape[:2] != l.shape[:2] else k; k = (l[..., :3] + trust * u) / (l[..., 3:] + trust)
    return k
def at(k, h, w, cell): y = np.clip((np.arange(h) + .5) / cell - .5, 0, k.shape[0] - 1.001); x = np.clip((np.arange(w) + .5) / cell - .5, 0, k.shape[1] - 1.001); i, j = y.astype(int), x.astype(int); u, v = (y - i)[:, None, None], (x - j)[None, :, None]; return (k[i][:, j] * (1 - v) + k[i][:, j + 1] * v) * (1 - u) + (k[i + 1][:, j] * (1 - v) + k[i + 1][:, j + 1] * v) * u
def follow(q, lim, c, k, a=.92, b=.99, least=.2):                  # clipped colours follow the ones that still hold detail, in the proportions k; repair.glsl is its twin
    w = ss(a, b, q / lim); s = three(q, c); u = three(w, c, np.max); f = np.maximum(k, least); low = (u * s / f).max(-1); few = 1e-3 * (k * f).sum(-1); L = np.maximum((((1 - u) * s * k).sum(-1) + few * low) / (((1 - u) * k * f).sum(-1) + few), low); o = q.copy()
    for i in range(4): o[..., i] = q[..., i] + w[..., i] * (np.maximum(q[..., i], k[..., c[i]] * L) - q[..., i])
    return o
def local(q, lim, c, **o): k = tint(q, lim, c, **o); return follow(q, lim, c, at(k, *q.shape[:2], o.get("cell", 8)))
def whole(q, lim, c): s = three(q, c); r = (q / lim).max(-1); g = ss(.65, .95, r) * (r < .97); k = (s / np.maximum(s.sum(-1, keepdims=True), 1e-6) * g[..., None]).sum((0, 1)) / g.sum(); return follow(q, lim, c, np.broadcast_to(k, s.shape))
METHODS = (("untouched", lambda q, l, c: q), ("cut all to the lowest limit", flatten), ("up to version 0.3", before), ("other colours + offset (darktable)", opposed), ("colour of the whole photo's lights", whole), ("colour of the light nearby (new)", local))
def errors(o, t, hit): o, t = np.log2(np.maximum(o[hit], 1e-4)), np.log2(np.maximum(t[hit], 1e-4)); d = o - t; return np.abs(d - d.mean(-1, keepdims=True)).mean(), np.abs(d.mean(-1)).mean()
def photos(names):
    for n in names:
        r, m = ref.load(n); v, clip = ref.linear(r, m); q = N.quads(v[:v.shape[0] // 2 * 2, :v.shape[1] // 2 * 2]); L = N.quads(clip[:v.shape[0] // 2 * 2, :v.shape[1] // 2 * 2]); good = (q < .9 * L).all(-1); c = m["cfa"]; lev = np.percentile(q[good].max(-1), 97); lim = np.array([lev * [1.5, 1.0, 1.6][k] for k in c], np.float32); z = np.minimum(q, lim); yield n.split("_")[-1], z, q, lim, c, good & (z >= lim * .999).any(-1)
def glow():
    import glow_scene as G; i = G.scene(2.0); cfa = [1, 2, 0, 1]; t = np.stack([i[y::2, x::2, cfa[2 * y + x]] for y in (0, 1) for x in (0, 1)], -1) / np.array([G.K.NEUTRAL[k] for k in cfa], np.float32); lim = np.array([1 / G.K.NEUTRAL[k] for k in cfa], np.float32); z = np.minimum(t, lim); return "glow", z, t, lim, cfa, (z >= lim * .999).any(-1)
if __name__ == "__main__":
    P = ["pixel4a", "pixel6pro", "galaxys10"] + ["../engine/build/raw_" + n for n in ("church", "lake", "sunset", "bridge") if os.path.exists(f"{ref.ROOT}/engine/build/raw_{n}/raw.u16")]; T = {}
    print("[clipped highlights] error in the damaged areas: colour (stops between channels) / brightness (stops). Lower is better"); S = list(photos(P)) + [glow()]
    print(" " * 38 + "".join(f"{s[0]:>15s}" for s in S)); print(" " * 38 + "".join(f"{100 * s[5].mean():>13.1f} %" for s in S))
    for lab, f in METHODS: e = [errors(f(z, lim, c), t, hit) for _, z, t, lim, c, hit in S]; print(f"  {lab:36s}" + "".join(f"  {a:.3f} / {b:.3f}" for a, b in e), f"   photos on average {np.mean([a for a, _ in e[:-1]]):.3f} / {np.mean([b for _, b in e[:-1]]):.3f}")
