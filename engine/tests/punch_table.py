"""Grey scale, colour accuracy and shadow colour of the natural and the punchy print, for every film. No pictures needed."""
import sys, os, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import stock as st, build_assets as B, colour as C, punch, chart, reference as ref
EV = np.array([4, 3, 2, 1, 0, -1, -2, -3, -4.])
def film(E, s):
    x = np.log10(E); D = np.stack([np.interp(x[:, c], s["logE"], s["D"][:, c]) for c in range(3)], 1); y = x - D @ st.COUPLER; return st.encode(st.soft_gamut(s["look"](np.stack([np.interp(y[:, c], s["logE"], s["before"][:, c] @ s["amps"][c]) for c in range(3)], 1))))
def patches(f, s, ev=0):
    """chroma relative to the real colour, hue errors, colour difference for the 24 ColorChecker colours, ev stops from normal exposure"""
    L = C.lab(f(film(np.maximum(chart.lab2xyz(chart.CC) @ s["xyz2exp"].T, 1e-5) / .18 * 2.0 ** ev, s)), True); T = chart.CC; k = np.arange(18); c, t = np.hypot(L[:, 1], L[:, 2]), np.hypot(T[:, 1], T[:, 2]); h = np.degrees(np.arctan2(L[:, 2], L[:, 1]) - np.arctan2(T[:, 2], T[:, 1])); h = (h + 180) % 360 - 180; return np.median(c[k] / t[k]), np.median(np.abs(h[k])), np.abs(h[k]).max(), np.median(np.linalg.norm(L - T, axis=1)), c[k].mean()
if __name__ == "__main__":
    np.set_printoptions(precision=1, suppress=True, linewidth=190); print("stops from middle grey", EV.astype(int).tolist())
    for k in B.STOCKS:
        if k[7] or len(sys.argv) > 1 and k[0] not in sys.argv[1:]: continue
        s, _, _ = B.make(k[2], k[3], k[4], k[7])
        for name, f in (("natural", lambda v: v), ("punchy", lambda v: punch.look(v, s))):
            L = C.lab(f(film(2.0 ** EV[:, None] * np.ones(3), s)), True); a, b = patches(f, s), patches(f, s, -2.5); print(f"{k[0]:10} {name:8} L* {L[:, 0].round(0).astype(int).tolist()} worst grey tint {np.hypot(L[:, 1], L[:, 2]).max():4.1f} | chroma x{a[0]:.2f} hue error {a[1]:2.0f}/{a[2]:2.0f} dE {a[3]:4.1f} | 2.5 stops darker: average chroma {b[4]:4.1f}, hue error {b[1]:2.0f}/{b[2]:2.0f}")
