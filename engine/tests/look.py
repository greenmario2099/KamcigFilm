"""Magnified crops side by side. Usage: look.py OUT zoom w h folder/prefix[,folder/prefix...] name:x:y ...   (coordinates in the upright picture; AaronFilm is added on the right)"""
import sys, os; R = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."); sys.path.insert(0, os.path.join(R, "engine", "film")); from sheet import show; from PIL import Image
if __name__ == "__main__":
    out, z, w, h, P, T = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), int(sys.argv[4]), sys.argv[5].split(","), sys.argv[6:]; C = {}; P = [p + "%s.jpg" for p in P] + [f"{R}/testdata/aaronfilm/%s.jpg"]; o = Image.new("RGB", (len(P) * (w * z + 6) - 6, len(T) * (h * z + 6) - 6), "white")
    for r, t in enumerate(T):
        n, x, y = t.split(":"); x, y = int(x), int(y)
        for c, p in enumerate(P):
            p = p % n; C[p] = C[p] if p in C else show(p); o.paste(C[p].crop((x, y, x + w, y + h)).resize((w * z, h * z), Image.NEAREST), (c * (w * z + 6), r * (h * z + 6)))
    o.save(out); print(o.size)
