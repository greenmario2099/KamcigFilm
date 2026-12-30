"""What merging brings in the finished picture. The same night scene three ways: without any noise (the truth), as the app took it up to version 0.4 (one frame of 1/30 s), and
merged from as many frames as the app takes now. All three go through the whole film engine at the same brightness, without grain, then the pictures are compared.
Usage: evidence_night.py [film] [scene...]. Several scenes can run at the same time, each in its own process.
The single frames are developed by version 0.4 if build/old04 holds it."""
import sys, os, subprocess, numpy as np; H0 = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H0, os.path.join(H0, "..", "film")]
import night_sim as S, chart as K, colour as C, align; from dng import write_dng; from sheet import show; from PIL import Image, ImageDraw, ImageFont
NEUTRAL = np.array([.55, 1, .5])
def dng(name, raw, black, white, noise): p = os.path.join(S.D, name + ".dng"); write_dng(p, raw, S.CFA, black, white, K.CM_D65, K.CM_A, K.FM_D65, K.FM_A, NEUTRAL, list(noise) * 3, iso=800); return p
OLD_ENGINE = os.path.join(S.E, "build", "old04")      # version 0.4 as it was: filmcli.exe and assets with its colour filter. Without it the single frames profit from the better filter of today
def develop(jobs, film, more="", old=False):
    old = old and os.path.exists(OLD_ENGINE); exe, assets = (os.path.join(OLD_ENGINE, "filmcli.exe"), "build/old04/assets") if old else (os.path.join(S.E, "build", "filmcli.exe"), "assets")
    for p, o in jobs: subprocess.run([exe, assets, os.path.relpath(p, S.E).replace(os.sep, "/"), os.path.relpath(o, S.E).replace(os.sep, "/"), film, "quality=98", *more.split()], cwd=S.E, check=True, stdout=subprocess.DEVNULL)
# phone: its sensor, highest real ISO, light the lens catches (Lens.grasp in the app), aperture
PHONES = {"S23 Ultra": (S.S23, 3200, 24.9, 1.7), "S22": (S.S22, 640, 15.4, 1.8)}
# light: ISO at 1/30 s the phone's own exposure settles on, and by how many stops that frame is short of a normal exposure. 1.2 is usual. "Darkest": the three darkest of the user's ten
# night photos from the S22 were 3.8, 4.3 and 4.6 stops short at 1/30 s and ISO 3200 (results/evidence/night.txt)
LIGHTS = {"street": (1600, 1.2), "dark": (3200, 2.8), "darkest": (3200, 4.6)}
USUAL, MOST, OLD = 1.2, 12, 4.2
def plan(iso, lift, phone, frames=0):      # CameraBox.plan: time and ISO of one frame, how many of them, how much lighter each is than the old one of 1/30 s
    top, grasp = PHONES[phone][1:3]; light = iso / 30; whole = light * 2 ** max(lift, 0) * 25 / grasp / 125; n = frames or MOST; time = min(max(whole / (n - 1), .03), .1, light / 50); time = np.ceil(time * 100 - .02) / 100;      # whole flashes of the lamps
    i = min(round(light / time), top); return time, i, frames or int(np.clip(np.ceil(whole / time + 1), 2, MOST)), time * i / light
ASKS, HAND = {}, {}
def hand(scene): HAND[scene] = HAND.get(scene) or S.Hand(scene); return HAND[scene]
def asks(scene):      # stops the app's own meter wants for this scene
    if scene not in ASKS:
        t = np.clip(np.round(1024 + np.clip(hand(scene).burst(1, 1)[1], 0, 1) * (16368 - 1024)), 0, 16368).astype(np.uint16); p = dng(scene + "_meter", t, 1024, 16368, (1e-7, 1e-10)); r = lambda q: os.path.relpath(q, S.E).replace(os.sep, "/")
        ASKS[scene] = np.log2(float(subprocess.run([os.path.join(S.E, "build", "filmcli.exe"), "assets", r(p), r(p[:-4] + ".jpg"), "night500", "auto=1"], cwd=S.E, check=True, capture_output=True, text=True).stdout.split("exposure x")[1].split(",")[0]))
    return ASKS[scene]
def three(scene, phone="S23 Ultra", light="dark", seed=1, frames=0):
    iso, short = LIGHTS[light]; z, _, _, stop = PHONES[phone]; short += 2 * np.log2(stop / 1.7); time, i, n, more = plan(iso, short - USUAL, phone, frames); level = .012 * 2 ** (asks(scene) - short); h = hand(scene)
    fr, true, f = h.burst(n, i, level, more, 70 * time, seed, z); m, log = S.merge(fr, i, f, scene, sensor=z); one, _, _ = h.burst(1, iso, level, seed=seed + 9, sensor=z); k = float(log.split("on average ")[1].split(" ")[0]); A = (z.noise(iso)[0], z.noise(iso)[1] if z.black else 0); B = z.noise(i, k); white = 16368 + (0 if z.black else 1024)
    t = np.clip(np.round(1024 + np.clip(true / more, 0, 1) * (65472 - 1024)), 0, 65472).astype(np.uint16); return [(dng(scene + "_truth", t, 1024, 65472, (1e-8, 1e-12)), short), (dng(scene + "_one", one[0], z.black, 1023, A), short), (dng(scene + "_merged", m, 1024, white, B), short - np.log2(more))], n, i, time, max(short - OLD, 0)
def lab(p): return C.lab(np.asarray(show(p)).astype(np.float32) / 255, False)
def errors(p, t):
    a, b = lab(p)[24:-24, 24:-24], lab(t)[24:-24, 24:-24]; e = np.linalg.norm(a - b, axis=-1); k = lambda v: align.blocks(v, 8); q = k(a) - k(b); return np.median(e), np.abs(q[..., 0]).mean(), np.hypot(q[..., 1], q[..., 2]).mean()
def show_errors(scene, phone, light, film, frames=0):
    P, n, i, time, dark = three(scene, phone, light, frames=frames); J = [p[:-4] + ".jpg" for p, _ in P]
    for k, ((p, e), o) in enumerate(zip(P, J)): develop([(p, o)], film, f"auto=0 exposure={e:.2f} grain=0", old=k == 1)
    return J, errors(J[1], J[0]), errors(J[2], J[0]), n, i, time, dark
def flicker(scene):
    """lamps that go fully dark 100 times a second, and frames that catch a whole or a broken number of their flashes"""
    keep, r = S.record, np.random.default_rng(4); out = []
    for label, ms, hz in (("no flicker", 40, 0), ("frames of 37.4 ms", 37.4, 100), ("frames of 33.3 ms", 33.3, 100), ("frames of 40 ms", 40, 100), ("40 ms, mains with 60 Hz", 40, 120), ("41.7 ms, mains with 60 Hz", 41.667, 120)):
        a = abs(np.sin(np.pi * hz * ms / 1000) / (np.pi * hz * ms / 1000)) if hz else 0
        S.record = lambda x, iso, rng: keep(x * (1 + a * np.cos(2 * np.pi * hz * .015 * np.arange(x.shape[0]) / x.shape[0] + r.uniform(0, 6.28)))[:, None].astype(np.float32), iso, rng)      # the sensor is read within 15 ms, so the swing runs over the picture
        fr, true, f = hand(scene).burst(12, 1369, .02); S.record = keep; m, log = S.merge(fr, 1369, f, scene); v = S.judge(m, fr, true, 1369); out.append(f"  {scene:10s} {label:27s} brightness swings by {100 * a:3.1f} %:{log.strip().splitlines()[-1].split(',')[0].replace('on average', '')} counted, noise left {v[0]:.2f} / {v[1]:.2f} / {v[2]:.2f}")
    return out
if __name__ == "__main__":
    film = sys.argv[1] if len(sys.argv) > 1 else "night500"; names = sys.argv[2:] or ["church", "galaxys10"]; print(f"[night, {film}] distance from the noise-free picture (Lab units, 1 = just visible): single pixels / blotches of 8 pixels in brightness / in colour")
    for n in names:
        for phone in PHONES:
            for light in LIGHTS:
                J, a, b, k, i, time, dark = show_errors(n, phone, light, film); print(f"  {n:10s} {phone:9s} {light:7s} 1 frame, ISO {LIGHTS[light][0]}: {a[0]:5.2f} / {a[1]:4.2f} / {a[2]:4.2f}     {k:2d} frames of {1000 * time:3.0f} ms, ISO {i:4.0f}: {b[0]:5.2f} / {b[1]:4.2f} / {b[2]:4.2f}     better by {a[0] / b[0]:.1f} / {a[1] / b[1]:.1f} / {a[2] / b[2]:.1f}" + (f", and version 0.4 was {dark:.1f} stops too dark" if dark > 0 else ""), flush=True)
                if light == "darkest":
                    for o, t in zip(J, ("truth", "one", "merged")): Image.open(o).save(os.path.join(S.D, f"keep_{phone.split()[0]}_{n}_{t}.png"), icc_profile=Image.open(o).info.get("icc_profile"))
                    old = J[1][:-4] + "_old.jpg"; develop([(J[1][:-4] + ".dng", old)], film, f"auto=0 exposure={OLD} grain=0", old=True); Image.open(old).save(os.path.join(S.D, f"keep_{phone.split()[0]}_{n}_old.png"), icc_profile=Image.open(old).info.get("icc_profile"))
        for k in (4, 6, 8, 12, 16):      # the same light in fewer, longer frames: how much noise does that save, and how far does somebody walk meanwhile (1.4 m/s, 10 m away)?
            _, _, b, _, i, time, _ = show_errors(n, "S23 Ultra", "street", film, k); print(f"  {n:10s} S23 Ultra street in {k:2d} frames of {1000 * time:3.0f} ms, ISO {i:4.0f}: {b[0]:5.2f} / {b[1]:4.2f} / {b[2]:4.2f}     somebody walking smears over {.14 * time * 2622:4.1f} pixels", flush=True)
        print("\n".join(flicker(n)), flush=True)
