"""Every step's time on the connected phone, at the engine's own tile sizes. Usage: time_all.py [em] [pg] [gl]: also other tile sizes for the emulsion, print and glow steps."""
from chain import *
s = st.build(); r, m = ref.load("chart"); m = dict(m, noise=[1.6e-3, 6e-6] * 3); P = pack.params(m, s)
runs = [("engine", {})]
if "em" in sys.argv: runs += [(f"emulsion {x}x{y}", dict(em=("emulsion", x, y))) for x, y in ((8, 8), (8, 16), (16, 8), (32, 16))]
if "pg" in sys.argv: runs += [(f"print {x}x{y}", dict(pg=(x, y))) for x, y in ((16, 16), (16, 8), (32, 8), (8, 8), (32, 32))]
if "gl" in sys.argv: runs += [(f"glow {a} {b}", dict(ga=a, gb=b)) for a, b in (((8, 8), (8, 8)), ((32, 2), (2, 32)), ((128, 1), (1, 128)))]
for n, kw in runs + runs[:1]: c = full(m, r, s, P, outs=(), **kw); c.run(phone=True, reps=9); print(f"{n}: {c.times()}", flush=True)
