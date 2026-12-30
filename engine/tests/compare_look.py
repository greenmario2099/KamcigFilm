"""How close is a developed photo to AaronFilm's version of the same RAW file? Colour difference on small areas, so grain does not count,
plus a side-by-side picture. Usage: compare_look.py OUT folder/prefix photo...   (files <prefix><photo>.jpg)"""
import sys, os, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); R = os.path.join(H0, "..", ".."); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
from sheet import show; import colour as C, align
from PIL import Image
def areas(im, s): a = np.asarray(im).astype(np.float32) / 255; return align.blocks(a, s)
if __name__ == "__main__":
    np.set_printoptions(precision=1, suppress=True, linewidth=170); rows = []
    for n in sys.argv[3:]:
        o, a = show(f"{sys.argv[2]}{n}.jpg"), show(f"{R}/testdata/aaronfilm/{n}.jpg"); 
        for s in (8, 64): x, y = (C.lab(areas(i, s), False) for i in (o, a)); H, W = min(x.shape[0], y.shape[0]), min(x.shape[1], y.shape[1]); x, y = x[:H, :W], y[:H, :W]; e = np.linalg.norm(x - y, axis=-1); print(f"{n:10} {s}x{s} pixels: colour difference median {np.median(e):.2f}, 90% below {np.percentile(e, 90):.1f} | average shift L a b", (x - y).mean((0, 1)))
        w = 760; h = round(o.height * w / o.width); q = np.concatenate([np.asarray(i.resize((w, h), Image.LANCZOS)) for i in (o, a)], 1); rows.append(q)
    Image.fromarray(np.concatenate(rows, 0)).save(sys.argv[1], quality=92)
