"""Ours next to AaronFilm for a lamp and two backlit crops. Usage: triple.py OUT"""
import sys, os; R = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."); sys.path.insert(0, os.path.join(R, "engine", "film")); from sheet import show; from PIL import Image
S = [("chart", (3405, 1230, 3885, 1710)), ("chart", (3525, 1850, 3765, 2090)), ("pixel4a", (2700, 200, 3348, 848)), ("galaxys10", (0, 1700, 900, 2600))]; o = Image.new("RGB", (len(S) * 406 - 6, 806), "white")
for i, (n, c) in enumerate(S):
    for r, p in enumerate((f"{R}/results/compare/full/{n}_ours.jpg", f"{R}/testdata/aaronfilm/{n}.jpg")): o.paste(show(p).crop(c).resize((400, 400), Image.LANCZOS), (i * 406, r * 406))
o.save(sys.argv[1])
