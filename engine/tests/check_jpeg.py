"""Is our JPEG file valid, how good is it, and how does it compare with the standard library encoder?"""
from chain import *; import re, render, subprocess, io, time
from PIL import Image
s = st.build(); B = os.path.join(gpu.R, "build")
for n in ("galaxys10", "pixel4a"):
    r, m = ref.load(n); P = pack.params(m, s, exposure=1.5 if n == "galaxys10" else 3.0)
    for q in (92, 95, 97):
        c = full(m, r, s, P, outs=("px", "coef"), q=q); o = c.run(reps=1); a = o["px"][..., :3]; w, h = m["w"], m["h"]; env = dict(os.environ, PATH=r"C:\cygwin\bin;" + os.environ["PATH"])
        t = subprocess.run([os.path.join(B, "jpegtest.exe"), os.path.join("run", "coef.out"), str(w), str(h), str(q), os.path.join("run", "ours.jpg")], cwd=B, env=env, capture_output=True, text=True).stdout.strip().split("\n")
        d = np.asarray(Image.open(os.path.join(B, "run", "ours.jpg")).convert("RGB")).astype(float); ps = lambda x: 10 * np.log10(255 ** 2 / ((x - a) ** 2).mean()); im = Image.fromarray(a); row = [f"ours {ps(d):.2f} dB, {t[7]}"]
        for opt in (False, True): b = io.BytesIO(); t0 = time.time(); im.save(b, "JPEG", quality=q, subsampling=0, optimize=opt); t1 = time.time() - t0; row.append(f"libjpeg-turbo{' optimised' if opt else ''} {ps(np.asarray(Image.open(b)).astype(float)):.2f} dB, 1 thread {t1*1e3:.0f} ms, {len(b.getvalue())/1e6:.2f} MB")
        b = io.BytesIO(); im.save(b, "JPEG", quality=q, subsampling=2); row.append(f"half-resolution colour {ps(np.asarray(Image.open(b)).astype(float)):.2f} dB, {len(b.getvalue())/1e6:.2f} MB"); print(n, "quality", q, "|", " | ".join(row)); num = [[float(x) for x in re.findall(r"([\d.]+) (?:dB|MB)", r)] for r in row]; assert num[0][0] >= num[2][0] and num[0][1] < num[2][1] * 1.01, "FAILED: no longer better than libjpeg-turbo"
print("thread scaling:", " | ".join(t))
