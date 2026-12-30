"""Night photos with every lens of the connected phone, exactly as the app takes them by itself: how many frames counted, how long it took, how little noise is left. Everything it
takes is removed again, by name. Usage: night.py [lenses, for example 1x,3x] [frames=0]"""
import sys, os, re, json, subprocess, numpy as np; H = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H, os.path.join(H, "..", "..", "engine", "tests")]; import phone as p; from raw16 import load
lenses = sys.argv[1] if len(sys.argv) > 1 else "1x"; frames = (sys.argv[2:] or ["frames=0"])[0]; p.polite(); before = set(p.photos()); t = subprocess.run([sys.executable, os.path.join(H, "trial.py"), f"lenses={lenses}", "times=0.04", frames, "auto=true", "keep=true"], capture_output=True, text=True, encoding="utf8", errors="replace").stdout; mine = []
for m in re.finditer(r"lens (\S+?). asked nothing: caught after ([\d.]+).*?saved after ([\d.]+) s as \[(\S+?)\]", t):
    mine.append(m[4]); j = p.photos()[m[4]]; f = f"{m[4]}.tmp"; p.pull(m[4], f); a, i = load(f); os.remove(f); k = 16 if i["white"] > 5000 else 1; q = (a.astype(np.float32)[600:2100, 600:3000] - i["black"][0]) / k; g = q[::2, ::2]; d = g[:, :-2] - 2 * g[:, 1:-1] + g[:, 2:]
    print(f"lens {m[1]:4s} caught after {m[2]} s, original saved after {m[3]} s | {j['info'].replace(chr(183), '|')} | light {q.mean():.2f} steps, noise {np.sqrt((d * d).mean() / 6):.2f}")
print("\n".join(l[l.find("night:"):] for l in t.splitlines() if "night:" in l)); assert not set(mine) & before
if mine: print(subprocess.run([sys.executable, os.path.join(H, "trial.py"), "remove=" + ",".join(mine)], capture_output=True, text=True, encoding="utf8", errors="replace").stdout.strip().splitlines()[-1][-30:])
left = set(p.photos()); print("photos before", len(before), "now", len(left), "| missing:", sorted(before - left), "| new, not mine:", sorted(left - before))
