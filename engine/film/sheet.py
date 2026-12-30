"""Contact sheet of finished JPEGs, colour-managed to sRGB. Usage: sheet.py OUT height rowdir[,rowdir...] name..."""
import sys, os, io
from PIL import Image, ImageOps, ImageCms
def show(p):
    im = Image.open(p); icc = im.info.get("icc_profile"); im = ImageOps.exif_transpose(im).convert("RGB")
    return ImageCms.profileToProfile(im, ImageCms.ImageCmsProfile(io.BytesIO(icc)), ImageCms.createProfile("sRGB")) if icc else im
if __name__ == "__main__":
    out, h, rows, names = sys.argv[1], int(sys.argv[2]), sys.argv[3].split(","), sys.argv[4:]; G = [[show(f"{r}/{n}.jpg") for n in names] for r in rows]; w = [round(a.width * h / a.height) for a in G[0]]
    o = Image.new("RGB", (sum(w) + 8 * (len(w) - 1), len(rows) * (h + 8) - 8), "white"); y = 0
    for r in G:
        x = 0
        for a, q in zip(r, w): o.paste(a.resize((q, h), Image.LANCZOS), (x, y)); x += q + 8
        y += h + 8
    o.save(out, quality=90); print(o.size)
