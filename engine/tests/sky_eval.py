"""How well does the sky finder tell sky from land? Runs skytest on all outlined photos and judges cell by cell."""
import sys, os, subprocess, numpy as np
from concurrent.futures import ThreadPoolExecutor
from PIL import Image, ImageDraw
H0 = os.path.dirname(os.path.abspath(__file__)); R = os.path.join(H0, ".."); sys.path.insert(0, H0); from sky_outlines import PHOTOS
def smooth(a, b, x): t = np.clip((x - a) / (b - a), 0, 1); return t * t * (3 - 2 * t)
def cells(name, where=0):
    os.makedirs(os.path.join(R, "build", "filt", "sky"), exist_ok=True); out = f"build/filt/sky/{name.replace(' ', '')}_{where}.bin"; r = subprocess.run([os.path.join(R, "build", "skytest.exe"), "assets", PHOTOS[name][0], out, str(where)], cwd=R, env=dict(os.environ, PATH=r"C:\cygwin\bin;" + os.environ["PATH"]), capture_output=True, text=True)
    if r.returncode: raise SystemExit(name + ": " + r.stdout + r.stderr)
    b = open(os.path.join(R, out), "rb").read(); w, h = np.frombuffer(b, np.int32, 2); a = np.frombuffer(b, np.float32, offset=8); return a[:w * h * 4].reshape(h, w, 4), a[w * h * 4:].reshape(h, w, 12), r.stdout.strip()
def area(polys, w, h):
    i = Image.new("L", (w * 8, h * 8)); d = ImageDraw.Draw(i)
    for p in polys: d.polygon([(x * w * 8 / 100, y * h * 8 / 100) for x, y in p], fill=1)
    return np.asarray(i).reshape(h, 8, w, 8).mean((1, 3)) > .9
def ours(c, m): s = m[..., 7]; return s * smooth(.2, .65, s) * m[..., 3]                    # polarised share of the light in each cell
def judge(name, e): h, w = e.shape; s, l = (area(PHOTOS[name][k], w, h) for k in (1, 2)); return (e[s].mean() if s.any() else np.nan), (e[s] > .1).mean() if s.any() else np.nan, (e[l] > .1).sum() / e.size
def picture(names, D, out, w=600, cols=3):
    """the cells in colour, with the coloured part in red"""
    ims = []
    for n in names:
        c, m, _ = D[n]; e = ours(c, m)[..., None]; g = np.clip(c[..., :3] / np.percentile(c[..., :3], 99), 0, 1) ** (1 / 2.2); g = g * (1 - .8 * np.clip(e / .5, 0, 1)) + np.array([1, 0, 0]) * .8 * np.clip(e / .5, 0, 1); i = Image.fromarray((g * 255).astype(np.uint8)); ims.append(i.resize((w, round(w * i.height / i.width)), Image.NEAREST))
    H = max(i.height for i in ims); S = Image.new("RGB", (cols * w, (len(ims) + cols - 1) // cols * H)); [S.paste(i, (k % cols * w, k // cols * H)) for k, i in enumerate(ims)]; S.save(out, quality=88)
if __name__ == "__main__":
    with ThreadPoolExecutor(3) as ex: D = dict(zip(PHOTOS, ex.map(lambda n: cells(n, int(sys.argv[1]) if len(sys.argv) > 1 else 0), PHOTOS)))
    for n, (c, m, t) in D.items():
        a, b, w = judge(n, ours(c, m)); k = m[..., :3]; bl = (k[..., 2] - k[..., 0]) / (k[..., 2] + k[..., 0] + 1e-4); on = m[..., 3] > 0; print("%-10s sky coloured %5s, strength %5s | wrongly coloured %5.2f %% of the picture | blueness of the sky %s | %s" % (n, "-" if np.isnan(b) else "%3.0f %%" % (100 * b), "-" if np.isnan(a) else "%.2f" % a, 100 * w, "-" if not on.any() else "%.2f .. %.2f" % tuple(np.percentile(bl[on], (5, 95))), t))
    picture([n for n in PHOTOS if n not in ("interior", "forest", "coffee pot")], D, os.path.join(R, "build", "filt", "sky_red.jpg"))
