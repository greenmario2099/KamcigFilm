"""Which shutter times does the connected phone really take? Runs Trial.kt in the test version of the app and prints its report.
Usage: shutter.py LENSES TIMES [iso] [keep], for example: shutter.py "1x,3x" 0.5,2,10 50"""
import sys, time, phone as p
a = sys.argv[1:] + [None] * 4; lenses = (a[0] or "1x").replace("x", "\u00d7"); times = a[1] or "0.1,0.5,1,2"; iso = a[2] or "50"; keep = "true" if a[3] else "false"
p.sh(f"am force-stop {p.APP}"); p.adb("logcat", "-c"); p.sh(f"am start -n {p.APP}/com.filmkam.Trial --es lenses '{lenses}' --es times '{times}' --ei iso {iso} --ez keep {keep}"); shown = 0; end = time.time() + 60 + sum(map(float, times.split(","))) * 5 * len(lenses.split(","))
while time.time() < end:
    l = [x[31:] for x in p.adb("logcat", "-d", "-s", "Trial", "AndroidRuntime").splitlines() if "beginning of" not in x]; [print(x, flush=True) for x in l[shown:]]; shown = len(l)
    if any("done, removed" in x or "FATAL" in x for x in l): break
    time.sleep(1.5)
