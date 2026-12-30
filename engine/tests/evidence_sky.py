"""Sky finder against simpler ways, on the same cells of all outlined photos."""
import sys, os, numpy as np
from collections import deque
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from sky_eval import *
def blue(c): return (c[..., 2] - c[..., 0]) / (c[..., 2] + c[..., 0] + 1e-4)
def share(c, k): cb, kb = c.mean(-1), k.mean(-1); kc = k - kb[..., None]; e = .0025 * kb * kb; return np.clip((((c - cb[..., None]) * kc).sum(-1) + e * np.minimum(cb / kb, 1)) / ((kc * kc).sum(-1) + e), 0, 1)
def top_first(c, turn): return {6: c.transpose(1, 0, 2), 8: c[:, ::-1].transpose(1, 0, 2), 3: c[::-1, ::-1]}.get(turn, c)
def back(a, turn): return {6: a.T, 8: a.T[:, ::-1], 3: a[::-1, ::-1]}.get(turn, a)
def threshold(c, turn, t=.2): return (blue(c) > t) * .6                                                  # every blue cell is sky
def threshold_bright(c, turn, t=.2): Y = c.mean(-1); return ((blue(c) > t) & (Y > .4 * np.percentile(Y, 90))) * .6      # ... if it is also bright
def one_colour(c, turn): q = top_first(c, turn); a = q[:max(1, q.shape[0] // 4)]; b = blue(a); k = np.median(a[b >= np.percentile(b, 70)], 0); s = share(c, np.broadcast_to(k, c.shape)); return s * smooth(.2, .65, s) * .6 * smooth(.08, .27, blue(k))      # share of the colour at the top, no search for connected areas
def spread(c, turn, t=.2):
    """from the upper edge as long as neighbours differ little (flood fill), as many photo editors do"""
    q = top_first(c, turn); L = np.log2(q.mean(-1) + 1e-4); B = blue(q); h, w = L.shape; on = np.zeros((h, w), bool); todo = deque((0, x) for x in range(w) if B[0, x] > .08); [on.__setitem__(p, True) for p in todo]
    while todo:
        y, x = todo.popleft()
        for v, u in ((y - 1, x), (y + 1, x), (y, x - 1), (y, x + 1)):
            if 0 <= v < h and 0 <= u < w and not on[v, u] and abs(L[v, u] - L[y, x]) < t and B[v, u] > -.08: on[v, u] = True; todo.append((v, u))
    return back(on * (B > .08) * .6, turn)
WAYS = [("every blue cell, limit 0.12", lambda c, t: threshold(c, t, .12)), ("every blue cell, limit 0.2", threshold), ("every blue cell, limit 0.3", lambda c, t: threshold(c, t, .3)), ("blue and bright, limit 0.2", threshold_bright), ("colour at the top, no areas", one_colour), ("flood from the top, step 0.1", lambda c, t: spread(c, t, .1)), ("flood from the top, step 0.2", spread), ("flood from the top, step 0.3", lambda c, t: spread(c, t, .3))]
if __name__ == "__main__":
    with ThreadPoolExecutor(3) as ex: D = dict(zip(PHOTOS, ex.map(cells, PHOTOS)))
    print("%-30s %-28s %-34s %s" % ("", "sky found, worst photo", "wrongly coloured, worst photo", "average of all wrong areas"))
    for name, way in WAYS + [("ours", None)]:
        r = {n: judge(n, ours(c, m) if way is None else way(c[..., :3].astype(float), int(t.rsplit(" ", 1)[1]))) for n, (c, m, t) in D.items()}; s = {n: v[1] for n, v in r.items() if not np.isnan(v[1])}; w = {n: v[2] for n, v in r.items()}; a, b = min(s, key=s.get), max(w, key=w.get)
        print("%-30s %3.0f %% (%s)%s %5.2f %% (%s)%s %5.2f %%" % (name, 100 * s[a], a, " " * (21 - len(a)), 100 * w[b], b, " " * (24 - len(b)), 100 * np.mean(list(w.values()))))
