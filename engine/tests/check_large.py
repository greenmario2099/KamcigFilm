"""RAW photos of 48 MP, as some phones hand them out: the engine makes one pixel out of four of the same colour. A known photo is blown up so that this must give it back: the picture has
to look like the one made from the photo itself."""
import os, subprocess, sys, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import chart as K; from dng import write_dng; import reference as ref; from sheet import show
E = os.path.abspath(os.path.join(H0, "..")); os.chdir(E); os.makedirs("build/large", exist_ok=True); env = dict(os.environ, PATH=r"C:\cygwin\bin;" + os.environ["PATH"]); bad = 0
for name in ("pixel4a", "pixel6pro"):
    a, f = ref.load(name); h, w = (v // 4 * 4 for v in a.shape); a = a[:h, :w]; q = a.reshape(h // 2, 2, w // 2, 2); big = np.repeat(np.repeat(q, 2, 0), 2, 2).reshape(2 * h, 2 * w); assert (big[0, :4] == [a[0, 0], a[0, 1], a[0, 0], a[0, 1]]).all()
    n = [1.2e-3, 4e-6] * 3; o = {}
    for k, raw, z in (("small", a, 1), ("large", big, 4)):
        p = f"build/large/{k}.dng"; write_dng(p, raw, f["cfa"], int(f["black"][0]), f["white"], K.CM_D65, K.CM_A, K.FM_D65, K.FM_A, np.array(f["neutral"]), [v * z for v in n], iso=200); r = subprocess.run([r"build\filmcli.exe", "assets", p, f"build/large/{k}.jpg", "portra400", "grain=0", "quality=98"], env=env, capture_output=True, text=True); assert r.returncode == 0, r.stderr; o[k] = np.asarray(show(f"build/large/{k}.jpg"), np.float32); print(name, k, raw.shape[1], "x", raw.shape[0], "->", r.stdout.split(",")[2].strip())
    d = np.abs(o["small"] - o["large"]); ok = o["small"].shape == o["large"].shape and d.mean() < .5; bad += not ok; print(f"{'ok' if ok else 'FAILED'}: pictures differ by {d.mean():.3f} of 255 on average, 99.9 % by less than {np.percentile(d, 99.9):.0f}")
[os.remove(os.path.join("build/large", x)) for x in os.listdir("build/large")]; sys.exit(bad)
