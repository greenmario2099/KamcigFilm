"""Writes assets/library.bin, from which the app calculates films (host/maker.h): what real layers see, their curves, dyes, grain, the papers, and the recipes of the built-in films."""
import os, struct, sys, numpy as np
import maker as m, spectral as sp, stock as st, films, measured as me
OUT = os.path.join(sp.HERE, "..", "assets", "library.bin"); HEAD, SIZE, MOST = 32, 32, 6; X = np.linspace(-4, 4, 1024); f = lambda a: np.asarray(a, "<f4").tobytes(); text = lambda s, n: s.encode()[:n - 1].ljust(n, b"\0")
class Shelf:
    """a numbered list of named things; the same thing is stored once"""
    def __init__(s): s.names, s.data = [], []
    def put(s, name, bytes_):
        if name not in s.names: s.names.append(name); s.data.append(bytes_)
        return s.names.index(name)
SENS, DYE, BASE, CURVE, GRAIN, PAPER = (Shelf() for _ in range(6)); COLOUR = ("red", "green", "blue")
def grain(name, d, s):
    d, s = np.asarray(d, float), np.asarray(s, float)
    if len(d) > 96: q = np.unique(np.round(np.linspace(0, len(d) - 1, 96)).astype(int)); d, s = d[q], s[q]
    return GRAIN.put(name, text(name, 32) + struct.pack("<i", len(d)) + f(np.pad(d, (0, 96 - len(d)), mode="edge")) + f(np.pad(s, (0, 96 - len(s)), mode="edge")))
def curve(name, v): return CURVE.put(name, text(name, 32) + f(np.interp(X, m.FINE, v)))
def real(prof):
    """everything one real film offers"""
    p = sp.profile(prof); n = [f"{prof}/{c}" for c in COLOUR]; D = (st.ndtr((m.FINE[:, None, None] - p["centers"]) / p["sigmas"]) * p["amps"]).sum(2)
    for c in range(3): SENS.put(n[c], text(n[c], 32) + f(p["sens"][:, c])); DYE.put(n[c], text(n[c], 32) + f(p["dye"][:, c])); curve(n[c], D[:, c])
    BASE.put(prof, text(prof, 32) + f(p["base"]))
def paper(name):
    q = m.Print(name, .17, np.zeros(81)); pr = q.pr; E, D = np.asarray(pr["logE"], float), np.asarray(pr["D"], float)
    if len(E) > 128: k = np.linspace(E[0], E[-1], 128); D = np.stack([np.interp(k, E, D[:, c]) for c in range(3)], 1); E = k
    n = len(E); E, D = np.pad(E, (0, 128 - n), mode="edge"), np.pad(D, ((0, 128 - n), (0, 0)), mode="edge"); return PAPER.put(name, text(name, 32) + struct.pack("<2if", (3 if q.cinema else 4) if q.slide else 5 if q.scan else 2 if q.silver else int(q.cinema), n, 3200. if name == "kodak_2383" else 3000.) + f(E) + f(D) + f(pr["base"]) + f(pr["sens"]) + f(pr["dye"]))
def numbers(id_, r, papers, look):
    """a recipe as the list of numbers that host/maker.h reads"""
    v = np.zeros(HEAD + MOST * SIZE + MOST * MOST + 8); t = r.get("turned") or {}; lamp = r.get("lamp"); tint = r.get("tint"); L = r["layers"]; n = len(L)
    v[:26] = [n, paper(papers[0][0]), paper(papers[1][0]), r["light"], papers[0][1], papers[1][1], r["base_um"], r["plate"], r["width_mm"], 1 if lamp is not None else 2 if tint is not None else 0, *(lamp if lamp is not None else tint if tint is not None else (0, 0, 0)), bool(t), t.get("absorb", 0), t.get("yellow", 0), t.get("blue", 0), BASE.names.index(r["base_of"]), *look]
    for i, l in enumerate(L):
        like, c = l["like"]; here = f"{like}/{COLOUR[c]}"; own = f"{id_}/{l['name']}"; s = SENS.put(own, text(own, 32) + f(l["sees"])) if l.get("sees") is not None else SENS.names.index(here); k = "rgb"[c]
        if l.get("curve") is not None: q = curve(own, l["curve"])
        else: q = CURVE.names.index(here)
        if l.get("grain"): g = grain(own, *l["grain"])
        else: kd = np.array(st.KOD["D"][k]); kd = np.maximum.accumulate(kd - kd[0]) + 1e-6 * np.arange(len(kd)); g = grain("kodak_vision3_500t/" + COLOUR[c], kd, st.KOD["sigma48"][k])
        v[HEAD + i * SIZE:][:23] = [s, l["peak"] or 0, l["width"], l["shift"], q, l["speed"], l["contrast"], l["density"], DYE.names.index(f"{l['dye_like'][0]}/{COLOUR[l['dye_like'][1]]}"), l["dye_peak"] or 0, l["dye_width"], l["dye_shift"], l["dye"], g, l["crystal"], l["crystal0"], l["coverage"], l["spread"], l["cloud"], l["core"], l["tail"], l["tail_share"], l["halation"]]
        v[HEAD + MOST * SIZE + i * MOST:][:n] = np.array(r["inhibit"])[i]
    return v
EXTRA = ["kodak_portra_400", "kodak_portra_160", "kodak_portra_800", "kodak_gold_200", "kodak_ektar_100", "kodak_vision3_500t", "kodak_vision3_250d", "kodak_vision3_50d", "fujifilm_c200", "fujifilm_pro_400h", "fujifilm_f500", "fujifilm_velvia_100", "fujifilm_provia_100f"]
# soft and hard paper of the Punch slider, and where the slider starts (the user's choice: normal paper for Pro 400H, C200 and Mono, hard paper for the rest)
CINEMA = (("kodak_2383", .12), ("kodak_2393", .105)); FUJI = ((films.FUJI, .17), (films.ULTRA, .135)); SILVER = (("ilford_multigrade_2", .17), ("ilford_multigrade_4", .135))
SHELF = dict(twilight640=(CINEMA, 0), night500=(CINEMA, 0), redscale=(CINEMA, 0), cine500=(CINEMA, 1), day250=(CINEMA, 1), day50=(CINEMA, 1), inverse500=(CINEMA, 1), fuji200=(FUJI, 0), fuji400h=(FUJI, 0), mono400=(SILVER, 0), angels500=((("fujifilm_fcp", .09), ("kodak_2393", .08)), 0), angelsmono=((("ilford_multigrade_3", .11), ("ilford_multigrade_4", .16)), 0))
for _k, _v in films.SLIDES.items(): SHELF[_k] = ((("slide_projector", _v), ("slide_table", _v)), 0)
NOTE = dict(velvia100="Slide film for landscapes: deep, glowing colour", provia100="Slide film: clean, cool and true to life", twilight640="Rosy light, purple shadows, red glow", night500="Tungsten film with a warm glow around lights", cine500="Clean tungsten cinema film", day250="Cinema film for daylight", day50="Finest grain, made for sun", fuji200="Everyday Fuji green", fuji400h="Cool and gentle, with a fourth layer", mono400="Black and white, like Tri-X", angels500="Neon nights after Fallen Angels: green tubes, amber lamps, deep black", angelsmono="Fallen Angels' spoiled scenes on hard black-and-white film", inverse500="Colours swapped, red turns blue", redscale="Loaded back to front, black to red to yellow")
def write():
    for p in EXTRA: real(p)
    for p in ("kodak_portra_endura", "kodak_supra_endura", "kodak_ultra_endura", films.FUJI, "kodak_2383", "kodak_2393", "fujifilm_fcp", *(f"ilford_multigrade_{g}" for g in ("00", "0", "1", "2", "3", "4", "5")), "slide_projector", "slide_table", "scanner", "scanner_hard", "scanner_mono", "scanner_mono_hard"): paper(p)
    o = []
    for id_, name, r in films.all():
        papers, punch = SHELF[id_]; fixed = bool(r.get("fixed")); v = numbers(id_, r, papers, [r.get("grain", 1.), punch, not fixed, 1, 0 if fixed else 2, 0 if fixed else .5, int(fixed) + 2 * bool(r.get("tinted")), r.get("mood", .25)]); o.append(text(id_, 24) + text(name, 40) + text(NOTE[id_], 72) + f(v))
    eye = sp.cmf() * sp.planck(5400.)[:, None]; b = b"LIB1" + struct.pack("<8i", *(len(s.names) for s in (SENS, DYE, BASE, CURVE, GRAIN, PAPER)), len(o), 0) + f(m.BASIS) + f(eye) + b"".join(b"".join(s.data) for s in (SENS, DYE, BASE, CURVE, GRAIN, PAPER)) + b"".join(o)
    open(OUT, "wb").write(b); return len(b), [len(s.names) for s in (SENS, DYE, BASE, CURVE, GRAIN, PAPER)], len(o)
if __name__ == "__main__": print(write())
