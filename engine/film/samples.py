"""Invented films on real photos, to judge what more layers and other physics can do. Usage: samples.py testdata out.jpg photo..."""
import sys, numpy as np; from PIL import Image, ImageDraw
import maker as m, reference as ref
def films():
    c = m.copy_of; o = [("Portra 400, copied", c())]
    r = c(); m.add_layer(r, "cyan", start=1, peak=505., width=50., dye=0., inhibit_to=[.6, .1, 0], halation=0.); o.append(("4 layers: cyan-sensitive", r))
    r = c(); m.add_layer(r, "highlights", start=1, speed=-1.5, dye_peak=m.SEEN["yellow"][0], dye_width=m.SEEN["yellow"][1], dye=.7); o.append(("4 layers: golden highlights", r))
    r = c(); m.add_layer(r, "shadows", start=1, speed=5., contrast=1.2, dye_peak=m.SEEN["red"][0], dye_width=m.SEEN["red"][1], dye=1.1); o.append(("4 layers: teal shadows", r))
    r = c(); r["layers"][0].update(dye_like=("kodak_portra_400", 1)); r["layers"][1].update(dye_like=("kodak_portra_400", 0)); o.append(("3 layers: red and green dyes swapped", r))
    r = c(); r["layers"][0].update(shift=60.); r["layers"][1].update(peak=450., width=60.); r["layers"][2].update(peak=540., width=60.); o.append(("3 layers: false colour", r))
    r = c(); m.add_layer(r, "cyan", start=1, peak=505., width=50., dye=0., inhibit_to=[.5, .1, 0], halation=0.); m.add_layer(r, "highlights", start=1, speed=-1.5, dye_peak=m.SEEN["yellow"][0], dye_width=m.SEEN["yellow"][1], dye=.7); m.add_layer(r, "shadows", start=1, speed=5., contrast=1.2, dye_peak=m.SEEN["red"][0], dye_width=m.SEEN["red"][1], dye=1.1); o.append(("6 layers: all of it", r))
    r = c()
    for l in r["layers"]: l["crystal"] *= 3; l["cloud"] *= 2; l["coverage"] = .7; l["halation"] *= 8
    r["base_um"] = 260.; o.append(("3 layers: crystals 3 x wider, thick base", r)); return o
def photo(root, name, wide=560, film=None, mood=.25):
    """a test photo as XYZ light; with `film` as light falls on a film balanced for so many kelvin, like in the app"""
    ref.ROOT = root; r, meta = ref.load(name); v, _ = ref.linear(r, meta); M, _ = ref.camera_to_xyz(meta, mood if film else 0, film); c = np.array(meta["cfa"]); h, w = v.shape; h -= h % 2; w -= w % 2; q = [v[i // 2:h:2, i % 2:w:2] for i in range(4)]; rgb = np.minimum(np.stack([np.mean([q[i] for i in range(4) if c[i] == k], 0) for k in range(3)], -1), 1); k = max(1, rgb.shape[1] // wide); H, W = (n // k * k for n in rgb.shape[:2]); small = rgb[:H, :W].reshape(H // k, k, W // k, k, 3).mean((1, 3)); photo.top = small.min(-1); return small @ M.T
if __name__ == "__main__":
    F = [(n, m.build(r)) for n, r in films()]; rows = []
    for name in sys.argv[3:]:
        X = photo(sys.argv[1], name); E0 = np.maximum(X @ F[0][1]["xyz2exp"].T, 0); ae = ref.auto_exposure(np.repeat(np.repeat(E0, 4, 0), 4, 1)) / .18; tiles = []; ae0 = ae if name == sys.argv[3] else ae0
        for n, f in F:
            E = np.maximum(X @ f["xyz2exp"].T, 1e-5) * ae; a = Image.fromarray((np.clip(m.develop(E, f, pix=36000 / X.shape[1], seed=1), 0, 1) * 255 + .5).astype(np.uint8)); ImageDraw.Draw(a).rectangle((0, 0, 8 + 6.2 * len(n), 15), fill="black"); ImageDraw.Draw(a).text((4, 2), n, fill="white"); tiles.append(np.array(a))
        rows += [np.concatenate(tiles[:4], 1), np.concatenate(tiles[4:], 1)]
    X = photo(sys.argv[1], sys.argv[3], 2016)[700:1112, 500:1052]; tiles = []      # grain close up: a piece of the first photo in half resolution
    for n, k in (("crystals as in the film", 1), ("2 x wider", 2), ("4 x wider", 4), ("4 x wider, blue layer only", 0)):
        r = m.copy_of(); r["name"] = n
        for i, l in enumerate(r["layers"]):
            if k or i == 2: l["crystal"] *= k or 4; l["cloud"] *= (k or 4) ** .5
        f = m.build(r); E = np.maximum(X @ f["xyz2exp"].T, 1e-5) * ae0; a = Image.fromarray((np.clip(m.develop(E, f, pix=36000 / 2016, seed=1), 0, 1) * 255 + .5).astype(np.uint8)); ImageDraw.Draw(a).rectangle((0, 0, 8 + 6.2 * len(n), 15), fill="black"); ImageDraw.Draw(a).text((4, 2), n, fill="white"); tiles.append(np.array(a))
    rows.append(np.array(Image.fromarray(np.concatenate(tiles, 1)).resize((rows[0].shape[1], round(rows[0].shape[1] / 4 * tiles[0].shape[0] / tiles[0].shape[1]))))); w = min(r.shape[1] for r in rows); Image.fromarray(np.concatenate([r[:, :w] for r in rows])).save(sys.argv[2], quality=90)
