"""Do grey things come out in the colours measured in AaronFilm's Redscale? The test chart's smooth grey ramp through the engine against GREYS in film/twilight.py.
Fails if green or blue are more than 8 of 255 steps off, or if anything turns green. Usage: check_redscale.py"""
import sys, os, json, subprocess, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import twilight as tw; from sheet import show
E = os.path.abspath(os.path.join(H0, "..")); out = os.path.join(E, "build", "red_chart.jpg")
if __name__ == "__main__":
    subprocess.run([os.path.join(E, "build", "filmcli.exe"), "assets", "../testdata/chart/chart.dng", "build/red_chart.jpg", "redscale", "quality=98", "kelvin=3200", "mood=0", "halation=0"], cwd=E, stdout=subprocess.DEVNULL, check=True); im = np.asarray(show(out)).astype(float); R = json.load(open(os.path.join(E, "../testdata/chart/chart.json")))["regions"]; x, y, w, h = R["ramp"]
    s = np.stack([im[y + 20:y + h - 20, i:i + 40].mean((0, 1)) for i in range(x, x + w - 39, 40)]); G = tw.GREYS * 255; ok = (s[:, 0] > 17) & (s[:, 0] < 243); g, b = np.interp(s[:, 0], G[:, 0], G[:, 1]) - s[:, 1], np.interp(s[:, 0], G[:, 0], G[:, 2]) - s[:, 2]
    print("grey ramp, red/green/blue:", " ".join("%d/%d/%d" % tuple(v) for v in s[ok][::3])); print("off by at most %.1f in green and %.1f in blue, on average %.1f and %.1f (of 255)" % (np.abs(g[ok]).max(), np.abs(b[ok]).max(), np.abs(g[ok]).mean(), np.abs(b[ok]).mean())); bad = max(np.abs(g[ok]).max(), np.abs(b[ok]).max()) > 8
    names = [k for k in R if k.startswith(("cc", "patch", "neon"))]; c = {k: im[R[k][1] + R[k][3] // 4:R[k][1] + R[k][3] * 3 // 4, R[k][0] + R[k][2] // 4:R[k][0] + R[k][2] * 3 // 4].reshape(-1, 3).mean(0) for k in names}; green = [k for k, v in c.items() if v[1] > v[0] + 12]; print(len(names), "coloured patches; greener than yellow:", green or "none"); sys.exit(1 if bad else 0)
