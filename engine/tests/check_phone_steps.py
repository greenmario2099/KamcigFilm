"""Where do phone and PC differ? The same steps on both, compared as raw numbers: light, film, dye density, picture."""
from chain import *
s = st.build(); r, m = ref.load("pixel4a"); w = h = 1024; y0, x0 = 1000, 1500; r = r.reshape(m["h"], m["w"])[y0:y0 + h, x0:x0 + w].copy(); m = dict(m, w=w, h=h, gm=[0, 0]); P = pack.params(m, s, exposure=2.0)
def both(test, outs): a = full(m, r, s, P, outs=outs, test=test).run(phone=True, reps=1); b = full(m, r, s, P, outs=outs, test=test).run(reps=1); return a, b
a, b = both(1, ("px", "film")); f = lambda v: v[..., :3].astype(np.float64)
e = np.abs(np.log2(np.maximum(f(a["film"]), 1e-4)) - np.log2(np.maximum(f(b["film"]), 1e-4))); print("light on the film: typical difference %.5f stops, 99.9 %% below %.4f" % (e.mean(), np.percentile(e, 99.9)))
e = np.abs(f(a["px"]) - f(b["px"])); print("dye density with grain: typical difference %.5f, 99.9 %% below %.4f (one pixel of grain: about .04)" % (e.mean(), np.percentile(e, 99.9)))
a, b = both(0, ("px",)); d = f(a["px"]) - f(b["px"]); print("finished picture before JPEG: typical difference %.3f, same value in %.1f %% of cases, one step apart in %.1f %%, more in %.2f %%, average shift %+.3f" % (np.abs(d).mean(), (d == 0).mean() * 100, (np.abs(d) == 1).mean() * 100, (np.abs(d) > 1).mean() * 100, d.mean()))
