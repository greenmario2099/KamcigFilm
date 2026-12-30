"""Why merging works the way it does: every choice in host/merge.h against its alternatives, on simulated night photos whose truth is known. Each variant is the same file with one
thing changed. Usage: evidence_align.py > ../results/evidence/merging.txt (two minutes, two processes)"""
import sys, os, re, shutil, subprocess, numpy as np; sys.path[:0] = [os.path.dirname(os.path.abspath(__file__))]; import night_sim as S
from concurrent.futures import ThreadPoolExecutor, ProcessPoolExecutor
B = os.path.join(S.E, "build", "try"); env = dict(os.environ, PATH=r"C:\cygwin\bin;" + os.environ["PATH"])
OTHER = "if (merge_settle(m, b, L, 1, other) < .9 * merge_settle(m, b, L - 1, 1, w)) memcpy(w, other, sizeof other);"; HOLD = "double n = .16 * c * c * 2.25 * .5, k = 100,"
CURVE = "const float cx[4] = { ((-.5f * u + 1) * u - .5f) * u, (1.5f * u - 2.5f) * u * u + 1, ((-1.5f * u + 2) * u + .5f) * u, (.5f * u - .5f) * u * u }, cy[4] = { ((-.5f * v + 1) * v - .5f) * v, (1.5f * v - 2.5f) * v * v + 1, ((-1.5f * v + 2) * v + .5f) * v, (.5f * v - .5f) * v * v },"
VARIANTS = {
    "as built": [],
    "no smoothing before comparing": [("merge_soften(m, p); float", "float"), (HOLD, "double n = .35 * c * c * 2.25 * .5, k = 16,")],
    "only the search": [(OTHER, "merge_settle(m, b, L, 1, other); memcpy(w, other, sizeof other);")],
    "only the last position": [(OTHER, "merge_settle(m, b, L - 1, 1, w);")],
    "three angles, no lens shift": [("A[k * (HAND + 1)] += 1e4; g[k] -= 1e4 * w[k];", "A[k * (HAND + 1)] += 1e30; g[k] = 0;")],
    "no local shifts": [("o[0] = (float)(4 * d[0]); o[1] = (float)(4 * d[1]);", "o[0] = o[1] = 0;")],
    "local shifts held 4x weaker": [(HOLD, HOLD.replace("100", "25"))],
    "local shifts held 4x stronger": [(HOLD, HOLD.replace("100", "400"))],
    "reading: mean of two neighbours": [(CURVE, "const float cx[4] = { 0, 1 - u, u, 0 }, cy[4] = { 0, 1 - v, v, 0 },")],
    "reading: nearest pixel": [(CURVE, "const float cx[4] = { 0, u < .5f, u >= .5f, 0 }, cy[4] = { 0, v < .5f, v >= .5f, 0 },")],
    "error of place 4x smaller": [(".004f * edge", ".001f * edge")],
    "error of place 4x larger": [(".004f * edge", ".016f * edge")],
    "edges count 4x more": [("(1 + .002f *", "(1 + .0005f *")],
    "edges count 4x less": [("(1 + .002f *", "(1 + .008f *")],
    "nothing is left out": [("m->next[t] = (1 - bad * bad * (3 - 2 * bad)) / (1 + .002f * m->trust[4 * t + 3]);", "m->next[t] = 1;")],
    "no filling in where frames are missing": [("lack = (float)((.7 * all - have) / (.5 * all))", "lack = 0")],
}
CASES = [("church", 6, .05, 1, 0), ("galaxys10", 6, .05, 1, 0), ("church", 25, .8, 2, 0), ("windows", 5, .05, 1, 0), ("church", 12, .05, 1, .95), ("galaxys10", 18, .05, 3, .95)]
def build(i, changes):
    d = os.path.join(B, str(i)); shutil.rmtree(d, True); os.makedirs(d); [shutil.copy(os.path.join(S.E, "host", f), d) for f in os.listdir(os.path.join(S.E, "host")) if f.endswith(".h") or f == "mergetest.c"]; p = os.path.join(d, "merge.h"); s = open(p, encoding="utf8").read()
    for a, b in changes: assert s.count(a) == 1, (i, s.count(a), a[:80]); s = s.replace(a, b)
    open(p, "w", encoding="utf8", newline="\n").write(s); r = subprocess.run([r"C:\cygwin\bin\gcc.exe", "-std=gnu11", "-O2", "-w", "-Ibuild/inc", f"build/try/{i}/mergetest.c", "-o", f"build/try/m{i}.exe", "-lm", "-lpthread"], env=env, cwd=S.E, capture_output=True, text=True); assert r.returncode == 0, r.stderr[-500:]
def case(name, shake, roll, seed, steady):
    h = S.Hand(name, shake, roll, seed, steady); fr, true, f = h.burst(8, 1600, .012); N, H, W = fr.shape; th, tw = (H + 7) // 8, (W + 7) // 8; y, x = np.mgrid[0:th, 0:tw] * 8 + 3.5; truth = []; out = []; tag = f"{name}_{shake}_{steady}"
    for k in range(1, N):
        how = h.frame(k)[0]; u, v = x.copy(), y.copy()
        for _ in range(12): U, V = S.place(v, u, how[0], how[1], f, H, W); u += x - U; v += y - V
        truth.append(np.stack([u - x, v - y], -1))
    t = np.clip(true, 0, 1)[::2, ::2]; g = np.hypot(np.gradient(t, axis=1), np.gradient(t, axis=0)) / np.sqrt(S.S23.noise(1600)[0] * t + S.S23.noise(1600)[1]); q = g[:H // 8 * 4, :W // 8 * 4].reshape(H // 8, 4, -1, 4); fine = np.zeros((th, tw), bool); fine[:H // 8, :W // 8] = np.sqrt((q ** 2).mean((1, 3))) > 1; fine &= (np.abs(x - W * .3) > 150) | (np.abs(y - H * .6) > 220); fine[:4] = fine[-4:] = False; fine[:, :4] = fine[:, -4:] = False
    fr.tofile(os.path.join(B, tag + ".u16"))
    for i in range(len(VARIANTS)):
        r = subprocess.run([os.path.join(B, f"m{i}.exe"), f"build/try/{tag}.u16", str(W), str(H), str(N), f"build/try/{tag}.out", str(S.S23.noise(1600)[0]), str(S.S23.noise(1600)[1]), str(f)], env=dict(env, MOVES=f"build/try/{tag}.mv"), cwd=S.E, capture_output=True, text=True); assert r.returncode == 0, r.stderr
        a = np.fromfile(os.path.join(B, tag + ".mv"), np.float32).reshape(N - 1, th, tw, 2); d = [np.median(np.hypot(*np.moveaxis(a[k] - truth[k], -1, 0))[fine]) for k in range(N - 1)]; m = np.fromfile(os.path.join(B, tag + ".out"), np.uint16).reshape(H, W); v = S.judge(m, fr, true, 1600); out.append((float(np.median(d)), sum(e > 2 for e in d), *v[:4]))
    return out
if __name__ == "__main__":
    os.makedirs(B, exist_ok=True)
    with ThreadPoolExecutor(4) as pool: list(pool.map(build, range(len(VARIANTS)), VARIANTS.values()))
    with ProcessPoolExecutor(2) as pool: R = list(pool.map(case, *zip(*CASES)))
    print("Merging 8 frames at ISO 1600. off: error of place in pixels, middle of 7 frames. lost: frames placed wrongly by more than 2 pixels.\nThen the noise left (one frame = 1, ideal 0.35): in even parts / in detail / at strong edges / where somebody walks.")
    for (name, shake, roll, _, steady), rows in zip(CASES, R):
        print(f"\n[{name}] hand shakes {shake} px and rolls {roll} degrees from frame to frame{', the stabiliser holds the middle still' if steady else ''}"); [print(f"  {n:40s} off {r[0]:5.2f}  lost {r[1]}   {r[2]:.2f} / {r[3]:.2f} / {r[4]:.2f} / {r[5]:.2f}") for n, r in zip(VARIANTS, rows)]
    shutil.rmtree(B, True)
