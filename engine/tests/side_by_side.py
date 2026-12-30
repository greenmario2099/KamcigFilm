"""Puts pictures side by side with labels. Usage: side_by_side.py out.jpg columns width label=file ..."""
import sys, os
from PIL import Image, ImageDraw, ImageFont
def sheet(out, cols, w, items, gap=6, crop=None):
    ims = [(n, Image.open(f).convert("RGB")) for n, f in items]; h = max(round(w * i.height / i.width) for _, i in ims); rows = (len(ims) + cols - 1) // cols; S = Image.new("RGB", (cols * w + (cols - 1) * gap, rows * h + (rows - 1) * gap), (17, 17, 17)); d = ImageDraw.Draw(S)
    try: font = ImageFont.truetype("arial.ttf", max(13, w // 32))
    except OSError: font = ImageFont.load_default()
    for k, (n, i) in enumerate(ims): x, y = k % cols * (w + gap), k // cols * (h + gap); S.paste(i.resize((w, round(w * i.height / i.width)), Image.LANCZOS), (x, y)); b = d.textbbox((0, 0), n, font=font); d.rectangle([x, y, x + b[2] + 14, y + b[3] + 9], fill=(17, 17, 17)); d.text((x + 7, y + 3), n, fill=(242, 242, 242), font=font)
    S.save(out, quality=90); return S.size
if __name__ == "__main__": print(sheet(sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), [a.split("=", 1) for a in sys.argv[4:]]))
