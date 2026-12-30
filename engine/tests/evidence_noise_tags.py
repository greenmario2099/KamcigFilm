"""What does it cost when the phone's noise tag is wrong? Real photos with known noise added; the filter is told the right numbers, or what a Galaxy S23 Ultra claims.
Measured on that phone at ISO 800 (testdata/long30s): real S 1.75e-4, O 1.5e-6; its tag says S 3.41e-4, O 0."""
import sys; from denoise_test import *
def run(n):
    t = D.truth(n).astype(np.float32); r, g, b = D.masks(*t.shape[:2]); v = np.where(r, t[..., 0], np.where(g, t[..., 1], t[..., 2])); rng = np.random.default_rng(0)
    dark = quads(np.broadcast_to(t[..., 1:2], t.shape)[..., 1]).mean(-1); 
    for iso in (100, 800, 3200):
        s, o = 1.75e-4 * iso / 800, 1.5e-6 * (iso / 800) ** 2 + 9e-8; z = np.maximum(v + np.sqrt(s * v + o) * rng.standard_normal(v.shape), 0).astype(np.float32); q = quads(z); row = []
        for lab, S_, O_ in (("right", s, o), ("as claimed", 1.95 * s, 1e-9), ("claimed, dark part corrected", 1.95 * s, o), ("half", .5 * s, o)):
            f = bilateral(q, S_, O_); a = D.rcd(mosaic(f).astype(np.float32), r, g, b); e = a - t; Y = t[..., 1]; d = Y < np.percentile(Y, 25); row.append(f"{lab} {D.score(a, t)[0]:.2f} (darkest quarter {-10 * np.log10((e[d] ** 2).mean()):.2f})")
        print(f"{n:10} ISO {iso:4d}  " + "   ".join(row), flush=True)
if __name__ == "__main__": run(sys.argv[1])
