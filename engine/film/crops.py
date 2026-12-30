"""100 % crops side by side: ours left, AaronFilm right. Usage: crops.py OUT zoom name:x:y:w:h ..."""
import sys, os, numpy as np
from PIL import Image
R = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."); out, z = sys.argv[1], int(sys.argv[2]); rows = []
for a in sys.argv[3:]:
    n, x, y, w, h = a.split(":"); x, y, w, h = int(x), int(y), int(w), int(h); A = np.load(f"{R}/results/ref/{n}.npy"); B = np.asarray(Image.open(f"{R}/testdata/aaronfilm/{n}.jpg").convert("RGB"))
    if B.shape[:2] != A.shape[:2]: B = np.rot90(B, 1)                         # portrait files are stored rotated; compare in sensor orientation
    rows.append(np.concatenate([A[y:y + h, x:x + w], np.full((h, 6, 3), 255, np.uint8), B[y:y + h, x:x + w]], 1))
W = max(r.shape[1] for r in rows); o = np.concatenate([np.pad(r, ((0, 6), (0, W - r.shape[1]), (0, 0)), constant_values=255) for r in rows]); im = Image.fromarray(o); im.resize((im.width * z, im.height * z), Image.NEAREST).save(out); print(im.size)
