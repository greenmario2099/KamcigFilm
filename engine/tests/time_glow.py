"""Which form of the glow's second half is fastest on the phone? All variants run in one go, so they share the same clock speed."""
from chain import *
s = st.build(); r, m = ref.load("chart"); m = dict(m, noise=[1.6e-3, 6e-6] * 3); P = pack.params(m, s); w, h = (m["w"] + 7) // 8, (m["h"] + 7) // 8; c = gpu.Chain(); k = ring(s["pix"]); c.buf("P", len(P), P); c.buf("K", k.nbytes, k)
c.buf("small", w * h * 16); c.buf("rows", w * h * 32 * PAIRS); c.buf("halo", w * h * 16); T = lambda t: ((w + t[0] - 1) // t[0], (h + t[1] - 1) // t[1]); c.step("glowrow", T((64, 1)), ["P", "small", "K", "rows"])
for lamp in (0, 1, 2):
    for half in (0, 1):
        for t in ((8, 8), (1, 64)): c.step("glowtry", T(t), ["P", "rows", "K", "halo"], defs=dict(GX=t[0], GY=t[1], LAMP=lamp, HALF=half), label=f"lamp{lamp}_half{half}_{t[0]}x{t[1]}")
c.run(phone=True, reps=15); [print(f"{a:22s} {v[0]:6.2f} ms") for a, v in c.time.items()]
