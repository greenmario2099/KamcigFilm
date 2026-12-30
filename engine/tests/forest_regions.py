"""Average colour of named spots in the forest photo, ours against AaronFilm. Usage: forest_regions.py ours.jpg [before.jpg]"""
import sys, os, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); R = os.path.join(H0, "..", ".."); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
from sheet import show; import colour as C
SPOTS = {"cyan sky, top left": (700, 60, 300, 200), "pink sky by the trunk": (1000, 560, 230, 160), "pale sky, right": (3000, 330, 260, 160), "sky between trees, right": (2550, 500, 260, 200), "red rim of the trunk": (1290, 640, 110, 220), "bark": (1500, 1300, 300, 200),
         "mushrooms, left": (1180, 1690, 300, 170), "mushrooms, centre": (1640, 1960, 320, 180), "mushrooms, shaded": (2060, 2200, 300, 160), "mushrooms, right": (2560, 1800, 300, 180), "moss": (560, 2380, 300, 220), "ivy leaves": (2900, 2560, 300, 220), "deep shade": (3300, 2700, 400, 250), "blue ground, right": (3400, 1500, 300, 200), "leaves on the ground, left": (60, 1960, 260, 180)}
def lab(im, b): x, y, w, h = b; a = np.asarray(im.crop((x, y, x + w, y + h))).astype(np.float32) / 255; return C.lab(a.mean((0, 1))[None], False)[0]
if __name__ == "__main__":
    A = show(f"{R}/testdata/aaronfilm/pixel4a.jpg"); P = [show(p) for p in sys.argv[1:]]; print("spot                          AaronFilm L* a* b*      " + "   ".join(f"{n:>24}" for n in ["ours now", "ours before"][:len(P)])); D = []
    for n, b in SPOTS.items(): a = lab(A, b); q = [lab(p, b) for p in P]; D.append([np.linalg.norm(a - v) for v in q]); print(f"{n:28}", "%6.1f %6.1f %6.1f   " % tuple(a), "   ".join("%6.1f %6.1f %6.1f (%4.1f)" % (*v, d) for v, d in zip(q, D[-1])))
    print("average difference", np.mean(D, 0).round(1), " largest", np.max(D, 0).round(1))
