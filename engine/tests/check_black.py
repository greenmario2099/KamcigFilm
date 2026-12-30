"""Phones that store 0 for everything below black (Samsung's Exynos phones do): are dark places as dark and as neutral as they should be? Grey fields of known brightness with the noise
of the S22 at ISO 3200, at every picture size and merged from 12 frames. Compared with a sensor that keeps what lies below black. The S22 is worse than that: its green is
noisier than red and blue, and black is missed by a tenth of the noise. Then the read noise found in the photo itself."""
import os, subprocess, sys, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import chart as K; from dng import write_dng
E = os.path.abspath(os.path.join(H0, "..")); D = os.path.join(E, "build", "black"); os.makedirs(D, exist_ok=True); os.chdir(E); env = dict(os.environ, PATH=r"C:\cygwin\bin;" + os.environ["PATH"])
NEUTRAL = np.array([.72, 1, .36]); CFA = [1, 2, 0, 1]; READ, S = 12.6 / 1023, 5.5e-3; STEPS = [0, .25, .5, 1, 2, 4, 8, 16]; W, H = 2048, 1536      # brightness in units of the read noise
def scene(z=1):      # green value of every field; red and blue follow from the white balance. z = 2: as many pixels as a real photo
    g = np.zeros((H * z, W * z), np.float32); [g.__setitem__((slice(i // 4 * 768 * z, (i // 4 + 1) * 768 * z), slice(i % 4 * 512 * z, (i % 4 + 1) * 512 * z)), s * READ) for i, s in enumerate(STEPS)]; r = np.zeros_like(g)
    for p, c in enumerate(CFA): y, x = divmod(p, 2); r[y::2, x::2] = g[y::2, x::2] * NEUTRAL[c]
    return r
ODD = ((.94, 1.07, .94), (-.115, -.14, -.135))      # red, green, blue: how much noisier than the mean, and black missed in units of the noise (3x lens of the S22)
def frame(x, rng, cut, odd=((1, 1, 1), (0, 0, 0))):
    n = rng.standard_normal(x.shape).astype(np.float32) * np.sqrt(S * x + READ ** 2)
    for p, c in enumerate(CFA): y, a = divmod(p, 2); n[y::2, a::2] = n[y::2, a::2] * odd[0][c] + odd[1][c] * READ
    return np.clip(np.round((x + n) * 1023 + (0 if cut else 64)), 0, 1023 if cut else 1087).astype(np.uint16)
def fields(name, raw, black, white, noise, size):      # what the engine makes of it: mean light of every field, straight from the HDR file without film
    p = f"build/black/{name}.dng"; write_dng(p, raw, CFA, black, white, K.CM_D65, K.CM_A, K.FM_D65, K.FM_A, NEUTRAL, list(noise) * 3, iso=3200); o = f"build/black/{name}_{size}.jpg"
    subprocess.run([r"build\filmcli.exe", "assets", p, o, "plain", f"bin={size}", "auto=0", "exposure=4", "grain=0", "quality=98", "kelvin=0"], check=True, capture_output=True); from sheet import show; a = np.asarray(show(o), np.float32) / 255; a = np.where(a <= .04045, a / 12.92, ((a + .055) / 1.055) ** 2.4); h, w = a.shape[0] // 2, a.shape[1] // 4; m = 12 if size < 4 else 6
    return np.array([a[i // 4 * h + m:(i // 4 + 1) * h - m, i % 4 * w + m:(i % 4 + 1) * w - m].mean((0, 1)) for i in range(len(STEPS))])
if __name__ == "__main__":
    x = scene(); rng = np.random.default_rng(4); bad = 0; true = fields("true", np.round(x * 16368 + 1024).astype(np.uint16), 1024, 17392, (1e-9, 1e-12), 1); print("mean light of grey fields (red green blue, 1000 = paper white at 4 stops up); brightness of the fields in units of the read noise:", STEPS)
    print("  truth                      ", "  ".join("/".join(f"{1000 * v:.0f}" for v in t) for t in true)); keep = frame(x, rng, False)
    def merged(odd):
        fr = np.stack([frame(x, rng, True, odd) for _ in range(12)]); fr.tofile("build/black/f.u16"); del fr; t = subprocess.run([r"build\mergetest.exe", "build/black/f.u16", str(W), str(H), "12", "build/black/m.u16", str(S), "0", str(.65 * W), "0", "1023"], env=dict(env, CFA="".join(map(str, CFA))), capture_output=True, text=True); assert t.returncode == 0, t.stderr; return np.fromfile("build/black/m.u16", np.uint16).reshape(H, W), float(t.stdout.split("on average ")[1].split(" ")[0])
    x2 = scene(2); one = frame(x2, rng, True); (many, k), (odd, q) = merged(((1, 1, 1), (0, 0, 0))), merged(ODD)
    for name, a, b, w, n, sizes in (("not cut (S23 Ultra)", keep, 64, 1087, (S, READ ** 2), (1,)), ("cut, 1 frame", one, 0, 1023, (S, 0), (1, 2, 4, 8)), ("cut, 12 frames", many, 1024, 17392, (S / k, READ ** 2 / k), (1, 4)), ("S22, 1 frame", frame(x2, rng, True, ODD), 0, 1023, (S, 0), (1, 2, 4)), ("S22, 12 frames", odd, 1024, 17392, (S / q, READ ** 2 / q), (1, 4))):
        for z in sizes:
            v = fields(name.split("(")[0].strip().replace(" ", "_").replace(",", ""), a, b, w, n, z); d = v - true; off = np.abs(d).max(1); veil = (v[:4, 2] - v[:4, 0]).max(); dark = .03 if z == 1 else .05      # before 0.6: 0.16 off and blue 0.10 above red; the first correction still left 0.04 and 0.04 at full size
            ok = off[:4].max() < dark and veil < (.02 if z == 1 else .045) and (off[4:] / true[4:].max(1)).max() < .1; bad += not ok; print(f"{'  ' if ok else '! '}{name:20s} 1/{z}   ", "  ".join("/".join(f"{1000 * q:.0f}" for q in t) for t in v))
    r = subprocess.run([r"build\filmcli.exe", "assets", "build/black/cut_1_frame.dng", "build/black/t.jpg", "plain"], capture_output=True, text=True).stdout.split("noise ")[1].split(" (")[0].split(); found = np.sqrt(float(r[-1])) * 1023; print(f"read noise found in the photo: {found:.1f} steps, true {READ * 1023:.1f}"); bad += abs(found / (READ * 1023) - 1) > .1
    print("ok" if not bad else "FAILED: dark places are not what they should be"); sys.exit(int(bad > 0))
