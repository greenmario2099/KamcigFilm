"""A smooth scene without any noise or edges, to find bands: light that falls off evenly around three lamps, from far beyond what the sensor can record down to deep
shadow, in warm, neutral and bluish light. Every contour line in the finished picture is a fault. Usage: glow_scene.py out.dng [brightest, in stops above clipping]"""
import sys, os, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
from dng import write_dng; import chart as K
W, H = 4080, 3060; BLACK, WHITE = 64, 1023
def scene(top=2.0):
    y, x = np.mgrid[0:H, 0:W].astype(np.float32); img = np.zeros((H, W, 3), np.float32)
    for cx, tint in ((W * .18, (1.35, 1, .62)), (W * .5, (1, 1, 1)), (W * .82, (.74, 1, 1.3))):
        r = np.hypot(x - cx, y - H * .5) / 620; img += (2.0 ** (top - 1.9 * r ** 1.15))[..., None] * np.array(tint, np.float32) * K.NEUTRAL.astype(np.float32)
    return img
if __name__ == "__main__":
    img = scene(float(sys.argv[2]) if len(sys.argv) > 2 else 2.0); cfa = [1, 2, 0, 1]; raw = np.zeros((H, W), np.float32); rng = np.random.default_rng(1)
    for i, c in enumerate(cfa): y, x = divmod(i, 2); raw[y::2, x::2] = img[y::2, x::2, c]
    raw += np.sqrt(1e-4 * raw + 4e-7) * rng.standard_normal(raw.shape)                                   # the S23 Ultra at ISO 50, so that the 10-bit steps are hidden as on the phone
    q = np.clip(np.round(64 + raw * (WHITE - 64)), 0, WHITE).astype(np.uint16); write_dng(sys.argv[1], q, cfa, BLACK, WHITE, K.CM_D65, K.CM_A, K.FM_D65, K.FM_A, K.NEUTRAL, [1e-4, 4e-7] * 3); print("clipped", [(f"{100 * (q[y::2, x::2] >= WHITE).mean():.1f} %", "RGB"[cfa[2 * y + x]]) for y in (0, 1) for x in (0, 1)])
