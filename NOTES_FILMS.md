# Film creator and physical films: state on 30 December 2026

Written in a side chat. Worktree D:\KamcigFilm-films, branch film-creator, based on v0.7 (14c0c25). NOTHING IS COMMITTED. PC prototype in Python only; the C engine, the shaders and the app are unchanged.

## What the user asked for, in order
1. An in-app film creator: make films, or copy and edit existing ones. More than three layers. Every physical property editable, crystal size included.
2. Before building the engine: get the Redscale look from the physics.
3. Every film based on physics alone, no artificial post-processing.
4. Punch from harder print paper (their choice over leaving the films soft).
5. Portra 160/400/800, Gold 200 and Ektar 100 set aside for now, too much alike. The others as realistically accurate as possible, after that fix the remaining ones (Twilight, Redscale).
6. "yes download anything as long as they're smaller than 1gb and are necessary"

## Open question to the user, not answered
Paper for Pro 400H, C200 and Mono: hard paper makes them too harsh. Recommended: normal paper for these three, hard for the rest.

## Files
- engine/film/maker.py: recipe -> film, 1 to 6 layers; light through all dyes per wavelength, then the paper. `copy_of`, `add_layer`, `turned` (loaded back to front), `few` (40 or 81 wavelengths for the graphics chip)
- engine/film/measured.py: published grain, sharpness, sensitivity, read from data sheets by eye (about 5 %); estimates are marked. The PDFs are not in the repository and must not be
- engine/film/physics_sheet.py (comparison pictures; REST = films set aside; HARD = paper), samples.py (invented films)
- engine/tests/check_maker.py, check_measured.py: both ok. redscale_physics.py, redscale_fit.py, twilight_physics.py: fits; results in engine/build/*.json (ignored by git: rerun the fits if lost)
- results/physics_*.jpg, custom_films.jpg: from the public test photos

## Results
- Copies of the 11 built-in colour films equal the originals within 0.012 of 255 steps (colour only)
- Grain as published within 0.1 %, sharpness within 0.04 (Mono 0.08)
- Mono is now Tri-X 400; Pro 400H has its fourth, cyan-sensitive layer (its strength is an estimate)
- Twilight as a real film: 5.3 Lab units from today's on colour patches; glow too orange, shadows brownish
- Redscale: 5.3 units, 6.4 with dark reds weighted more; in photos too yellow-olive, red edge glow missing. Next idea: fit the glow on real photos

## Plan for the engine
- Three-layer recipes can become ordinary .film files: existing fast path, no shader change
- Four to six layers: run glowdown, glowrow, glow, emulsion, inhibit a second time with a second Params block for layers 4 to 6; one new shader replaces print (both layer groups, coupling between all, grain, sum over 40 or 81 wavelengths, then a 3D table over the paper's exposure). It also needs a variant without textures (NOTEX) for phones like the S24 Ultra
- Then the recipe calculation in C (maker.h), speed on PC and phones, then the app screens
- Old photos must keep their look when a film is edited, deleted or set aside
