import sys, os; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import reference as ref, stock as st, pack, gpu, check_front as F
s = st.build(); r, m = ref.load("chart"); m = dict(m, noise=[1.6e-3, 6e-6] * 3); P = pack.params(m, s)
for g in (32, 16): c = F.front(m, r, P, 0, g, out=()); c.run(phone=True, reps=15); print(f"group {g}: phone ms {c.times()}")
