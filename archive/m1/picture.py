"""Side-by-side crops: every crystal simulated (left) against the count method on the GPU (right)."""
import os, sys, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import film_model as fm, compare as cp
from PIL import Image, ImageDraw
if __name__ == "__main__":
    pix = 36000 / 4080; fm.write_stock(os.path.join(cp.B, "stock.bin"), pix / 2, 2)
    F = cp.reference("flat", pix, 16, 14); S = cp.reference("soft", pix, 16, 120)[0]
    pos = lambda T: (np.clip(np.clip(T, 1e-4, 1) ** -1.505 * 0.002326 * 4, 0, 1) ** (1 / 2.2) * 255).astype(np.uint8)
    up = lambda a, k: np.asarray(Image.fromarray(a).resize((a.shape[1] * k, a.shape[0] * k), Image.NEAREST))
    im = Image.new("RGB", (900, 1010), (24, 24, 24)); d = ImageDraw.Draw(im)
    d.text((150, 8), "every crystal simulated", fill="white"); d.text((590, 8), "count method (GPU)", fill="white")
    for r, i in enumerate((2, 3, 4)):
        a = np.concatenate([F[i][0], F[i][1]], 1)[:48]; g = cp.gpu(np.broadcast_to(np.array(cp.PATCH[i], float), (64, 128, 3)), 2, 2, "16x16", 9)[:48]
        im.paste(Image.fromarray(up(pos(a), 3)), (40, 30 + r * 160)); im.paste(Image.fromarray(up(pos(g), 3)), (476, 30 + r * 160))
    g = cp.gpu(np.tile(cp.soft(cp.scene(), pix), (3, 3, 1)), 2, 2, "16x16", 4)[48:96, 48:96]
    im.paste(Image.fromarray(up(pos(S[0]), 8)), (40, 560)); im.paste(Image.fromarray(up(pos(g), 8)), (476, 560))
    im.save(os.path.join(cp.B, "side_by_side.png"))
