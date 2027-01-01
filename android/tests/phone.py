"""Drives the app on the connected phone by the names of its buttons, and looks at what happened. Only touches FilmKam.
  phone.py tap "Save" | shot out.png | tree | log [tag] | photos | pull ID out.dng"""
import subprocess, sys, re, time, os, json, xml.etree.ElementTree as X
APP = "com.kamcig.film"; ENV = dict(os.environ, MSYS_NO_PATHCONV="1")
if "ANDROID_SERIAL" not in ENV:                     # other devices may hang on this PC, a VR headset for example: only ever talk to a Galaxy phone
    ENV["ANDROID_SERIAL"] = next((l.split()[0] for l in subprocess.run(["adb", "devices", "-l"], capture_output=True, text=True).stdout.splitlines() if "model:SM_S" in l), "no-galaxy-phone")
def adb(*a, raw=False, t=60): r = subprocess.run(["adb", *a], env=ENV, capture_output=True, timeout=t); return r.stdout if raw else r.stdout.decode("utf-8", "replace")
def sh(c, **k): return adb("shell", c, **k)
def front(): return APP in sh("dumpsys activity activities | grep -m1 topResumedActivity")
def polite():
    """The phone belongs to its owner first: no test starts while another app is in front and somebody touched the screen within the last four minutes."""
    if front() or os.environ.get("PHONE_GIVEN"): return      # PHONE_GIVEN=1 only after the owner has handed it over for tests
    t = sh("dumpsys power"); a, b = re.search(r"mLastWakeTime=(\d+) \((\d+) ms ago\)", t), re.search(r"mLastUserActivityTime\w*(?:\(\w+\))?=(\d+)", t); ago = (int(a[1]) + int(a[2]) - int(b[1])) / 1000 if a and b else 0
    if ago < 240: raise SystemExit(f"the phone is in use (touched {ago:.0f} s ago), try again later")
def tree():
    for _ in range(3):
        o = adb("exec-out", "uiautomator", "dump", "/dev/tty", raw=True).decode("utf-8", "replace"); i = o.find("<?xml"); j = o.rfind("</hierarchy>")
        if i >= 0 and j > 0: return [(n.get("text") or n.get("content-desc") or "", tuple(map(int, re.findall(r"\d+", n.get("bounds")))), n.get("clickable") == "true", n.get("package"), n.get("content-desc") or "") for n in X.fromstring(o[i:j + 12]).iter("node")]
        time.sleep(.5)
    raise SystemExit("the screen could not be read: " + o[:200])
def find(name, nodes=None):
    nodes = nodes or tree(); hit = [n for n in nodes if n[0] == name or n[4] == name] or [n for n in nodes if name.lower() in (n[0] + "|" + n[4]).lower()]
    if not hit: raise SystemExit(f"no '{name}' on the screen. There is: " + " | ".join(dict.fromkeys(n[0] for n in nodes if n[0])))
    return hit[0]
def tap(name, hold=0):
    if not front(): raise SystemExit("FilmKam is not in front")
    x0, y0, x1, y1 = find(name)[1]; x, y = (x0 + x1) // 2, (y0 + y1) // 2; sh(f"input swipe {x} {y} {x} {y} {hold}" if hold else f"input tap {x} {y}"); return x, y
def shot(p): open(p, "wb").write(adb("exec-out", "screencap", "-p", raw=True)); return p
def photos():
    o = sh(f"run-as {APP} sh -c 'for f in files/photos/*.json; do cat $f; echo; echo ==$f; done'"); r = {}
    for a, b in re.findall(r"(\{.*\})\s*\n==files/photos/(\S+)\.json", o): r[b] = json.loads(a)
    return r
def pull(i, p): open(p, "wb").write(adb("exec-out", "run-as", APP, "cat", f"files/photos/{i}.dng", raw=True)); return os.path.getsize(p)
def log(tag=None, n=20): return "\n".join([l for l in adb("logcat", "-d", *(["-s", tag] if tag else ["--pid=" + sh(f"pidof {APP}").strip()])).splitlines() if "beginning of" not in l][-n:])
def start(): sh(f"am start -W -n {APP}/com.filmkam.MainActivity"); time.sleep(1.5)
if __name__ == "__main__":
    a = sys.argv[1:]; c = a[0]
    if c == "tap": print(tap(a[1], int(a[2]) if len(a) > 2 else 0))
    elif c == "shot": print(shot(a[1]))
    elif c == "tree": [print(n[1], "clickable" if n[2] else "         ", n[0]) for n in tree() if n[0]]
    elif c == "log": print(log(*(a[1:2])))
    elif c == "photos": [print(k, v["stage"], v["info"], v["look"]["film"], "%+.2f" % v["look"]["exposure"], v.get("trouble")) for k, v in photos().items()]
    elif c == "pull": print(pull(a[1], a[2]))
