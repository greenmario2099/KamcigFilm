# Plan: the "Strange Filters" looks in Kamcig Film

> **Built.** Filters, brush, clips and measuring mode have been in the app since version 0.3. Still open is the final proof with a real polariser and a CD case. In the camera, "Filter", "Turn" and "Polariser" are in the Pro panel since 0.10. The text below is the plan as it was approved.

## Context

You asked whether filters like those in Posy's video "Strange Filters" are realistic. **Yes.** The video uses two tricks, and both only act on *polarised* light, which comes mainly from blue sky, water and shiny surfaces:

1. **Plastic in front of a polariser** (CD case, screen protector, sleeve): rainbow colours in the sky, while clouds and land stay natural.
2. **Two-colour polariser** (Cokin red/green): orange land, and a sky that swings between green and red as the filter turns.

A phone camera does not record polarisation, so it has to be calculated or measured. You chose both ways, plus clips.

**Tested while planning:**

| Test | Result |
|---|---|
| Textbook formula against the video's real sky colours | Typical miss 5 of 255 steps |
| Plastic calculated onto the video's frames without plastic, next to the real one | Sky, clouds and water reflection look alike. Shiny pebbles plausible |
| The same for the red/green filter | Sky similar, meadow only roughly |
| An ordinary phone photo without any polariser (our valley test photo) | Convincing, see the sheet in the chat |
| Forest and indoor photo | Almost no effect, because no blue sky is visible |
| Finding the filter's angle from the pictures alone (simulated) | Under 1° off with 8 or more pictures |

## What you get

- **Nine filters, on every film:** Polariser, CD case, Screen protector, Sleeve, Red/Green, Red/Blue, Pink/Orange, Blue/Yellow, Blue/Lime.
- **Live in the viewfinder and in the editor.** Dials: Turn, Thickness, Strength, Where (sky, sky and water, everything shiny). Drag on the photo to move the pattern.
- **A brush** to add or remove areas the app judged wrongly.
- **Clips:** any photo saved as a 5-second MP4 in which the filter moves once and loops.
- **Measuring mode:** hold a polariser or polarised sunglasses in front of the lens and turn it slowly. The photo then holds the real polarisation, and all nine filters can be chosen and turned afterwards.

| Subject | Calculated | Measured |
|---|---|---|
| Blue sky, clouds, haze | Like the video | Exact |
| Calm water reflecting the sky | Good | Exact |
| Wet sand, glass, metal, leaves | Estimate, brush helps | Exact, if the scene holds still |
| Grey sky, night, indoors | Almost nothing, like the real filter; Strength or brush can force it | Exact |

## How it works

The filter becomes a new engine step **before the film** (between `calm` and `glowdown`), as if it sat on the lens. Glow, grain, JPEG and HDR TIFF then follow by themselves. For each film layer: `light = ½ (S0 + S1·A + S2·B)`. S0 is all light, S1 and S2 are its polarised part; A and B come from the filter's angle and the plastic's delay. Estimated and measured photos only differ in where S1 and S2 come from.

## Steps

**1. Engine on the PC** (`engine/`)
- `film/optics.py` (new), called by `film/build_assets.py`: per film a 256-entry table of how each layer sees delays of 0-3,200 nm, from the film's published sensitivities (Twilight and No film through XYZ). Also the matrices for the five two-colour filters. Film file format 5 becomes 6 (`stock_load`, `LogicTest`).
- `shaders/filter.comp` (new), `S_FILTER` in `host/film.h`. Its settings go into `shaders/params.glsl`, `Params` in `film.h` and `params()` in `film/pack.py`, which must match. The extra buffer exists only while a filter is on. Compare with calculating it inside `toFilm`; the faster version stays.
- `host/polar.h` (new, plain C): finds the sky in a small copy of the photo (calm, connected, near the upper edge), fits its smooth colour, and splits each pixel by colour into sky light and the rest, so clouds and branches keep clean edges. The bluer the sky, the more polarised. Water uses the mirrored sky colour.
- `host/studio.h`: live frames blend with the previous result so colours do not flicker. Crops, magnifier and microscope use the map of the whole picture.
- `host/filmcli.c`: options for filters. `build.sh`: add `filter` to the copied shaders.
- **Checkpoint: I show you comparison pictures on several films and stop, before any app work.**

**2. Filters in the app** (`android/app/src/main/`)
- `Filter.kt` (new). `Look.kt`: seven new values in `json`, `of` and `array` (13 to 20 numbers); `on()` keeps the filter when the film changes. `filmjni.c`: `look_of`.
- `ui/Edit.kt`: switch "Film | Filter" above the strip, with live thumbnails; new dials; dragging. `ui/Brush.kt` (new).
- `ui/CameraScreen.kt`: keys "Filter" and "Turn".
- `Library.kt`: small side files per photo for brush and measurement, deleted together with the photo.

**3. Clips** (your decision during the work: photos by default; clips are off until switched on in Settings)
- `Clip.kt` (new): 120 half-size pictures with fresh grain in each, packed by the phone's own video encoder, saved through `Darkroom.put`. Colour conversion in C.

**4. Measuring mode**
- `CameraBox.kt`, `measure()`: locks exposure, white balance and focus and collects 16 RAW frames while you turn. A ring fills as angles are covered. Hints: turn further, slower, hold still, turn the filter around.
- `polar.h`: lines the frames up, reads the angles from an ellipse fit, then solves S0, S1 and S2 per colour. One frame stays the photo, so it is as sharp as any other; the rest only supply a quarter-size map (about 5 MB).

**5. Finish:** `DECISIONS.md` (proof for every new function), `FEATURES.md`, `NOTES.md`, version 0.3, APK in the chat.

## Reused

`film_step`, `film_go`, `vk_table16`, `studio_window` (engine) · `spectral.profile`, `smooth_reflectance_basis` (film data) · `tests/gpu.py`, `chain.py`, `chart.py`, `dng.py`, `compare_renders.sh` (tests) · `Ring`, `ValueKey`, `FilmStrip`, `Desk.run`, `Darkroom.put`, `CameraBox.next` and `keep` (app)

## Verification

**On the PC**
- `tests/check_filter.py` (new): graphics chip against exact sums over the spectrum, all films: at most 0.5 of 255 steps. Also against the colour numbers measured from the video (numbers only, no frames stored).
- `tests/evidence_sky.py` (new): sky finder against simpler methods, on photos with hand-drawn outlines: under 2% of the picture wrongly coloured, indoor photos untouched.
- `tests/check_polar.py` (new): scenes with known polarisation, noise and hand shake: angle within 1°, polarised share within 0.03.
- `studiotest`, damaged side files through `dngfuzz`, all 27 app tests plus new ones for looks, storage and the new screens.

**On the S23 Ultra**
- `check_phone.sh` with filters: same pictures as the PC. `phone.sh`: complete photo still under 0.5 s; viewfinder at least 25 pictures per second; clip within 10 s; measurement ready within 3 s.
- **Final proof:** one scene with your real polariser and CD case in front of the lens, then in measuring mode with the calculated CD case, side by side.

## Needed from you

- For the last test: a polariser or polarised sunglasses, and a CD case or screen protector.
- The phone on USB at the end. The open checks of version 0.2 come first, since it has not run on a phone yet.
- Test photos: I want about 8 free RAW samples (sky, sea, sunset, wet street, city) and will ask with names and sizes before downloading.

## Limits and risks

- Estimated shine can catch white walls or shirts. "Where" starts on sky only, and the brush corrects the rest.
- With the two-colour filters the sky matches well. Glare on leaves, which a real filter also tints, needs the measuring mode.
- Moving water or clouds blur the measured colour map, not the photo itself.
- If the sky finder misses its target, I report that with examples before the app part starts.

## Numbers found so far (starting values)

- Delay in nm, u and v from -0.5 to 0.5: CD case `938 + 799u - 14v - 535u² + 589uv + 224v²`; screen protector `420 + 1500((u+0.2)² + 1.1(v+0.62)²)`; sleeve 590 (blue) to 830 (teal-green). Polarised share 0.5-0.6 looks like the video. Different delay per colour was tested and brings nothing.
- Blue minus red, linear, valley photo: sky 0.15-0.18, hazy mountains 0.10, trees 0. Clouds overlap with sky at their edges, so splitting each pixel beats a hard threshold.
- Angles: strongest three eigenvectors of the frames, ellipse fit, then refinement: mean 0.05-0.2° off, worst 0.9° with 8 or more frames. Searching for the angles step by step was 6-14° off.
- Real clear skies reach about 80% polarisation at 90° from the sun ([Rayleigh sky model](https://en.wikipedia.org/wiki/Rayleigh_sky_model)). The five colour pairs are those shops list for Cokin P170 to P174; the third is called pink/orange or purple/orange. No published transmission curves found, so these colours are matched to the video by eye and by numbers.
