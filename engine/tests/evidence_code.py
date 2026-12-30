"""Evidence for the CPU parts: threads, JPEG statistics sampling, light meter sampling, faulty calibration rule."""
import sys, os, subprocess, json, numpy as np
H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]; import reference as ref, stock as st, colour as C, chart
B = os.path.join(H0, "..", "build"); env = dict(os.environ, PATH=r"C:\cygwin\bin;" + os.environ["PATH"]); T = os.path.join(H0, "..", "..", "testdata")
def run(*a): return subprocess.run([os.path.join(B, a[0]), *a[1:]], cwd=B, env=env, capture_output=True, text=True).stdout
print("[RAW reader, threads] Pixel 4a, lossless-compressed, this PC:", ", ".join(f"{t}: {json.loads(run('dngdump.exe', f'{T}/pixel4a/pixel4a.dng', '-', str(t)))['decode_ms']:.0f} ms" for t in (1, 2, 4, 5, 8)))
print("[light meter] exposure from every Nth 2x2 group against every group (stops)")
for n in ("galaxys10", "pixel4a", "pixel6pro"):
    r, m = ref.load(n); v, _ = ref.linear(r, m); M, _ = ref.camera_to_xyz(m); c = m["cfa"]; h, w = v.shape[0] // 2 * 2, v.shape[1] // 2 * 2; q = np.zeros((h // 2, w // 2, 3)); k = np.zeros(3)
    for i in range(4): q[..., c[i]] += v[i // 2:h:2, i % 2:w:2]; k[c[i]] += 1
    Y = np.log2(np.maximum((q / k) @ M[1], 1 / 4096))
    def ev(L): lo, hi = np.percentile(L, [1, 99]); return np.log2(.18) + 2 * np.clip((2 * L.mean() - lo - hi) / max(hi - lo, 1), -1, 1) - L.mean()
    print(f"  {n:10}", ", ".join(f"every {2*s}th pixel {ev(Y[::s, ::s])-ev(Y):+.3f}" for s in (4, 8, 16, 32, 64)), f"| plain average rule would differ by {(-L if False else np.log2(.18) - np.log2((2**Y).mean())) - ev(Y):+.2f}")
print("[faulty calibration tags] how far the photo's own white point lies from every plausible light (0 = fits)")
for n in ("galaxys10", "pixel4a", "pixel6pro"):
    m = json.load(open(f"{T}/{n}/meta.json")); I = lambda k: np.array(m[k]).reshape(3, 3); XA = {21: [.9505, 1, 1.0888], 17: [1.0985, 1, .3558]}
    def miss(a, b): p, q = (np.log(x / x[1]) for x in (a @ I("cm1") @ XA[m["ill"][0]], b @ I("cm2") @ XA[m["ill"][1]])); z = np.log(np.array(m["neutral"])); u = np.clip((z - p) @ (q - p) / ((q - p) @ (q - p)), 0, 1); return np.linalg.norm(z - p - u * (q - p))
    print(f"  {n:10} using the tags {miss(I('cc1'), I('cc2')):.3f}, ignoring them {miss(np.eye(3), np.eye(3)):.3f} ->", "ignored" if miss(I('cc1'), I('cc2')) > miss(np.eye(3), np.eye(3)) + .05 else "kept")
