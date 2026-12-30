"""How the last run of the app's tests went."""
import glob, os, xml.etree.ElementTree as E
os.chdir(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")); t = f = 0
for p in glob.glob("app/build/test-results/testDebugUnitTest/*.xml"):
    r = E.parse(p).getroot(); t += int(r.get("tests")); f += int(r.get("failures")) + int(r.get("errors")); [print("FAILED", c.get("name"), c.find("failure").get("message", "")[:400]) for c in r.iter("testcase") if c.find("failure") is not None]
print(t, "tests,", f, "failed")
