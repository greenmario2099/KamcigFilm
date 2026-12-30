"""Settings in registers (uniform buffer) or in ordinary memory (storage buffer)? Same shaders otherwise, run alternately so that the phone's clock speed cannot decide."""
from chain import *; import shutil, subprocess, re
SRC = os.path.join(gpu.R, "shaders"); T = os.path.join(gpu.R, "build", "stored"); shutil.rmtree(T, ignore_errors=True); shutil.copytree(SRC, T); G = r"C:\Users\zresa\Android\Sdk\ndk\28.2.13676358\shader-tools\windows-x86_64\glslc.exe"
for f in os.listdir(T):
    p = os.path.join(T, f); t = open(p, encoding="utf-8").read(); open(p, "w", encoding="utf-8", newline="\n").write(t.replace("std140) uniform Params", "std430) readonly buffer Params").replace("std140) uniform K", "std430) readonly buffer K"))
jobs = [subprocess.Popen([G, "--target-env=vulkan1.2", "-O", "-I" + T, os.path.join(T, f), "-o", os.path.join(gpu.R, "build", "spv", f[:-5] + "_stored.spv")]) for f in os.listdir(T) if f.endswith(".comp")]; assert not any(j.wait() for j in jobs)
s = st.build(); r, m = ref.load("chart"); m = dict(m, noise=[1.6e-3, 6e-6] * 3); P = pack.params(m, s); best = {}
for turn in range(3):
    for kind in ("registers", "memory"):
        c = full(m, r, s, P, outs=())
        if kind == "memory": c.lines = [(l.replace(" mem=constant", "") if l.startswith("buf") else re.sub(r"^(pass \S+ \S+)\.spv", r"\1_stored.spv", l)) for l in c.lines]; c.spv = {f[:-4] + "_stored.spv" for f in c.spv}
        c.run(phone=True, reps=9); print(f"{kind:9s} {c.times()}", flush=True)
        for k, v in c.time.items(): best.setdefault(k, {}).setdefault(kind, []).append(v[0])
print("median of the three turns, registers / memory: " + "  ".join(f"{k} {np.median(v['registers']):.1f}/{np.median(v['memory']):.1f}" for k, v in best.items()))
