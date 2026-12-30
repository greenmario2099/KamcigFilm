"""Do the quick small versions look like the finished photo seen from further away? Colour difference on 64x64 sensor pixel areas, and grain.
Usage: check_preview.py folder photo...   with files <photo>_1.jpg (full quality), _2, _4 and _8.
Fails if areas are typically more than 1.5 units off or the texture more than 30 % stronger or 10 % weaker; it has been 0.7 to 1.2 and 1.11 to 1.20."""
import sys, os, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
from sheet import show; import colour as C, align
if __name__ == "__main__":
    bad = len(sys.argv) < 3
    for n in sys.argv[2:]:
        im = {b: np.asarray(show(f"{sys.argv[1]}/{n}_{b}.jpg")).astype(np.float32) / 255 for b in (1, 2, 4, 8)}; L = {b: C.lab(align.blocks(im[b], 64 // b), False) for b in im}
        for b in (2, 4, 8):
            H, W = min(L[1].shape[0], L[b].shape[0]), min(L[1].shape[1], L[b].shape[1]); d = L[b][:H, :W] - L[1][:H, :W]; e = np.linalg.norm(d, axis=-1); g = [C.lab(align.blocks(im[k], b // k) if b // k > 1 else im[k], False)[..., 0] for k in (1, b)]; hp = [(v[1:-1, 1:-1] - (v[:-2, 1:-1] + v[2:, 1:-1] + v[1:-1, :-2] + v[1:-1, 2:]) / 4) for v in g]; H, W = min(hp[0].shape[0], hp[1].shape[0]), min(hp[0].shape[1], hp[1].shape[1]); t = np.median(np.abs(hp[1])) / np.median(np.abs(hp[0])); bad |= np.median(e) > 1.5 or not .9 < t < 1.3; print(f"{n} 1/{b} size: colour difference median {np.median(e):.2f}, 95% below {np.percentile(e, 95):.2f}, average shift L a b {d.mean((0, 1)).round(2)} | fine texture {t:.2f} times that of the finished photo shrunk")
    sys.exit("FAILED: the small versions look different, or no photos given" if bad else 0)
