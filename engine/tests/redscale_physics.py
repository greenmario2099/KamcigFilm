"""Does redscale come out of the physics of a film turned around? Greys are compared with those measured in AaronFilm's pictures (GREYS in film/twilight.py): for every red value, green and blue."""
import os, sys, itertools, numpy as np
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "film")); import maker as m, stock as st, spectral as sp, twilight as tw, punch
G = tw.GREYS * 255; P2S = np.linalg.inv(st.P3 @ tw.SRGB)
def path(r):
    f = m.build(r); x = np.linspace(-7, 7, 141); E = np.maximum(sp.D50 @ f["xyz2exp"].T, 1e-6) * 2. ** x[:, None]; c = 255 * st.encode(np.clip(punch.lin(m.develop(E, f)) @ P2S.T, 0, 1)); return x, c
def miss(r):
    x, c = path(r); red = np.maximum.accumulate(c[:, 0]) + 1e-6 * np.arange(len(c)); q = np.stack([np.interp(G[:, 0], red, c[:, k]) for k in (1, 2)], 1); short = max(0, G[-1, 0] - 8 - c[:, 0].max()); return np.sqrt(np.mean((q - G[:, 1:]) ** 2)) + short, q
if __name__ == "__main__":
    np.set_printoptions(precision=0, suppress=True, linewidth=170)
    BASE = {"Portra 400": ("kodak_portra_400", "kodak_portra_endura", 5500), "Gold 200": ("kodak_gold_200", "kodak_portra_endura", 5500), "Fuji C200": ("fujifilm_c200", "fujifilm_crystal_archive_typeii", 5500), "Cinema 500T": ("kodak_vision3_500t", "kodak_2383", 5500)}
    LOW = np.array([0, 0, 0, -.5, -.5]); HIGH = np.array([1.5, 3, 1.5, .5, .5])      # absorb, yellow, blue, print filter green and blue (log exposure of the paper)
    make = lambda b, v: m.turned(m.copy_of(*b), *v[:3], filtration=(0, v[3], v[4]))
    pick = sys.argv[1:] or list(BASE)
    for n in pick:
        b = BASE[n]; v = np.array([.2, 1., .5, 0, 0]); step = np.array([.2, .5, .25, .15, .15]); e = miss(make(b, v))[0]
        while step[0] > .01:      # try each number up and down, then smaller steps
            better = False
            for k in range(5):
                for d in (1, -1):
                    w = v.copy(); w[k] = np.clip(w[k] + d * step[k], LOW[k], HIGH[k]); q = miss(make(b, w))[0]
                    if q < e - 1e-3: v, e, better = w, q, True
            if not better: step /= 2
        q = miss(make(b, v))[1]; print(f"{n:12s} off by {e:.1f} of 255; absorb {v[0]:.2f}, yellow {v[1]:.2f}, blue {v[2]:.2f}, print filter green {v[3]:+.3f} blue {v[4]:+.3f}\n  red   {G[::3, 0]}\n  green {G[::3, 1]} measured\n        {q[::3, 0]} physics\n  blue  {G[::3, 2]} measured\n        {q[::3, 1]} physics", flush=True)
