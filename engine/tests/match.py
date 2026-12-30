"""Where do our colours and tones differ from AaronFilm's on the same scenes at the same settings (3200 K, no auto exposure)?
Works on 16x16 block averages, so grain does not matter; blocks next to bright light are left out because of halation."""
import sys, os, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import reference as ref, stock as st, measure as M, colour as C, align, chart
S2P = C.P3X; S2P = np.linalg.inv(C.P3X) @ C.SRX                        # linear sRGB -> linear Display P3
def neutral_at(m, T):
    """camera response to light of colour temperature T, from the file's own matrices (faulty calibration ignored as in the engine)"""
    I = lambda k: np.array(m[k], float).reshape(3, 3); t = {21: 6504, 17: 2856}; t1, t2 = t[m["ill"][0]], t[m["ill"][1]]; u = np.clip((1 / T - 1 / t2) / (1 / t1 - 1 / t2), 0, 1); w = chart.planck_xyz(T); n = (u * I("cm1") + (1 - u) * I("cm2")) @ w; return n / n.max()
def film_light(n, s, T=3200., shading=False):
    """light in our film layers for every block, balanced for T; middle grey = 1"""
    c, m = align.camera(n, shading=shading); n1 = neutral_at(m, T); q = c * np.array(m["neutral"]) / n1; mm = dict(m, neutral=n1.tolist()); X, _ = ref.camera_to_xyz(mm); return np.maximum(q @ (s["xyz2exp"] @ X).T, 1e-5) * 2 ** m["ev"] / .18, m
def ours(E, s, enc=True):
    sh = E.shape; E = E.reshape(-1, 3); D = np.stack([np.interp(np.log10(E[:, c]), s["logE"], s["D"][:, c]) for c in range(3)], 1); x = np.log10(E) - D @ st.COUPLER; d = np.stack([np.interp(x[:, c], s["logE"], s["before"][:, c] @ s["amps"][c]) for c in range(3)], 1); o = st.soft_gamut(s["look"](d)); return (st.encode(o) if enc else o).reshape(sh)
def pairs(n, s, halo=2.0):
    E, m = film_light(n, s); a = align.aaron(n); H, W = min(E.shape[0], a.shape[0]), min(E.shape[1], a.shape[1]); E, a = E[:H, :W], a[:H, :W]; k = ref.halation_kernel(s["pix"] * 16, 1100); g = np.stack([ref.conv(E[..., c].astype(np.float32), k / k.sum()) for c in range(3)], -1)
    ok = (g / E).max(-1) < halo; ok[:3] = ok[-3:] = False; ok[:, :3] = ok[:, -3:] = False; t = st.encode(np.clip(M.lin(a) @ S2P.T, 0, 1)); return E[ok], t[ok]
if __name__ == "__main__":
    np.set_printoptions(precision=1, suppress=True, linewidth=170); s = st.build()
    for n in ("pixel4a", "galaxys10"):
        E, t = pairs(n, s); o = ours(E, s); A, B = C.lab(o, True), C.lab(t, True); print(f"== {n}: {len(E)} blocks. By brightness of the scene (stops from middle grey): ours L a b | AaronFilm L a b | chroma ours, AaronFilm"); y = np.log2(E[:, 1])
        for lo in range(-7, 4): k = (y >= lo) & (y < lo + 1); f = lambda q: np.median(q[k], 0); print(f"  {lo:+d}..{lo+1:+d} ({k.mean()*100:4.1f}%)", f(A), "|", f(B), "|", np.median(np.hypot(A[k, 1], A[k, 2])).round(1), np.median(np.hypot(B[k, 1], B[k, 2])).round(1)) if k.sum() > 50 else None
