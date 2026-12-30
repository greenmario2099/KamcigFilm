"""Grey-scale and colour of a stock's look table alone (no grain, no image), for quick tuning. Prints L* per stop and colour error."""
import sys, os; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import numpy as np, stock as st, chart as C, reference as ref, json, colour
def flat(s, E):
    D = np.stack([np.interp(np.log10(np.maximum(E[:, c], 1e-6)), s["logE"], s["D"][:, c]) for c in range(3)], 1); x = np.log10(np.maximum(E, 1e-6)) - D @ st.COUPLER
    d = np.stack([np.interp(x[:, c], s["logE"], s["before"][:, c] @ s["amps"][c]) for c in range(3)], 1); return st.encode(st.soft_gamut(s["look"](d)))
def test(s, name):
    g = 2.0 ** -np.arange(-3, 8)[:, None] * np.ones(3); L = colour.lab(flat(s, g), True); X = C.lab2xyz(C.CC); L2 = colour.lab(flat(s, np.maximum(X @ s["xyz2exp"].T, 1e-5) / .18), True); T = C.CC; k = np.arange(18)
    c, t = np.hypot(L2[:, 1], L2[:, 2]), np.hypot(T[:, 1], T[:, 2]); h = np.degrees(np.arctan2(L2[:, 2], L2[:, 1]) - np.arctan2(T[:, 2], T[:, 1])); h = (h + 180) % 360 - 180
    print(f"{name:26} L* from +3 to -7 stops:", L[:, 0].round(0).astype(int).tolist(), "| chroma x%.2f, hue error median %.0f worst %.0f deg, dE76 median %.1f, grey tint max %.1f" % (np.median(c[k] / t[k]), np.median(np.abs(h[k])), np.abs(h[k]).max(), np.median(np.linalg.norm(L2 - T, axis=1)), np.hypot(L[:, 1], L[:, 2]).max()))
if __name__ == "__main__":
    for kw in (dict(), dict(contrast=.9), dict(contrast=.82), dict(contrast=.82, keep=.8)): test(st.build(**kw), str(kw))
    for n in ("kodak_portra_400",): test(st.build(name=n, paper="kodak_portra_endura", light=5500.0, mid=.17), n)
