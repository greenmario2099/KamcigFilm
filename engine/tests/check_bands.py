"""Are there bands in smooth light? The scene of glow_scene.py has no edge anywhere, so the picture must not have one either. Measured is how much the colour changes
(Lab units, 1 = just visible) per stop of light, everywhere in the picture. A film's own contrast is 20 to 60; an edge that is not in the scene is far more.
Single points may be steeper, where the light of two lamps meets. Version 0.3 had 124 to 261 (99 % of the picture) and up to 889 at the edge of burnt-out areas.
Usage: check_bands.py [film...] [-key=value ...]      without films: all of them. Fails above the limit."""
import sys, os, subprocess, json, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import colour as C, glow_scene as G; from sheet import show
E = os.path.join(H0, ".."); D = os.path.join(E, "build", "band"); LIMIT = 70, 250; os.makedirs(D, exist_ok=True)
def scene(top):
    p = os.path.join(D, f"glow{top:g}.dng"); s = os.path.join(D, f"glow{top:g}.npy")
    if not (os.path.exists(p) and os.path.exists(s)):
        subprocess.run([sys.executable, os.path.join(H0, "glow_scene.py"), p, str(top)], check=True, stdout=subprocess.DEVNULL); i = G.scene(top); l = np.log2((i / np.array(G.K.NEUTRAL, np.float32)).mean(-1)); h, w = l.shape; np.save(s, l[:h // 4 * 4, :w // 4 * 4].reshape(h // 4, 4, w // 4, 4).mean((1, 3)).astype(np.float32))
    return p, np.load(s)
def soft(a, r=1): return sum(np.roll(a, (y, x), (0, 1)) for y in range(-r, r + 1) for x in range(-r, r + 1)) / (2 * r + 1) ** 2
def slope(a, k=3): d = lambda ax: np.roll(a, -k, ax) - np.roll(a, k, ax); return np.sqrt(sum((d(ax) ** 2 if a.ndim == 2 else (d(ax) ** 2).sum(-1)) for ax in (0, 1)))
def measure(films, options=(), top=2.0, keep=False):
    p, light = scene(top); jobs = "".join(f"build/band/s_{f}.jpg {f} bin=4 quality=99 grain=0 {' '.join(options)}\n" for f in films); subprocess.run([os.path.join(E, "build", "filmcli.exe"), "assets", os.path.relpath(p, E).replace(os.sep, "/"), "-"], cwd=E, input=jobs.encode(), check=True, stdout=subprocess.DEVNULL); r = {}
    for f in films:
        lab = C.lab(np.asarray(show(os.path.join(D, f"s_{f}.jpg"))).astype(np.float32) / 255, False); h, w = min(lab.shape[0], light.shape[0]), min(lab.shape[1], light.shape[1]); a, b = slope(soft(lab[:h, :w])), slope(soft(light[:h, :w])); q = (a / np.maximum(b, 1e-6))[12:-12, 12:-12]; ok = b[12:-12, 12:-12] > .03; q = np.where(ok, q, 0); y, x = np.unravel_index(q.argmax(), q.shape); r[f] = (float(q.max()), float(np.percentile(q[ok], 99)), float(light[y + 12, x + 12]))
    return r
if __name__ == "__main__":
    films = [a for a in sys.argv[1:] if a[0] != "-"] or sorted(f[:-5] for f in os.listdir(os.path.join(E, "assets", "stocks"))); o = [a[1:] for a in sys.argv[1:] if a[0] == "-"]; bad = 0
    for f, (m, q, at) in measure(films, o).items(): ok = q < LIMIT[0] and m < LIMIT[1]; bad += not ok; print(f"{'ok ' if ok else 'BAD'} {f:12s} colour changes by less than {q:5.1f} per stop in 99 % of the picture, {m:6.1f} at the steepest point ({at:+.1f} stops from clipping)")
    sys.exit(bad > 0)
