"""The complete GPU chain, from RAW samples to picture and JPEG coefficients."""
import sys, os, numpy as np
H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import reference as ref, stock as st, pack, punch, gpu
R8, PAIRS = 24, 5
def ring(pix):
    """halation pattern on the 8x8 grid: the exact curve averaged over each cell"""
    p8 = pix * 8; o = (np.arange((2 * R8 + 1) * 8) + .5) / 8 - R8 - .5; k = st.halation_psf(np.hypot(o[:, None], o[None]) * p8).reshape(2 * R8 + 1, 8, 2 * R8 + 1, 8).mean((1, 3)); return pairs(np.repeat((k / k.sum())[..., None], 4, -1))
def pairs(k):
    """a round pattern as PAIRS products across x down, the twin of film_pairs in host/film.h: lists for across, then for down"""
    o = np.zeros((2, PAIRS, R8 + 1, 4), np.float32)
    for c in range(4):
        w, V = np.linalg.eigh((k[..., c] + k[..., c].T) / 2); j = np.argsort(-np.abs(w))[:PAIRS]; u = V[:, j]; a = u * w[j]; a /= (u.sum(0) * a.sum(0)).sum(); o[0, ..., c] = u[R8:].T; o[1, ..., c] = a[R8:].T
    return o
QL = np.array([16,11,10,16,24,40,51,61,12,12,14,19,26,58,60,55,14,13,16,24,40,57,69,56,14,17,22,29,51,87,80,62,18,22,37,56,68,109,103,77,24,35,55,64,81,104,113,92,49,64,78,87,103,121,120,101,72,92,95,98,112,100,103,99])
QC = np.array([17,18,24,47,99,99,99,99,18,21,26,66,99,99,99,99,24,26,56,99,99,99,99,99,47,66,99,99,99,99,99,99] + [99] * 32)
def quant(q): s = 5000 / q if q < 50 else 200 - 2 * q; f = lambda t: np.clip((t * s + 50) // 100, 1, 255); return np.r_[f(QL), f(QC)].astype(np.float32)
LOOKS = {}
def look_table(s, n=33):
    if (s["name"], n) not in LOOKS: LOOKS[s["name"], n] = ref.table3d(s["look"], n)
    t, lo, hi = LOOKS[s["name"], n]; o = np.zeros((n, n, n, 4), np.float32); o[..., :3] = t.transpose(2, 1, 0, 3); p = o.copy(); p[..., :3] = punch.look(o[..., :3], s); return np.concatenate([o, p]), (lo, hi, n)      # texture x = red layer; natural print, then punchy print
def plain_tint(c, w, h): n = ((w + 15) // 16) * ((h + 15) // 16); c.buf("tint", n * 16, np.full(n * 4, 1 / 3, np.float32))      # light beside burnt-out areas: white (film_tint in host/film.h)
def raw_steps(c, w, h, tol=(.15, .15, .02, .005), wide=True, steps=(1, 2, 4, 8), fine=None):
    """steps 1-5; expects buffers P, raw, bayer, gd, other, light, inhib and table shade"""
    G = gpu.groups; W4, H4 = (w + 3) // 4, (h + 3) // 4; plain_tint(c, w, h); c.buf("guide", W4 * H4 * 16); c.buf("wide1", W4 * H4 * 8); c.buf("wide2", W4 * H4 * 8); q = G(W4, H4, 8)
    c.step("raw", G(w // 2, h // 2, 16), ["P", "raw", "bayer", "shade", "tint"]); c.step("green", G(w, h, 32), ["P", "bayer", "gd"]); c.step("redblue", G(w, h, 32), ["P", "bayer", "gd", "other"]); c.step("expose", G(w, h, 16), ["P", "bayer", "gd", "other", "light", "shade"])
    c.step("calmfind", q, ["P", "light", "inhib", "guide", "shade"]); src = "inhib"
    for i, z in enumerate(steps): dst = f"wide{1 + i % 2}"; c.step("calmwide", q, ["P", src, "guide", dst], [z, float(tol[i] if isinstance(tol, tuple) else tol)], label=f"wide_{z}", defs=None if fine is None else dict(FADE=0)); src = dst
    c.step("calm", G(w, h, 16), ["P", "light", "inhib", src if wide else "inhib"], defs=None if fine is None else dict(FINE=fine))
def full(m, r, s, P, outs=("px",), test=0, light=None, look_n=33, q=95, pg=(32, 16), want_dct=True, em=("emulsion", 16, 16), ga=(64, 1), gb=(1, 64)):
    w, h = m["w"], m["h"]; W4, H4, W8, H8 = (w + 3) // 4, (h + 3) // 4, (w + 7) // 8, (h + 7) // 8; c = gpu.Chain(); O = lambda k, t, sh: (t, sh) if k in outs else None
    c.buf("P", len(P), P); c.tab("curves", pack.curve_table(s)[:, :, :].reshape(3, st.NT, 4)); c.tab("lookup", look_table(s, look_n)[0]); k = ring(s["pix"]); c.buf("K", k.nbytes, k)
    if light is None:
        c.buf("raw", w * h * 2, r); c.tab("shade", pack.gain_table(m)); c.buf("bayer", w * h * 2); c.buf("gd", w * h * 4); c.buf("other", w * h * 2); c.buf("light", w * h * 8)
    else: a = np.zeros((h, w, 4), np.float16); a[..., :3] = light; c.buf("light", w * h * 8, a)
    c.buf("small", W8 * H8 * 16); c.buf("rows", W8 * H8 * 16 * PAIRS); c.buf("halo", W8 * H8 * 16); c.buf("film", w * h * 8, out=O("film", np.float16, (h, w, 4))); c.buf("inhib", W4 * H4 * 8); c.buf("px", w * h * (16 if test else 4), out=O("px", np.float32 if test else np.uint8, (h, w, 4)))
    G = gpu.groups
    if light is None: raw_steps(c, w, h)
    c.step("glowdown", G(W8, H8, 8), ["P", "light", "small"]); T = lambda t: ((W8 + t[0] - 1) // t[0], (H8 + t[1] - 1) // t[1]); c.step("glowrow", T(ga), ["P", "small", "K", "rows"], defs=None if ga == (64, 1) else dict(GX=ga[0], GY=ga[1])); c.step("glow", T(gb), ["P", "rows", "K", "halo"], defs=None if gb == (1, 64) else dict(GX=gb[0], GY=gb[1])); c.step(em[0], ((w + em[1] - 1) // em[1], (h + em[2] - 1) // em[2]), ["P", "light", "halo", "film"], label="emulsion", defs=None if em[1:] == (16, 16) else dict(GX=em[1], GY=em[2])); c.step("inhibit", G(W4, H4, 8), ["P", "film", "curves", "inhib"])
    c.step("print", ((w + pg[0] - 1) // pg[0], (h + pg[1] - 1) // pg[1]), ["P", "film", "inhib", "curves", "lookup", "px"], [test], defs=None if tuple(pg) == (32, 16) else dict(GX=pg[0], GY=pg[1]))
    if want_dct and not test: d = 1 / quant(q); c.buf("Q", d.nbytes, d.astype(np.float32)); c.buf("coef", W8 * H8 * 384, out=O("coef", np.int16, (H8, W8, 3, 64))); c.step("dct", (W8, H8), ["P", "px", "Q", "coef"])
    return c
