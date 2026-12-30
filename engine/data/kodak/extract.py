"""Digitise the vector curves in Kodak's 5219 datasheet (H-1-5219t, July 2015)."""
import pymupdf, numpy as np, json, sys
doc = pymupdf.open(sys.argv[1])
def pts(d):
    o = []
    for it in d["items"]:
        if it[0] == "l": o += [it[1], it[2]]
        elif it[0] == "c":
            a, b, c, e = it[1:5]
            for t in np.linspace(0, 1, 9): o.append(a * (1 - t) ** 3 + b * 3 * t * (1 - t) ** 2 + c * 3 * t * t * (1 - t) + e * t ** 3)
    p = np.array([[q.x, q.y] for q in o]); return p[np.argsort(p[:, 0], kind="stable")]
p4, p5 = doc[3].get_drawings(), doc[4].get_drawings()
out = {}
def words(pg, r): return [(w[4], [round(v, 1) for v in w[:4]]) for w in doc[pg].get_text("words") if r[0] < w[0] < r[2] and r[1] < w[1] < r[3]]
if "-w" in sys.argv:
    print("gran axis", words(3, (40, 150, 300, 370))); print("mtf axis", words(4, (40, 100, 300, 420)))
    for i, d in enumerate(p5):
        if 5 < i < 75: print(i, d["type"], [round(v) for v in d["rect"]], len(d["items"]), d.get("dashes"))
json.dump({"gran_raw": {str(i): pts(p4[i]).tolist() for i in range(45, 50)}, "mtf_raw": {str(i): pts(p5[i]).tolist() for i in range(28, 33)},
           "sens_raw": {str(i): pts(p4[i]).tolist() for i in (93, 94, 95)}}, open(sys.argv[2], "w"))
# ---- calibrated curves -----------------------------------------------------------------------
def fit(xy):                                    # least squares straight line through axis labels
    a = np.array(xy); return np.polyfit(a[:, 0], a[:, 1], 1)
# granularity chart: x axis 0..5 over the plot frame, right axis is logarithmic sigma_D
W = {k: b for k, b in words(3, (250, 200, 280, 350))}
gy = fit([((W[k][1] + W[k][3]) / 2, np.log10(float(k))) for k in ("0.10", "0.05", "0.04", "0.03", "0.02", "0.01", "0.006", "0.005", "0.004", "0.003", "0.002")])
fr = [d["rect"] for d in p4 if abs(d["rect"].width - 184) < 2 and d["rect"].height > 150 and d["rect"].x0 < 100][0]
gx = lambda x: (x - fr.x0) / fr.width * 5; dy = lambda y: (fr.y1 - y) / fr.height * 3
curve = {n: pts(p4[i]) for n, i in (("D_b", 45), ("D_g", 46), ("D_r", 47), ("s_b", 48))}
# drawing 49 holds both dashed green and red grain curves; split it by height at each x
both = pts(p4[49]); X = np.linspace(0, 5, 101)
def col(p, f): x = gx(p[:, 0]); y = f(p[:, 1]); u, k = np.unique(np.round(x, 4), return_index=True); return np.interp(X, u, y[k])
lg = lambda y: 10 ** np.polyval(gy, y)
seg = [np.array([[it[1].x, it[1].y], [it[2].x, it[2].y]]) for it in p4[49]["items"]]
runs, cur = [], [seg[0]]
for a, b in zip(seg, seg[1:]):
    if abs(a[1] - b[0]).max() > 5: runs.append(cur); cur = []
    cur.append(b)
runs.append(cur); runs = [np.vstack(r) for r in runs]; runs = [r[np.argsort(r[:, 0])] for r in runs]; runs.sort(key=lambda r: r[:, 1].mean())
res = {"logE": X.tolist(), "D": {c: col(curve["D_" + c], dy).tolist() for c in "rgb"}, "sigma48": {"b": col(curve["s_b"], lg).tolist()}}
print("dashed runs", len(runs), [r.shape for r in runs], "axis fit residual", np.abs(np.polyval(gy, [(W[k][1] + W[k][3]) / 2 for k in ("0.10", "0.02", "0.005", "0.002")]) - np.log10([.1, .02, .005, .002])).round(3))
if len(runs) == 2: res["sigma48"]["g"], res["sigma48"]["r"] = col(runs[0], lg).tolist(), col(runs[1], lg).tolist()
# MTF chart: both axes logarithmic
wx = {k: b for k, b in words(2, (359, 494, 575, 505))}; w3 = {k: b for k, b in words(2, (345, 340, 359, 494))}
mx = fit([((wx[k][0] + wx[k][2]) / 2, np.log10(float(k))) for k in ("10", "20", "50", "100", "200", "600")])
my = fit([((w3[k][1] + w3[k][3]) / 2, np.log10(float(k))) for k in ("70", "50", "30", "20", "7", "5")])
F = np.array([2.5, 5, 10, 15, 20, 30, 40, 50, 60, 70, 80]); res["mtf_f"] = F.tolist(); res["mtf"] = {}
for c, i in (("r", 44), ("g", 45), ("b", 46)):
    q = pts(doc[2].get_drawings()[i]); f = 10 ** np.polyval(mx, q[:, 0]); m = 10 ** np.polyval(my, q[:, 1]) / 100
    u, k = np.unique(f, return_index=True); res["mtf"][c] = np.interp(F, u, m[k]).tolist()
json.dump(res, open(sys.argv[2], "w"), indent=1)
np.set_printoptions(precision=4, suppress=True, linewidth=170)
print("logE  D_r D_g D_b | sigma48 r g b")
for i in range(0, 101, 10): print(f"{X[i]:.1f}", [round(res["D"][c][i], 2) for c in "rgb"], [round(res["sigma48"].get(c, [0] * 101)[i], 4) for c in "rgb"])
print("MTF f", F); [print(c, np.array(res["mtf"][c])) for c in "rgb"]
