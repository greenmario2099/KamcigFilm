"""Does the interference formula explain the colours in the video that inspired the filters? Sky colours of one scene, read off without and with the CD
case in front of the lens (Posy, "Strange Filters", 4:57 and 5:08). Only these numbers are kept, no pictures. The plastic's delay has to change smoothly
along each row; without that rule nearly any colour could be explained."""
import sys, os, json, numpy as np
H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [os.path.join(H0, "..", "film")]
import spectral as sp
D = json.load(open(os.path.join(H0, "filter_video.json"))); M709 = np.array([[3.2406, -1.5372, -.4986], [-.9689, 1.8758, .0415], [.0557, -.2040, 1.0570]]); A = sp.cmf(); G = np.arange(0, 2401, 10.); K = np.linspace(0, 10, 101)[:, None, None]
lin = lambda v: np.where(v / 255 <= .04045, v / 255 / 12.92, ((v / 255 + .055) / 1.055) ** 2.4); enc = lambda l: 255 * np.where(l <= .0031308, 12.92 * l, 1.055 * np.clip(l, 0, None) ** (1 / 2.4) - .055)
def score(light=6500, uneven=0.0, rule=True, formula=True):
    """uneven: how much more the plastic delays blue than red"""
    L = sp.planck(light); s = np.sin(np.pi * G[:, None] * (1 + uneven * ((550 / sp.WL[None]) ** 2 - 1)) / sp.WL[None]) ** 2; S = ((s * L)[:, :, None] * A[None]).sum(1) @ M709.T / ((L[:, None] * A).sum(0) @ M709.T); S = S if formula else S.mean(1, keepdims=True) + 0 * S; miss, paths = [], {}
    for row in D["rows"]:
        a, b, at = np.array(row["with"], float), lin(np.array(row["without"], float)), row["at"]; C = np.array([((enc(np.clip(b[i] * (1 + K * S[None]), 0, 1)) - a[i]) ** 2).mean(-1).min(0) for i in range(len(at))]); n, g = C.shape
        if not rule: miss += np.sqrt(C.min(1)).tolist(); continue
        T, B = C.copy(), np.zeros((n, g), int)
        for t in range(1, n):
            r = 9 * (at[t] - at[t - 1]); q = np.full((2 * r + 1, g), np.inf)
            for o in range(-r, r + 1): z = np.arange(g) + o; ok = (z >= 0) & (z < g); q[o + r, ok] = T[t - 1, z[ok]] + .02 * o * o
            j = q.argmin(0); B[t] = np.arange(g) + j - r; T[t] = C[t] + q.min(0)
        p = [int(T[-1].argmin())]
        for t in range(n - 1, 0, -1): p.append(int(B[t, p[-1]]))
        p = p[::-1]; miss += [np.sqrt(C[t, p[t]]) for t in range(n)]; paths[row["y"]] = [int(G[x]) for x in p]
    return np.array(miss), paths
if __name__ == "__main__":
    e, p = score(); say = lambda n, e: print("%-58s typical miss %5.1f of 255 steps, nine tenths below %5.1f, worst %5.1f" % (n, np.median(e), np.percentile(e, 90), e.max())); print("%d places in the sky" % len(e))
    say("formula, delay changes smoothly", e); say("formula, delay free at every place", score(rule=False)[0]); say("plastic delays blue 5 % more than red", score(uneven=.05)[0]); say("plastic delays blue 15 % more than red", score(uneven=.15)[0]); say("no rainbow, only brighter or darker", score(formula=False)[0])
    for y, q in p.items(): print("delay in nm from left to right, %d%% down the picture:" % round(100 * y / 36), *q)
