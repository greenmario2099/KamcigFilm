"""A copy of a built-in film, calculated as a free recipe, must look like the built-in one; and how few wavelengths are enough for the graphics chip."""
import os, sys, numpy as np
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "film")); import maker as m, stock as st, spectral as sp, build_assets as b
rng = np.random.default_rng(1); X = np.r_[sp.lab2xyz(sp.CHECKER) / .18, rng.uniform(.02, 5, (400, 1)) * np.ones(3) * sp.D50]; X = np.concatenate([X * 2. ** s for s in (-4, -2, 0, 2)]); bad = 0
for file, name, profile, paper, light, grain, hal, special in b.STOCKS:
    if special: continue
    s, _, _ = b.make(profile, paper, light, ""); E = np.maximum(X @ s["xyz2exp"].T, 1e-5); e = np.log10(E); D = np.stack([np.interp(e[:, c], s["logE"], s["D"][:, c]) for c in range(3)], 1); y = e - D @ st.COUPLER
    old = st.encode(st.soft_gamut(s["look"](np.stack([np.interp(y[:, c], s["logE"], s["before"][:, c] @ s["amps"][c]) for c in range(3)], 1)))); f = m.build(m.copy_of(profile, paper, light, 400, grain, hal)); new = m.develop(np.maximum(X @ f["xyz2exp"].T, 1e-5), f); w = 255 * np.abs(new - old).max(); bad |= w > .5; print(f"{name:16s} copy against the built-in film: at most {w:.3f} of 255")
import samples
for n, r in samples.films():      # densities as photos have them: layers mostly see similar light
    f = m.build(r); d = rng.uniform(-2.5, 1.5, (3000, 1)) + rng.normal(0, .35, (3000, f["n"])); d = np.stack([np.interp(d[:, i], m.GRID, f["before"][:, i]) for i in range(f["n"])], 1); full = f["screen"](f["paper_at"](d)); w, y = m.few(f)
    v = 255 * np.abs(f["screen"](m.few_at(f, d, w, y)) - full); bad |= v.max() > 2; print(f"{n}: {len(w)} groups of wavelengths, at most {v.max():.2f} of 255 off")
print("FAILED" if bad else "ok"); sys.exit(int(bad))
