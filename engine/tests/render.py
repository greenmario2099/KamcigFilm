"""Develop test photos with the GPU chain on this PC and save PNG crops plus full pictures. Usage: render.py name..."""
import time; from chain import *
from PIL import Image
def picture(n, s, **kw):
    r, m = ref.load(n); v, _ = ref.linear(r[::1], m); X = s["xyz2exp"] @ ref.camera_to_xyz(m)[0]; q = np.stack([v[a::16, b::16][:180, :250] for a, b in (divmod([k for k in range(4) if m["cfa"][k] == c][0], 2) for c in range(3))], -1); ae = .18 if n == "chart" else ref.auto_exposure(np.repeat(np.repeat(np.maximum(q @ X.T, 1e-5), 8, 0), 8, 1))
    P = pack.params(m, s, exposure=ae if n != "chart" else 1.0, **kw); c = full(m, r, s, P, want_dct=False); o = c.run(reps=1)["px"][..., :3]; return o, c, ae
if __name__ == "__main__":
    k = [a for a in sys.argv[1:] if "=" in a]; sys.argv = [a for a in sys.argv if "=" not in a]; s = st.build(**{a.split("=")[0]: (float(a.split("=")[1]) if a.split("=")[1].replace(".", "").isdigit() else a.split("=")[1]) for a in k if not a.startswith("tag")}); tag = "".join(a[4:] for a in k if a.startswith("tag"))
    for n in sys.argv[1:]: o, c, ae = picture(n, s); np.save(f"{ref.ROOT}/results/ref/{n}{tag}.npy", o); print(n, "exposure %.2f" % ae)
