"""M1 accuracy check: GPU count method against brute force that visits every crystal."""
import os, sys, subprocess, hashlib, inspect, numpy as np
from concurrent.futures import ProcessPoolExecutor
here = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, here)
import film_model as fm
B = os.path.join(here, "build")
PATCH = [(-1,)*3, (0,)*3, (1,)*3, (2,)*3, (3,)*3, (4,)*3, (6,)*3, (1, 3, 5), (5, 2, 0)]
CH = "RGB"

def stats(t):                                   # t: (n, h, w, 3) periodic or large patches
    e = t - t.mean((1, 2), keepdims=True); s = e.std((1, 2)); o = {}
    for c in range(3):
        x = e[..., c]; v = s[:, c] ** 2
        o["mean " + CH[c]] = t[..., c].mean((1, 2)); o["std " + CH[c]] = s[:, c]
        o["skew " + CH[c]] = (x ** 3).mean((1, 2)) / s[:, c] ** 3
        o["lag10 " + CH[c]] = (x[:, 1:] * x[:, :-1]).mean((1, 2)) / v
        o["lag11 " + CH[c]] = (x[:, 1:, 1:] * x[:, :-1, :-1]).mean((1, 2)) / v
    o["RG"] = (e[..., 0] * e[..., 1]).mean((1, 2)) / s[:, 0] / s[:, 1]
    o["GB"] = (e[..., 1] * e[..., 2]).mean((1, 2)) / s[:, 1] / s[:, 2]
    return o

def scene(n=48):
    """edges, a gradient, a bright point and fine stripes, over about 7 stops"""
    y, x = np.mgrid[:n, :n]
    g = -1 + 6.0 * x / n
    g = np.where(y > n * .6, np.where((x // 2) % 2, 4.0, 1.0), g)
    g = np.where((y < n * .3) & (x < n * .4), 5.0, g); g[20:22, 36:38] = 7
    return np.stack([g, g - .5 * (y > n / 2), g + .7 * (x > n / 2)], -1)

def soft(e, pix):
    """the same scene after light has scattered in the emulsion (sigma 3.4 um, half contrast at 55 lines/mm)"""
    from math import erf
    c = [0.5 * (erf((j + .5) * pix / 3.4 / 2 ** .5) - erf((j - .5) * pix / 3.4 / 2 ** .5)) for j in range(-3, 4)]
    x = 2.0 ** e
    for ax in (0, 1): x = sum(w * np.roll(x, j, ax) for j, w in zip(range(-3, 4), c))
    assert (x > 0).all()
    return np.log2(x / sum(c) ** 2)

def job(a):
    kind, i, seed, pix, sub = a
    rng = np.random.default_rng([seed, i, 7])
    e = np.broadcast_to(np.array(PATCH[i], float), (64, 64, 3)) if kind == "flat" else scene() if kind == "scene" else soft(scene(), pix)
    return kind, i, fm.brute(e, pix, sub, rng).astype(np.float32)

def reference(kind, pix, sub, reps):
    """brute-force runs, cached until the physics or the test scenes change"""
    n = len(PATCH) if kind == "flat" else 1
    src = kind + "".join(inspect.getsource(f) for f in (fm.brute, fm.p_dev, scene, soft, job)) + repr((PATCH, pix, sub, reps, fm.LAM_LAYER,
        fm.SHARE.tolist(), fm.DIAM.tolist(), fm.SPREAD, fm.CLOUD, fm.PHOTONS, fm.DYE.tolist(), fm.SCAN.tolist()))
    p = os.path.join(B, "ref_" + hashlib.sha1(src.encode()).hexdigest()[:12] + ".npz")
    if not os.path.exists(p[:-4] + ".npy"):
        jobs = [(kind, i, s, pix, sub) for i in range(n) for s in range(reps)]
        with ProcessPoolExecutor(max(2, min(10, os.cpu_count() - 4))) as ex: res = list(ex.map(job, jobs, chunksize=2))
        np.save(p[:-4] + ".npy", np.stack([r[2] for r in res]).reshape(n, reps, *res[0][2].shape))
    return np.load(p[:-4] + ".npy")

def gpu(e, radius, ss, group, seed=1):
    h, w = e.shape[:2]; f = np.zeros((h, w, 4), np.float16); f[..., :3] = e
    p = os.path.join(B, f"cmp{radius}{ss}"); f.tofile(p + ".f16")
    env = dict(os.environ, PATH=r"C:\cygwin\bin;" + os.environ["PATH"])
    r = subprocess.run([os.path.join(B, "bench.exe"), "--spv", "develop.spv", "--stock", "stock.bin", "--in", f"cmp{radius}{ss}.f16",
        "--out", f"cmp{radius}{ss}.out", "--size", f"{w}x{h}", "--float", "1", "--reps", "1", "--radius", str(radius), "--ss", str(ss), "--group", group, "--seed", str(seed)],
        cwd=B, env=env, capture_output=True, text=True)
    if r.returncode: raise SystemExit(r.stderr)
    return np.fromfile(p + ".out", np.float32).reshape(h, w, 4)[..., :3]

if __name__ == "__main__":
    pix = 36000 / 4080; sub = 16; RF, RS = 14, 120
    F = reference("flat", pix, sub, RF); scenes = [("hard edges", scene(), reference("scene", pix, sub, RS)[0]), ("after emulsion blur", soft(scene(), pix), reference("soft", pix, sub, RS)[0])]
    ref = [stats(F[i]) for i in range(len(PATCH))]
    for ss, radius, group in ((1, 1, "32x16"), (2, 2, "32x16"), (3, 2, "24x24")):
        fm.write_stock(os.path.join(B, "stock.bin"), pix / ss, radius)
        g = gpu(np.concatenate([np.broadcast_to(np.array(p, float), (512, 512, 3)) for p in PATCH]), radius, ss, group)
        print(f"\n== {ss}x{ss} cells per pixel, kernel radius {radius}"); worst = {}
        for i, p in enumerate(PATCH):
            o = stats(g[i * 512 + 4:(i + 1) * 512 - 4][None]); line = []
            for k, v in ref[i].items():
                a, se, b = v.mean(), v.std() / len(v) ** .5, float(o[k][0]); kind = k.split()[0] if " " in k else "cross"
                rel = kind in ("mean", "std"); err = 100 * (b / a - 1) if rel else b - a; se = 100 * se / abs(a) if rel else se
                if abs(err) > abs(worst.get(kind, (0,))[0]): worst[kind] = (err, se, p, k)
                if k in ("std R", "std G", "std B"): line.append(f"{a:.5f}|{b:.5f} {err:+.1f}%")
            if "-v" in sys.argv: print(p, "T", np.round([ref[i]["mean " + c].mean() for c in CH], 3), "grain", *line)
        for k, (e, se, p, n) in worst.items(): print(f"  worst {k:6}: {e:+.3f}{'%' if k in ('mean','std') else ''} (ref. uncertainty {se:.3f}) at {p} {n}")
        for name, sc, S in scenes:
            m = 40; q = gpu(np.tile(sc, (m, m, 1)), radius, ss, group).reshape(m, 48, m, 48, 3).transpose(0, 2, 1, 3, 4).reshape(-1, 48, 48, 3)
            dm = 100 * (q.mean(0) / S.mean(0) - 1); se = 100 * S.std(0) / S.mean(0) / RS ** .5; rs = np.log(q.std(0) / S.std(0)); true = np.sqrt(max((dm**2).mean() - (se**2).mean(), 0))
            print(f"  {name:20}: brightness error {true:.2f}% rms beyond ref. noise ({np.sqrt((se**2).mean()):.2f}%), worst {np.abs(dm).max():.1f}%; "
                  f"grain {100*np.expm1(rs.mean()):+.2f}% avg, scatter {100*rs.std():.1f}% ({100/np.sqrt(2*RS):.1f}% from ref. noise)")
