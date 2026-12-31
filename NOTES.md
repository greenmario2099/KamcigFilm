# Working notes (for whoever continues this)

**State, 31 December 2026: 0.11** (versionCode 12), tag v0.11. New: scanning (`kind` 5 in maker.h; results/evidence/scan.txt), films changed from the Films menu, originals saved as DNG. On the PC: 88 app tests, 37 engine checks, no lint errors. Not tried on a phone yet. A scanned film has a file "own-s<id>" that the phone makes itself; the engine has room for 23 letters.

**0.10** (versionCode 11), sent to the user as an APK, tag v0.10. **New in it:** the gallery key opens the list, which keeps its place; film creator with wheels (`Wheel`) and all settings of a part in one list; Pro panel; films hidden, ordered (FilmsScreen) and shared (Parcel.kt); slide films (results/evidence/slides.txt). On the PC: 83 app tests, all engine checks, no lint errors. Not tried on a phone yet, the engine neither. Users' wish for later: a digital camera section with looks of brands (Hasselblad, Sony) and of famous lenses; nothing started.

**State of 0.9, 30 December 2026** (versionCode 10). On the PC everything passed: 73 app tests, 36 engine checks, no lint errors. The engine is proven on the S23 Ultra (21 of 21 pictures, the two new films included). 0.9 is installed on the S23 Ultra, but the app has not been opened or tried there yet, because the user was using the phone. Still to be seen on a phone: the two new films in the viewfinder, viewfinder speed with a four-layer film, the film creator of the final build. Never run on: S24 Ultra. The S22 has only run builds before 0.6.1.

**New in 0.9:** Angels 500T and Angels Mono, after the film "Fallen Angels" (results/evidence/angels.txt has sources, estimates and what was matched to frames).
- `data/films.json` holds Fujicolor F-500, read from Fujifilm's data sheet; `neon` in film/films.py makes neon light the film's neutral and sets the print's filter; `tinted` in film.h keeps the green of neon light (switch "Green tint" in the film creator, bit 2 of `At.PLAIN`).
- The print's filters are stored as an offset from a neutral print (`R_LAMP_SET` = 2). Twilight, Redscale and Night 500T have fixed values (1); there the Brightness ring of the film creator did nothing in 0.8. It now notes in `R_LAMP_MID` which brightness the filters were made for, and maker.h moves them along.
- Never commit frames of the film. If the user finds the films too dark: `DARK` in films.py.

**New in 0.8:** films made of physical properties, and a film creator.
- **Where a film comes from:** `film/films.py` says what each film is, `film/physical.py` solves Twilight, Redscale and Night 500T (results in physical.json, `physical.py fit <film>` goes on from there), `film/library.py` writes assets/library.bin, `build/makefilm.exe assets/library.bin assets/stocks` makes the film files (14 now). After a change of any of these: library.py, makefilm, `checktest assets write`, `tests/all.sh reference`. `film/maker.py` is the exact model, `host/maker.h` the same in C, also used by the app.
- Film files are version 7 for these, 6 for the five set aside and "No film" (still made by build_assets.py; must stay byte-identical).
- **Four to six layers** run as a second group (`film_second`, `Params` par2) and end in printn.comp. The phone was 7 times slower than expected there: always measure new shader work on the phone.
- **App:** Recipe.kt (`At` = places in the list of numbers, must match the enums in maker.h and `numbers` in library.py; `Cabinet` = the user's films in files/films), ui/Maker.kt. Film ids "own-..." are calculated from the content. "night500@7" marks a finished picture made with the film of version 0.7.
- **The user's decisions:** no post-processing; punch from hard paper; normal paper for Pro 400H, C200, Mono; Portra, Gold and Ektar set aside; every setting researched (film_physics.txt has sources and remaining estimates). Grain starts at 100 %, as on real 35 mm film (chosen over the 280 % of version 0.7); Twilight and Redscale keep AaronFilm's.
- Comparison sheets must let through a quarter of the light's colour (`samples.photo(film=...)`), or tungsten films look too warm.

**New in 0.7**, after the user sent a screenshot from a Galaxy S24 Ultra ("shows artifacts"), reported that a second look overwrote the first picture, and said that the app is meant for any phone:
- **S24 Ultra:** its graphics chip reads textures wrong. Evidence and simulation in results/evidence/any_phone.txt. Every shader with tables exists twice, with textures and with ordinary memory (names ending in t, `TABLE2`/`TABLE3` in common.glsl). `studio_check` tries four ways and keeps the first that is right (files/engine/verdict: 32, 16, 132, 132-116; +100 = without textures). Textures come first only on chips where they were seen to work (`proven` in vk.h). **Not proven on a real S24 Ultra**: ask for a screenshot and the phone report (Settings).
- Test switches on the PC: `FILM_FAULT=texture` (textures are read wrong), `FILM_UNKNOWN=1` (a phone we do not know), `FILM_VULKAN=1` (older driver).
- **Every look its own picture:** `Photo.prints`; only the very same look replaces its picture. Files are called Film_<number>_<film>.jpg.
- **Any phone:** Android 10 and up, plain ARMv8, `Report.kt`, RAW size chosen by `fitting`, lens shading not applied twice.
- **50 MP RAW is shelved** at the user's wish and on the roadmap in PLAN.md. A control that made saved pictures smaller was written and taken out again: the user does not want it.

**State of 0.6.1.** 0.6.1 (versionCode 7) is installed on the S23 Ultra as the release build and went to the user in the chat for the S22 (release/KamcigFilm-0.6.1.apk). 0.6 went out half an hour earlier; 0.6.1 only adds the smoother preview (`Newest.kt`). The final engine is proven on the S23 Ultra: 13 pictures equal to the PC's, night photos with all four lenses, "Graphics check passed". **On the S22 it has not run yet**: earlier builds of the evening did, and one of them may still be installed there, with a wrong warning about the graphics chip in Settings. Do not use 0.5: it can crash on the S22, and its night photos can come out 2.3 stops too bright on the S23 Ultra. Everything measured on both phones is in results/evidence/phones.txt.

**New in 0.6**, all found on the phones:
- **Crash** on the S22: a picture that arrived after its camera had been closed (`Pairing.kt`).
- **Black that is cut off.** The S22 stores 0 for everything below black, which made a purple veil in the dark. `cut_*` and `film_uncut` in film.h, `cutOff` in common.glsl, used by raw.comp, bin.comp and merge.h. Merged photos of such phones get room below black (`BELOW` = 64 steps). Noise below black now survives up to expose.comp on all phones (`cam2exp[0].w`), which also took the blue out of the S23 Ultra's blacks.
- **Black that is not quite black, and noisier green** (`film_black`, `merge_black`, `each` in film_see_noise): with one noise figure for all colours and black taken as given, the S22's black areas turned green. Both are read from the darkest places of the photo.
- **Colour noise from pixel to pixel** (calm.comp) and colour where there is no light (`lit` in params.glsl). In the dark the colour error fell to about a third, daylight is unchanged (tests/check_calm.py).
- **ISO that is not true.** The S23 Ultra states up to ISO 31364 for frames that hold 6475, and 3200 for lenses that end at 400 (`Lens.real`). Where the stated ISO is only a guess, the light of the first frame is compared with the viewfinder's (`compare`, `studio_light`).
- **Noise of every back lens measured** (`film_known`), because the phones state it wrong in both directions. To measure a lens: a few equal frames of a scene that holds still, then the variance of their differences against light.
- **The sharpest of the first three frames leads** (`sharpestFirst`). The self-check tolerates 2 % of areas in the finest stripes.
- The user's ten night originals and all dark frames are in testdata/from_s22 and from_s23. **Never publish them.** The user took those night photos with the S22, not the S23 Ultra. One of them, the alley, was darker than AaronFilm's because the exposure had been turned down to -0.4 in the editor; an earlier version of these notes blamed the app.

**New in 0.5**, after the user sent 15 night photos ("aaronfilm and other cams have superior performance") and asked to build for their backup phone, a Galaxy S22 with Exynos, too:
- **Night photos from many frames.** `engine/host/merge.h` (plain C), `studio_noise`, `dng_finer`; in the app `plan`, `deepest`, `gather`, `keep` in CameraBox.kt, new facts about each lens in Lens.kt, key "Frames". Causes found in the user's photos: a single frame, exposures ended at 1/30 s because the viewfinder kept 30 pictures per second, and brightening ended at 3 stops. Developed with a simulation (`tests/night_sim.py`), numbers in results/evidence/night.txt and merging.txt; since 0.6 it uses the measured noise of both phones.
- **Self-check** of the graphics chip at the first start and after system updates (`studio_check`; the answer is in files/engine/verdict and in Settings). `assets/check.bin` holds the right answer: after an intended change of the picture, `build/checktest.exe assets write` stores a new one.
- **Older drivers:** shaders exist twice, spv (Vulkan 1.2) and spv11 (1.1), three of them also with small blocks (green16, redblue16, print16). Test on the PC with `FILM_VULKAN=1`.
- **Colour blotches in the dark:** `calmwide` runs four times instead of twice and no longer takes noise in the brightness for edges (results/evidence/colour_blotches.txt). All full-size pictures changed a little; new reference pictures are stored.
- **Real cameras differ from a simulation.** Added after asking what else they do: lamps flicker (`flashes`: every frame lasts whole flashes), the stabiliser holds only the middle still (two more unknowns in `merge_turn`), some pixels are always too bright (`merge_cool`, `merge_again`), corners are darker (no effect). Not simulated: brightness of sensor rows changing from frame to frame, moving water and leaves, focus drifting.
- On the PC everything passes: 57 app tests, 30 engine checks (`tests/all.sh`), no errors from lint (numbers of 0.6).

**New in 0.4**, after the user reported "heavy banding" in Twilight and a Redscale unlike AaronFilm's: soft way into burnt-out light, highlight repair that follows the colour of the light nearby (all films; `film_tint`, `repair.glsl`), Redscale rebuilt from AaronFilm's pictures (`redscale` in film/twilight.py). The saved pictures did not show the banding; it was found with a man-made scene (`check_bands.py`). If the user still sees bands: ask for a screenshot. On the PC everything passes: 45 app tests, 21 engine checks (`engine/tests/all.sh`; `all.sh reference` stores new comparison pictures after an intended change), 26 simulated measurements (`check_measure.sh`). On the phone only the engine was compared: 13 of 13 pictures equal to the PC's, filters included. The app itself, 0.2 and 0.3, has not been watched on a phone yet.

**New in 0.3** (PLAN_FILTERS.md, approved): nine filters in front of the lens. `engine/film/optics.py` (colours), `shaders/survey.comp`, `shaders/filter.comp`, `host/polar.h` (finds the sky), `host/measure.h` (real polariser). In the app: Filter.kt, Brush.kt, Clip.kt, the "Filter" side of the editor, keys Filter, Turn and Polariser in the camera. User's choices: software and measuring mode; photos by default, clips off until switched on in Settings. The limits of the sky finder were set on the 12 test photos: test it on fresh ones.

**Next time a phone is connected** (`android/tests/night.py 0.6x,1x,3x,10x` takes night photos with every lens and cleans up; all phone tests refuse to start while somebody uses the phone)
- **First of all 0.11 on the S23 Ultra:** `check_phone.sh` (23 pictures, slides included), then the Films screen (drag, copy, paste, open a file), the wheels, the Pro panel, the viewfinder with Velvia, how long the film creator takes for a slide (63 ms on the PC), Scan in the editor and viewfinder, and saving a DNG.
- **S22:** install the current version, `bash engine/tests/check_phone.sh`, one merged night photo (black at 1024 has only been tried on the PC), then hand-held photos of real night scenes on both phones, side by side with AaronFilm. "n frames" in a photo's info is what counted. If few count, look at lamps (does the phone report 50 Hz?), then the stabiliser, then sensor rows (they wander by 0.08 steps from frame to frame on the S23 Ultra, harmless). Tune afterwards: `still` (longest time per frame), `CLEAN` (ISO 125), `deepest`.
- Noise of the front lenses, and light noise of the S22's 3x and ultrawide lens, with equal frames of a lit scene that holds still.
0. Speed of a photo is fine again: 226 to 268 ms on the S23 Ultra, 275 to 312 ms on the S22 (0.53 to 0.84 s on the afternoon of 29 December was the warm phone). `bash engine/tests/phone_filters.sh` and `bash engine/phone.sh 12`. Then what never ran on a phone in 0.3: speed of a photo and of the viewfinder with a filter (goal: under 0.5 s, at least 25 pictures per second; if it is too slow, make the map only for every second frame), filter step against the same sums inside `toFilm`, dragging and brush by finger, a clip (encoder, colours, 10 s), measuring mode with a real polariser and polarised sunglasses (goal: ready within 3 s), then the same scene once with a real CD case in front of the lens and once calculated.
   Also new: the viewfinder near lamps with Twilight (0.4), and its speed with the new map of light colours (1.6 ms per picture on the PC).
   **Redscale exactly:** let AaronFilm develop our four test photos and the chart with its Redscale, as for Twilight (only if the user says yes; they have that film now). Then fit what each layer sees (`BEHIND`) instead of assuming it.
   **Stripes in the dark:** a few RAW frames of an evenly dark surface at ISO 800, 1600, 3200. At ISO 2000 whole sensor rows differ by about 1 of 255 steps in our picture (AaronFilm's too); in very dark photos this may become visible and could be measured and removed.
1. After changes to the engine: `bash engine/tests/check_phone.sh` (pictures equal to the PC's; done for 0.6 on both phones).
2. Install, then try with `android/tests/phone.py`: tap to focus and hold, rings for ISO, shutter, focus, white balance, EV; flash, torch, timer, bracket, interval, burst, formats; stopping a 30 s exposure; import through the picker and the share menu; queue with several photos in the background; HDR TIFF; microscope (speed, gestures, upright photos); location; volume keys.
3. Look at pictures in daylight: automatic exposure assumes RAW frames are 1.2 stops dark (`USUAL` in CameraBox.kt), known from few dim scenes. Tune the focus peaking threshold (`PEAK`).
4. (done: noise of the back lenses)
5. Ask the user for one Expert RAW photo and see how it is packed (JPEG XL needs a decoder).
6. Raise versionCode with every build that goes to the user, and leave the release build on the phone (7.5 MB, faster screens; same key, so photos and settings stay). `run-as`, phone.py's photo functions and shutter.py only work with the debug build.
7. 50 MP RAW: shelved, see the roadmap in PLAN.md. Do not start it unasked.

**Still to build:** sky finder on fresh photos, reminders, packed originals, live thumbnails in the camera's film list, more speed in the green and red/blue steps (60 of about 150 ms).

**Open offer to the user:** the other colour films look alike partly because of the punchy print (6.8 units apart in the natural print, 4.3 in the punchy one; Twilight is 14 away). A higher share of each film's own character was offered, no answer yet.

## Rules
- The project is under git since 30 December 2026: private repository https://github.com/greenmario2099/KamcigFilm, branch main. Every version sent to the user gets a tag (v0.6.1 was the first). `.gitignore` keeps out personal photos (`testdata/from_*` and pictures made from them), test photos, APKs and keys; look at `git status` before every commit, above all for new pictures. The repository stays private.
- User's rules: quality at least equal to AaronFilm, ideally clearly better; at least 50x faster; prove every function is the best choice and document it (DECISIONS.md); all AaronFilm features including Pro ones plus useful extras (FEATURES.md); auto white balance on by default; meant for any phone, built on S23 Ultra and S22 (Exynos); a second look never overwrites the picture saved before. The project stays private.
- On the phones only our own app and temporary test files, which are removed again. Never touch the user's own photos in the app, not even to look at them.
- Other devices may hang on the PC (a VR headset did): all scripts pick the Galaxy phone by its model. Set ANDROID_SERIAL when calling adb by hand.
- The PC has 16 GB and is used for other things meanwhile, VR included. **On 29 December it overheated and switched off twice while four of our simulations ran at once; the user renewed the thermal paste.** Heavy tests run at low priority, at most two at once (`tests/all.sh` has two lanes, `tests/check_measure.sh` one; both continue where they were interrupted). Gradle is set to one small, low-priority program that ends after 3 minutes; no GPU tests while VR is running.

## Traps
- **Shader tile sizes must be plain numbers and the target Vulkan 1.2**, or the S23 Ultra's driver silently leaves out most of the picture (results/evidence/driver_tiles.txt). Other sizes for experiments: `defs=` in tests/gpu.py.
- A failed standard `assert` in a Cygwin program ends with a code that Git Bash shows as 0. studiotest.c and measuretest.c have their own; read the last line of the output, not only the exit code.
- A check that prints nothing has checked nothing: check_twilight.py and check_preview.py need photos as arguments and had said "ok" without any. `tests/all.sh` passes them and treats empty output as failed.
- pixel6pro is no use for comparing Twilight with AaronFilm: its colour tags are faulty, AaronFilm believes them and we do not.
- In Kotlin a CancellationException is an IllegalStateException: whoever catches the latter also catches "the user has left". In `gather` that is wanted once two frames are there.
- `withContext` may throw away what its block returned if the caller was cancelled meanwhile. A pointer to C memory must therefore be handed on inside the block (see `nightHold` in `gather`).
- Do not change tests/all.sh while it runs: bash reads scripts piece by piece.
- **Never remove a photo on a phone because of its date.** The user takes photos in between: on 29 December one of theirs was taken for a test photo and removed (it had been copied first and was put back at once). Only remove what `trial.py` itself lists by name.
- The preview is limited by the graphics chip at low clock speed, not by the processor (4 ms for the histogram, 3 for copying). `adb logcat -s Camera` prints "preview: x ms per picture, y pictures per second" every hundred pictures, in the release build too.
- **The phone belongs to its owner while it is connected.** On 29 December a test opened the camera while the user was writing in Telegram. `phone.polite` prevents that now; use it in every new phone script.
- `int seen = cond && f()` in C turns a 2 into a 1; `sys.exit(np.bool_)` ends with code 1. Both cost time.
- Every frame taken from the camera with `next` in CameraBox.kt must be closed (`Shot.close`), or the camera stops after seven.
- `adb shell "pkill -f path; ..."` ends itself, because its own command line contains the path. Use `pkill name` without -f.
- Our JPEGs are in Display P3, AaronFilm's in sRGB. Compare them only through `show` in film/sheet.py, or ours look pale.
- testdata/from_phone holds copies of the user's own pictures from both apps, taken on 29 December with their consent; two portraits were deleted at their wish. `redscale_palette.py` needs the three Redscale ones. Never publish them.
- fmaxf and fminf are real function calls for the PC's compiler: in loops over pixels write the comparison out.
- No SVE instructions (plain `-march=armv8-a` since 0.7): the cores have them, Samsung switches them off, the program dies.
- The phone's clock speed changes by a factor of 2.3. Compare only numbers from one run, or alternate.
- When shaders/params.glsl changes, change `Params` in host/film.h and `params()` in film/pack.py as well. REACH and PAIRS there must match RING and PAIRS in film.h.
- Never read back from MEM_UPLOAD or MEM_GPU memory on the processor (a hundred times slower): calculate in ordinary memory, then copy.
- `filmcli assets photo.dng -` reads many pictures from its input (`out.jpg film key=value ...`) and loads the photo only once; use it for sheets.
- `R` is Android's resource class in com.kamcig.film; Kotlin also rejects code after a local `fun x() = ...;` on the same line.
- check_phone.sh once compared pictures of the day before, because fetching new ones had failed silently. Tests delete old results first now.
- The film files set aside are format 6 since the filters (two-colour matrices and the plastic's table at the end). RAINBOW in film.h, DELAY/STEPS in optics.py and filter.comp must match.
- build.sh ends without copying anything if one program does not compile; look at its exit code before trusting a test (`bash build.sh > build/build.log 2>&1; echo $?`).
- **While the user is in VR (vrserver.exe) nothing heavy may run here**, neither on the graphics chip nor on the processor; memory is nearly full then as well.
- Do not run two GPU tests at once: they share engine/build/run and overwrite each other.
- A shader in tests/shaders that does not compile stops build.sh before the new shaders are copied to assets.
- Slides (kinds 3 and 4 in maker.h) count silver, not dye, and their table has 49 steps (`MAKER_LN_SLIDE`) instead of 33. Entries in library.py go to the end of the lists; users' films store names, not positions.
- Several chats work in this folder. Look at `git status` before `git add -A`: on 31 December two files of another chat were nearly committed unseen.
- Rebuild film stocks after changing engine/film/stock.py (`python build_assets.py` in engine/film, 6 s). Films.all in Look.kt repeats their settings; a test compares them.
- android/build.sh uses a short PATH, because this PC's PATH contains a stray quotation mark that breaks Java's test runner. It was not changed.
- Twilight is compared with AaronFilm at `kelvin=3200 mood=1`; its default is automatic white balance.
- Comparison page: results/compare/index.html, private artifact 68cc1ff2-5aba-4d03-9c16-f0e4dc8ac251; rebuild its pictures with engine/tests/compare_renders.sh films and compare_images.py.
- AaronFilm was operated on the S23 Ultra over USB with the user's consent; that is finished and all test files were removed.
