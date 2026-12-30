"""Writes every film stock as one compact file for the phone, plus the colour profile embedded in saved photos.

Format of a .film file (little endian): see FilmStock in host/film.h, which reads exactly this order."""
import os, struct, sys, numpy as np
import spectral as sp, stock as st, pack, punch, twilight as tw, reference as ref, optics
OUT = os.path.join(sp.HERE, "..", "assets"); PITCH = np.geomspace(4, 80, 28); LN = 33; L2 = np.log2(10)
CLOUD = (3.0, 3.0, 5.0)      # dye cloud radius (gaussian sigma, um) in 500T; the blue layer holds the largest crystals; finer films scale with their grain
# file, name shown, profile, paper, light it is balanced for (K), grain relative to Kodak 500T, halation per layer, special treatment
STOCKS = [
    ("night500", "Night 500T", "kodak_vision3_500t", "kodak_2383", 3200, 1.0, (.11, .03, .012), ""),            # 500T without its anti-halation layer
    ("inverse500", "Inverse 500T", "kodak_vision3_500t", "kodak_2383", 3200, 1.0, (.012, .03, .11), "inverse"),  # wavelength order reversed
    ("mono400", "Mono 400", "kodak_vision3_500t", "kodak_2383", 5500, 1.0, (.08, .08, .08), "mono"),
    ("cine500", "Cinema 500T", "kodak_vision3_500t", "kodak_2383", 3200, 1.0, (.011, .003, .001), ""),
    ("day250", "Daylight 250D", "kodak_vision3_250d", "kodak_2383", 5500, .75, (.011, .003, .001), ""),
    ("day50", "Daylight 50D", "kodak_vision3_50d", "kodak_2383", 5500, .50, (.011, .003, .001), ""),
    ("portra160", "Portra 160", "kodak_portra_160", "kodak_portra_endura", 5500, .60, (.022, .006, .002), ""),
    ("portra400", "Portra 400", "kodak_portra_400", "kodak_portra_endura", 5500, .80, (.022, .006, .002), ""),
    ("portra800", "Portra 800", "kodak_portra_800", "kodak_portra_endura", 5500, 1.10, (.022, .006, .002), ""),
    ("gold200", "Gold 200", "kodak_gold_200", "kodak_portra_endura", 5500, .90, (.03, .008, .003), ""),
    ("ektar100", "Ektar 100", "kodak_ektar_100", "kodak_portra_endura", 5500, .55, (.022, .006, .002), ""),
    ("fuji200", "Fuji C200", "fujifilm_c200", "fujifilm_crystal_archive_typeii", 5500, .95, (.03, .008, .003), ""),
    ("fuji400h", "Fuji Pro 400H", "fujifilm_pro_400h", "fujifilm_crystal_archive_typeii", 5500, .95, (.022, .006, .002), ""),
]

def make(profile, paper, light, special):
    mid = .12 if paper.startswith("kodak_23") else .17; s = st.build(profile, light, paper=paper, mid=mid, contrast=.9 if paper.startswith("kodak_23") else 1.0); coupler = st.COUPLER.T * L2; mono = 0
    if special == "inverse": s["xyz2exp"] = s["xyz2exp"][::-1].copy()
    if special == "mono":                                           # one evenly sensitive layer, published granularity of a classic 400-speed film, neutral print
        T = sp.planck(light); w = np.where((sp.WL >= 390) & (sp.WL <= 650), 1.0, 0) * T; row = (w / w.sum()) @ sp.smooth_reflectance_basis(sp.planck(5003)); s["xyz2exp"] = np.stack([row] * 3); coupler = coupler * 0; mono = 1
        E = np.linspace(st.LE0, st.LE1, st.NT); D3 = s["D"]; Y = st.encode(st.soft_gamut(s["look"](D3))) @ [.229, .692, .079]; g = s["D"][:, 1]; s["D"] = np.stack([g] * 3, 1); s["before"] = np.stack([s["before"][:, 1]] * 3, 1); s["amps"] = np.stack([s["amps"][1]] * 3)
        for c in range(3):
            for i in range(3): s["before"][:, c, i] = st.ndtr((E - s["p"]["centers"][1, i]) / s["p"]["sigmas"][1, i])
        s["sigma48"] = np.stack([.017 * np.sqrt(np.maximum(g, .02) / 1.0) + .002] * 3, 1); gg, k = np.unique(np.round(g, 6), return_index=True); s["mono_look"] = lambda d: np.interp(d.mean(-1), gg, Y[k])
    return s, coupler, mono

def look(s, mono):
    lo, hi = -.15, max(2.25, float(s["amps"].sum(1).max()) + .15); a = np.linspace(lo, hi, LN); g = np.stack(np.meshgrid(a, a, a, indexing="ij"), -1)
    v = np.repeat(s["mono_look"](g)[..., None], 3, -1) if mono else st.encode(st.soft_gamut(s["look"](g.reshape(-1, 3)))).reshape(LN, LN, LN, 3); t = np.ones((LN, LN, LN, 4)); t[..., :3] = v.transpose(2, 1, 0, 3); p = t.copy(); p[..., :3] = punch.look(t[..., :3], s); return lo, hi, np.concatenate([t, p])       # natural print, then punchy print

def save(file, name, mono, light, xyz2exp, coupler, hal, cloud, per_stop, lo, hi, overlap, fog, burnt, extra, glow, scatter_fit, C, t, seen):
    """one film file. seen = what each layer sees per wavelength, for the lens filters (optics.py). extra = lamp boost, less glow for wide skies, plain camera reading, then the film's own settings: kelvin, mood, grain, punch, auto exposure, rebuild highlights"""
    f = lambda a: np.asarray(a, np.float32).tobytes(); W = [pack.split_scatter(np.array([st.scatter_kernel(v, p) for v in scatter_fit])) for p in PITCH]; U, V = (np.array([w[k].reshape(10, 3) for w in W]) for k in (0, 1)); assert len(extra) == 9 and np.shape(glow) == (tw.N, 3)
    b = struct.pack("<4s6I40s", b"FILM", 6, st.NT, LN, len(PITCH), mono, int(light), name.encode()) + b"".join(f(v) for v in (xyz2exp, coupler, hal, cloud, per_stop, [lo, hi, st.LE0 * L2, st.LE1 * L2], overlap, fog, burnt, extra, glow, PITCH, U, V)) + np.asarray(C, np.float16).tobytes() + np.asarray(t, np.float16).tobytes() + f(optics.two_colour(seen)) + np.c_[optics.rainbow(seen), np.ones(optics.STEPS)].astype(np.float16).tobytes()
    os.makedirs(OUT + "/stocks", exist_ok=True); open(f"{OUT}/stocks/{file}.film", "wb").write(b); return len(b)

def write(file, name, profile, paper, light, grain, hal, special):
    s, coupler, mono = make(profile, paper, light, special); lo, hi, t = look(s, mono); per_stop = pack.scan_shift(s, 1.0)
    dens = np.stack([s["before"][:, c] @ s["amps"][c] for c in range(3)], 1); sg = np.stack([np.interp(dens[:, c], s["D"][:, c], s["sigma48"][:, c]) for c in range(3)], 1) * np.sqrt(st.A48) * grain; C = np.zeros((3, st.NT, 4)); C[0, :, :3], C[1, :, :3], C[2, :, :3] = s["D"], dens, sg
    ring = np.repeat(st.halation_psf(np.arange(tw.N) * tw.STEP)[:, None], 3, 1) * 1e6; return save(file, name, mono, light, s["xyz2exp"], coupler, hal, np.array(CLOUD) * grain ** .5, per_stop, lo, hi, np.eye(3), np.zeros(3), np.zeros(4), [2, .5, 0, 0, .25, 2.8, 1, 1, 1], ring, s["scatter_fit"], C, t, optics.seen(sp.profile(profile), light, special))

def write_twilight(file, name, light, f):      # and Redscale, which is the same film loaded back to front
    a, b = tw.table(f, LN); t = np.ones((2 * LN, LN, LN, 4)); t[:LN, ..., :3], t[LN:, ..., :3] = a.transpose(2, 1, 0, 3), b.transpose(2, 1, 0, 3); x = np.linspace(st.LE0, st.LE1, st.NT) * L2; C = np.zeros((3, st.NT, 4))
    for c in range(3): C[0, :, c] = C[1, :, c] = tw.PER * x + 1.2; C[2, :, c] = np.interp(x, tw.GRAIN_AT, tw.GRAIN[c]) * tw.PER * 8.82
    return save(file, name, 0, light, f["xyz2exp"], np.zeros((3, 3)), f["halation"], np.full(3, tw.CLOUD), np.full(3, tw.PER), tw.LO, tw.HI, f["overlap"], f["fog"], np.r_[f["burnt"], 1], [0, 0, 1, 0, .25, f.get("grain", 1), 0, 0, 0], f["ring"] * 1e6, tw.scatter(), C, t, optics.seen_by_matrix(f["xyz2exp"]))

def write_plain(file, name):
    """the photo without film, for comparing: neutral colour and a simple tone curve, no glow, no blur, no grain unless asked for"""
    D65 = np.array([.95047, 1, 1.08883]); X = st.P3 @ np.linalg.inv(tw.BR) @ np.diag((tw.BR @ D65) / (tw.BR @ tw.D50)) @ tw.BR; x = np.linspace(st.LE0, st.LE1, st.NT) * L2; C = np.zeros((3, st.NT, 4)); C[0, :, :3] = C[1, :, :3] = (tw.PER * x + 1.2)[:, None]
    for c in range(3): C[2, :, c] = np.interp(x, tw.GRAIN_AT, tw.GRAIN[c]) * tw.PER * 8.82
    l = .18 * 2 ** ((np.linspace(tw.LO, tw.HI, LN) - 1.2) / tw.PER); e = st.encode(np.clip(1.18 * l * (1 + l / 16) / (1 + l), 0, 1)); s = np.clip(e - .07 * np.sin(2 * np.pi * e), 0, 1); t = np.ones((2 * LN, LN, LN, 4))
    for k, v in enumerate((e, s)): t[k * LN:(k + 1) * LN, ..., 0], t[k * LN:(k + 1) * LN, ..., 1], t[k * LN:(k + 1) * LN, ..., 2] = v[None, None], v[None, :, None], v[:, None, None]
    return save(file, name, 0, 5500, X, np.zeros((3, 3)), np.zeros(3), np.full(3, 3.), np.full(3, tw.PER), tw.LO, tw.HI, np.eye(3), np.zeros(3), np.zeros(4), [0, 0, 0, 0, 0, 0, 0, 1, 1], np.ones((tw.N, 3)), np.array([[0, .3, .5]] * 3), C, t, optics.seen_by_matrix(X))

def icc_display_p3(linear=False):
    """a 500-byte Display P3 profile: three primaries (adapted to D50) and the sRGB curve, or no curve for files in linear light"""
    s15 = lambda *v: b"".join(struct.pack(">i", int(round(x * 65536))) for x in v); xyz = lambda *v: b"XYZ \0\0\0\0" + s15(*v); u = lambda t: b"mluc\0\0\0\0" + struct.pack(">IIHHII", 1, 12, 0x656e, 0x5553, 2 * len(t), 28) + t.encode("utf-16-be"); pad = lambda b: b + b"\0" * (-len(b) % 4)
    para = b"para\0\0\0\0" + (struct.pack(">HH", 0, 0) + s15(1.0) if linear else struct.pack(">HH", 3, 0) + s15(2.4, 1 / 1.055, .055 / 1.055, 1 / 12.92, .04045)); t = [(b"desc", u("Display P3 linear" if linear else "Display P3")), (b"cprt", u("Public domain")), (b"wtpt", xyz(.9642, 1, .8249)), (b"rXYZ", xyz(.51512, .2412, -.00105)), (b"gXYZ", xyz(.29198, .69225, .04189)), (b"bXYZ", xyz(.1571, .06657, .78407)), (b"rTRC", para), (b"gTRC", para), (b"bTRC", para)]
    pos = 128 + 4 + 12 * len(t); tab = struct.pack(">I", len(t)); body = b""; curve = None
    for k, d in t:
        if k in (b"gTRC", b"bTRC"): tab += k + struct.pack(">II", curve, len(d)); continue
        if k == b"rTRC": curve = pos + len(body)
        tab += k + struct.pack(">II", pos + len(body), len(d)); body += pad(d)
    n = pos + len(body); return struct.pack(">I4sI4s4s4s12s4s4sIIIIII", n, b"\0\0\0\0", 0x04000000, b"mntr", b"RGB ", b"XYZ ", b"\x07\xea\0\x0c\0\x1d\0\0\0\0\0\0", b"acsp", b"\0\0\0\0", 0, 0, 0, 0, 0, 0) + s15(.9642, 1, .8249) + b"\0" * 48 + tab + body

if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True); open(f"{OUT}/p3.icc", "wb").write(icc_display_p3()); open(f"{OUT}/p3linear.icc", "wb").write(icc_display_p3(True)); pick = sys.argv[1:]
    # Since version 0.8 only the films set aside and "No film" are made here, so that photos taken with them keep their look. All others come from recipes: library.py, then host/makefilm.c
    if "twilight640" in pick: print("Twilight 640T", write_twilight("twilight640", "Twilight 640T", 3200, tw.film()) // 1024, "KB")
    if "redscale" in pick: print("Redscale", write_twilight("redscale", "Redscale", 5500, tw.redscale()) // 1024, "KB")
    if not pick or "plain" in pick: print("No film", write_plain("plain", "No film") // 1024, "KB")
    for k in STOCKS:
        if k[0] in pick or (not pick and k[0] in ("portra160", "portra400", "portra800", "gold200", "ektar100")): print(k[1], write(*k) // 1024, "KB")
    from PIL import ImageCms; import io
    for lin in (False, True): q = ImageCms.ImageCmsProfile(io.BytesIO(icc_display_p3(lin))); print("colour profile accepted:", ImageCms.getProfileDescription(q).strip(), len(icc_display_p3(lin)), "bytes")
