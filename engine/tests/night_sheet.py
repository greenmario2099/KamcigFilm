"""Before and after for low light: the pictures evidence_night.py kept, side by side. Usage: night_sheet.py out.jpg"""
import sys, os; H = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H, os.path.join(H, "..", "film")]
from PIL import Image, ImageDraw, ImageFont; from sheet import show
D = os.path.join(H, "..", "build", "night"); W, h, top = 640, 480, 84; f, b = ImageFont.truetype("arial.ttf", 21), ImageFont.truetype("arialbd.ttf", 26); rows = [("S23", "S23 Ultra", "church", (200, 470, 840, 950)), ("S22", "S22 Exynos", "galaxys10", (560, 180, 1200, 660))]; cols = [("old", "Version 0.4: one frame"), ("merged", "Version 0.6: 12 frames merged"), ("truth", "For comparison: no noise at all")]
S = Image.new("RGB", (3 * W + 16, top + 2 * (h + 34)), (24, 24, 24)); d = ImageDraw.Draw(S); d.text((8, 8), "As dark as the darkest of your night photos", fill="white", font=b); d.text((8, 46), "Simulated on the PC from real photos with each phone's sensor noise, a shaking hand and somebody walking by (patterned block). Night 500T, no grain.", fill=(190, 190, 190), font=f)
for y, (p, phone, n, box) in enumerate(rows):
    for x, (k, t) in enumerate(cols): S.paste(show(os.path.join(D, f"keep_{p}_{n}_{k}.png")).crop(box), (x * (W + 8), top + y * (h + 34) + 30)); d.text((x * (W + 8) + 6, top + y * (h + 34) + 3), f"{phone}, {t[0].lower() + t[1:]}" if x < 2 else t, fill="white", font=f)
S.save(sys.argv[1], quality=92); print(S.size)
