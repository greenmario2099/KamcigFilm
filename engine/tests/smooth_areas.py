"""Makes bands and steps in smooth areas visible: grain averaged away over 8x8 pixels, then the difference from the surroundings, 12 times stronger.
Usage: smooth_areas.py out.jpg height picture..."""
import sys, os, numpy as np; from PIL import Image, ImageOps, ImageDraw, ImageFont
def box(a, r):
    for ax in (0, 1): n = a.shape[ax]; c = np.cumsum(np.concatenate([np.zeros_like(a.take([0], ax)), a], ax), ax, dtype=np.float64); i = np.arange(n); lo, hi = np.maximum(i - r, 0), np.minimum(i + r + 1, n); s = [1] * a.ndim; s[ax] = n; a = (c.take(hi, ax) - c.take(lo, ax)) / (hi - lo).reshape(s)
    return a
def small(p, k=8): a = np.asarray(ImageOps.exif_transpose(Image.open(p)).convert("RGB"), np.float32); h, w = a.shape[:2]; return a[:h // k * k, :w // k * k].reshape(h // k, k, w // k, k, 3).mean((1, 3))
def enhanced(b, gain=12, r=20): return np.clip(128 + (b - box(box(b, r), r)) * gain, 0, 255).astype(np.uint8)
if __name__ == "__main__":
    H = int(sys.argv[2]); t = []; f = ImageFont.truetype("arial.ttf", 18)
    for p in sys.argv[3:]: b = small(p); fit = lambda z: z.resize((round(z.width * H / z.height), H)); t.append((os.path.basename(p)[-22:-4], fit(Image.fromarray(b.astype(np.uint8))), fit(Image.fromarray(enhanced(b)))))
    S = Image.new("RGB", (sum(x.width + y.width + 12 for _, x, y in t), H + 26), (60, 60, 60)); d = ImageDraw.Draw(S); X = 0
    for n, x, y in t: S.paste(x, (X, 26)); S.paste(y, (X + x.width + 2, 26)); d.text((X + 4, 3), n + "   picture | contrast x12", fill=(255, 255, 255), font=f); X += x.width + y.width + 12
    S.save(sys.argv[1], quality=90); print(S.size)
