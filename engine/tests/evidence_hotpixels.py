"""Hot pixels in long exposures: which rule finds them without touching real detail or stars?
A hot pixel is a single sample far above all eight neighbours of its colour. Light from a lens always reaches the pixels beside it as well."""
import sys, os, struct, numpy as np
H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import reference as ref, denoise_test as N
def own(p):
    d = open(p, "rb").read(); e = "<" if d[:2] == b"II" else ">"; o = struct.unpack(e + "I", d[4:8])[0]; T = {}
    for k in range(struct.unpack(e + "H", d[o:o + 2])[0]): t, ty, c, v = struct.unpack(e + "HHI4s", d[o + 2 + 12 * k:o + 14 + 12 * k]); T[t] = (ty, c, v)
    g = lambda t: struct.unpack(e + ("H2x" if T[t][0] == 3 else "I"), T[t][2])[0]; w, h = g(256), g(257); s = g(273) if T[273][1] == 1 else struct.unpack(e + "I", d[g(273):g(273) + 4])[0]
    n = T[51041]; q = struct.unpack(e + "I", n[2])[0]; ns = struct.unpack(e + "6d", d[q:q + 48]); a = (np.frombuffer(d, e + "u2", w * h, s).reshape(h, w).astype(np.float32) - 64) / 959; return a, ns
def rule(q, S, O, T=12., other=.03, same=.005, look=True):
    """q: h x w x 4 colour groups (red, green, green, blue positions of a 2x2 mosaic). Returns which samples are hot, and the repaired groups. Twin of `cool` in shaders/raw.comp"""
    H, W = q.shape[:2]; P = np.pad(q, ((2, 2), (2, 2), (0, 0)), "edge"); at = lambda y, x: P[2 + y:2 + y + H, 2 + x:2 + x + W]; inner = [at(y, x) for y in (-1, 0, 1) for x in (-1, 0, 1) if x or y]; mx = np.maximum.reduce(inner); mean = sum(inner) / 8
    out = sum(at(y, x) for y in range(-2, 3) for x in range(-2, 3) if max(abs(x), abs(y)) == 2) / 16; var = S * np.maximum(out, 0) + O; sig = np.sqrt(var); up = q - out; hot = q - mx > T * sig
    if look:
        for c in range(4):                    # the four pixels touching it: two beside it in this row, two in its column; each belongs to another colour
            h, v = c ^ 1, c ^ 2; a = np.maximum(q[..., h], at(0, 1 if c & 1 else -1)[..., h]) - out[..., h]; b = np.maximum(q[..., v], at(1 if c & 2 else -1, 0)[..., v]) - out[..., v]
            hot[..., c] &= (a < other * up[..., c] + 1.5 * sig[..., h]) & (b < other * up[..., c] + 1.5 * sig[..., v]) & (mean[..., c] - out[..., c] < same * up[..., c] + .7 * sig[..., c])
    return hot, np.where(hot, mean, q)
def groups(a): h, w = a.shape[0] // 2 * 2, a.shape[1] // 2 * 2; return np.stack([a[y:h:2, x:w:2] for y in (0, 1) for x in (0, 1)], -1)
if __name__ == "__main__":
    rng = np.random.default_rng(1); a, ns = own(sys.argv[1] if len(sys.argv) > 1 else f"{ref.ROOT}/testdata/long30s/long30s.dng"); q = groups(a); S, O = ns[:2]
    base = rule(q, S, O, look=False)[0]; print("[hot pixels] 30 s at ISO 800 on the S23 Ultra, samples far above their neighbours, by strength (times the expected noise)")
    for T in (8, 12, 20, 40): b = rule(q, S, O, T, look=False)[0]; h = rule(q, S, O, T)[0]; print(f"  above {T:2d}: {b.sum():5d}, of which the rule removes {100 * (b & h).sum() / b.sum():.0f} %")
    # how even is the picture? the brightest single sample left over, in noise units
    def points(width, colour, power, skirt, N=1100, H=1400, level=.01):
        """a dark sky with points of light, seen through a lens: a sharp core `width` pixels wide and a faint wide skirt, collected by square pixels"""
        img = np.full((H, H), level, np.float32); c = rng.uniform(12, H - 12, (N, 2)); f = 5; k = (np.arange(-8 * f, 9 * f) + .5) / f; A = power * np.sqrt(S * level + O); col = np.array(colour, np.float32)[[[0, 1], [1, 2]]]; mos = np.tile(col, (H // 2, H // 2))
        s1 = width / 2.355
        for y, x in c:
            iy, ix = int(y), int(x); r2 = (k[:, None] - (y - iy)) ** 2 + (k[None] - (x - ix)) ** 2; psf = (1 - skirt) * np.exp(-r2 / (2 * s1 * s1)) / (2 * np.pi * s1 * s1) + skirt * .6 / (np.pi * 4) * (1 + r2 / 4) ** -1.6; v = psf.reshape(17, f, 17, f).mean((1, 3)) * 1.0; v /= v.max(); m = mos[iy - 8:iy + 9, ix - 8:ix + 9]; img[iy - 8:iy + 9, ix - 8:ix + 9] += A * v * m
        img += rng.standard_normal(img.shape) * np.sqrt(S * img + O); h, fixed = rule(groups(img), S, O); g = groups(img); lost = 0; seen = 0
        for y, x in c: b = np.s_[int(y) // 2 - 1:int(y) // 2 + 2, int(x) // 2 - 1:int(x) // 2 + 2]; seen += 1; lost += h[b].any()
        return 100 * lost / seen
    print("[points of light] share that loses a sample, by strength")
    for name, col in (("white star", (1, 1, 1)), ("red lamp", (1, .08, .02)), ("blue lamp", (.03, .15, 1))):
        for width, skirt in ((1.0, .1), (1.5, .1), (2.0, .1)): print(f"  {name:10s} core {width} pixels: " + "   ".join(f"{p:3d}x {points(width, col, p, skirt):4.1f} %" for p in (15, 30, 60, 200)))
