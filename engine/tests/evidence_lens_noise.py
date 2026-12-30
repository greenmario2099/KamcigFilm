"""One photo of the S23 Ultra's ultrawide and tele lenses: what does it bring to know their real noise (film_known in host/film.h) instead of believing the phone? Real photos made
dark get the noise measured on each lens; the file states what the phone states. Developed once as a photo of this phone, once as one of an unknown phone, compared with the
noise-free picture. Usage: evidence_lens_noise.py scene     (church, galaxys10, pixel4a)"""
import sys, os, subprocess, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import night_sim as S, chart as K, evidence_night as N; from dng import write_dng
# focal length, measured noise, and what the phone states (light noise a x ISO + b, read noise c x ISO^2)
LENS = {"0.6x": (22, S.Sensor(2.6e-6, .43 / 959, 4.65e-3 / 959, 64), (1.6e-6, 3.4e-5, 0)), "3x": (79, S.TELE, (1.37e-6, 7e-6, 1.17e-11)), "10x": (272, S.Sensor(3.7e-6, .40 / 959, 5.5e-3 / 959, 64), (1.37e-6, 7e-6, 1.17e-11)),
        "1x": (63, S.S23, (2.09e-7, 1.74e-4, 0))}
scene = sys.argv[1] if len(sys.argv) > 1 else "church"; h = S.Hand(scene); print("distance from the noise-free picture (Lab units, 1 = just visible): single pixels / blotches of 8 pixels in brightness / in colour")
for name, (focal, z, (a, b, c)) in LENS.items():
    for iso, short in ((50, 1.2), (400, 1.2), (400, 3.5)):
        level = .012 * 2 ** (N.asks(scene) - short); fr, true, _ = h.burst(1, iso, level, sensor=z); t = np.clip(np.round(1024 + np.clip(true, 0, 1) * (65472 - 1024)), 0, 65472).astype(np.uint16); P = lambda k: os.path.join(S.D, f"lens_{scene}_{k}"); O = []
        for k, raw, black, white, noise, model in (("truth", t, 1024, 65472, (1e-8, 1e-12), "None"), ("stated", fr[0], 64, 1023, (a * iso + b, c * iso * iso), "Unknown"), ("known", fr[0], 64, 1023, (a * iso + b, c * iso * iso), "SM-S918B")):
            write_dng(P(k) + ".dng", raw, S.CFA, black, white, K.CM_D65, K.CM_A, K.FM_D65, K.FM_A, N.NEUTRAL, list(noise) * 3, model=model, iso=iso, focal=(focal, 10)); N.develop([(P(k) + ".dng", P(k) + ".jpg")], "night500", f"auto=0 exposure={short} grain=0")
        x, y = N.errors(P("stated") + ".jpg", P("truth") + ".jpg"), N.errors(P("known") + ".jpg", P("truth") + ".jpg"); print(f"  {scene:9s} {name:4s} lens, ISO {iso:3d}, {short} stops dark: phone's figures {x[0]:5.2f} / {x[1]:4.2f} / {x[2]:4.2f}     measured {y[0]:5.2f} / {y[1]:4.2f} / {y[2]:4.2f}", flush=True)
