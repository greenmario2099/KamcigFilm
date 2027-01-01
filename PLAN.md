# Plan: a private film simulator for Android phones, built to beat AaronFilm

Updated 31 December 2026. Meant for any phone that gives apps RAW pictures; built and measured on a Galaxy S23 Ultra and a Galaxy S22 (Exynos).

## 1. Where it stands

**The app exists and runs on the S23 Ultra.** The viewfinder shows the film live on all five lenses, photos are developed and saved by themselves, and every edit is live. Version 0.9 is installed there; 0.10 to 0.11.1 are finished on the PC and have not run on a phone yet. Version 0.11 can scan the negative instead of printing it. Version 0.10 adds slide films, film sharing and a new film creator. Version 0.9 adds two films after "Fallen Angels". Version 0.8 makes every film from physical properties and lets you make your own. Version 0.7 made the app fit for other phones: a Galaxy S24 Ultra had shown only pure colours. The repair is proven on the PC with the fault recreated, not yet on that phone ([evidence](results/evidence/any_phone.txt)).

| Your requirement | Result | Status |
|---|---|---|
| Quality at least as good as AaronFilm, ideally clearly better | Same look (1.3 units apart in the forest photo, 1 = just visible) with finer detail: at least as good on 5 of 5 detail measures. Our own films also have truer colour: 8 of 9 measures | Met on the test chart and three photos with version 0.6.1 or earlier; not scored again since the films were rebuilt in 0.8 |
| At least 50 times faster | A complete photo takes 0.21-0.29 s on the S23 Ultra, AaronFilm at best 57.3 s: about 200 times faster | Met, measured on the phone with whole pictures |
| Every function proven and documented | [DECISIONS.md](DECISIONS.md) | Done for engine and app; nine entries still need the phone |
| All AaronFilm features, Pro included, plus useful extras | [FEATURES.md](FEATURES.md) | All built except reminders; about half seen working on the phone |
| Full manual mode, long exposures | Real 30 s on every lens | Long exposures proven; the rings still to be tried by hand |

Pictures: [comparison page](results/compare/index.html) with sliders, close-ups and the 15 films of version 0.7. Newer films: [Angels](results/angels.jpg), [slides](results/slides.jpg). Numbers: [quality score](results/quality_score.md) and [AaronFilm baseline](results/aaronfilm_baseline.md).

## 2. The two gates

Every milestone must pass both before the next one starts. Grain is no longer scored: you prefer AaronFilm's strength, so ours copies it.

- **Quality gate:** `python engine/tests/score.py` compares our developed test chart with AaronFilm's, measure by measure. We may not lose any measure that a real photo can show.
- **Speed gate:** a complete 12 MP photo, from RAW file to saved JPEG, in **under 0.5 s** on the S23 Ultra. It passes with 0.21-0.29 s. The S22 limit is set once AaronFilm has been timed there.

The one lost measure of our own films is false colour from detail finer than a pixel, which no picture can show correctly.

## 3. How it works

1. **Clean the RAW:** black level, lens shading, clipped highlights, sensor noise.
2. **Rebuild colour** from the sensor mosaic and remove false colour.
3. **Expose the film:** camera colour becomes light in the three film layers. It spreads in the emulsion and returns from the film base as halation.
4. **Develop:** published film curves set the dye, colour couplers link the layers, and Kodak's measured granularity sets the grain.
5. **Print and save:** the negative is printed on real print film or paper, scanned if you choose so, or looked at directly if it is a slide, and saved as a full-colour, wide-gamut JPEG.

It is fast because the dye in a pixel is the sum of hundreds of crystals or more, so one random draw per layer describes it as well as simulating each crystal. The grain microscope makes individual crystals only where you look.

## 4. Your phones

| | S23 Ultra, SM-S918B | S22 Exynos, SM-S901B |
|---|---|---|
| System | Android 17 | Android 16 |
| GPU | Adreno 740, everything needed is there | Xclipse 920, Vulkan 1.3, everything needed is there. The engine also works from Vulkan 1.1 on, with large or small blocks |
| RAW | 12 MP main and ultrawide, 10 MP on both telephotos, all 10-bit, black at 64 | 12 MP main and ultrawide, 10 MP telephoto and front, all 10-bit. **Stores 0 for everything below black**, which the app makes up for |
| Main lens | f/1.7, 6.3 mm, sensor 9.8 x 7.3 mm, ISO amplified up to 3200, stabiliser | f/1.8, 5.4 mm, sensor 8.2 x 6.1 mm, ISO amplified up to 640, stabiliser: catches 1.6 times less light, so night photos take longer frames |
| Other lenses | Really amplified only up to ISO 400; RAW frames never hold more, whatever the phone states | Up to ISO 640, front 800 |
| 50 MP RAW for apps | Not offered, but listed in Samsung's own entries; on the [roadmap](#5b-roadmap) | The same |
| Graphics driver | Ignores [tile sizes written the modern way](results/evidence/driver_tiles.txt); our shaders avoid that. Same pictures as on the PC | Same pictures as on the PC |
| Noise figures in RAW files | Main lens up to 20 times too high, tele lenses three times too low, read noise missing. [Measured for every lens](results/evidence/phones.txt) and built in | Light noise right, read noise missing. Measured for the back lenses and built in |
| Longest exposure | Tells other apps 0.15 s, really does [30 s on all five lenses](results/evidence/long_exposure.txt) | Tells other apps 0.1 s, 30 s in Samsung's own entry |
| Free storage | About 21 GB; an original takes 25 MB, a finished photo about 10 MB | Unknown |

## 5. Milestones

| | Build | Done when | Status |
|---|---|---|---|
| **M0 Baseline** | Read both phones, time AaronFilm | Both columns above are filled in | S23 Ultra done, S22 to do |
| **M1 Engine proof** | Grain on the phone's GPU | Accurate and fast enough | Done on the S23 Ultra |
| **M2 One great photo** | RAW file to finished JPEG | Both gates pass | Done |
| **M3 Usable app** | Camera with live film preview and full manual mode, light table, queue, import, export | 20 photos in a row work | Runs on the S23 Ultra; 20 in a row still to do |
| **M4 All features** | Everything in FEATURES.md: edits, microscope, TIFF and DNG export, presets, batch | Every row is ticked | Built except reminders and packed originals; to be tried on the phone |
| **M5 Hardening** | Heat, background work, crash recovery, both GPUs | 200 photos without a crash on each phone | |

## 5b. Roadmap

Wanted, but not started.

| What | What is known | First step |
|---|---|---|
| **Bright lights in night photos.** Your requirement of 1 January 2027: the words on a lit LED sign must be readable | All frames of a night photo are exposed alike, so a bright sign is burnt out in every one and merging cannot help. In one S22 photo (1/10 s, ISO 200) two thirds of the sign sat at the sensor's limit; brightening by 7 then put it 5 stops above middle grey. Only red kept a trace of the letters, just below the limit. From the colour of the light around it, green should be about 2 stops over in the letters and more beside them, so the short frames probably need 3 to 5 stops less light | In `plan` and `gather` (CameraBox.kt) take some frames shorter, and let merge.h use them where the others are burnt out. Test on a real LED sign. Separately: a "Highlights" control for photos that exist already |
| **50 MP RAW** on the S23 Ultra, and on other phones that offer it. Shelved by you on 30 December 2026 | Samsung tells other apps only of 12 MP. Its own entries list a stream of 8160 x 6120 for the main lens; it had also hidden the 30 s shutter there, and that worked. Whether another app may open it is untested. The engine develops up to 16.8 MP at once, larger files are made four times smaller | Try to open the stream with the S23 Ultra connected. If it works: develop in pieces so that all 50 MP reach the picture, and look at whether the RAW is a real Bayer mosaic or groups of 2 x 2 pixels |
| Try the current version on a real S24 Ultra | The fault is recreated only on the PC | Install it, then share the phone report from Settings |
| Portra 160, 400, 800, Gold 200 and Ektar 100 again | Set aside on 30 December 2026, because they looked too much alike | Make them from recipes with real differences: their own curves, grain and dyes on Portra Endura, and see whether they are far enough apart |
| **Digital camera section** with looks of brands such as Hasselblad and Sony. Your plan for a later version | Neither SOLBE nor spektrafilm helps here. Such a look is how a brand turns sensor data into colour and contrast; it has to be measured from photos that exist both as RAW and as the camera's own JPEG | Choose the first cameras and look for such pairs |
| **Famous lens looks.** Your plan for a later version | SOLBE traces light through lens shapes from patents; the method can be used, not its code (GPL). Dark corners, tint, haze and soft corners need no distances; background blur needs an estimated distance map (Depth Anything 3 Small may be used, Apple's Depth Pro 2 is for research only) | Start with what needs no distances |
| Mist filters (Black Pro-Mist, CineBloom, Glimmerglass) | Proposed, not chosen. A rough preview looked good; strengths have no published source yet | Find measured values |
| Slide films with more than three layers | Strong colours are 13 of 255 off ([evidence](results/evidence/slides.txt)) | Give that path a table made for slides |
| A way for phones that give apps no RAW | They can only import DNG files now | Decide whether finished camera pictures are good enough as a source |

## 6. Technology

Kotlin and Jetpack Compose for the screens, Camera2 for direct control of RAW and manual settings, and the C and Vulkan engine that exists now. The app needs Android 10 or newer, 64 bits and Vulkan 1.1, and is installed over USB or from the APK file.

## 7. Risks

| Risk | Response |
|---|---|
| The engine behaves differently on the S22's GPU | It did on the S23 Ultra: a driver bug left most of the picture empty. `check_phone.sh` compares whole pictures with the PC's and must pass before anything else |
| S22 gives apps no RAW, or only on one lens | M0 answers this; import works either way |
| A phone we do not have calculates wrong, as the S24 Ultra did | The app checks itself at the first start, tries four ways of calculating, and says so if none is right. Settings shares a report |
| The look was matched on three photos and a chart | A photo left out of the fit is still matched to 1.2-2.7 units; you judge it on your own photos in M3 |
| Storage runs out | Packed originals, a warning, and an option to delete originals |

## 8. Rules we keep

- No decompiling of AaronFilm, and our own name, icons and artwork.
- Film data from Spektrafilm is CC BY-SA, which is fine while the app stays with you. Sharing the app would need another look at this. The code of Spektrafilm and SOLBE is GPL: ideas may be used, code not copied.
- On your phones: only our own app and temporary test files, which are removed again.

## 9. Commands

| To do this | Run |
|---|---|
| Build everything | `engine/build.sh` |
| Rebuild the films | `python engine/film/library.py`, then in `engine`: `build/makefilm.exe assets/library.bin assets/stocks` |
| Rebuild the five set-aside films and "No film" | `python engine/film/build_assets.py` |
| Score quality against AaronFilm | `python engine/tests/score.py results/compare/full/chart_ours.jpg results/compare/full/chart_night500.jpg testdata/aaronfilm/chart.jpg` |
| Compare the phone's pictures with the PC's | `engine/tests/check_phone.sh` |
| Time complete photos on a connected phone | `engine/phone.sh` |
| Build and test the app | `android/build.sh` |
| Test shutter times on the phone | `python android/tests/shutter.py "1x,3x" 1,10,30 50` |
