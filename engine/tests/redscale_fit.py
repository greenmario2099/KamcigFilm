"""Redscale as a film turned around, fitted in colour and exposure to today's Redscale (which follows AaronFilm's pictures)."""
import sys, json, time; sys.argv = ["x"]
import twilight_physics as tp, numpy as np; m, tw, punch, st = tp.m, tp.tw, tp.punch, tp.st
T = tw.redscale(); L = tp.X @ T["xyz2exp"].T @ T["overlap"].T + T["fog"]; want = punch.lab(tw.srgb_to_p3(np.clip(tw.mix(T, punch.lin(tw.tone(T, np.log2(np.maximum(L, 1e-6))))), 0, 1)))
WEIGHT = np.where((want[:, 0] > 4) & (want[:, 0] < 40), 2., 1.); WEIGHT /= WEIGHT.mean()      # dark reds are what makes the look
N = ["absorb", "yellow", "blue", "filter red", "filter green", "filter blue", "contrast", "inhibit", "exposure", "speed green", "contrast red", "contrast green", "dye red", "dye green"]; V = np.array([.79, 2, .73, 0, -.41, -.28, 1.2, 1, 0, 0, 1, 1, 1, 1]); S = np.array([.2, .5, .25, .15, .15, .15, .2, .4, .5, .4, .2, .2, .2, .2]); LO = np.array([0, 0, 0, -1, -1, -1, 1.2, 0, -4, -3, .5, .5, .4, .4]); HI = np.array([2, 3, 2, 1, 1, 1, 2.2, 2, 4., 3, 2, 2, 2, 2])
def recipe(v, base=()): r = m.turned(m.copy_of(*base), *map(float, v[:3]), filtration=[float(a) for a in v[3:6]]); r["print_contrast"] = float(v[6]); r["inhibit"] = (np.array(r["inhibit"]) * v[7]).tolist(); a, b = r["layers"][:2]; b["speed"] = float(v[9]); a["contrast"], b["contrast"], a["dye"], b["dye"] = map(float, v[10:]); return r
def miss(v): f = m.build(recipe(v)); d = punch.lab(np.clip(m.develop(np.maximum(tp.X @ f["xyz2exp"].T, 1e-6) * 2. ** v[8], f), 0, 1)) - want; return float((WEIGHT * np.sqrt((d ** 2 * [1, 1.5, 1.5]).sum(-1))).mean())
if __name__ == "__main__":
    v, t = V, time.time(); e = first = miss(v)
    while time.time() - t < 75 and S[0] > .005:
        better = False
        for k in range(14):
            for d in (1, -1):
                w = v.copy(); w[k] = np.clip(w[k] + d * S[k], LO[k], HI[k]); q = miss(w)
                if q < e - 1e-4: v, e, better = w, q, True; break
        if not better: S = S / 2
    print(f"Redscale: {first:.1f} before, {e:.1f} after;", {n: round(float(a), 2) for n, a in zip(N, v)}); json.dump(dict(v=v.tolist(), miss=e), open("build/redscale.json", "w")); print("Twilight's glow per layer", tw.film()["halation"].round(3), "Redscale's", T["halation"].round(3))
