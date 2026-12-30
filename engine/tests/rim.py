"""Colour right at the edge of the chart's burnt-out lamp, by distance in pixels. A neutral lamp must not get a blue or purple rim."""
import sys, os, numpy as np; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import measure as M
for p in sys.argv[1:]:
    a = M.load(p); cx, cy, r = M.R["lamp40"]; y, x = np.mgrid[-60:61, -60:61]; d = np.hypot(x, y).round().astype(int); q = a[cy - 60:cy + 61, cx - 60:cx + 61]; pr = np.stack([np.bincount(d.ravel(), q[..., c].ravel()) / np.bincount(d.ravel()) for c in range(3)], 1)
    print(os.path.basename(p), "| excess of blue over red+green average:", " ".join("%d:%+.2f" % (k, pr[k, 2] - pr[k, :2].mean()) for k in range(36, 48)), "| RGB at 41-43:", pr[41:44].round(2).tolist())
