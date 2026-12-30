"""Synthetic RAW test chart with known content. Writes testdata/chart/chart.dng and chart.json."""
import json, os, sys, numpy as np
H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
from dng import write_dng
H, W = 3060, 4080; BLACK, WHITE = 1024, 16383
# Galaxy S23 Ultra main camera, read from the phone (D65, Standard A)
CM_D65 = np.array([[687, -130, -101], [-528, 1455, 65], [-182, 381, 478]]) / 1024.
CM_A = np.array([[1461, -803, -139], [-291, 1368, -68], [-24, 241, 577]]) / 1024.
FM_D65 = np.array([[704, 112, 172], [257, 773, -5], [43, -410, 1212]]) / 1024.
FM_A = np.array([[502, 211, 275], [68, 841, 116], [-49, -883, 1777]]) / 1024.
def planck_xyz(T):
    """white point of a blackbody, CIE 1931 approximation (Kim et al.)"""
    x = -0.2661239e9 / T**3 - 0.2343589e6 / T**2 + 0.8776956e3 / T + 0.179910 if T < 4000 else -3.0258469e9 / T**3 + 2.1070379e6 / T**2 + 0.2226347e3 / T + 0.240390
    y = -0.9549476 * x**3 - 1.37418593 * x**2 + 2.09137015 * x - 0.16748867 if T >= 2222 else -1.1063814 * x**3 - 1.34811020 * x**2 + 2.18555832 * x - 0.20219683
    return np.array([x / y, 1, (1 - x - y) / y])
def cam_matrix(T):
    """DNG rule: interpolate the two matrices in 1/T"""
    g = np.clip((1 / T - 1 / 6504) / (1 / 2856 - 1 / 6504), 0, 1); return (1 - g) * CM_D65 + g * CM_A
T = 3200.0; CM = cam_matrix(T); WP = planck_xyz(T); NEUTRAL = CM @ WP; NEUTRAL /= NEUTRAL.max()
# ColorChecker Classic, Lab D50 (X-Rite, after Nov 2014)
from spectral import CHECKER as CC, lab2xyz
D50 = np.array([0.9642, 1, 0.8251]); BR = np.array([[.8951, .2664, -.1614], [-.7502, 1.7135, .0367], [.0389, -.0685, 1.0296]])

def cam(xyz_d50):
    """camera RGB of a surface under the 3200 K light (Bradford adaptation from D50)"""
    A = np.linalg.inv(BR) @ np.diag((BR @ WP) / (BR @ D50)) @ BR; return np.maximum(xyz_d50 @ A.T @ CM.T, 0) / NEUTRAL_G
NEUTRAL_G = (CM @ WP).max()
def build():
    img = np.zeros((H, W, 3), np.float32); noise = np.zeros((H, W), np.float32); L = {}
    img[:] = 0.004 * NEUTRAL                                    # dark surround, 8 stops under white
    def rect(name, x, y, w, h, rgb, n=0): img[y:y + h, x:x + w] = rgb; noise[y:y + h, x:x + w] = n; L[name] = [x, y, w, h]
    top = 170                                                    # everything stays inside the central 3:2 area
    # A: 24 clean grey steps, half a stop apart, white first; order shuffled so brightness and position are unrelated
    order = np.random.default_rng(1).permutation(24); steps = -0.02 - 0.5 * np.arange(24)
    for k, s in enumerate(order): rect(f"grey{s}", 60 + (k % 12) * 332, top + 40 + (k // 12) * 300, 300, 270, 2.0 ** steps[s] * NEUTRAL)
    # B: 12 grey steps with sensor noise, one stop apart
    for k, s in enumerate(np.random.default_rng(2).permutation(12)): rect(f"noisy{s}", 60 + k * 332, top + 640, 300, 270, 2.0 ** (-0.02 - s) * NEUTRAL, 1)
    # C: ColorChecker, exposed so that 18% grey sits 2.5 stops under white
    ex = 2.0 ** -2.5 / 0.18
    for k in range(24): rect(f"cc{k}", 60 + (k % 6) * 170, top + 980 + (k // 6) * 170, 160, 160, cam(lab2xyz(CC[k]) * ex))
    # D: slanted edges (about 5 degrees), 4:1 contrast, supersampled
    yy, xx = np.mgrid[:660, :660].astype(np.float32); s5, c5 = np.sin(np.radians(5)), np.cos(np.radians(5))
    for name, x0, d in (("edgeV", 1130, (xx - 330) * c5 + (yy - 330) * s5), ("edgeH", 1840, (yy - 330) * c5 + (xx - 330) * s5)):
        a = np.clip(d + 0.5, 0, 1)[..., None]; img[top + 980:top + 1640, x0:x0 + 660] = (0.06 * (1 - a) + 0.24 * a) * NEUTRAL; L[name] = [x0, top + 980, 660, 660]
    # E: zone plate, finest detail at its edge reaches one cycle per 2 pixels
    r2 = (xx - 330) ** 2 + (yy - 330) ** 2; img[top + 980:top + 1640, 2550:3210] = (0.15 + 0.12 * np.cos(np.pi * r2 / (2 * 330)))[..., None] * NEUTRAL; L["zone"] = [2550, top + 980, 660, 660]
    # F: lights on black: a lamp disc, a small lamp, a tiny point, all beyond sensor clipping
    img[top + 980:top + 2660, 3250:4040] = 0.0008 * NEUTRAL; L["lights"] = [3250, top + 980, 790, 1680]
    Y, X = np.mgrid[:H, :W].astype(np.float32) if False else (None, None)
    def disc(name, cx, cy, r, rgb):
        y, x = np.mgrid[cy - r - 3:cy + r + 4, cx - r - 3:cx + r + 4]; a = np.clip(r + .5 - np.hypot(x - cx, y - cy), 0, 1)[..., None]
        s = img[cy - r - 3:cy + r + 4, cx - r - 3:cx + r + 4]; s[:] = s * (1 - a) + np.array(rgb, np.float32) * a; L[name] = [cx, cy, r]
    disc("lamp40", 3645, top + 1300, 40, 8 * NEUTRAL); disc("lamp12", 3645, top + 1800, 12, 8 * NEUTRAL); disc("lamp3", 3645, top + 2150, 3, 8 * NEUTRAL)
    # G: neon colours at three exposures (camera-space LED-like primaries and mixes), 0, +2, +4 stops
    neon = {"red": (1, .12, .05), "orange": (1, .45, .06), "green": (.12, 1, .25), "cyan": (.08, .8, 1), "blue": (.05, .18, 1), "magenta": (.9, .12, .8)}
    for i, (n, c) in enumerate(neon.items()):
        for j, st in enumerate((0, 2, 4)): rect(f"neon_{n}_{st}", 60 + i * 170, top + 1700 + j * 170, 160, 160, 0.12 * 2.0 ** st * np.array(c) * NEUTRAL / 0.6)
    # H: smooth ramps for banding: neutral 10 stops, and blue sky-like
    t = np.linspace(-10, 0, 2080)[None, :, None]; img[top + 1700:top + 1950, 1130:3210] = 2.0 ** t * NEUTRAL; L["ramp"] = [1130, top + 1700, 2080, 250]
    t = np.linspace(-6, -1, 2080)[None, :, None]; img[top + 1970:top + 2210, 1130:3210] = 2.0 ** t * np.array([.35, .6, 1.0]) * NEUTRAL; L["skyramp"] = [1130, top + 1970, 2080, 240]
    # I: a dense texture (leaves-like filtered noise) with fine detail, neutral and coloured
    g = np.random.default_rng(3).standard_normal((440, 1040)); F = np.fft.fft2(g); fx = np.hypot(np.fft.fftfreq(440)[:, None], np.fft.fftfreq(1040)[None]); F *= 1 / np.maximum(fx, .01) ** .9
    g = np.fft.ifft2(F).real; g /= g.std(); img[top + 2230:top + 2670, 1130:2170] = (0.10 * 2.0 ** (0.9 * g))[..., None] * NEUTRAL; L["texture"] = [1130, top + 2230, 1040, 440]
    img[top + 2230:top + 2670, 2170:3210] = (0.10 * 2.0 ** (0.9 * g))[..., None] * np.array([.55, 1.0, .35]) * NEUTRAL; L["leaves"] = [2170, top + 2230, 1040, 440]
    return img, noise, L
if __name__ == "__main__":
    img, noise, L = build(); rng = np.random.default_rng(9); cfa = [1, 2, 0, 1]   # GBRG like the S23 Ultra
    raw = np.zeros((H, W), np.float32)
    for i, c in enumerate(cfa): y, x = divmod(i, 2); raw[y::2, x::2] = img[y::2, x::2, c]
    S, O = 1.6e-3, 6e-6                                          # shot and read noise at about ISO 1600 on a phone sensor
    raw += noise * np.sqrt(S * raw + O) * rng.standard_normal(raw.shape)
    q = np.clip(np.round(BLACK + np.clip(raw, None, 1) * (WHITE - BLACK) + (rng.random(raw.shape) - .5)), 0, WHITE).astype(np.uint16)
    out = os.path.join(sys.argv[1] if len(sys.argv) > 1 else "testdata", "chart"); os.makedirs(out, exist_ok=True)
    write_dng(os.path.join(out, "chart.dng"), q, cfa, BLACK, WHITE, CM_D65, CM_A, FM_D65, FM_A, NEUTRAL, [1e-6, 1e-9] * 3)
    json.dump(dict(size=[W, H], neutral=NEUTRAL.tolist(), regions=L, steps=[-0.02 - 0.5 * i for i in range(24)], noise=[S, O]), open(os.path.join(out, "chart.json"), "w"))
    from PIL import Image
    p = (np.clip(img / NEUTRAL, 0, 1) ** (1 / 2.2) * 255).astype(np.uint8); Image.fromarray(p).resize((1360, 1020), Image.BOX).save(os.path.join(out, "preview.png"))
    print("neutral", NEUTRAL, os.path.getsize(os.path.join(out, "chart.dng")))
