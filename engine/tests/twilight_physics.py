"""How near does a real film (layers, dyes, printing, nothing else) come to the curves fitted to AaronFilm's Twilight? Colours of the ColorChecker and greys at several exposures."""
import os, sys, time, json, numpy as np
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "film")); import maker as m, stock as st, spectral as sp, twilight as tw, punch
T = tw.film(); C = sp.lab2xyz(sp.CHECKER) / .18; X = np.concatenate([C * 2. ** s for s in (-4, -2.5, -1, 0, 1.5)]); L = X @ T["xyz2exp"].T @ T["overlap"].T * (1 + T["halation"]) + T["fog"] * (1 + T["halation"])
want = punch.lab(tw.srgb_to_p3(np.clip(tw.mix(T, punch.lin(tw.tone(T, np.log2(np.maximum(L / (1 + T["halation"]), 1e-6))))), 0, 1)))
NAME = [f"{k}{i}" for k in ("speed", "contrast", "dye", "dye_shift", "shift") for i in range(3)] + ["print green", "print blue", "print contrast", "inhibit", "exposure"]
START = np.array([0.] * 3 + [1.] * 3 + [1.] * 3 + [0.] * 6 + [0, 0, 1, 1, 0]); STEP = np.array([.5] * 3 + [.2] * 3 + [.2] * 3 + [12.] * 3 + [12.] * 3 + [.12, .12, .15, .4, .5]); LOW = np.array([-4.] * 3 + [.4] * 3 + [.3] * 3 + [-60.] * 6 + [-.8, -.8, .5, -1, -3]); HIGH = np.array([4.] * 3 + [2.5] * 3 + [2.5] * 3 + [60.] * 6 + [.8, .8, 1.8, 3, 3])
def recipe(v, base):
    r = m.copy_of(*base)
    for i, l in enumerate(r["layers"]): l["speed"], l["contrast"], l["dye"], l["dye_shift"], l["shift"] = (float(v[3 * k + i]) for k in range(5))
    r["neutral"] = True; r["tint"] = (0, float(v[15]), float(v[16])); r["print_contrast"] = float(v[17]); r["inhibit"] = (np.array(r["inhibit"]) * v[18]).tolist(); return r
def miss(v, base):
    try: f = m.build(recipe(v, base)); d = punch.lab(np.clip(m.develop(np.maximum(X @ f["xyz2exp"].T, 1e-6) * 2. ** v[19], f), 0, 1)) - want; return float(np.sqrt((d ** 2).sum(-1)).mean())
    except Exception: return 1e9
if __name__ == "__main__":
    base = {"500T": ("kodak_vision3_500t", "kodak_2383", 3200), "Portra": ("kodak_portra_800", "kodak_portra_endura", 5500)}[sys.argv[1]]; v, step, t = START.copy(), STEP.copy(), time.time(); e = first = miss(v, base)
    while time.time() - t < 75 and step[0] > .01:
        better = False
        for k in range(len(v)):
            for d in (1, -1):
                w = v.copy(); w[k] = np.clip(w[k] + d * step[k], LOW[k], HIGH[k]); q = miss(w, base)
                if q < e - 1e-4: v, e, better = w, q, True; break
        if not better: step /= 2
    print(f"{sys.argv[1]}: colour distance {first:.1f} before, {e:.1f} after ({time.time() - t:.0f} s, last step {step[0]:.2f});", {n: round(float(a), 2) for n, a in zip(NAME, v)}); json.dump(dict(base=base, v=v.tolist(), miss=e), open(f"build/twilight_{sys.argv[1]}.json", "w"))
