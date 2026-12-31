"""Do the film files made by host/maker.h give the colours of the exact model (film/maker.py)? The steps of the shaders are repeated here with the numbers from the file, for grey and coloured
light from 7 stops below to 6 above middle grey. Also: scatter, glow, grain and filter tables against the exact ones."""
import os, sys, struct, subprocess, numpy as np
E = os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."); sys.path[:0] = [os.path.join(E, "film"), os.path.join(E, "tests")]; os.chdir(E); import maker as m, stock as st, films, pack, optics, library as lb
def read(path):
    b = open(path, "rb").read(); h = struct.unpack("<4s7I", b[:32]); assert h[0] == b"FILM" and h[1] == 7, h; o = dict(nt=h[2], ln=h[3], np=h[4], mono=h[5], light=h[6], n=h[7]); at = 72
    def take(*s, t="<f4"):
        nonlocal at
        k = int(np.prod(s)); v = np.frombuffer(b, t, k, at).reshape(s); at += v.nbytes; return v.astype(float) if t != "<i4" else v
    o["extra"], o["range"], o["couple"] = take(10), take(2, 3), take(6, 6); o["groups"] = [dict(xyz=take(3, 3), hal=take(3), cloud=take(3), shift=take(3), glow=take(64, 3), pitch=take(o["np"]), U=take(o["np"], 2, 5, 3), V=take(o["np"], 2, 5, 3), curves=take(3, o["nt"], 4, t="<f2")[..., :3], two=take(5, 2, 3, 3), rain=take(768, 4, t="<f2")[:, :3]) for _ in range(2 if o["n"] > 3 else 1)]
    if o["n"] > 3: k = int(take(1, t="<i4")[0]); o["spec"] = take(2, k, 3, 4)
    o["look"] = take(2, o["ln"], o["ln"], o["ln"], 4, t="<f2")[..., :3]; assert at == len(b), (at, len(b)); return o
def table(T, u):
    """trilinear reading, u = 0..1 for x, y, z; T is stored z, y, x"""
    n = T.shape[0]; q = np.clip(u, 0, 1) * (n - 1); a = np.minimum(q.astype(int), n - 2); t = q - a; o = 0
    for k in range(8): b = [(k >> i) & 1 for i in range(3)]; w = np.prod([t[:, i] if b[i] else 1 - t[:, i] for i in range(3)], 0); o = o + w[:, None] * T[a[:, 2] + b[2], a[:, 1] + b[1], a[:, 0] + b[0]]
    return o
def colour(f, X, punch):
    n = f["n"]; G = f["groups"]; L = np.concatenate([np.maximum(X @ g["xyz"].T, 1e-6) for g in G], 1); e = np.log2(L); g_ = np.linspace(-4, 4, f["nt"]) * np.log2(10); c = np.concatenate([g["curves"] for g in G], 2); k = L.shape[1]
    D = np.stack([np.interp(e[:, i], g_, c[0, :, i]) for i in range(k)], 1); d = np.stack([np.interp(e[:, i] - D @ f["couple"][i, :k], g_, c[1, :, i]) for i in range(k)], 1); lo, hi = f["range"]
    if n <= 3: return [table(f["look"][w], (d - lo) / (hi - lo)) for w in (0, 1)]
    q = f["spec"]; return [table(f["look"][w], (np.log10(np.maximum(np.exp(-d @ q[w, :, 1:, :3].reshape(-1, 6).T) @ q[w, :, 0, :3], 1e-30)) - lo) / (hi - lo)) for w in (0, 1)]
if __name__ == "__main__":
    out = "build/made"; os.makedirs(out, exist_ok=True); subprocess.run([os.path.abspath("build/makefilm.exe"), "assets/library.bin", out], check=True, stdout=subprocess.DEVNULL); rng = np.random.default_rng(5); bad = 0
    greys = m.sp.D50 * 2. ** np.arange(-7, 6.1, .5)[:, None]; C = m.sp.lab2xyz(m.sp.CHECKER) / .18; X = np.concatenate([greys] + [C * 2. ** s for s in (-4, -2, 0, 2)])
    for id_, name, r in films.all():
        f = read(f"{out}/{id_}.film"); papers, _ = lb.SHELF[id_]; worst = []
        for w in (0, 1):
            q = dict(r, paper=papers[w][0], mid=papers[w][1])
            if w and r.get("lamp") is not None:      # hard paper: the same tint of middle grey, as made_print does it
                g = m.build(r); veil = g["dye"] @ g["top"]; a = m.Print(papers[0][0], papers[0][1], g["base"], veil); b = m.Print(q["paper"], q["mid"], g["base"], veil); Dm = np.array([np.interp(0, m.GRID, g["D"][:, i]) for i in range(3)])[None]; x = a.look(a.dev(a.light(Dm, g["dye"]) + np.array(r["lamp"])))[0]; x = x * q["mid"] / papers[0][1]; at = st.least_squares(lambda e: (b.look(b.dev(e)) - x) / x, b.middle); q["lamp"] = (at - b.light(Dm, g["dye"])[0]).tolist()
            exact = m.build(q); want = m.develop(np.maximum(X @ exact["xyz2exp"].T, 1e-6), exact); d = 255 * np.abs(colour(f, X, w)[w] - want).max(1); worst.append((np.median(d), np.quantile(d, .95), d.max()))
        g = f["groups"][0]; blur = pack.split_scatter(np.array([st.scatter_kernel((l["tail_share"], l["core"], l["tail"]), g["pitch"][11]) for l in (r["layers"] * 3)[:3]])); full = lambda U, V: np.einsum("pac,pbc->abc", U, V); tail = np.abs(full(*blur) - full(g["U"][11], g["V"][11])).max(); st.PLATE = r["plate"]; ring = np.abs(st.halo(np.arange(64) * 28., r["base_um"], r["layers"][0]["halation"]) * 1e6 / g["glow"][:, 0] - 1).max(); st.PLATE = .9
        e = m.build(r); S = np.array([l @ np.eye(3) for l in g["xyz"]]); xyz = np.abs(S - e["xyz2exp"][:3] if f["n"] >= 3 else S[:1] - e["xyz2exp"]).max(); grain = np.abs(g["curves"][2, :, 0] / np.sqrt(st.A48) - e["sigma"][:, 0]).max() / e["sigma"][:, 0].max(); most = 3.5 if id_ in films.SLIDES else 2; ok = worst[0][1] < most and worst[1][1] < most and tail < 1e-4 and ring < 1e-3 and xyz < 1e-4 and grain < 1e-2; bad += not ok
        print(f"{name:15s} colour, 255 steps, soft paper: median %.2f 95%% %.2f worst %.1f | hard: %.2f %.2f %.1f" % (*worst[0], *worst[1]), f"| blur {tail:.0e} glow {ring:.0e} light {xyz:.0e} grain {grain:.0e}", "" if ok else "FAILED")
    sys.exit(int(bad))
