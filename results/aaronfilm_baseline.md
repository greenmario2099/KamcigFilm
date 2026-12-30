# AaronFilm baseline (version 0.2.23, Galaxy S23 Ultra, 29 December 2026)

Same RAW files as our engine, default settings (Liminal 640T, 3200 K, JPEG).

| File | Mode | Time from choosing the file to the saved JPEG |
|---|---|---|
| Test chart, 4080 × 3060 | standard | 62 s (the app's own frame info says 61.2 s) |
| Test chart, 4080 × 3060 | fast develop mode | **57.3 s** (its best) |
| Galaxy S10, 4032 × 3024 | standard | 61 s |
| Pixel 4a, 4032 × 3024 | standard | 67 s |
| Pixel 6 Pro, 4080 × 3072 | standard | 81 s |

Phone status during all runs: no throttling. 50× faster than its best run is **1.15 s**. Our own limit is stricter: 0.5 s.

What its output looks like when measured on the chart (`engine/tests/measure.py`):

- Grain, as exposure uncertainty at Kodak's 48 µm aperture: 0.15–0.18 stops in all colours. Kodak's published data for the film it is modelled on: about 0.04 (red, green) and 0.11 (blue).
- Neutral greys under the matching white balance are pink-orange (a* 7, b* 8).
- Shadows reach black about 4 stops below middle grey.
- False colour in fine detail (ring target).
- JPEG with half-resolution colour (4:2:0), sRGB.
- Pixel 6 Pro photo: wrong colours (green trees turn purple).
- Good points to match: crisp edges, attractive warm/teal look, strong red halation around lights.
