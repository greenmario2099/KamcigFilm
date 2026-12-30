"""Every film as it is today (left) and as physics alone gives it (right): sensitivity, scatter, halation, development, inhibitor, crystals as measured, print paper. No punch curve, no fitted tone curves, no exaggerated grain."""
import sys, json, os, numpy as np; from PIL import Image, ImageDraw
sys.path.insert(0, "../tests"); import maker as m, samples, reference as ref; from films import all as films
def lamps(root, name, wide=420, film=None):
    """the photo; where the sensor was full, the real light was brighter: two stops are assumed, which lets lamps and sky glow as they do on film"""
    X = samples.photo(root, name, wide, film); top = samples.photo.top; return X * (1 + 3 * np.clip((top - .9) / .1, 0, 1) ** 2)[..., None]
if __name__ == "__main__":
    root, old, out, name = sys.argv[1:5]; hint = float(np.clip(json.load(open(f"{root}/testdata/{name}/meta.json"))["ev"], -3, 3)); LIGHT = {}; cells = []
    for file, title, r in films():
        if r["light"] not in LIGHT: LIGHT[r["light"]] = lamps(root, name, film=r["light"])
        X = LIGHT[r["light"]]; f = m.build(r); E = X @ m.build(m.copy_of())["xyz2exp"].T; ae = ref.auto_exposure(np.repeat(np.repeat(np.maximum(E, 0), 4, 0), 4, 1)) / .18; a = m.develop(np.maximum(X @ f["xyz2exp"].T, 1e-5) * (2. ** hint / .18 if r.get("fixed") else ae ) * r.get("gain", 1), f, pix=36000 / X.shape[1], seed=1); a = Image.fromarray((np.clip(a, 0, 1) * 255 + .5).astype(np.uint8)); w = Image.open(f"{old}/{file}.jpg").convert("RGB").resize(a.size, Image.LANCZOS)
        c = Image.new("RGB", (2 * a.width + 6, a.height + 4)); c.paste(w, (0, 0)); c.paste(a, (a.width + 2, 0)); d = ImageDraw.Draw(c)
        for x, s in ((0, f"{title}: today"), (a.width + 2, "physics")): d.rectangle((x, 0, x + 8 + 6.2 * len(s), 15), fill="black"); d.text((x + 4, 2), s, fill="white")
        cells.append(np.array(c))
    while len(cells) % 3: cells.append(np.zeros_like(cells[0]))
    Image.fromarray(np.concatenate([np.concatenate(cells[i:i + 3], 1) for i in range(0, len(cells), 3)])).save(out, quality=90)
