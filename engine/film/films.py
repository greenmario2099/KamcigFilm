"""All films of the app as recipes made of physical properties, the one place that says what each of them is. Sources: results/evidence/film_physics.txt."""
import json, numpy as np, maker as m, measured as me, stock as st, spectral as sp, physical as ph
REST = {"portra160", "portra400", "portra800", "gold200", "ektar100"}      # set aside on 30 December 2026: too much alike. Photos taken with them still need their film files
PREMIER, PRINT, FUJI, ULTRA, GRADE2 = "kodak_2393", "kodak_2383", "fujifilm_crystal_archive_typeii", "kodak_ultra_endura", "ilford_multigrade_2"
# file, name, profile, light, paper, grey of the print, glow per layer (share of the light that comes back from the film base), special
FILMS = [
    ("night500", "Night 500T", "kodak_vision3_500t", 3200, PRINT, .12, (.09, .018, .008), "solved"),      # 500T without its black backing, developed like a still film
    ("cine500", "Cinema 500T", "kodak_vision3_500t", 3200, PREMIER, .105, (.011, .003, .0001), ""),
    ("day250", "Daylight 250D", "kodak_vision3_250d", 5500, PREMIER, .105, (.011, .003, .0001), ""),
    ("day50", "Daylight 50D", "kodak_vision3_50d", 5500, PREMIER, .105, (.011, .003, .0001), ""),
    ("velvia100", "Velvia 100", "fujifilm_velvia_100", 5500, "slide_projector", 10 ** -.85, (.011, .003, .0001), "slide"),
    ("provia100", "Provia 100F", "fujifilm_provia_100f", 5500, "slide_projector", 10 ** -.85, (.011, .003, .0001), "slide"),
    ("fuji200", "Fuji C200", "fujifilm_c200", 5500, FUJI, .17, (.03, .008, .0003), ""),
    ("fuji400h", "Fuji Pro 400H", "fujifilm_pro_400h", 5500, FUJI, .17, (.022, .006, .0002), ""),
    ("angels500", "Angels 500T", "fujifilm_f500", 3200, "fujifilm_fcp", .09, (.05, .05, .05), "angels"),      # after Fallen Angels (1995); glow: the old wide-angle lens with its attachment, colourless
    ("angelsmono", "Angels Mono", "fujifilm_f500", 3200, "ilford_multigrade_3", .11, (.08, .08, .08), "angels mono"),
    ("mono400", "Mono 400", "kodak_vision3_500t", 5500, GRADE2, .17, (.02, .02, .02), "mono"),
    ("inverse500", "Inverse 500T", "kodak_vision3_500t", 3200, PREMIER, .105, (.0001, .003, .011), "inverse"),
]
SLIDES = dict(velvia100=10 ** -.85, provia100=10 ** -.85)      # brightness of middle grey on the slide. Data sheets: density 1.0 at log H = -1, the exposure of a grey card at ISO 100, of which 0.15 is clear film
ISO = dict(velvia100=100, provia100=100, twilight640=640, night500=500, cine500=500, day250=250, day50=50, fuji200=200, fuji400h=400, mono400=400, inverse500=500, redscale=200, angels500=500, angelsmono=500)
BARE, BACK = (.47, .07, .004), (.47, .04, .004)      # Twilight and Redscale; no layer against halation at all: measured around lamps in AaronFilm's Twilight; its halo is that of a 125 um base
def solved(name, glow, crystal=1.):
    """a film from physical.json: curves solved from the grey scale it has to have, everything else real or fitted"""
    q = json.load(open(ph.FILE))[name]; v = np.array(q["v"]); base = tuple(q["base"]); F = ph.Film(base, name == "redscale", ph.GRAIN[name]); greys = ph.target(name)(sp.D50 * 2. ** ph.STOPS[:, None]); (K, S, dye, lamp, hard), curve, _, _, _ = F.tables(v, greys); r = me.film(name, base[0], base[1], base[2], glow)
    for c, l in enumerate(r["layers"]): l.update(shift=float(v[9 + c]), dye_shift=float(v[12 + c]), curve=curve[:, c], crystal=l["crystal"] * crystal, coverage=(ph.GRAIN[name][0] / ph.GRAIN[name][c]) ** 2)
    r.update(inhibit=K.tolist(), lamp=lamp.tolist(), print_contrast=float(hard), mid=base[3], base_um=125.)
    if name == "redscale": r["turned"] = dict(zip(("absorb", "yellow", "blue"), map(float, v[20:23])))
    return r
def angels_base():
    """Angels 500T before it is told what light to call normal: balanced for 4200 K, neutral print"""
    file, _, prof, light, paper, mid, glow, special = next(x for x in FILMS if x[0] == "angels500"); r = me.film(file, prof, paper, light, glow, special); r.update(print_contrast=1., mid=mid, light=4200); return r
NEON = (0., .179, .249)      # the one filter in the printer that makes neon-lit walls, tunnels and lamps look as in 59 frames of Fallen Angels (tests/evidence_angels.py)
DARK = .18      # and printed that much darker: half of all the frames show lies below L* 12
def neon(r, colour):
    """What the app calls neutral light becomes the light of a neon tube: each layer gets as much light as a tube would give it, and the print keeps the filter found above"""
    r["light"] = 4200; r["tint"] = NEON if colour else (0., 0., 0.); f = m.build(r); S = f["sees"] / sp.planck(4200.)[:, None]; eye = sp.cmf()[:, 1]; W = sp.planck(4200.); gain = (me.F2 @ S) / (me.F2 @ eye) * (W @ eye) / (W @ S); lamp = f["lamp_gain"]; del r["tint"]
    for l, g in zip(r["layers"], gain): l["speed"] += float(np.log2(g))
    r["tint"] = (lamp - m.build(r)["lamp_gain"] + DARK).tolist()      # as what is added to a neutral print, so that brightness and another paper can still be chosen
def slide(r):
    """No filters between lamp and slide. All layers get the same change of speed, until middle grey is as dense as the data sheet says (Spektrafilm's curves lie 0.9 stops off)"""
    r["lamp"] = [0., 0., 0.]; a, b = -3., 3.
    for _ in range(24):
        c = (a + b) / 2
        for l in r["layers"]: l["speed"] = c
        f = m.build(r); y = 10 ** f["paper_at"](np.array([[np.interp(0, m.GRID, f["D"][:, k]) for k in range(3)]]))[0, 1]; a, b = (c, b) if y < r["mid"] else (a, c)
def all():
    o = []
    for file, name, prof, light, paper, mid, glow, special in FILMS:
        if special == "solved": r = solved(file, glow)
        else: r = me.film(file, prof, paper, light, glow, special); r.update(print_contrast=1., mid=mid)
        if special == "slide": slide(r)      # looked at as it is: clear film is white, and grey has the tint the film gives it
        if special.startswith("angels"): neon(r, special == "angels"); r.update(tinted=True, mood=.3)
        o.append((file, name, r))
    t = solved("twilight640", BARE); t["fixed"] = True; t["grain"] = ph.GRAIN["twilight640"][0]; o.insert(0, ("twilight640", "Twilight 640T", t)); b = solved("redscale", BACK); b["fixed"] = True; b["grain"] = ph.GRAIN["redscale"][0]; o.append(("redscale", "Redscale", b))
    for file, _, r in o:      # large crystals: 2.6 um in Kodak's film of ISO 450, 4.0 at ISO 750 (EP 0969318); with equal thickness their area, and so the speed, grows with the square of the width
        for l in r["layers"]: l["crystal"] = l["crystal0"] = 3.25 * (ISO[file] / 600) ** .5
    return o
if __name__ == "__main__":
    for file, name, r in all(): f = m.build(r); print(f"{name:15s} {f['n']} layers on {r['paper']:32s} middle grey {m.develop(np.maximum(sp.D50 @ f['xyz2exp'].T, 1e-6)[None], f)[0].round(3)}")
