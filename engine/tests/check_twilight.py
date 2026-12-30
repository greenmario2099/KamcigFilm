"""Does the engine do what the fitted film says? Its photos against the exact calculation of tests/fit_match.py, on 64x64 pixel areas so that
grain averages out. Areas with fine contrast are left out: there the order of averaging matters. Usage: check_twilight.py folder/prefix photo...
Until version 0.7 the engine used exactly that fitted film (0.2 to 0.8 units off). Since 0.8 Twilight is made of physical properties (film/physical.py) and comes to 1.7 to 3.4; fails above 4."""
import sys, os, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import fit_match as F, align, colour as C, reference as ref
from sheet import show; from PIL import Image
if __name__ == "__main__":
    p = np.load(f"{ref.ROOT}/engine/film/twilight.npz")["p"]; bad = len(sys.argv) < 3
    for n in sys.argv[2:]:
        X, B, T, s = F.pairs(n); m = np.clip(F.tone(p, F.light(p, X, B)), 0, 1); im = np.asarray(show(f"{sys.argv[1]}{n}.jpg")); im = np.rot90(im) if im.shape[0] > im.shape[1] else im; o = align.blocks(im.astype(np.float32) / 255, 8)[:m.shape[0], :m.shape[1]]
        H, W = (x // 8 * 8 for x in s.shape); q = lambda v: v[:H, :W].reshape(H // 8, 8, W // 8, 8, -1).mean((1, 3)); ok = q((s < .3)[..., None].astype(float))[..., 0] > .9; a, b, t = (C.lab(q(v), False)[ok] for v in (o, m, T)); e = np.linalg.norm(a - b, axis=1); print(f"[{n}] engine against the exact film: median {np.median(e):.2f}, 95% below {np.percentile(e, 95):.2f}, average shift {(a - b).mean(0).round(2)} ({ok.sum()} areas) | against AaronFilm: median {np.median(np.linalg.norm(a - t, axis=1)):.2f}"); bad |= np.median(e) > 4
    sys.exit("FAILED: too far from the exact film, or no photos given" if bad else 0)
