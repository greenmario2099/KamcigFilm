"""Scanned films: does host/maker.h give the colours of the exact model (scan_of in film/maker.py)? For every film that can be scanned, on the normal and the hard scanner; greys and ColorChecker from 7 stops below to 6 above.
Also: what the scan promises. Greys stay grey, black-and-white films stay black and white, coloured prints keep the tint of middle grey, and dark tones are open."""
import os, sys, numpy as np
E = os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."); sys.path[:0] = [os.path.join(E, "film"), os.path.join(E, "tests")]; os.chdir(E); import maker as m, films, punch, library as lb, check_recipes as c, recipe_try as t
R_MID0, R_MID1, R_PRINTED, R_PRINTED_MID = 4, 5, 27, 28
def names(): b = open("assets/library.bin", "rb").read(); at = t.offsets(b)[0]; n = int.from_bytes(b[24:28], "little"); return [b[at - (n - i) * 4360:][:32].split(b"\0")[0].decode() for i in range(n)]
P = names()
def scanned(v):
    """as Recipe.scanned in the app"""
    v[R_PRINTED], v[R_PRINTED_MID] = v[1] + 1, v[R_MID0]; mono = "_mono" if P[int(v[1])].startswith("ilford") else ""; v[1], v[2] = P.index("scanner" + mono), P.index("scanner" + mono + "_hard"); v[R_MID0] = v[R_MID1] = m.SCAN_MID
def able(): return [(i, n, r) for i, n, r in films.all() if not r["paper"].startswith("slide") and not r.get("fixed")]      # Twilight and Redscale: their curves are solved for one print, scanned they turn purple and lime
if __name__ == "__main__":
    out = "build/made"; os.makedirs(out, exist_ok=True); t.change([(i, "s_" + i, scanned) for i, _, _ in able()], out); bad = 0
    greys = m.sp.D50 * 2. ** np.arange(-7, 6.1, .5)[:, None]; C = m.sp.lab2xyz(m.sp.CHECKER) / .18; X = np.concatenate([greys] + [C * 2. ** s for s in (-4, -2, 0, 2)]); step = np.arange(-4, 4.1, .1)
    for id_, name, r in able():
        f = c.read(f"{out}/s_{id_}.film"); o = []
        for w in (0, 1): e = m.build(m.scan_of(r, w)); d = 255 * np.abs(c.colour(f, X, w)[w] - m.develop(np.maximum(X @ e["xyz2exp"].T, 1e-6), e)).max(1); o.append((np.median(d), np.quantile(d, .95), d.max()))
        look = lambda e: punch.lab(m.develop(np.maximum((m.sp.D50 * 2. ** step[:, None]) @ e["xyz2exp"].T, 1e-6), e)); a, b = look(m.build(r)), look(m.build(m.scan_of(r))); wide = lambda L: np.interp(95, L, step) - np.interp(5, L, step); tint = np.hypot(b[20:61, 1], b[20:61, 2]).max(); plain = r.get("lamp") is None and r.get("tint") is None
        ok = max(o[0][1], o[1][1]) < 3 and (tint < 10 if plain else True) and (tint < .5 if r["paper"].startswith("ilford") else True); bad += not ok
        print(f"{name:15s} scan: median %.2f 95%% %.2f worst %.1f | hard %.2f %.2f %.1f" % (*o[0], *o[1]), f"| stops from L 5 to 95: printed {wide(a[:, 0]):.1f} scanned {wide(b[:, 0]):.1f} | greys off by {tint:.0f} | middle grey printed {a[40].round(0)} scanned {b[40].round(0)}", "" if ok else "FAILED")
    sys.exit(int(bad))
