"""What does the grain look like? Strength of brightness and colour grain at several viewing sizes, and its contrast across tones.
Usage: grain_look.py picture.jpg [more.jpg]"""
import sys, os, numpy as np; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import measure as M, colour as C
from PIL import Image
def wide(p): return len(Image.open(p).info.get("icc_profile", b"")) == 456 and b"D\0i\0s\0p\0l\0a\0y\0" in Image.open(p).info["icc_profile"]
def flat(q):
    """remove slow gradients so only grain is left"""
    y, x = np.mgrid[-1:1:q.shape[0] * 1j, -1:1:q.shape[1] * 1j]; B = np.stack([np.ones_like(x), x, y, x * x, y * y, x * y], -1).reshape(-1, 6); return q - (B @ np.linalg.lstsq(B, q.reshape(-1, q.shape[2]), rcond=None)[0]).reshape(q.shape)
def scales(p, S=(1, 2, 4, 8)):
    """standard deviation of L, a, b after averaging SxS pixels, which is what a smaller viewing size does"""
    out = []
    for s in S: h, w = (n // s * s for n in p.shape[:2]); q = p[:h, :w].reshape(h // s, s, w // s, s, 3).mean((1, 3)); out.append(flat(q).std((0, 1)))
    return np.array(out)
def table(path):
    a = M.load(path); w = wide(path) or "ours" in path; return {i: (C.lab(M.patch(a, f"grey{i}").mean((0, 1))[None], w)[0], scales(C.lab(M.patch(a, f"grey{i}"), w))) for i in range(0, 12)}
if __name__ == "__main__":
    np.set_printoptions(precision=2, suppress=True, linewidth=170); T = {p: table(p) for p in sys.argv[1:]}
    print("grey step (stops from middle) | per picture: L*, then grain in L at 1/2/4/8 pixels, then colour grain (a,b combined) at 1/2/4/8")
    for i in range(0, 12): print(f"{2.5 - .5 * i:+.1f}", "  |  ".join(f"{T[p][i][0][0]:5.1f}  L {T[p][i][1][:, 0].round(2)}  C {np.hypot(T[p][i][1][:, 1], T[p][i][1][:, 2]).round(2)}" for p in T))
