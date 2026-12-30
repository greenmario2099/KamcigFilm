"""Is the 32-bit HDR TIFF right? Reads it with a small independent parser and compares it with the JPEG of the same photo: size, orientation, colours up to
the point where the highlights take off, and what lies above white."""
import struct, subprocess, sys, os, numpy as np; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from PIL import Image, ImageCms; import io, gpu
def read(p):
    d = open(p, "rb").read(); assert d[:4] == b"II*\0"; o = struct.unpack("<I", d[4:8])[0]; n = struct.unpack("<H", d[o:o + 2])[0]; T = {}; last = 0
    for k in range(n):
        t, ty, c, v = struct.unpack("<HHII", d[o + 2 + 12 * k:o + 14 + 12 * k]); assert t > last; last = t; z = {2: 1, 3: 2, 4: 4, 7: 1}[ty] * c; raw = d[o + 10 + 12 * k:o + 10 + 12 * k + z] if z <= 4 else d[v:v + z]; T[t] = raw if ty in (2, 7) else struct.unpack("<%d%s" % (c, {3: "H", 4: "I"}[ty]), raw)
    assert struct.unpack("<I", d[o + 2 + 12 * n:o + 6 + 12 * n])[0] == 0 and T[258] == (32,) * 3 and T[339] == (3,) * 3 and T[277] == (3,) and T[262] == (2,) and T[259] == (1,) and T[274] == (1,); W, H = T[256][0], T[257][0]
    a = np.concatenate([np.frombuffer(d, "<f4", c // 4, s) for s, c in zip(T[273], T[279])]).reshape(H, W, 3); assert T[273][-1] + T[279][-1] == len(d); return a, T
if __name__ == "__main__":
    env = dict(os.environ, PATH=r"C:\cygwin\bin;" + os.environ["PATH"]); B = os.path.join(gpu.R, "build"); C = lambda n, f, x, *o: subprocess.run([os.path.join(B, "filmcli.exe"), "assets", f"../testdata/{n}/{n}.dng", f"build/run/{x}", f, *o], cwd=gpu.R, env=env, capture_output=True, text=True, check=True).stdout
    for n, f, o in (("pixel4a", "night500", ()), ("galaxys10", "twilight640", ("exposure=1",)), ("pixel6pro", "portra400", ("exposure=-1", "scan=0.5"))):
        s = C(n, f, "c.tif", *o); C(n, f, "c.jpg", "quality=100", *o); a, T = read(os.path.join(B, "run", "c.tif")); j = Image.open(os.path.join(B, "run", "c.jpg")); turn = j.getexif().get(274, 1); j = np.asarray({6: j.transpose(Image.ROTATE_270), 8: j.transpose(Image.ROTATE_90), 3: j.transpose(Image.ROTATE_180)}.get(turn, j), np.float32) / 255
        assert a.shape == j.shape and np.isfinite(a).all() and a.min() >= 0; e = np.where(a <= .0031308, a * 12.92, 1.055 * np.maximum(a, 1e-9) ** (1 / 2.4) - .055); Y = a @ [.2290, .6917, .0793]; low = Y < .3; d = np.abs(np.minimum(e, 1) - j)[low] * 255
        print(f"{n} on {f} {' '.join(o)}: {a.shape[1]}x{a.shape[0]}, orientation in the JPEG {turn}, profile \"{ImageCms.getProfileDescription(ImageCms.ImageCmsProfile(io.BytesIO(T[34675]))).strip()}\" | darker tones against the JPEG: {d.mean():.2f} of 255 steps apart | above white: {(Y > 1).mean() * 100:.1f} % of the picture, brightest 0.01 % at {np.percentile(Y, 99.99):.1f} x white | {s.splitlines()[0]}"); assert d.mean() < 1.2
