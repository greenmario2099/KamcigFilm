"""Compare Spektrafilm's 500T profile with the numbers digitised from Kodak's own datasheet."""
import json, numpy as np
k = json.load(open("engine/data/kodak/kodak_5219_curves.json")); s = json.load(open("engine/data/spektrafilm/kodak_vision3_500t.json"))["data"]
le = np.array(k["logE"]); D = np.array([k["D"][c] for c in "rgb"]).T; S = np.array([k["sigma48"][c] for c in "rgb"]).T
D0 = D - D[0]
m = s["density_curves_model"]; C, A, G = (np.array(m[x]) for x in ("centers", "amplitudes", "sigmas"))
from math import erf
Phi = np.vectorize(lambda x: .5 * (1 + erf(x / 2 ** .5)))
def model(x): return np.stack([(A[c] * Phi((x[:, None] - C[c]) / G[c])).sum(1) for c in range(3)], 1)
best = []
for c in range(3):                               # the two use different zero points on the exposure axis
    sh = np.linspace(-4, 0, 801); e = [np.sqrt(((model(le + t)[:, c] - D0[:, c]) ** 2).mean()) for t in sh]; i = int(np.argmin(e)); best.append((sh[i], e[i]))
print("shift and rms density difference per channel", [(round(a, 3), round(b, 3)) for a, b in best])
np.set_printoptions(precision=3, suppress=True, linewidth=150)
g = np.gradient(D, le, axis=0)
print("contrast (density per 10x light) at logE 2.5-3.5:", g[50:71].mean(0))
print("grain as exposure noise (stops), 48 um:  logE, r g b")
for i in range(20, 100, 10): print(le[i], (S[i] / np.maximum(g[i], .05) / np.log10(2)))
