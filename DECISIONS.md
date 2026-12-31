# Decisions record

Every function in the engine and the app, what else was possible, and why this version was chosen. Updated 31 December 2026 (version 0.11: scanning, films edited from the list, DNG export). The engine was last compared on the S23 Ultra with 0.9, the app last tried there with a build of 0.8.

**How to read "proof".** No one can prove that a function is the best possible in an absolute sense. Each entry says which kind of support it has:

- **Measured**: tested against real alternatives. The numbers are here, the raw output is in `results/evidence/`.
- **Derived**: follows from mathematics, physics or a file-format rule.
- **Judgement**: a reasoned choice without a decisive test. These are the ones to question first.
- **Tested**: checked by a test that would fail if it were wrong, but not compared with alternatives.
- **Phone pending**: written and tested on the PC, not yet tried on the phone.

All phone timings from before 29 December, 11:00 were thrown away: a driver bug had left most of each picture uncalculated (`driver_tiles.txt`).

## 1. The choices that matter most

| Question | Choice | Alternatives and result | Proof |
|---|---|---|---|
| How to simulate billions of crystals | One random draw per film layer and pixel, with the mean from published film curves and the spread from Kodak's own granularity data | Visiting every crystal (AaronFilm: 57 s or more). One draw gives the same distribution to 0.7% at middle grey, 0.2% four stops down and 1.6% seven stops down | Measured, `onedraw.txt` |
| The default look | "Twilight 640T", a film matched to AaronFilm's standard film, because you prefer its look. White balance is automatic by default, as you asked; at 3200 K it matches AaronFilm | Our own first look differed from it by 17 units in the forest photo, this one by 1.3 (1 = just visible). Fitted on four photos; a photo left out of the fit is still matched to 1.2-2.7 | Measured, `match.txt` |
| How strong grain should be | 100 %, as measured on real 35 mm film: you chose it for version 0.8, over the 280 % used before. Twilight and Redscale keep AaronFilm's strength | Brightness grain seen at 1, 2, 4 and 8 pixels: ours 6.5 / 3.9 / 2.2 / 1.1, AaronFilm 6.6 / 3.9 / 2.1 / 1.1. Real Kodak 500T is about a third of that | Measured, `quality_score.md` |
| Rebuilding colour from the sensor mosaic | RCD | Bilinear, Malvar, Hamilton-Adams, simplified RCD. On three clean photos RCD scored 38.3 / 41.5 / 38.8 dB; the next best 38.3 / 41.0 / 38.0; the worst 37.0 / 36.7 / 32.0 | Measured, `demosaic.txt` |
| Sensor noise | 5x5 filter driven by the sensor's noise model, on 2x2 colour groups | None, 7x7, wavelets, non-local means (3 sizes). Gains 1.3-4.4 dB at ISO 1600-3200. Non-local means is up to 0.6 dB better on some photos but needs about 9 times the work, and is worse for colour noise | Measured, `denoise.txt` |
| Shape of the halation glow | Comes with each film. Twilight: fitted to AaronFilm, different per layer. The others: reflection pattern of a 130 um film base with the camera's pressure plate behind it | A gaussian, as most film filters use: even the best-fitting one puts 17% of the light in the wrong place for the real pattern | Measured, `halation.txt`, `match.txt` |
| Saved file | JPEG with full colour resolution, Display P3, quality 92 | Half colour resolution as AaronFilm uses: at the same file size it is 1.8-1.9 dB worse | Measured, `jpeg.txt` |
| Where to run | Everything per-pixel on the GPU, file packing on 5 CPU cores | A complete 12 MP photo takes 0.21-0.29 s on the S23 Ultra, about 200 times faster than AaronFilm's 57.3 s. The viewfinder reaches 24 to 30 pictures per second | Measured on the phone, `phone_speed.txt` |
| Tile sizes in shaders | Plain numbers, compiled for Vulkan 1.2 | Written the Vulkan 1.3 way or made adjustable, the S23 Ultra's driver ignores them and silently skips 7/8 of the picture | Measured, `driver_tiles.txt` |
| Sensor noise figures | For the lenses of both phones what we measured, for others what the file says; never more than the photo shows | Trusting the phone costs 0.5-0.9 dB with the S23 Ultra's main lens (it claims up to 20 times the real noise), and leaves up to twice the colour blotches with its tele lenses (it claims a third of it, and hardly any read noise) | Measured, `noise_tags.txt`, `phones.txt` |
| Long exposures | One long picture between normal ones, up to the 30 s each lens declares in Samsung's private entry | Setting the whole stream to the long time leaves up to 6 more long frames; stopping the stream first delays the viewfinder | Measured on all five lenses, `long_exposure.txt` |
| Low light | One photo from up to 12 short frames, put together as RAW before the film engine sees it | One frame, as before and as AaronFilm does it: with the S23 Ultra's main lens 1.7 to 4.1 times stronger colour blotches than now, with the S22's 2.6 to 6.7 times. Fewer, longer frames save hardly any noise, but people smear 2.5 times as far | Measured in simulation with each phone's real noise, `night.txt`; works on both phones, `phones.txt` |
| Any phone | One app. What a lens can do comes from the phone's own description. The first start finds out which of four ways of calculating is right on its graphics chip. For the S23 Ultra and the S22 the noise of every lens is built in as well | The S24 Ultra read textures wrong and showed nothing but pure colours; a fixed way that is right everywhere does not exist, and nobody can try every phone. So the phone checks itself, and a report can be shared | Both phones we have make the same pictures as the PC, `phones.txt`; the S24 Ultra's fault is recreated on the PC, `any_phone.txt`, **phone pending** |
| Filters after "Strange Filters" | Calculated from physics in front of the film, on light whose polarisation is estimated: bluer sky = more polarised | Painting colours over the finished picture would also tint clouds, twigs and buildings, and look the same on every film | Measured, `filter.txt`, `sky.txt` |
| 32-bit export | HDR: like the JPEG up to a stop above middle grey, white paper at 1.0, brighter light above | A plain 0-1 file would hold nothing the JPEG does not. Taking over earlier made bright tones up to 50 % brighter than the JPEG | Measured, `hdr.txt` |

## 2. GPU steps (`engine/shaders`)

| Function | What it does | Why this way | Proof |
|---|---|---|---|
| `pcg4d` | Reproducible random numbers from pixel position and seed | Passes evenness, neighbour and hidden-pattern tests. The common sine trick shows a pattern 48 times above average, where chance gives about 16 | Measured, `random.txt` |
| `toFilm` | Camera colour to light in the film layers: a 3x3 matrix, negatives cut off, then a small overlap between the layers | For our own films the matrix equals the full spectral calculation up to 80% saturation. For Twilight this order of work explained AaronFilm's colours best of five colour spaces and three other structures | Measured, `match.txt` |
| `raw`: `sampleAt` | Reads two 16-bit samples per 32-bit word | Packed input needs half the memory of widened input | Derived |
| `raw`: `gainAt` | Lens-shading correction through the texture unit | The hardware interpolates for free; same result as the exact version | Measured, `check_front.py` |
| `raw`: `repair`, `tintAt`; `film_tint`, `tint_rows`, `shading_at` | A clipped colour is continued in the proportions of the light right beside the burnt-out area, so a yellow lamp stays yellow up to white. A map holds that colour per 16 x 16 pixels; gaps are filled from ever larger surroundings. Groups of pixels on an edge hardly count (their two greens differ), and a colour with a tiny share never decides alone how bright the light was; without these two rules single spots turned orange | Up to version 0.3 the average of the other colours was used, which put pink and violet rings around lamps | Measured on seven photos and a smooth glow with known light, against five other ways including darktable's: brightness best, colour nearly best on photos (0.061 against 0.059 stops), five times better around lamps (0.018 against 0.089). 1.6 ms per viewfinder picture on the PC. `highlights.txt`, `bands.txt` |
| `ending`; `burnt` in `toFilm` | AaronFilm counts fully burnt-out light differently (green three times as much). Its pictures show no change up to 80 % of the sensor's limit and hold no data between there and 98 %, so the way in between is ours to choose: evenly in stops over the last stop | Version 0.3 did it within 2.5 % of brightness, which drew a hard edge around every lamp: the banding you saw. Twilight and Redscale otherwise leave highlights as recorded, which gives the pink and cyan skies | Measured, `bands.txt`: steepest change of colour 889 units per stop before, 116 now; distance from AaronFilm in burnt-out areas unchanged (2.5 to 3.3 units before, 2.8 to 3.3 now) |
| `raw`: `main` | Black level, white balance and noise filter in one pass | One pass instead of three avoids two round trips to memory. Noise below black stays until it is averaged, all the way to `expose`: everything is lifted by three times the read noise meanwhile, because the steps in between cut off negatives. Without that, blacks were blue: 32/19/109 instead of 19/20/24 for red, green and blue (white = 1000). Strength 0.6 of the theoretical value: 0.2-0.4 dB better than 1 at ISO 800-3200, while still weaker filtering leaves colour blotches that grain does not hide | Measured, `noise_tags.txt`, `phones.txt` |
| `cutExcess`, `cutOff` (`common.glsl`) | Phones with Exynos chips store 0 for everything below black. What is left of the noise makes dark places too bright, and white balance turns that purple: the veil in your S22 night photos. How much too bright a place is follows from its mean over 5 x 5 pixels and the noise. The exact formula is replaced by a short one that is right to 0.013 of the noise. The noise filter in front of it likes the many zeros and pulls everything down a little; that is made up for (`pull`) | A wider mean brought nothing | Derived, then measured, `check_black.py`: a black field 35/23/131 (red, green, blue, white = 1000) before, 17/17/17 now; a dark grey of 107 came out as 95/97/54 without `pull`, 109/106/109 with it |
| `TABLE2`, `TABLE3`, `TABLE_DATA` (`common.glsl`) | Read the small tables: lens shading, film curves, print colours, rainbow. As textures, or from ordinary memory with the interpolation written out | One text, two programs, so both ways cannot drift apart. The S24 Ultra needs the second | Measured, `any_phone.txt`: same pictures but for rounding, same speed on the PC |
| `raw`: `cool` | Removes hot pixels, only in exposures from 0.3 s | A hot pixel stands alone; light from a lens always reaches its neighbours too. Finds 92 % of them and spares every star. A tiny, distant, pure red lamp can lose its brightest point in up to 1 of 6 cases. A first, simpler rule would have cost up to 48 % of small stars | Measured, `hot_pixels.txt`, `check_hot.py` |
| `linear`: `at`, `main` | Replaces `raw` to `calm` for files that already hold full colour, such as Expert RAW | One step instead of forcing them through a colour mosaic. The same scene as mosaic and as full colour comes out 0.3 of 255 steps apart | Measured, `check_linear.py` |
| `green`: `mirror`, `at`, `sq`, `high`, `low`, `side`, `main` | Green channel by RCD | Matches the exact version to 0.00001. Shared memory holds the high-pass results so each is computed once | Measured. 36 ms on the phone, the slowest step; a half-precision or texture version is the next idea for more speed |
| `redblue`: `mirror`, `sq`, `high`, `main` | Missing colour at red and blue pixels | Same method and check. Full RCD beats the simplified version by 0.1-0.8 dB | Measured |
| `expose`: `mirror`, `colour`, `main` | Red and blue at green pixels; also notes how close a pixel is to being burnt out in every colour | Same check. 16-pixel tiles are faster than 32 (23.4 against 30.2 ms). The mark travels in the unused fourth value, so it costs no memory | Measured on the phone, `phone_speed.txt` |
| `calmwide`: `main`; `lit` | Evens out coarse colour blotches from the sensor, up to about 240 pixels wide. Four passes with growing reach; the far-reaching ones tolerate very little, so real colour stays. Where there is practically no light, colour fades out (`lit`), because what looks like colour there is error; a little further in merged photos | Up to 0.4 two passes, up to 50 pixels, and noise in the brightness passed for edges: in very dark photos it hardly worked. A filter on five picture sizes was as good only in extreme darkness | Measured on three photos at six kinds of light, `colour_blotches.txt`; tested, `check_calm.py` |
| `calmfind`: `G`, `main`; `calm`: `main` | Removes false colour where it flips from pixel to pixel beside fine detail, and since 0.6 every colour that differs from its surroundings by no more than the sensor's noise. Its brightness stays, as fine grey grain instead of green, blue and orange dots; all three colours together tell that brightness, each counting by how little noise it has. At high ISO the S22 smooths its RAW frames itself, so its colour noise is up to 1.5 times as strong over larger areas as pixel by pixel; the filter is told (`cam2exp[1].w`) | My own method. Against median filters and other window sizes: 73% less false colour in fine detail, and colour accuracy on real photos rises by 0.02-0.9 dB, never falls (`false_colour.txt`). Noise: in dark lamp light colour is 3.4 to 5.7 dB more accurate and coarse colour error a quarter smaller, in very dark photos half to two thirds smaller, daylight unchanged (`colour_blotches.txt`). Weights from theory were better than two others, thresholds two and five times higher cost fine colour | Measured, tested, `check_calm.py` |
| `glowdown` | Shrinks the light map 8 times before halation | 1/4 size is 3 times as accurate but costs 15 times the reads; 1/16 is 5 times worse | Measured, `halation.txt` |
| `glowrow`: `at`, `main`; `glow`: `column`, `main` | Applies the film's glow pattern, one per layer, up to 1.7 mm away | The round pattern is written as five products "across times down", which puts less than 0.5 % of the glow in the wrong place. Adding up all 2401 neighbours took 136 ms on the phone, this takes 2.4 at the same accuracy. For Twilight the area outside the frame is black, as in AaronFilm: errors at the border fell from 2.5 to 1.7 units | Measured, `phone_speed.txt`, `film_steps.txt` |
| `emulsion`: `haloAt` | Enlarges the glow linearly | My first version used smooth curves. The test showed linear is more accurate (0.13% against 0.19%) with a quarter of the reads | Measured, `halation.txt` |
| `emulsion`: `main` | Light spreading in the emulsion | A 9x9 blur split into two pairs of one-dimensional blurs: error below 0.8 %. 24 ms on the phone; 16x16 tiles beat four other shapes | Measured, `phone_speed.txt` |
| `inhibit` | Map of the developer inhibitor at 1/4 size | 1/4 is the most accurate size, better than 1/2: shrinking and enlarging spreads it by 17.5 um, close to the 20 um wanted | Measured, `film_steps.txt` |
| `print`: `inhibitor`, `place`, `row` | Position on the film curves | Tables read by the texture unit; density error 0.0026, one fourteenth of a pixel's grain | Measured, `film_steps.txt` |
| `print`: `normals` | Uniform to normal random numbers | Box-Muller: distribution error 0.09%, against 0.14% for a fitted inverse curve and 0.77% for summing four numbers | Measured, `random.txt` |
| `print`: `main` | Grain, dye clouds, two prints and rounding | Brightness grain is as fine as the dye clouds. Colour grain is spread over 3x3 pixels, or strong grain turns into coloured confetti: this brought colour grain from 1.7 times AaronFilm's to 1.1 times. The natural and the punchy print sit in one table, so the punch slider only blends two reads. For HDR files it also hands out the light each pixel got. Random rounding avoids banding | Measured, `grain_look.py`; dye cloud size is a **judgement** (3 um, 5 um in blue) |
| `raw` with HALF, `bin` | Quick versions of the photo at 1/2, 1/4 and 1/8 size for sliders, viewfinder and thumbnails; the film steps scale with them. From ISO 400 on half size gets the same colour filter as the finished photo, the smaller ones a simple one over 3 x 3 of their pixels; black is corrected at every size | They look like the finished photo seen from further away: 0.7-1.2 units of difference. A separate, simpler preview filter would be less exact and one more thing to keep in step. A viewfinder picture takes 12 ms on the phone | Measured, `preview.txt`, `phone_speed.txt`, `phones.txt` |
| `dct` | Colour transform, cosine transform, rounding | Direct matrix form. 8.6 ms on the phone, so a cleverer algorithm would save little | Measured |

## 3. Photo engine (`engine/host/film.h`)

| Function | Why this way | Proof |
|---|---|---|
| `mat3`, `vec3m`, `inv3` | Plain 3x3 formulas in double precision; used a few times per photo, so speed is irrelevant and accuracy is free | Derived |
| `lamp_kelvin` | Light source codes as the EXIF standard lists them | Derived |
| `kelvin_xyz` | Published formula; within 0.0012 of integrating the spectrum for indoor light | Measured, `kelvin.txt` |
| `film_colour` | Follows the DNG standard, plus a check for faulty calibration tags. The Pixel 6 Pro file misses every plausible light by 0.93 with its tags and 0.09 without. AaronFilm uses them and turns trees purple. Twilight reads the camera through its colour matrix only, because AaronFilm does; seven ways of reading it were compared. `mood` keeps part of the light's own colour and still removes green or pink tints | Measured, `code.txt`, `match.txt`; mood of 25% for our own films is a **judgement** |
| `film_meter` | Reinhard's key estimate from every 32nd pixel: within 0.012 stops of reading every pixel. A plain average would differ by 0.6-1.4 stops. Backs off by up to 0.6 stops when highlights exceed what the print can hold. With the meter off, the brightness hint in the file is followed, as the RAW standard asks | Sampling measured; the exposure rule itself is a **judgement** |
| `film_ring`, `film_pairs` | Averages the glow pattern over 8x8 pixels and splits it into its five strongest products by Jacobi rotations, the simplest method that finds eigenvectors of a small symmetric table exactly. Kept until film or picture size changes | Measured against NumPy's solver: same pictures |
| `film_see_noise`, `cmp_f` | Measures the sensor noise in the photo: the calmest tenth of small blocks at every brightness. Exact on an even photo (1.69e-4 against 1.75e-4), too high in detailed ones, so it only serves as an upper limit. Where a phone cuts off black, the dark places give the read noise directly, colour by colour: the S22's green is up to 15 % noisier than red and blue, and one number for all had left black areas green | Measured, `noise_tags.txt`; on seven S22 photos within 10 % of dark frames, `phones.txt` |
| `film_known` | Light and read noise of every lens of both phones, from equal frames of a still scene: the difference between two frames holds nothing but noise. Compared with believing the phone, one dark photo with the ultrawide and tele lenses has a fifth to half less colour blotches, single pixels 15 to 50 % less noise. The front lens of the S23 Ultra rests on one photo | Measured, `phones.txt`, `evidence_lens_noise.py` |
| `cut_mean`, `cut_spread`, `film_uncut`, `cut_excess`, `cut_off`, `cut_read` | Mean and spread of noise whose lower half is missing, and the way back. Two steps, because the noise itself depends on the true light. `cut_read` is only a guess for phones we have not measured | Derived; tested, `check_black.py` |
| `film_black`, `dark_order` | A phone that cuts off black also misses it a little, the S22's 3x lens by 0.13 times the noise, each colour differently. The darkest places of the photo show it: nothing is darker than black, and what is nearly black should have no colour. Picked by one half of the pixels and measured by the other, so chance does not count. The more light there is after all, the less is corrected, because then colour may be real: without that a dark scene with strong colours lost twice as much as it gained | Measured on 18 dark frames and your night photos, `phones.txt`; in simulation, `colour_blotches.txt`: red cast in dark places of a merged photo 17 before, 5 after |
| `film_noise` | What we measured for the lens, otherwise the file's figures, limited by what the photo shows | Measured, `noise_tags.txt`, `phones.txt` |
| `grain_layers` | Up to 1, real film. Beyond that red and green grow faster than blue until all three are equal, as in AaronFilm; black-and-white grows half as fast because one layer does not average out | Measured against AaronFilm; the path in between is a **judgement** |
| `film_front` | RAW steps on their own, so that switching highlight repair or the noise filter redoes only them | Derived |
| `stock_load` | One binary file read in one go; nothing to parse. Each film brings its own default settings, so the code has no special cases | Derived |
| `film_open`, `film_save_cache` | Shaders are compiled once and stored. The engine is ready in 30-50 ms on the phone. The store is written beside the old one and then put in its place: two engines may save at once, and an app can be closed at any moment. Two programs reading and writing it together had made one of them fail on the PC | Measured |
| `film_tile`, `film_verdict`, `stock_free` | The way of calculating: blocks of 32 or 16 pixels, tables as textures or not. The self-check's answer is remembered until the app or the system is updated | Tested, `checktest.c` |
| `film_step`, `vk_bind` | Steps are compiled once and re-pointed. An earlier version of mine would have run out of slots after about 60 photos | Derived |
| `up`, `GLOW_CELL`, `INHIB_CELL` | Round up a division; cell sizes that follow the picture size | Derived |
| `film_resize` | Buffers are reused between photos of one size. Three early buffers share memory with a later one, which saves 100 MB | Derived |
| `film_bind_stock` | Only the two steps that use the film change when you switch stocks | Derived |
| `film_go` | All steps in one submission. In an early test, 48 small pieces took 2.6 times as long, because the GPU slows down in the gaps; 12 larger pieces cost 6% | Measured on the phone, but before the driver bug was found; to be repeated |
| `film_params` | One block of numbers for all steps, so they cannot disagree | Derived |
| `film_load`, `film_use`, `film_develop` | Split so that edits skip the RAW steps, and so that a photo already in memory, such as a camera frame, takes the same path as a file | Derived |
| `film_free` | Gives all size-dependent memory back when the app goes to the background | Tested, `studiotest.c` |
| `film_exif` | Camera, time, exposure and place in the JPEG. Fixed places for the three lists instead of a general writer: nothing to go wrong | Tested, `check_linear.py` |
| `film_grey`, `from_half`, `to_light` | Brightness of the finished print for any amount of light: the shaders' sums for a single grey, on the processor | Tested, `hdrtest.c` |
| `film_hdr` | Where the HDR file leaves the print's curve. White paper at 1.0 is what HDR standards ask for; it fixes the point without a matter of taste | Measured, `hdr.txt` |
| `film_tiff` | 32-bit HDR TIFF: linear light, Display P3, upright, uncompressed, because every editor reads that. The JPEG's darker tones are met within 0.7 of 255 steps | Measured, `check_tiff.py`; also read by Windows' own decoder |

## 3b. Filters in front of the lens (`film/optics.py`, `shaders/survey.comp`, `shaders/filter.comp`, `host/polar.h`, `host/film.h`)

Inspired by Posy's video "Strange Filters". Plan: [PLAN_FILTERS.md](PLAN_FILTERS.md). Everything here is tested on the PC only so far.

| Function | Why this way | Proof |
|---|---|---|
| The step sits before the film | A filter on the lens changes the light before anything else happens. Glow, grain, JPEG and HDR TIFF follow by themselves, for every film. Without a filter the pictures are byte for byte the same as before | Measured, `filter.txt` |
| `optics.py`: `rainbow` | Behind a polariser, plastic leaves cos(2 pi delay / wavelength) of the polarised light. Averaged over what each film layer sees, so every film reacts in its own way. Explains the video's real sky colours to 5 of 255 steps; without the rainbow term the miss is 29 | Measured, `filter.txt` |
| `optics.py`: `seen`, `seen_by_matrix`, `matrix` | The layers' published sensitivities; for Twilight and No film the eye's curves mixed by their matrix. Both give back exactly the matrices the films already had | Measured: difference 0 |
| `optics.py`: `two_colour`, `bands` | One mean and one half difference per filter. Red/green is set after the video, the other four after their names, because no maker publishes curves | **Judgement** |
| One formula for all nine filters | Polariser and plastic turn together like a filter on a lens. Then every filter is "all light, plus or minus its polarised part, weighted by colour", and measured photos can use the same step | Derived |
| `filter.comp` | At most 0.31 of 255 steps from exact sums over the spectrum, all 16 films, all nine filters. Its own step with its own buffer, which exists only while a filter is on. Calculating it inside the film steps instead is to be compared on the phone | Measured, `check_filter.py`; speed **phone pending** |
| `survey.comp` | Average colour and darkest spot of every 16 x 16 pixels (32 x 32 in the viewfinder). That is all the processor needs to see | Derived |
| `polar_estimate` | Finds the sky: open towards the upper edge, one smooth colour, other patches only if they match it. At worst 95 % of the sky found and 0.26 % of the picture wrong; eight simpler ways each fail completely on at least one photo. The limits were set on the same 12 photos | Measured, `sky.txt`; fresh photos **pending** |
| `polar_fit`, `polar_basis`, `polar_sky_map`, `polar_solve` | A quadratic surface through the logarithm of the colour, fitted four times while whiter cells lose their say. A row of it needs three exponentials, the rest is multiplication | Derived |
| `polar_share` | Splits every pixel into sky light and cloud white, so twigs, clouds and roofs keep clean edges without a mask in full resolution. White is measured on the clouds of the photo | Measured: a lavender cloud became white; looked at in full size |
| `polar_blue`, `polar_step`, `polar_plastic`, `polar_body` | Blueness as the difference between blue and red divided by their sum, so exposure does not matter; a soft step; which filters are plastic and where their dial starts | Derived |
| `polar_groups`, `polar_flood`, `polar_reach` | Connected patches, spreading and widest or darkest spot nearby: the plain textbook versions, a few milliseconds each | Derived |
| `POLAR_SKY` 0.60 | Polarised share of a deep blue sky. Real skies reach 0.8 at best; 0.5 to 0.6 looked like the video. Falls to nothing for grey sky, as in reality | **Judgement** |
| `polar_plate`, `PLATE` | Delay patterns as quadratics: the CD case follows the video, the screen protector shows rings, the sleeve is nearly even. Cheap to turn, move and stretch exactly | CD case measured, the others **judgement** |
| `film_chain`, `film_filter`, `film_map`, `film_filter_params` | The map of polarised light is made once per photo and only when a filter is on. Crops, magnifier and microscope use the map of the whole photo. In the viewfinder it is made for every frame with cells twice as large, half of the last one stays so that nothing flickers. The processor never reads the graphics chip's memory while calculating: that had taken 900 ms instead of 11 | Measured; crop 0.3, magnifier 0.01 to 0.9, viewfinder 0.1 to 0.6 levels from the photo, `studiotest.c` |
| `film_brush` | What you paint overrules the map cell by cell; the pixels still decide the exact edge | Tested: the painted part changes, the rest by 0.02 levels |
| `film_measured`, `film_filtered` | A measured photo looks through the polariser it was taken with. That is undone first, even without a filter | Tested: 0.01 levels from the exact result |

### Measuring with a real polariser (`host/measure.h`)

| Function | Why this way | Proof |
|---|---|---|
| `measure_angles` | Nobody has to know the filter's angles: whatever the scene, the frames lie on an ellipse in the plane of their three strongest components, and their places on it are the angles. Searching for the angles step by step ended 6 to 14 degrees off; ellipse and refinement at most 0.5, even with 1 % wobble of the light | Measured, `measuring.txt` |
| `measure_ends` | If all polarised light has one direction, as on a shiny floor, only two components exist. Then the brightest and the darkest moment of the turn give the scale. Asks for both, so half a turn is needed | Measured, `measuring.txt` |
| `measure_add`, `measure_rows`, `measure_like` | Every frame is shrunk by 4, lined up with the first one at once and only kept if the filter has moved. The first version lined them up at the end; until then a shaking hand looked like a turning filter, and the progress ring filled by itself | Measured: a filter that is not turned is now recognised |
| `measure_detail` | A hand that turns a filter shakes the phone. So not simply the brightest frame becomes the photo, but the one with the most light times detail: a frame that is a third darker or a third softer needs half as much more of the other. Detail is the difference between neighbouring pixels in both directions, from two rows in sixteen, about a millisecond | Measured with frames smeared at random, `measuring.txt`: the photo is blurred by 0.3 to 2.2 pixels, the brightest frame alone would have been by 1.2 to 9.9 |
| `measure_plane`, `measure_align`, `measure_at` | Lines up edges, not brightness, because the filter changes brightness. Coarse search, then Gauss-Newton for shift and turn at three sizes. 60 pixels of shake cost no accuracy | Measured, `measuring.txt` |
| `measure_map`, `measure_solve` | Least squares per cell and colour; frames in which something moved lose their say in two rounds. Burnt-out or restless cells rather get no effect than a wrong one. One frame stays the photo; it gets its own angle even if the filter stood still when it was taken | Measured: finished picture 0.49 to 1.35 of 255 steps from the one made with the true polarisation |
| `measure_eigen`, `measure_solve_n`, `measure_left`, `measure_gap`, `measure_new`, `measure_free` | Textbook: Jacobi rotations, elimination with pivots, Gram-Schmidt. All memory for the photo is taken at the start, so a full phone is noticed before anyone turns a filter | Derived |
| `measure_store`, `measure_load` | One plain file next to the photo, checked against the photo's size when read. 6 MB; packing it would save 3 and cost time at every opening | Tested with 40 damaged files |
| Polariser and shader: nearest four cells, weighted by how alike their colour is | A plain blend mixes sky with roof along edges | **Judgement**, looked at in full size |

## 3c. Many frames for one photo (`engine/host/merge.h`)

At night one frame of 1/30 s holds so little light that noise drowns everything. The app takes several, moves each into place and adds them up. The result is a RAW photo again, so film, grain, editing and export work as always. All numbers are from a simulation with the S23 Ultra's measured noise, a shaking hand and somebody walking by (`tests/night_sim.py`), raw output in `night.txt` and `merging.txt`; `tests/evidence_align.py` repeats every comparison.

| Function | Why this way | Proof |
|---|---|---|
| `merge_new`, `merge_add`, `merge_free` | Every frame is worked in as it comes and then forgotten; only sums are kept, so 16 frames need no more memory than 2. All working memory is asked for in one piece before the first frame (90 MB for 12 MP), so nothing can run out halfway | Derived |
| `merge_small`, `merge_even`, `merge_pyramid` | Movement is searched on brightness reduced to 4, 8, 16 and 32 pixels, on a scale where noise is 1 everywhere: bright and dark edges then count by how certain they are | Derived |
| `merge_soften`, `merge_across`, `merge_down`, `merge_line` | Light smoothing before comparing. Reading between two cells blurs a hard edge, reading right on one does not, and that passed for movement. Places are found to 0.10 instead of 0.22 pixels; in front of a house with equal windows 6 of 7 frames were lost without it | Measured, `merging.txt`. Reading both frames symmetrically instead was worse (0.53), extra weight for edges changed nothing |
| `merge_fit`, `merge_gap`, `m4`, `m4all` | One routine for all comparisons, four numbers at a time. Things that differ much count little, so people do not pull the picture along | Measured: with it, a frame takes 44 instead of 92 ms on the PC |
| `merge_matrix`, `merge_go`, `merge_turn`, `merge_solve`, `merge_settle` | A hand turns the camera, and the stabiliser of both phones shifts the lens against it, which holds only the middle of the picture still. Three angles and two shifts describe both. Without the shifts places were up to 4.6 instead of 0.7 pixels off at strong movement, and 4 of 7 frames were lost. Worked out in blocks of 16 cells, which move as one | Measured: same quality as cell by cell, to 2 % |
| `merge_find_turn` | Two starts, the hand's last position and a search for jerks; the search must fit clearly better. The search alone put 6 of 7 frames several windows off in front of a house with equal windows; the last position alone lost 3 of 7 violently shaken frames. Together they lost none | Measured, `merging.txt`; tested, `check_align.py` |
| `merge_flow` | A small shift per 64 x 64 pixels for near things and for the sensor being read row by row. Without it places are 3 times as far off. Held back where noise hides the truth; four times weaker or stronger holding back changes nothing | Measured, `merging.txt` |
| `merge_track`, `merge_weigh`, `merge_judge` | A tile counts only if it differs by no more than noise and a fifth of a pixel explain, over 8 and over 32 pixels. So nobody becomes a ghost, and lamps keep their edges. Without it somebody walking by leaves errors 5 to 6 times as large | Measured, `merging.txt`: four times looser or stricter limits are each worse somewhere |
| `merge_rows`, `merge_read` | Read off a smooth curve through 4 x 4 pixels of the same colour (Catmull-Rom). Averaging two neighbours blurs edges (error 1.05 instead of 0.82), taking the nearest shifts them (1.13). No colour is guessed at this point | Measured against both, `merging.txt` |
| `merge_dark` | Read noise colour by colour for taking off what cut-off black adds | Derived, see `film_see_noise` |
| `merge_detail` | A blurred frame counts less, and the app lets the sharpest of the first three lead (`sharpestFirst`) | Derived |
| `merge_cool`, `merge_hot`, `merge_ring`, `merge_sigma`, `merge_again` | Single pixels that are always too bright would leave trails of coloured dots, because the hand moves and they do not. One frame is enough where they stand alone (the rule for long exposures); in busy places other frames decide: a light moves with the scene, a faulty pixel does not. It has to be seen twice more, because two bright leaves can meet on one pixel by chance | Measured with 400 such pixels, `check_hot_merge.py`: 84 % left a clear dot, with the first rule 13 %, with both 3 %. Lamps stay as they are |
| `merge_share`, `merge_pull` | The work is cut into 20 parts for 5 threads, and whoever is done takes the next. The phones' cores differ in speed; with fixed shares all would wait for the slowest | Derived; same result to the bit |
| `merge_end`, `merge_write`, `merge_finish` | Where frames were left out because something moved, a pixel is averaged with those around it that differ by no more than noise. That takes 6-14 % of the noise away there and leaves edges as they are. Frames of a phone that cuts off black are corrected here, and the result gets room below black | Measured, `merging.txt`, `check_black.py`; averaging around a blurred value instead made the error at edges 2.6 times as large |
| 12 frames at most | 20 would have 5-14 % less noise in dark scenes, for 0.8 s more of holding still. 16 can be chosen by hand | Measured |

## 4. GPU access (`engine/host/vk.h`)

| Function | Why this way | Proof |
|---|---|---|
| `fail`, `trap` | An app must never just vanish: errors jump back to the caller with a message, and the engine keeps working afterwards | Tested, `studiotest.c` |
| `vk_memtype` | All three kinds of memory gave the same GPU speed (10.0 ms for 200 MB), so files are written straight into GPU-visible memory without an extra copy | Measured on the phone |
| `vk_open` | Low priority, and a separate compute queue where one exists, so the screen stays smooth. Works from Vulkan 1.1 on, because no more is promised for the S22; older drivers get the shaders in an older form | Tested: a whole photo identical byte for byte (`FILM_VULKAN=1`) |
| `vk_small` | Asks the chip whether it can take blocks of 32 x 32 pixels; if not, 16 x 16 are used | Derived |
| `vk_buffer`, `vk_free`, `vk_free_img`, `vk_sync` | One allocation per buffer. There are fewer than 15, so a pooling allocator would add risk for no gain | Derived |
| `vk_table16`, `vk_table` | Tables as half-precision textures, because the hardware interpolates them, or as plain memory where a phone needs that | Tested, `any_phone.txt` |
| `vk_kind`, MEM_CONSTANT | Settings and glow weights are bound as constants, which phones keep in registers: all steps 162 instead of 195 ms, printing twice as fast | Measured, `time_constants.py` |
| `vk_pass`, `vk_dispatch`, `vk_barrier`, `vk_cmd`, `vk_begin`, `vk_run` | The minimum Vulkan needs. A full barrier between steps is correct here because every step reads the one before | Derived |
| `to_half` | Rounds to nearest, which halves the error of cutting off | Derived |
| `read_file`, `now_ms` | Whole file at once: 16-20 ms for 25 MB on the phone, a tenth of a photo's time | Measured |

## 4b. The app's bridge (`engine/host/studio.h`)

| Function | Why this way | Proof |
|---|---|---|
| `studio_frame`, `studio_shading` | The viewfinder runs the real engine on RAW frames, so what you see is what you get: identical to the same photo opened from its file | Measured, `preview.txt`: difference 0 |
| `studio_show` | Copies the picture and, in the same pass, counts the histogram and draws focus peaking and the overexposure warning. Peaking compares detail with the sensor's own noise, measured on the RAW before film grain is added | Tested; the peaking threshold is a **judgement** |
| `studio_open`, `studio_film`, `studio_load`, `studio_pixels` | Films load once, photos at any size, only the visible part is copied | Tested, `studiotest.c` |
| `studio_window`, `studio_aspect` | Crops for formats and the focus magnifier without copying the photo; lens shading and grain size stay those of the whole picture | Tested: 0.33 levels from the middle of the full picture |
| `studio_asks` | How many stops automatic exposure adds. In one place with a test, because the app once applied the grey level twice and made every live picture 2.5 stops too bright | Tested, `studiotest.c` |
| `studio_noise` | Merging must know the noise, or it takes ordinary noise for movement. It is read from the first frame itself, limited by what we measured for the lens. For the S23 Ultra's 3x lens that brings 8 to 10 of 12 frames instead of 6 to 9 | Measured, `night.txt`, `phones.txt` |
| `studio_light` | Mean light of a frame, noise cancels out. By it the app notices when a phone states a wrong ISO | Tested on the S23 Ultra: 0.04 stops off, where believing the phone was 2.3 stops off |
| `studio_check`, `studio_compare`, `studio_scene`, `studio_error`, `studio_way` | Drivers make mistakes without saying so: the S23 Ultra's once left out most of the picture, the S24 Ultra's reads textures wrong. So the app first develops a small calculated scene in three ways, with a lens shading map since 0.7, and compares it with the PC's result. Four ways of calculating are tried, the first that is right stays; on chips we have not seen working with textures the ways without them come first; if none is, the one with the smallest error is used and the app says so. Up to 2 % of the areas may differ, because in the finest stripes a rounding error turns the direction of a line; a broken step is wrong nearly everywhere | Tested, `checktest.c`: also with a step broken on purpose and with textures read wrong on purpose; right on both our phones |
| `studio_about` | Graphics chip, driver, limits and the way in use, for the phone report | Derived |
| `studio_probe` | The share of crystals that develops around a point, for the microscope. Calculates only as far as the glow reaches: 25 ms on the PC instead of a whole photo | Tested: two overlapping looks agree to 0.0003 |

## 5. RAW reader (`engine/host/dng.h`)

| Function | Why this way | Proof |
|---|---|---|
| `t16`, `t32`, `tval`, `tag_at`, `tag_find`, `tag_nums`, `tag_num` | Every read is checked against the file size. 9,600 damaged files in eight formats: none crashed it. The first round found a division by zero, now closed | Measured, `damaged_files.txt` |
| `bfill`, `ljpeg` | Reads each code with one table lookup, with a slow path for the rare long codes. Exact on 84 test files that cover all 7 predictors, 10-16 bits and maximum-length codes | Measured, `lossless_raw.txt` |
| `tile_worker` | Tiles on 5 cores: 32 ms against 137 ms on one | Measured on the PC |
| Large files in `dng_parse` | Files over 16.8 MP are made four times smaller while loading, because graphics chips promise only 128 MB per buffer. In a mosaic four pixels of one colour are added up, so nothing is rounded away. JPEG XL is refused with a clear message until we have a real Expert RAW file to test with | Tested, `check_linear.py`, `check_large.py` |
| `read_opcodes` | Lens-shading maps as the DNG standard defines them | Derived |
| `dng_finer`, `tput` | Merged photos have finer steps than the sensor, but Android writes the sensor's limits into the file. Black level, white level and noise are corrected afterwards, in place; if a file is built differently than expected, it is left alone and gets the sensor's steps | Tested with a file the S23 Ultra wrote, `finertest.c`: pictures equal; phone |
| `dng_cut`, `dng_ours` | Black at 0 in a file with sensor steps means that everything below is missing; levels sixteen times as fine as those of both phones mean that our app merged it | Derived; both S22 and S10 files are recognised |
| `dng_parse`, `dng_free` | Own reader instead of a library such as LibRaw: about 150 lines, only what phones write, no licence or size cost | Judgement |

## 6. JPEG saver (`engine/host/jpeg.h`)

| Function | Why this way | Proof |
|---|---|---|
| `jpeg_quant` | The scaling every JPEG tool uses, so quality numbers mean the usual thing | Derived |
| `huff_build` | Codes fitted to each photo: 7-8% smaller files than the standard tables | Measured, `jpeg.txt` |
| `jpeg_count_row` | Learns from every 32nd row: no larger than learning from all of them, and 19% faster | Measured, `jpeg_sampling.txt` |
| `jcat`, `jmask`, `jpeg_code_row` | Finds non-zero values 16 at a time. The whole JPEG step takes 31-38 ms on the phone | Measured |
| `jpeg_worker`, `jpeg_parallel` | Each row of blocks ends with a restart marker, so rows can be packed on different cores: 263 ms on one core, 59 ms on five | Measured on the PC |
| `jpeg_encode` | Against libjpeg-turbo with fitted codes: 0.03-0.18 dB more accurate, slightly smaller, 8-9 times faster on 8 cores | Measured, `jpeg.txt` |

## 7. Film builder (`engine/film`, runs only on the PC)

| Function | Why this way | Proof |
|---|---|---|
| `cmf`, `planck`, `profile`, `fill` | Published formulas and Spektrafilm's film data | Derived |
| `smooth_reflectance_basis`, `bounded_reflectance` | The smoothest spectrum that has the right colour. It leads to a single matrix | Measured |
| `ndtr`, `nnls`, `least_squares` | Small own versions, so no extra package is needed | Derived |
| `fresnel_unpolarised`, `halation_psf` | Optics of light reflected inside the film base | Derived |
| `curves`, `curves_total` | The published curves, corrected so that neutral greys stay as published after colour coupling | Derived |
| `grain_curves` | Looked up by density, as Kodak's datasheet instructs | Derived |
| `fit_scatter`, `scatter_kernel`, `split_scatter` | Fitted to Kodak's sharpness curve: within about 3% up to 60 lines/mm | Measured |
| `encode`, `soft_gamut`, `icc_display_p3` | Standard Display P3; colours outside it lose saturation gradually instead of clipping | Derived |
| `for_screen` | Cinema prints are made for a dark room. The CIECAM02 surround constants adapt them to normal light, and the print's own black becomes the screen's black | Derived; default contrast of 0.9 is a **judgement** |
| `punch.py`: `greys`, `curves`, `tones`, `look` | The punchy print. Three curves place each film's own grey scale on one target with deep blacks; 35% of its own contrast and tint survives. Greys got cleaner (tint 5.6 to 3.4) and shadow colour 30-60% richer. A plain contrast boost was tried first and only crushed the blacks | Measured, `punch_table.py`; the target curve is a **judgement** |
| `punch.py`: `hue_error`, `print_of`, `lab`, `unlab`, `pchip`, `lin` | Moves hues 65% of the way to real ones, judged by the nearest reference colours. Skin was 13-20 degrees too yellow and is now about 10 off, level with AaronFilm. Correcting by hue alone, or hue and brightness, left it at 17 | Measured, `patches.py` |
| `twilight.py`: `film`, `tone`, `bare`, `table`, `scatter`, `cloud_kernels`, `after_clouds`, `srgb_to_p3` | Turns the fit into a film file. `bare` sharpens the curves beforehand so that adding grain does not shift the tones: error below 1 level of 255 | Measured, `check_twilight.py`: engine within 0.2-0.8 units of the exact calculation |
| `twilight.py`: `redscale`, `mix` | AaronFilm's Redscale turned out to be its Twilight film with other exposures: one of Twilight's curves against another, shifted by 0.8 stops, explains the whole way of grey things from black to yellow within 4 of 255 steps, and nothing else had to be assumed. So: red layer nearly all the light, green 0.8 stops less, blue next to nothing, grain 1.4 times as strong. That the red layer also sees blue and some green light from behind (`BEHIND`) follows from the film's structure, not from a measurement; it keeps blue skies golden instead of green | Greys measured from three pictures you made with AaronFilm (`redscale_palette.py`), engine within 2.8 of 255 steps (`check_redscale.py`). **Coloured things are a judgement** until AaronFilm has developed our test photos |
| `printer`, `build`, `look` | Prints the negative on real print film or paper. A 33x33x33 table is within 0.14 dE on ordinary colours, 99% below 0.47 | Measured, `tables.txt` |
| `params`, `curve_table`, `gain_table`, `cloud_weights` | Python twins of the engine's own numbers, used to check it. 256 curve entries are 800 times finer than the grain | Measured, `tables.txt` |
| `scan_shift` | Print +1 brightens as much as one more stop of light would, on every film, so the two cancel out exactly. The first version followed the darkroom (more light on paper = darker) and turned the slider around for 13 films | Tested on six films |
| `write_plain` | The photo without film, for comparing | Hue error 3 degrees in the middle |
| `lab2xyz`, `show` | Colour conversion and picture sheets | Derived |
| `make`, `write`, `write_twilight`, `save` | The five films set aside and "No film", in the older file format. All others are made by `library.py` and `maker_film` | See 7b |
| `extract.py` | Reads Kodak's curves from the vector drawing in the datasheet, not from a picture | Derived |
| `reference.py` (all functions) | Slow, exact version of the whole chain; it defines what the phone version must match | Derived |

## 7b. Films made of physical properties (`engine/host/maker.h`, `engine/film/maker.py`)

Since version 0.8 every film in the list comes from a recipe: what its layers see, how their crystals and dyes behave, and the paper it is printed on. You decided that films should rest on physics alone, without corrections afterwards, and that you want to make your own with more than three layers. Sources and numbers: `film_physics.txt`.

| Choice or function | Why this way | Proof |
|---|---|---|
| Punch comes from the paper | The slider mixes a soft and a hard paper that both exist. You chose hard paper over soft films, and normal paper for Pro 400H, C200 and Mono, which hard paper makes harsh. The factor 1.2 used at first turned out to be Kodak's Ultra Endura (1.18) | Data sheets, `film_physics.txt` |
| `physical.py`: `target`, `Film`, `curves`, `tables`, `see`, `seen`, `spread`, `colours`, `fit` | Twilight and Redscale have to look like AaronFilm's, Night 500T like it did in 0.7. Their curves are solved from the grey scale instead of fitted, because makers mix crystals until the curve is right; that alone brought the distance from 5.3 to about 2 units. The average over the grain is what counts: strong grain lifts blacks by up to 3 units. Smoothed where the print hardly depends on a density | Measured; three ways compared |
| Redscale is Gold 200 loaded back to front | Portra 400 and 500T fit worse (1.3 and 4.2 against 1.2 before glow was counted). It is also what people really use | Measured |
| `measured.py`, `films.py`, `library.py`, `papers.json` | One place says what each film is, one file holds everything measured. The phone gets that file (270 KB) and can calculate every film itself | `check_measured.py`: grain 0.1 %, sharpness 0.04 |
| `library_of`, `maker_film`, `made_layers`, `made_print`, `made_group`, `look_slices`, `look_run`, `bytes_add` | The calculation in C, the same on PC and phone, so a copy of a built-in film is exactly that film. About 60 ms on the phone, so the picture follows the ring. Alternative: sending recipes to a PC or a server, which would end the app's independence | `check_recipes.py`: 95 % within 0.3 to 1.7 of 255 steps of the exact version |
| `planck`, `bell`, `wave`, `even`, `evenf`, `uneven`, `pick`, `maker_half`, `maker_encode` | Light of a colour temperature, a band of colour, reading tables, half precision | Derived |
| `print_look`, `print_show`, `print_screen`, `paper_light`, `solve3`, `grey_off` | The print: light of the enlarger through all dyes onto the paper. Its filters are solved so that middle grey is neutral, or given by the recipe | `check_recipes.py` |
| `maker_blur`, `maker_halo`, `halo_once`, `glow_total` | Scatter as two products across and down. The halo follows from the thickness of the film base and repeated reflection; a bell curve would need three numbers more and explain nothing | Compared with AaronFilm's halos: 6 % |
| `made_nodes`, `nodes_fit` | With four to six layers a table over all densities would have a billion entries, so the chip adds up the light through the dyes. Five wavelengths per paper layer, chosen for each film, instead of 60: 382 instead of 651 ms per photo on the S23 Ultra | Measured on the phone |
| `stock_recipe`, `stock_group`, `film_second`, `film_printn`, `film_more`, `film_greyn` | Layers 4 to 6 pass through the same steps as a second group and reuse most of the memory. Writing every step for six layers would have made all other films slower | Phone: same pictures as the PC |
| `printn.comp`: `inhibitor`, `rowA`, `rowB`, `normals`, `onCurve`, `place`, `clump`, `onPaper` | The print for four to six layers; only the paper in use is calculated | Phone; part of the self-check |
| Small pictures make up for lost grain (`gone` in params.glsl, `lost` in film.h) | Averaging takes the grain away, and with it the grain's effect on brightness and colour. The viewfinder and the editor therefore show the mean of four prints whose densities lie as far apart as the missing grain. Without it Twilight's viewfinder was 1.6 to 2.4 units off the finished photo, with it 0.7 to 1.3 | Measured, `check_preview.py` |
| Grain without exaggeration | Films from a recipe have their measured grain, every layer its own. Twilight and Redscale keep the strength of AaronFilm's, 2.9 and 4.3 times 35 mm film. The slider goes up to 400 % | Data sheets; you chose it over the bolder grain of version 0.7, `grain_choice.png` |
| **Angels 500T and Angels Mono**, after "Fallen Angels": Fujicolor F-500 of 1991, developed longer, printed on Fujifilm's cinema print film | You asked for it. The film stock is not confirmed; the F-series is what camera people name for Christopher Doyle, and this was its 500 ISO film in 1995. Built from Fujifilm's own data sheets. What cannot be known, the filter in the printer and the darkness of the print, is matched to 59 frames: one filter for all scenes, no correction afterwards | [angels.txt](results/evidence/angels.txt), `evidence_angels.py` |
| `angels_base`, `neon`, `films.json` (`profile`) | On a neutral print this film makes neon light blue-cyan, not green. So the print is made for neon light, and since the app balances every picture, the film takes neon light (CIE F2) as its neutral. The filter is stored as an offset from a neutral print, so brightness and other papers still work; with fixed values the Brightness ring did nothing | `evidence_angels.py`: neon rooms within 8 units of the frames, all but the brightest |
| `paper_middle`, `LAMP_MID` | Twilight, Redscale and Night 500T bring filters with fixed values, so the Brightness ring did nothing to copies of them. Now the filters move by as much as the paper's middle grey does. The three films themselves could have been stored as offsets instead, but then Punch would have changed them | Half, normal and double brightness tried on all three; built-in films byte for byte the same; `LogicTest` |
| **Velvia 100, Provia 100F**: `slide`, `slide_grain`, kinds 3 and 4 of `LibPaper` | You asked for them. Slides are looked at without paper. Counting silver instead of dye keeps every layer property, all shaders and the film creator as they are; any film can be shown as a slide, and a slide film printed on paper, as in cross processing | [slides.txt](results/evidence/slides.txt), `check_recipes.py` |
| `Parcel`: `wrap`, `open`, `safe`, `holds`; `shareFilm`, `addFilm`, `film` | A film travels as text, and a shared file holds the same text, so there is one way in. Packed it is 1 to 3 thousand characters. What arrives was made by somebody else: length limited, parts must exist, every number is brought into the engine's range, and the engine must have made the film before it appears in the list | `LogicTest`: all built-in films come through unchanged, damaged ones are refused with words |
| `Films.sorted`, `choice`, `aside`; `Settings.hidden`, `order`, `renamed`; `FilmsScreen` | One list for showing, hiding and arranging, in the order of the camera. The film in use is never hidden from its own photo. A film you change keeps its place | Tested, dragging included |
| `Wheel`, `Pick`, `Section`, `layerSections`, `filmSections`, `printSections`, `Setting`, `Step`, `ShareKeys` | You asked for a smaller preview and wheels for named choices. All settings of a part stand below each other with their own ring, so nothing has to be selected first; plus and minus for single steps | Tested; screens looked at |
| "Pro" panel in the camera | You wanted ISO, shutter, EV, focus and white balance only. The rest opens over the picture, all at once instead of in a long row. Its key counts what is switched on, so nothing works unseen | Tested |
| Photo list keeps its place (`LazyGridState` in MainActivity) | The state lives above the screens. From the camera the list starts at the newest photo | Tested |
| **Scan**: `scanner`, `scan_of`, `scan_balance` (maker.py); `made_scan`, `scan_at`, `print_black`, `is_slide` (maker.h, kind 5); `Look.asScan`, `start`; `Recipe.scanned`; `Cabinet.stock`, `scannable`, `tinted`, `scanName` | You asked for a look that does not crush the photo. The scanner takes the place of the paper, so no shader changed; the phone makes the scanned film from the recipe when first needed instead of carrying a second file for each. A finished table for every film would have added 6 MB | [scan.txt](results/evidence/scan.txt): seven faults of the plan found and corrected; `check_scan.py`, `evidence_scan.py`, `LogicTest` |
| Pencil in the Films menu (`Lab.film`) | You asked for it. The newest photo shows the changes and keeps its own look | Tested |
| `originals`, `write`, `copy` (`Darkroom`) | You asked to save photos as DNG. The original is copied byte for byte; a developed DNG would only be a TIFF by another name | Tested; writing into the gallery **phone pending** |
| `tinted` (`film_colour`), switch "Green tint" | Other films lose the green of neon tubes to white balance. These two keep as much of it as "Mood" lets through of the light's colour | `LogicTest`; other films' files are byte for byte the same |
| Portra 160, 400, 800, Gold 200, Ektar 100 set aside | Your decision: too much alike. Their files stay, and photos taken with them look exactly as before | Tested: same bytes as version 0.7 |
| `Recipe`: `of`, `with`, `holding`, `holds`, `plus`, `minus`, `numbers`, `json`, `slots`, `faster`, `notch`; `Parts` | A film as a list of numbers that never changes in place, so undoing and comparing are trivial. Stored with the names of its parts, because their order may change with an update. A new layer takes over half the dye of the one it is copied from, so adding it changes little at first | Tested |
| `Cabinet`: `open`, `read`, `film`, `look`, `recipe`, `number`, `draft`, `save`, `remove`, `store`, `ensure`, `tidy`, `renew`; `makeFilm` | Every saved state is a film with a number calculated from its content. Photos name exactly that state, so changing or deleting a film never changes a photo. The alternative, one entry that is overwritten, would silently change old photos | Tested; phone |
| `Films`: `real`, `rebuilt`, `mine`, `stored`; `Look.of`, `MADE`, `read` | Photos from before 0.8 move to the films' new settings where you had not chosen others. Pictures already saved count as made with the older film, so saving again never replaces them | Tested |
| `FilmMaker`, `Lab`: `mark`, `turn`, `set`, `undo`, `run`, `attempt`, `save`, `close`; `Knob`, `Pick`, `Chip`, `even`, `percent`, `signed`, `layerKnobs`, `layerPicks`, `printPicks`, `lamp`, `paper`, `peak`, `spectral` | Your own photo on top; since 0.10 smaller, with all settings of a part below (see `Wheel`). Every property of the engine is there; crystals change grain and speed together, as in real film. Hold the photo to see the film before | Tested; phone |
| `films` (`KamcigApp`) | Which films are still needed: by photos, finished pictures, presets, the camera | Tested |

## 8. The app (`android/`)

Kotlin and Jetpack Compose, Camera2, the C engine through a thin bridge. "Tested" here means the tests that run on the PC (`app/src/test`), which also draw every screen; "phone" means seen working on the S23 Ultra.

### Bridge and engine access

| Function | Why this way | Proof |
|---|---|---|
| `filmjni.c`: `look_of`, `throw_`, `to_fd`, `lock`, `name` | Only translation between Kotlin and C. Everything that can be tested without a phone lives in `studio.h` instead | Phone |
| `Native`: `open`, `about`, `load`, `text`, `develop`, `save`, `tiff`, `pixels`, `probe`, `lens`, `frame`, `release`, `saveCache`, `sky`, `brush`, `video`, `measureNew`, `measureAdd`, `measureSolve`, `measurePhoto`, `measureFree`, `nightNew`, `nightState`, `nightHold`, `nightDrop`, `nightSharp`, `nightAdd`, `nightLight`, `nightFinish`, `nightFree`, `finer`, `check` | One call per task instead of many small ones, because every crossing between the languages costs time | Phone; `tiff` and `probe` **phone pending**. The night functions also run on the PC with a pretended Android around them, `check_bridge.py` |
| `Engine`: `use`, `first`, `about`, `info`, `picture`, `save`, `tiff`, `probe`, `camera`, `rest`, `folder`, `paint`, `film`, `verdict`, `Info`, `Picture` | Two engines, each on its own thread: developing a queue never makes sliders or viewfinder wait. After a failure the next call starts a fresh engine. Shaders are unpacked again only when the app was updated | Phone |
| Processor instructions | Plain ARMv8, which every 64-bit phone has. Up to 0.6.1 newer ones were allowed, but the compiler had used them nowhere. SVE is switched off by Samsung, and using it crashes | Counted in the finished library |
| `Report`: `text`, `cameras`, `sizes`, `explain` | What a phone we do not have is like, as text to share. Nothing about the owner or the photos | Tested on the PC for the words; **phone pending** |

### Films, looks and photos

| Function | Why this way | Proof |
|---|---|---|
| `Look`: `array`, `on`, `json`, `of`; `Format`; `Film`, `Films` | Everything that shapes a photo in one unchanging value: comparing, undoing and copying become trivial. Another film brings its own character, your decisions about the photo stay | Tested; the films' settings are compared with the film files |
| `Filter`, `Where`; `Look.behind`, `bare` | A filter sits in front of the lens, so it stays when the film changes. Another filter starts at its own settings. A copied look leaves the painting behind, because that belongs to one photo | Tested; the list is compared with the engine's |
| `Brush`: `stroke`, `of`, `keep`, `drop`, `find`, `store`, `close` | 256 cells along the photo, kept as numbered states: undo is then nothing but the look before. Only the last state is stored, next to the original | Tested |
| `replace` | Puts a finished file in place of another in one step, on every system | Tested |
| `Clip`: `at`, `write`, `drain`; `Darkroom.film`; `studio_video`, `video_rows`, `video_tables` | Five seconds, 24 pictures each with fresh grain, ends where it began. The phone's own H.264 encoder, because every app can play that. Colours within 0.9 of 255 steps of the exact conversion. Off until switched on in Settings, as you decided | Motion and colours tested; the encoder **phone pending** |
| `Look.pull` | "Pulled" film as AaronFilm offers it: more light and an equally darker print. Kept as its own number, so it can be switched off again | Tested |
| `Photo`, `Stage`; `meter` | The photo remembers what the camera's meter found. The exposure slider then shows only what you chose, and other films use the same metering | Tested |
| `Print`; `Photo.saved`, `edited`, `replaced`, `printed`; `prints` | Every look has a picture of its own in the gallery. Up to 0.6.1 saving a photo with a second film replaced the first picture, which you reported as a fault. Saving the very same look again renews its picture instead of piling up copies; replacing the last one is in the menu | Tested: two films, small changes, going back, entries of older versions |
| `Library`: `read`, `change`, `add`, `draft`, `remove`, `original`, `thumb`, `fileName` | One DNG and one small text file per photo instead of a database: a damaged entry never takes others with it, and renaming a finished file survives a crash at any moment | Tested |
| `Darkroom`: `develop`, `withdraw`, `pause`, `go`, `save`, `put`, `export`, `import`, `thumb`, `album`, `fileName`, `when0`, `describe`, `shutter` | One photo at a time, because the graphics chip is the bottleneck anyway. A file shows up in the gallery only when it is complete. Originals are never touched | Phone for saving and thumbnails; tested for names and labels; `export` **phone pending** |
| `DarkroomService`: `start`, `note`, `onStartCommand`, `onTimeout` | Android stops work in the background unless a service with a notification asks for it. Started only for more than one photo | **Phone pending** |
| `Settings`: `kept`, `flag`, `number` | Every setting is one line and is stored the moment it changes | Tested |
| `KamcigApp`: `onTrimMemory`, `thumbs` | Gives the engines' memory back when you leave the app | Phone |

### Camera

| Function | Why this way | Proof |
|---|---|---|
| `CameraBox`: `start`, `stop`, `end`, `open`, `session`, `shut`, `attempt` | RAW is the only picture stream: the viewfinder is the real film engine and a photo is simply its next frame, so there is no delay and no surprise | Phone: 30 pictures per second on all lenses |
| `shy`, `side` | The ultrawide and front lens measure white balance and lens shading only while a normal preview runs. They get a tiny one nobody looks at. Added only where the first frames prove it necessary, so it adapts to other phones | Phone |
| `order`, `run`, `set`, `aim`, `area`, `preview` | One place that turns the photographer's wishes into a camera order. Long times are shown with a short time and higher ISO, or the viewfinder would crawl | Phone for the automatic mode; rings and focus by hand **phone pending** |
| `Pairing`: `picture`, `record`, `clear`, `match`; `arrived`, `record` | Pictures and their records arrive in either order; they are matched by their time stamp. A picture that arrives after its camera was closed is dropped; one of those ended the app on the S22 | Phone; tested |
| `Newest`: `offer`, `next`, `clear`, `idle` | While the engine works on one preview picture, the newest frame waits and older ones are given back, so the viewfinder never lags behind. Skipping everything that comes meanwhile, as before, halves the pace as soon as a picture takes longer than the 33 ms between two | Measured on the S23 Ultra: 14.9 pictures per second before, 24 to 29 now, `phones.txt`; tested |
| `show`, `frame`, `neutral` | One viewfinder picture with histogram and aids. Missing white balance data falls back to typical values instead of a black picture | Phone |
| `wish`, `asked`, `follow`, `missing` | Exposure on the film. Phones record RAW about 1.2 stops dark to protect highlights; most films make up for it, Twilight takes the light as it comes, like AaronFilm. Automatic lifting of one frame ends at 3 stops, beyond that there is only noise | Measured on four files; the 1.2 stops are the average of few scenes, a **judgement** |
| `plan`, `flashes`, `Plan` | How many frames, how long, at which ISO. Every frame lasts a whole number of a lamp's flashes (100 a second, 120 where the phone notices 60 Hz mains): otherwise brightness swings by up to 8 %, merging takes that for movement, and 2 to 3 times as much noise stays. Counts the light the scene needs in all, so it does not matter how the phone's own meter splits it. Frames are as short as 12 of them allow, never longer than a hand holds still; ISO stays where the sensor really amplifies. Daylight stays one frame | Tested for both phones; against fewer, longer frames: `night.txt` |
| `deepest` | How far a photo may be brightened by itself: 3 stops for one frame, half a stop more for every doubling of frames, so it never gets noisier than before. Three of your ten night photos wanted more than the 3 stops of version 0.4, the skyline 1.8 stops more | Measured on your photos, `night.txt` |
| `Lens.real`, `cut`; `vague`, `glow`, `compare`, `forget` | The ISO a RAW frame really has. The S23 Ultra states up to 31364 where it is 6475, and never goes beyond 400 with ultrawide and tele lenses. Beyond what a sensor amplifies, the light of the first frame is compared with the viewfinder's, unless both are too dark to tell | Measured, `phones.txt`: 2.3 stops too bright before, 0.04 off now |
| `gather`, `Merged`, `Gathering`, `room` | Frames are copied and wait in memory while the camera goes on, so you hold still only as long as the exposure takes. If memory is short, fewer wait; with almost none a single frame is taken | Phone, both: 12 frames of 1/10 s are merged 1.5 s (S23 Ultra) and 2.0 s (S22) after the press |
| `sharpestFirst` | One frame decides what everything looks like. The first is often the least sharp, because pressing the shutter shakes the phone: in a recorded series it lay 4 pixels away from all others | Tested: whatever comes, nothing is lost or used twice |
| `store`, `write`, `brighter`, `finest`, `BELOW` | Merged and single photos are saved by the same code. A darker frame is made up for in brightness. Sixteen times finer steps than the sensor's, or as many as fit into the file, with room for noise below black where the phone leaves none | Steps tested for sensors of 10 to 16 bits; phone (S23 Ultra). A merged S22 photo with the new black: **phone pending** |
| `measure`, `Measuring`, `exposed`, `orientation` | Exposure, white balance and focus stay as they are. Frames go to `measure.h` one by one while the viewfinder keeps running; only frames with exactly the same exposure count, by the sensor's own record. How the phone is held is noted when the photo is taken, not when the calculation ends | **Phone pending** |
| `darker`, `hint` | Half a stop darker while measuring, so that the sky cannot burn out when the filter opens up. ISO goes down first and the time stays, because lamps flicker and the phone picks times that fit them. What you set by hand stays | Tested for lamp light, sunlight and hand-set values |
| `Handover`: `offer`, `next`, `drop`; `Shot` | The camera has seven frames. Each must be given back exactly once, even if you stop at the very moment one arrives; and the camera must not close while one is still being read. Lost frames are now reported instead of nothing happening | Tested: 1500 waits that end at random, every frame closed once |
| `exact`, `stubborn`, `shift` | Long exposures as one picture between normal ones. The sensor's own record is checked; a phone that shortens the time is switched to the slower way by itself | Phone, `long_exposure.txt`; stopping early **phone pending** |
| `shoot`, `flash`, `keep`, `realtime` | Single, burst, bracket and flash photos through one door. A photo is written with everything the camera knows; frames are handed back only after that | Phone for single photos; the rest **phone pending** |
| `Lens`: `grasp`, `reach`, `still`, `realIso`, `rates`, `steady`, `pace` | What the night mode has to know about a lens, all from the phone's own description: how much light it catches, how fast it shows a tremble, up to which ISO it really amplifies, how slow the viewfinder may get. The viewfinder goes down to 15 pictures per second in the dark; until 0.4 it kept 30, which ended every exposure at 1/30 s. 10 would be brighter still but jerky, and night photos set their own time | Tested; checked against published data of both phones |
| `Lens`: `longest`, `all`, `label`, `ints`, `matrices`, `fitting`, `corrected` | Reads each lens' real limit from Samsung's private entry instead of guessing. The same lens listed twice, or as a crop, appears once | Phone |
| `Scales`: `iso`, `time`, `focus`, `metres` | Third stops as on real cameras. Focus moves in finer steps far away, where a small turn matters most | Tested |
| `View`: `window`, `sensor`, `screen` | Maps fingers to the sensor for every orientation, crop and mirror | Tested in 40 combinations |

### Microscope

| Function | Why this way | Proof |
|---|---|---|
| `Emulsion.of`; `late` | Three kinds of crystals as in Kodak's films, sizes from the recipe. Most of the smallest are left out, or nobody could look through | Patent [1] in `film_physics.txt`; tested |
| `Cell.of`, `below` | Crystals of a place are made from its coordinates, so they are always the same when you come back, and nothing has to be stored. Large ones develop first | Tested: as many develop as the engine says, within 1 % |
| `Probe`: `share`, `covers` | What develops comes from the engine for exactly this photo and look, not from the finished picture | Tested |
| `Bench`: `set`, `dye`, `plate`, `cloud`, `bar`, `turned`; `Sight`, `Seen`, `Side` | At most 9,000 crystals as triangles, sorted by depth on the processor. Drawing them with the phone's own 2D functions avoids a second graphics engine | Tested; speed **phone pending** |
| `Microscope`, `Stage`, `pixels`, `Guide`, `spot` | Zoomed out it shows the photo's own pixels, so you always know where you are | Drawn and looked at on the PC; **phone pending** |

### Screens

| Function | Why this way | Proof |
|---|---|---|
| `MainActivity`: `take`, `import`, `share`, `awake`, `askForNotifications`, `onKeyDown` | One window and a line of text for the place you are in, instead of a navigation library for four screens | Phone |
| `CameraScreen`: `fire`, `caught`, `load`, `pick`; `Finder`, `Histogram`, `Running`, `Names`, `Latest`, `Shutter`, `Tag`, `roll`, `warm`, `room`, `locate` | Five main values on one row, the rest in the Pro panel since 0.10, one ring to turn them. The gallery key opens the photo list. The level reads the gravity sensor, which ignores hand shake | Phone: opens, switches lenses, takes and saves photos; the single controls **phone pending** |
| `Desk`: `mark`, `turn`, `set`, `undo`, `run`, `store`, `keep`, `close` | The picture follows the slider; steps the engine cannot keep up with are skipped. Edits are stored half a second after the last change | Phone |
| `Editor`, `Dial`, `percent`, `Menu`, `FilmStrip`, `Viewer` | Half-size picture while you edit, real pixels as soon as you zoom in. All films at once under the photo, with your exposure | Phone; zoom and menu **phone pending** |
| `Tab`, `Strip`, `dialsOf`, `Desk.paint`; `Viewer`: `onSlide`, `onPaint` | Film and filter share one strip and one row of dials, so nothing new has to be learnt. One finger moves the pattern or paints, two fingers still zoom | Drawn and tested on the PC; touch **phone pending** |
| `Hold`, key "Frames" | A ring that fills while frames are gathered. The key shows how many the next photo will take, and lets you choose 1, 4, 8 or 16 | Drawn on the PC |
| `Guide`, `Turning`, `Names` | Three steps before measuring, a ring that fills while you turn, and a hint when nothing happens | Drawn on the PC |
| `Photos`, `Frame`, `Badge`, `choose`, `flip` | A grid with the state of each photo; several can be saved, shared, exported or given a look in one go | Phone |
| `SettingsScreen`, `Head` | Plain list; every switch says what it does | Drawn on the PC |
| `Kit.kt`: `Ink`, `Type`, `Text`, `IconKey`, `MainKey`, `SideKey`, `ValueKey`, `Ring`, `SwitchRow`, `Bar`, `Notice` | Own small set of controls, so that camera and editor feel alike and nothing foreign has to be bent into shape. The ring ticks at every notch, a double tap goes back | Phone |
| `Trial` | Only in the test version: takes photos with given times, ISO values, lenses and numbers of frames through the app's own camera code, and removes them again | Phone |

## 9. Judgement calls to question first

| Choice | Why it is uncertain |
|---|---|
| Halation of films with a layer against it: 1 to 3 % red | Makers publish nothing. Without that layer 47 % come back (Twilight, measured); Night 500T has 9 %, as in version 0.7 |
| Near-black in Twilight | Lifted by up to one level of 255, so that shadows keep at least the detail AaronFilm shows |
| Pressure plate reflects 90% | Chosen so that halos fade smoothly; real plates vary |
| Dye clouds of 3 um | The larger of the two published sizes, clusters of 15 um across. Single clouds of 6.5 um are smaller than a pixel |
| How Fujifilm's grain divides among its layers | One value is published for all; the division follows Kodak's 250D. How strongly Pro 400H's fourth layer acts is an estimate too |
| Crystals of Mono | Tri-X is an older kind of emulsion; its crystal size is calculated from its speed as for the others. Its grain, curve and sensitivity are published |
| Kodak's sharpness labels | The datasheet marks red as sharpest and blue as softest. Light meets the blue layer first and the red layer last, and following the labels gave lamps a blue rim, so I treat the two labels as swapped |
| "Inverse" | AaronFilm's version is a paid feature and was not measured, so ours is our own design: 500T whose layers for red and blue have changed places |
| Night photos: ISO 125 counts as clean, 1/10 s as the longest time a hand holds still with a stabiliser | Reasonable figures, not measured on your phones. "Frames" in the camera overrides the first |
| Automatic exposure | Chosen for how it looked on three photos. In the camera it assumes that phones expose RAW 1.2 stops dark |
| Colours of the microscope | Real silver is black and real dyes are cyan, magenta and yellow. The positive view shows them as the light they stand for |

## 10. Test tools (`engine/tests`, `android/tests`)

These are not part of the app. Each one exists to answer a question that a simpler test could not.

| File | Purpose and main choice |
|---|---|
| `chart.py`, `dng.py` | A synthetic RAW with known content that both apps can open, so quality is measured and not argued |
| `measure.py`, `colour.py`, `score.py` | Grain is expressed as exposure uncertainty, so an app's contrast or colour style cannot win or lose points |
| `demosaic_test.py`, `denoise_test.py`, `falsecolour_test.py` | Real photos shrunk so that the true colour of every pixel is known |
| `match_data.py`, `fit_match.py`, `match.py`, `align.py` | Recover the film behind AaronFilm's colours from RAW and JPEG pairs. Every idea had to help on a photo left out of the fit; a free colour table, curves before the mix and extra colour terms failed that test and were dropped |
| `check_twilight.py`, `compare_look.py`, `forest_regions.py`, `patches.py`, `grain_look.py`, `grain_spectrum.py`, `halo_profile.py`, `punch_table.py` | How close the engine is to the fit and to AaronFilm: areas, named spots, colour patches, grain at four sizes, glow by distance, all films in one table |
| `look.py`, `triple.py`, `rim.py`, `compare_images.py` | Magnified and side-by-side views. They found the colour blotches, the dark halo gap and the blue rim; blank renders are refused |
| `check_*.py` | Compare GPU results with the exact version, and decoders with known data |
| `glow_scene.py`, `check_bands.py`, `smooth_areas.py` | A scene without any edge, from deep shadow to far beyond what the sensor can record: every contour in the picture is a fault, and its strength is a number. The older ramp ended where the sensor clips, so it missed the edges around lamps. `smooth_areas.py` makes bands in real photos visible |
| `check_filter.py`, `evidence_filter.py`, `evidence_sky.py`, `sky_eval.py`, `sky_outlines.py`, `host/skytest.c`, `side_by_side.py` | Filters: exactness, the video's colours, the sky finder against hand-drawn outlines and simpler ways, picture sheets |
| `night_sim.py`, `evidence_night.py`, `evidence_align.py`, `check_align.py`, `check_hot_merge.py`, `night_sheet.py`, `host/mergetest.c` | Night photos: real photos made dark, a shaking hand, a stabiliser, blur, flickering lamps, faulty pixels, somebody walking, and the noise of either phone. The truth is known, so every change shows in numbers |
| `check_bridge.py`, `host/bridgetest.c`, `pretend/` | The app's night functions on the PC, with a pretended Android around them |
| `check_black.py`, `raw16.py` | Black fields and dim greys as each phone records them: no colour, no veil, at every size and merged. Reads the RAW files our app wrote |
| `evidence_lens_noise.py` | What it brings to know a lens' real noise |
| `host/checktest.c`, `host/finertest.c` | The self-check, also with an old driver, small blocks and a broken step; and files with finer steps |
| `all.sh` | Every engine check that needs no phone, in two lanes: graphics chip and processor. A check that prints nothing counts as failed: two older ones had been called without photos and said "ok" to nothing. All of them have limits now | 
| `host/measuretest.c`, `check_measure.sh` | Measuring mode: real photos with known polarisation behind a filter that a shaking hand turns unevenly. One case at a time, because four at once overheated this PC |
| `evidence_*.py` | Table sizes, halation, random numbers, highlights, threads, hot pixels, noise figures and filter strength |
| `check_phone.sh`, `check_phone_steps.py`, `host/gpucheck.c` | Does the phone make the same pictures as the PC? The most important test of all: speed tests alone had missed that most of each picture was empty |
| `check_hot.py`, `check_linear.py`, `check_tiff.py`, `host/hdrtest.c` | Hot pixels, full-colour files, HDR TIFF and its tone curves |
| `time_all.py`, `time_glow.py`, `time_constants.py`, `phone.sh` | Speed on the phone. Variants run alternately or in one go, because the phone's clock speed changes by a factor of 2.3 |
| `android/tests/phone.py`, `shutter.py`, `trial.py`, `night.py` | Operate the app on the phone by the names of its buttons, test shutter times, take test photos and night photos with every lens. They remove only what they took, by name, and do not start while somebody is using the phone |
| `gpu.py`, `chain.py`, `render.py`, `tone_compare.py` | Run any part of the chain on the PC or the phone |
| `host/vkrun.c`, `filmcli.c`, `dngdump.c`, `jpegtest.c`, `dngfuzz.c`, `studiotest.c` | Small programs around the same engine code the app uses |

Files in `archive/m1` belong to the first proof of concept. They are replaced and not part of the engine.
