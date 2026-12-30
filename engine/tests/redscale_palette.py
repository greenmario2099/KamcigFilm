"""Is AaronFilm's Redscale its Twilight film with differently exposed layers? From its three pictures: which green (and blue) goes with which red in grey things. If the film
is the same, one of Twilight's curves, shifted by some stops against another, must give the same pairs. Usage: redscale_palette.py [folder with the pictures]"""
import sys, os, io, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import fit_match as F, reference as ref, punch; from PIL import Image, ImageOps, ImageCms
P = np.load(f"{ref.ROOT}/engine/film/twilight.npz")["p"]; X = np.linspace(-9.9, 6.9, 400); CURVE = [punch.pchip(F.KN, F.unpack(P)[2][c], X) for c in range(3)]      # printed light per layer against stops of light
def blocks(p, k=8): i = Image.open(p); q = i.info.get("icc_profile"); i = ImageOps.exif_transpose(i).convert("RGB"); i = ImageCms.profileToProfile(i, ImageCms.ImageCmsProfile(io.BytesIO(q)), ImageCms.createProfile("sRGB")) if q else i; a = np.asarray(i, np.float32); h, w = a.shape[:2]; return a[:h // k * k, :w // k * k].reshape(h // k, k, w // k, k, 3).mean((1, 3)).reshape(-1, 3)
EDGES = np.r_[np.arange(12, 250, 12), 254]
def greys(folder, names=("e1996649", "00205781")):      # these two show hardly anything but grey things: sky, white houses, a corridor
    a = np.concatenate([blocks(os.path.join(folder, f"aaron_AaronFilm-{n}.jpg")) for n in names]); r = []
    for lo, hi in zip(EDGES[:-1], EDGES[1:]):
        s = (a[:, 0] >= lo) & (a[:, 0] < hi)
        if s.sum() > 60: r.append([*np.median(a[s], 0), s.sum()])
    return np.array(r)
lin = lambda v: np.where(v <= .04045, v / 12.92, ((v + .055) / 1.055) ** 2.4); enc = lambda v: np.where(v <= .0031308, v * 12.92, 1.055 * np.maximum(v, 1e-9) ** (1 / 2.4) - .055)
if __name__ == "__main__":
    G = greys(sys.argv[1] if len(sys.argv) > 1 else f"{ref.ROOT}/testdata/from_phone"); M = F.bleed(P); print("grey things in AaronFilm's Redscale: red/green/blue", " ".join("%d/%d/%d" % tuple(g[:3]) for g in G)); w = np.sqrt(G[:, 3]); w /= w.sum()
    for bleed in (False, True):
        res = []
        for a in range(3):
            for b in range(3):
                for d in np.arange(-6, 3.01, .1):          # the layer behind green gets d stops more light than the one behind red
                    r, g = CURVE[a], np.interp(X + d, X, CURVE[b]); 
                    if bleed: r, g = r * M[0, 0] + g * M[0, 1], r * M[1, 0] + g * M[1, 1]
                    r8, g8 = 255 * enc(np.clip(r, 0, 1)), 255 * enc(np.clip(g, 0, 1)); o = np.argsort(r8); e = np.interp(G[:, 0], r8[o], g8[o]) - G[:, 1]; res.append((np.sqrt((w * e * e).sum()), a, b, round(d, 1), np.abs(e).max()))
        res.sort(); print("with Twilight's colour bleed:" if bleed else "curves alone:"); 
        for e, a, b, d, m in res[:5]: print(f"   red from Twilight's {'red green blue'.split()[a]:5s} curve, green from its {'red green blue'.split()[b]:5s} curve, {d:+.1f} stops: off by {e:.1f} of 255 steps, at most {m:.1f}")
