"""Quality gate: our developed charts against AaronFilm's, measure by measure. Writes results/quality_score.md.
Usage: score.py twilight.jpg night500.jpg aaronfilm.jpg   (the film that copies AaronFilm's look, and the one made for true colour)"""
import sys, os, io, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import measure as M, colour as C, chart
from PIL import Image
np.seterr(all="ignore")
def p3(path): return b"P\0" in Image.open(path).info.get("icc_profile", b"")[:0] or len(Image.open(path).info.get("icc_profile", b"")) == 456 and b"\0D\0i\0s\0p\0l\0a\0y\0 \0P\0003"[:15] in Image.open(path).info["icc_profile"]
def kodak_nee(stops):
    """grain of real 500T as exposure uncertainty, for exposures given in stops from middle grey"""
    x = np.array(M.K["logE"]); out = []
    for c in "rgb": g = np.gradient(np.array(M.K["D"][c]), x); out.append(np.interp(2.45 + stops * np.log10(2), x, np.array(M.K["sigma48"][c]) / np.maximum(g, .05) / np.log10(2)))
    return np.array(out).T
def mtf(a, st, m):
    """green sharpness from both slanted edges, window limited to +-15 pixels so that grain does not masquerade as detail"""
    r = []
    for e in ("edgeV", "edgeH"):
        f, _, ex = M.mtf(a, e, 1, st, m); L = (len(ex) - 1) // 2; w = 60; lsf = np.gradient(ex)[L - w:L + w + 1] * np.hanning(2 * w + 1); F = np.abs(np.fft.rfft(lsf, 4096)); r.append(F / F[0])
    return f, np.mean(r, 0)
def analyse(path):
    a = M.load(path); wide = p3(path); o = M.report(path); st = o["st"] + 2.5 + .02; mid = np.arange(24); lab = np.array([C.lab(M.patch(a, f"grey{i}").mean((0, 1))[None], wide)[0] for i in mid]); r = {}
    k = [i for i in range(24) if -2.6 <= st[i] <= 1.6]; q = kodak_nee(st[k]); r["grain"] = np.nanmean(np.abs(np.log2(o["nee"][k] / q))); r["nee"] = np.nanmean(o["nee"][k], 0); r["kodak"] = q.mean(0)
    v = (lab[:, 0] > 8); r["tint"] = np.hypot(lab[v, 1], lab[v, 2]).max(); L = lab[::2, 0]; s2 = st[::2]; r["shadow"] = next((-s2[i] for i in range(3, 12) if L[i] - L[i + 1 if i < 11 else i] < 1.0), 9.5); r["white"] = lab[0, 0]
    l2, c, t, h = C.score(a, wide); i = np.arange(18); r["hue"] = np.median(np.abs(h[i])); r["hue_worst"] = np.abs(h[i]).max(); r["chroma"] = np.median(c[i] / t[i]); r["dE"] = np.median(np.linalg.norm(l2 - chart.CC, axis=1))
    f, F = mtf(a, o["st"], o["tone"]); r["mtf50"] = f[np.argmax(F < .5)]; r["mtf25"] = F[np.argmin(abs(f - .25))]
    x, y, w, h_ = M.R["zone"]; z = C.lab(a[y:y + h_, x:x + w], wide); blk = lambda q: q[:656, :656].reshape(82, 8, 82, 8, 3).mean((1, 3)); b = blk(z); yy, xx = np.mgrid[:82, :82] * 8 + 4 - 330.; f_ = np.hypot(xx, yy) / 660; e = np.hypot(b[..., 1] - np.median(b[..., 1]), b[..., 2] - np.median(b[..., 2])); r["false"] = np.percentile(e[f_ < .48], 99); r["false2"] = np.percentile(e[f_ > .52], 99)
    p = C.lab(M.patch(a, "grey5"), wide); r["noiseL"] = p[..., 0].std(); r["noiseC"] = np.hypot(p[..., 1].std(), p[..., 2].std()); return r
COLOUR = [("Strongest tint in neutral greys (0 = neutral)", "tint", "%.1f", -1), ("Typical hue error on 18 real colours (degrees)", "hue", "%.0f", -1), ("Worst hue error (degrees)", "hue_worst", "%.0f", -1), ("Typical colour difference on 24 patches (dE)", "dE", "%.1f", -1)]
DETAIL = [("Shadow detail still visible (stops below middle grey)", "shadow", "%.1f", 1), ("Sharpness: detail kept at a quarter cycle per pixel", "mtf25", "%.2f", 1), ("Sharpness limit, MTF50 (cycles per pixel)", "mtf50", "%.2f", 1), ("False colour in fine detail, up to the finest a picture can hold", "false", "%.1f", -1), ("False colour from detail finer than one pixel", "false2", "%.1f", -1)]
def table(A, B, rows):
    out = ["| Measure | Ours | AaronFilm | Better |", "|---|---|---|---|"]; win = 0
    for n, k, f, d in rows: a, b = A[k], B[k]; tie = abs(a - b) < .03 * max(abs(a), abs(b)); w = "same" if tie else "**ours**" if (a - b) * d > 0 else "AaronFilm"; win += w != "AaronFilm"; out.append(f"| {n} | {f % a} | {f % b} | {w} |")
    return out + ["", f"At least as good on {win} of {len(rows)} measures."]
def grain(path): from grain_look import table as t; g = t(path); return np.mean([g[i][1][:, 0] for i in range(2, 9)], 0), np.mean([np.hypot(g[i][1][:, 1], g[i][1][:, 2]) for i in range(2, 9)], 0)
if __name__ == "__main__":
    T, N, B = (analyse(p) for p in sys.argv[1:4]); lab = [C.score(M.load(p), p3(p))[0] for p in (sys.argv[1], sys.argv[3])]; d = np.linalg.norm(lab[0] - lab[1], axis=1); (gl, gc), (al, ac) = grain(sys.argv[1]), grain(sys.argv[3])
    out = ["## Twilight 640T, made to match AaronFilm's look", "", "Its colours copy AaronFilm's on purpose, errors included, so only detail is scored.", ""] + table(T, B, DETAIL) + ["", f"Colour difference to AaronFilm on the 24 patches: typical {np.median(d):.1f}, largest {d.max():.1f} (1 = just visible).", "",
        "| Grain, average from +1.5 to -1.5 stops | Ours | AaronFilm |", "|---|---|---|"] + [f"| {w}, seen at {s} pixel{'s' if s > 1 else ''} | {a[i]:.2f} | {b[i]:.2f} |" for w, a, b in (("Brightness", gl, al), ("Colour", gc, ac)) for i, s in enumerate((1, 2, 4, 8))]
    out += ["", "## Night 500T, made for true colour", ""] + table(N, B, COLOUR + DETAIL) + ["", "Grain is not scored any more: it is as strong as AaronFilm's by choice. In stops at 48 um (red, green, blue): Twilight %s, Night %s, AaronFilm %s, real Kodak 500T %s." % tuple("/".join("%.3f" % v for v in x) for x in (T["nee"], N["nee"], B["nee"], B["kodak"]))]
    t = "\n".join(out); print(t); open(os.path.join(M.ROOT, "results", "quality_score.md"), "w", encoding="utf-8").write("# Quality score on the shared test chart\n\nSame RAW file, default settings, saved JPEGs. Made by `engine/tests/score.py`.\n\n" + t + "\n")
