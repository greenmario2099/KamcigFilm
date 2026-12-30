"""Runs a chain of shaders on this PC or on the connected phone and returns timings and outputs."""
import os, subprocess, re, numpy as np
R = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")); W = os.path.join(R, "build", "run"); os.makedirs(W, exist_ok=True); D = "/data/local/tmp/film"
class Chain:
    def __init__(s): s.lines, s.files, s.outs, s.spv = [], [], {}, set()
    def buf(s, name, n, data=None, out=None):
        l = f"buf {name} {int(n)}" + (" mem=constant" if name in ("P", "K") else "")      # the settings and the glow weights
        if data is not None: open(os.path.join(W, name + ".bin"), "wb").write(data if isinstance(data, bytes) else np.ascontiguousarray(data).tobytes()); s.files.append(name + ".bin"); l += f" in={name}.bin"
        if out: l += f" out={name}.out"; s.outs[name] = out
        s.lines.append(l)
    def tab(s, name, a):
        a = np.asarray(a, np.float32); a = a[None] if a.ndim == 3 else a; d, h, w, _ = a.shape; open(os.path.join(W, name + ".bin"), "wb").write(a.tobytes()); s.files.append(name + ".bin"); s.lines.append(f"tab {name} {w} {h} {d} {name}.bin")
    def step(s, shader, groups, binds, spec=(), push=(), label=None, defs=None):
        name = shader; shader = variant(shader, defs) if defs else shader; label = label or name; f = lambda v: f"f{float(v)!r}" if isinstance(v, (float, np.floating)) else str(int(v)); s.spv.add(shader + ".spv"); g = list(groups) + [1] * (3 - len(groups))
        s.lines.append(f"pass {label or shader} {shader}.spv {g[0]} {g[1]} {g[2]} | {' '.join(binds)} | {' '.join(map(f, spec))} | {' '.join(map(f, push))}")
    def run(s, phone=False, reps=5, keep=False):
        open(os.path.join(W, "spec.txt"), "w", newline="\n").write("\n".join(s.lines + [f"reps {reps}"]) + "\n"); env = dict(os.environ, MSYS_NO_PATHCONV="1")
        if phone:
            if "ANDROID_SERIAL" not in env: env["ANDROID_SERIAL"] = next((l.split()[0] for l in subprocess.run(["adb", "devices", "-l"], capture_output=True, text=True).stdout.splitlines() if "model:SM_S" in l), "no-galaxy-phone")      # never another device
            src = [os.path.join(W, f) for f in s.files + ["spec.txt"]] + [os.path.join(R, "build", "spv", f) for f in s.spv] + [os.path.join(R, "build", "vkrun_android")]
            subprocess.run(["adb", "shell", "mkdir", "-p", D], env=env); subprocess.run(["adb", "push", *src, D], env=env, capture_output=True, check=True); r = subprocess.run(["adb", "shell", f"cd {D} && chmod 755 vkrun_android && ./vkrun_android spec.txt"], env=env, capture_output=True, text=True)
            for n in s.outs: subprocess.run(["adb", "pull", f"{D}/{n}.out", os.path.join(W, n + ".out")], env=env, capture_output=True)
            if not keep: subprocess.run(["adb", "shell", "rm", "-r", D], env=env)
        else:
            for f in s.spv: open(os.path.join(W, f), "wb").write(open(os.path.join(R, "build", "spv", f), "rb").read())
            env["PATH"] = r"C:\cygwin\bin;" + env["PATH"]; r = subprocess.run([os.path.join(R, "build", "vkrun.exe"), "spec.txt"], cwd=W, env=env, capture_output=True, text=True)
        if r.returncode or "median" not in r.stdout: raise SystemExit("GPU run failed: " + r.stderr + r.stdout)
        s.time = {m[1]: (float(m[2]), float(m[3]), float(m[4])) for m in re.finditer(r"^(\S+)\s+median\s+([\d.]+) ms\s+best\s+([\d.]+)\s+first\s+([\d.]+)", r.stdout, re.M)}
        return {n: np.fromfile(os.path.join(W, n + ".out"), t).reshape(sh) for n, (t, sh) in s.outs.items()}
    def times(s): return "  ".join(f"{k} {v[0]:.1f}" for k, v in s.time.items())
def variant(shader, defs):
    """compiles a shader with other tile sizes, for example G=16; they must be plain numbers in the file, because the phone's driver ignores adjustable ones"""
    name = shader + "".join(f"_{k}{v}" for k, v in defs.items()); src = next(p for p in (os.path.join(R, d, shader + ".comp") for d in ("shaders", os.path.join("tests", "shaders"))) if os.path.exists(p)); G = r"C:\Users\zresa\Android\Sdk\ndk\28.2.13676358\shader-tools\windows-x86_64\glslc.exe"
    subprocess.run([G, "--target-env=vulkan1.2", "-O", "-I" + os.path.join(R, "shaders"), *[f"-D{k}={v}" for k, v in defs.items()], src, "-o", os.path.join(R, "build", "spv", name + ".spv")], check=True); return name
def groups(w, h, g): return ((w + g - 1) // g, (h + g - 1) // g)
