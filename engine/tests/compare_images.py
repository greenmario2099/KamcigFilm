"""Prepares the pictures for the comparison page: whole photos, 100 % crops, film stocks and chart details.
Ours keep their Display P3 profile, AaronFilm's keep sRGB, so any browser shows both correctly."""
import io, os, sys, subprocess, numpy as np
from PIL import Image, ImageOps, ImageCms
H0 = os.path.dirname(os.path.abspath(__file__)); R = os.path.abspath(os.path.join(H0, "..", "..")); sys.path[:0] = [os.path.join(R, "engine", "film")]
OUT = os.path.join(R, "results", "compare"); IMG = os.path.join(OUT, "img"); os.makedirs(IMG, exist_ok=True); P3 = open(os.path.join(R, "engine", "assets", "p3.icc"), "rb").read()
PHOTOS = ("galaxys10", "pixel4a", "pixel6pro")
def load(kind, n):
    p = f"{OUT}/full/{n}_{kind}.jpg" if kind != "aaron" else f"{R}/testdata/aaronfilm/{n}.jpg"; im = Image.open(p); icc = im.info.get("icc_profile"); return ImageOps.exif_transpose(im).convert("RGB"), icc
def save(im, icc, name, q): im.save(f"{IMG}/{name}.jpg", quality=q, subsampling=0, icc_profile=icc, optimize=True, progressive=True); return os.path.getsize(f"{IMG}/{name}.jpg") // 1024
def plain(n):
    """the RAW photo without any film: neutral colour, simple tone curve"""
    import reference as ref; r, m = ref.load(n); v, clip = ref.linear(r, m); M, _ = ref.camera_to_xyz(m); c = m["cfa"]; h, w = v.shape[0] // 2 * 2, v.shape[1] // 2 * 2; q = np.zeros((h // 2, w // 2, 3), np.float32); k = np.zeros(3)
    for i in range(4): q[..., c[i]] += np.minimum(v[i // 2:h:2, i % 2:w:2], 1); k[c[i]] += 1
    X = (q / k) @ M.T.astype(np.float32); Y = np.log2(np.maximum(X[::8, ::8, 1], 2 ** -12)); lo, hi = np.percentile(Y, [1, 99]); g = .18 * 4 ** np.clip((2 * Y.mean() - lo - hi) / (hi - lo), -1, 1) / 2 ** Y.mean()
    BR = np.array([[.8951, .2664, -.1614], [-.7502, 1.7135, .0367], [.0389, -.0685, 1.0296]]); A = np.linalg.inv(BR) @ np.diag((BR @ [.95047, 1, 1.08883]) / (BR @ [.9642, 1, .8251])) @ BR; import stock as st; L = np.maximum(X @ (st.P3 @ A).T.astype(np.float32), 0) * g
    L = 1.18 * L * (1 + L / 16) / (1 + L); a = (st.encode(np.clip(L, 0, 1)) * 255 + .5).astype(np.uint8); return np.rot90(a, {6: 3, 8: 1, 3: 2}.get(m["orient"], 0))
# name, photo, x, y in the upright full-size picture; every crop is 840 x 560 real pixels
CROPS = (("sky", "pixel4a", 200, 60), ("rim", "pixel4a", 760, 260), ("bark", "pixel4a", 1700, 1450), ("branches", "pixel4a", 2760, 200), ("leaves", "pixel4a", 2380, 2440), ("glass", "galaxys10", 1150, 1300), ("sieve", "galaxys10", 1150, 2600), ("lamp", "chart", 3225, 1190), ("rings", "chart", 2460, 1200))
STOCKS = "twilight640 night500 inverse500 mono400 redscale cine500 day250 day50 portra160 portra400 portra800 gold200 ektar100 fuji200 fuji400h".split()
if __name__ == "__main__":
    full = {}
    for n in PHOTOS:
        for k in ("ours", "before", "aaron"):
            im, icc = load(k, n); full[n, k] = (im, icc); s = 1800 / max(im.size); print(n, k, save(im.resize((round(im.width * s), round(im.height * s)), Image.LANCZOS), icc, f"{n}_{k}", 86), "KB")
        a = Image.fromarray(plain(n)); s = 1800 / max(a.size); print(n, "plain", save(a.resize((round(a.width * s), round(a.height * s)), Image.LANCZOS), P3, f"{n}_plain", 88), "KB")
    for k in ("ours", "aaron"): full["chart", k] = load(k, "chart")
    for name, n, x, y in CROPS:
        for k in ("ours", "aaron"):
            if (n, k) in full: im, icc = full[n, k]; save(im.crop((x, y, x + 840, y + 560)), icc, f"z_{name}_{k}", 92)
    for n in ("pixel4a", "galaxys10"):
        for s_ in STOCKS: im = Image.open(f"{OUT}/stocks/{n}_{s_}.jpg"); icc = im.info["icc_profile"]; im = ImageOps.exif_transpose(im).convert("RGB"); s = 1200 / max(im.size); save(im.resize((round(im.width * s), round(im.height * s)), Image.LANCZOS), icc, f"s_{n}_{s_}", 84)
    for x in os.listdir(IMG):                                    # a blank or broken render must never reach the page
        d = np.asarray(Image.open(f"{IMG}/{x}").convert("L").resize((64, 64))); assert d.max() - d.min() > 25, f"{x} looks blank"
    f = os.listdir(IMG); print(len(f), "pictures,", sum(os.path.getsize(f"{IMG}/{x}") for x in f) // 2 ** 20, "MB")
