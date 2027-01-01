"""Takes photos with the test version of the app on the connected phone and prints what happened (Trial.kt). Everything it takes is removed again, unless keep=true.
Waits for nobody: if the phone is in use, it stops with a message (phone.polite).
Usage: trial.py lenses=1x,3x times=0.04,0.1 isos=50,800,3200 [frames=1|0|4|8|16] [auto=true] [keep=true]     or: trial.py remove=ID,ID"""
import sys, time, phone as p
o = dict(a.split("=", 1) for a in sys.argv[1:]); x = "".join(f" --e{'i' if k == 'frames' else 'z' if k in ('auto', 'keep', 'dump') else 's'} {k} '{v.replace('x', chr(215)) if k == 'lenses' else v}'" for k, v in o.items())
p.polite(); p.sh(f"am force-stop {p.APP}"); p.adb("logcat", "-c"); p.sh(f"am start -n {p.APP}/com.filmkam.Trial{x}"); shown = 0; end = time.time() + 100
while time.time() < end:
    l = [q[31:] for q in p.adb("logcat", "-d", "-s", "Trial", "AndroidRuntime").splitlines() if "beginning of" not in q]; [print(q[:600], flush=True) for q in l[shown:]]; shown = len(l)
    if any("done, removed" in q or "FATAL" in q for q in l): break
    time.sleep(1)
print("\n".join(q[31:] for q in p.adb("logcat", "-d", "-s", "Camera").splitlines() if "night:" in q))
