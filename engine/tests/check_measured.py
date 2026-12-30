"""Do the films, once built, really have the published grain and sharpness?"""
import os, sys, numpy as np; sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "film")); import maker as m, measured as me, stock as st, build_assets as b
bad = 0
for file, name, prof, paper, light, grain, hal, special in b.STOCKS:
    if file not in me.GRAIN and file != "mono400": continue
    r = me.film(file, prof, paper, light, hal, special); f = m.build(r); n = min(f["n"], 3); g = me.GRAIN.get(file) or [r["layers"][0]["grain"]]; e = max(abs(np.interp(d, f["before"][:, i], f["sigma"][:, i]) / np.interp(d, *g[i]) - 1) for i in range(n) for d in (.3, .6, 1.))
    q = np.array(me.F); t = []
    for i in range(n):      # sharpness: scatter times the edge effect of the inhibitor
        l = r["layers"][i]; S = (1 - l["tail_share"]) * np.exp(-2 * np.pi ** 2 * (l["core"] / 1e3) ** 2 * q ** 2) + l["tail_share"] / (1 + (2 * np.pi * l["tail"] / 1e3 * q) ** 2) ** 1.5; K = np.array(r["inhibit"]); s = K.T @ np.gradient(f["D"], m.GRID, axis=0)[st.NT // 2]; G = np.exp(-2 * np.pi ** 2 * (r["inhibit_um"] / 1e3) ** 2 * q ** 2); w = np.array(me.MTF[file]["rgb"[i] if n == 3 else "g"]); t.append(np.abs(S * (1 - G * s[i]) / (1 - s[i]) - w / w[0])[:9].max())
    bad |= e > .03; print(f"{name:14s} grain off by {100 * e:.1f} %, value at density 1: {me.value(g) if n == 3 else 1000 * np.interp(1, *g[0]):.1f}; sharpness off by at most {max(t):.2f} (of 1) up to 60 lines/mm")
print("FAILED" if bad else "ok"); sys.exit(int(bad))
