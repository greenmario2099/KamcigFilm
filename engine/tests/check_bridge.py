"""Runs the app's bridge between Kotlin and the engine (night functions) on the PC, with a pretended Android around it (tests/pretend, host/bridgetest.c)."""
import os, subprocess, sys, numpy as np
E = os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."); os.chdir(E); cyg = dict(os.environ, PATH=r"C:\cygwin\bin;" + os.environ["PATH"]); ndk = next(l for l in open("build.sh") if l.startswith("N=")).split("=")[1].split(";")[0].strip().replace("/c/", "C:/", 1)
os.makedirs("build/jni", exist_ok=True); open("build/jni/jni.h", "wb").write(open(ndk + "/toolchains/llvm/prebuilt/windows-x86_64/sysroot/usr/include/jni.h", "rb").read())
r = subprocess.run([r"C:\cygwin\bin\gcc.exe", "-std=gnu11", "-O2", "-w", "-Ibuild/inc", "-Ibuild/jni", "-Itests/pretend", "-Ihost", "host/bridgetest.c", "-o", "build/bridgetest.exe", "-lm", "-lpthread"], env=cyg, capture_output=True, text=True); assert r.returncode == 0, r.stderr[-800:]
W, H, N = 1040, 780, 4; rng = np.random.default_rng(3); y, x = np.mgrid[0:H + 40, 0:W + 40]; s = .02 + .015 * np.sin(x / 9) * np.cos(y / 13) + .05 * ((x // 60 + y // 45) % 5 == 0); fr = []
for k in range(N): v = s[3 * k:3 * k + H, 5 * k:5 * k + W]; fr.append(np.clip(np.round(64 + 959 * (v + np.sqrt(3.5e-4 * v + 5.9e-6) * rng.standard_normal(v.shape))), 0, 1023).astype(np.uint16))
p = "build/bridge.u16"; np.stack(fr).tofile(p); r = subprocess.run([r"build\bridgetest.exe", p, str(W), str(H), str(N), "3.5e-4", "5.9e-6", str(.643 * W)], env=cyg, capture_output=True, text=True); os.remove(p); print((r.stdout + r.stderr).strip()); sys.exit(r.returncode)
