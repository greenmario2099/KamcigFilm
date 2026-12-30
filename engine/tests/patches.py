"""Every ColorChecker colour in developed charts: hue shift from the real colour (degrees) and strength of colour (1 = real). Usage: patches.py picture.jpg [...]"""
import sys, os, numpy as np; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import measure as M, colour as C, chart, score
N = ["dark skin", "light skin", "blue sky", "foliage", "blue flower", "bluish green", "orange", "purplish blue", "moderate red", "purple", "yellow green", "orange yellow", "blue", "green", "red", "yellow", "magenta", "cyan"]
if __name__ == "__main__":
    R = [C.score(M.load(p), score.p3(p)) for p in sys.argv[1:]]; print("columns:", " | ".join(os.path.basename(p) for p in sys.argv[1:]), "\n                 real L*   per picture: L*, hue shift, colour strength")
    for i, n in enumerate(N): print(f"  {n:14} {chart.CC[i][0]:5.0f}   ", " | ".join(f"{L[i, 0]:3.0f} {h[i]:+4.0f} x{c[i] / t[i]:.2f}" for L, c, t, h in R))
    k = np.arange(18); print("  median / worst hue error, colour strength:", " | ".join(f"{np.median(np.abs(h[k])):.0f} / {np.abs(h[k]).max():.0f}, x{np.median(c[k] / t[k]):.2f}" for L, c, t, h in R))
