# Feature checklist

Left column: everything AaronFilm 0.2.23 for Android offers, read from its own screens on 29 December 2026. **Pro** marks its paid features. All of them are free and unlocked in our app.

Status: ☐ to do · ◐ built and tested on the PC, not yet tried on the phone · ☑ seen working on a phone, the S23 Ultra unless noted. As of 31 December 2026 (version 0.11.1; nothing since 0.10 has run on a phone yet).

## Everything AaronFilm has

| Area | Feature | Status |
|---|---|---|
| Camera | RAW viewfinder | ☑ |
| | Tap to focus and meter, hold to lock | ◐ |
| | EV, lens switch, front camera, level line | ☑ |
| | Flash and torch | ◐ |
| | Manual ISO and shutter | ☑ through a test program, ◐ the rings |
| | Manual focus and white balance; tap again for auto | ◐ |
| | Film picker, aspect ratio 3:2 or full | ◐ |
| | Maximum RAW capture (**Pro**) | ◐ see note |
| | Temperature gauge, mechanical haptics | ◐ |
| | Location in photos (off by default) | ◐ |
| Films | Tungsten colour (Twilight 640T; at 3200 K it matches AaronFilm) | ☑ |
| | "Inverted physics" colour (**Pro**), black and white (**Pro**), redscale (**Pro**) | ☑ |
| Import | Bayer DNG from photo library, files or the share menu | ◐ |
| Light table | Gallery | ☑ |
| | Select, delete, storage used | ◐ |
| | Develop new shots automatically or on tap | ☑ |
| | Queue with progress, pause, take photos off it | ◐ |
| | Develop in the background, notification, resume after interruption | ◐ |
| | Reminders | ☐ |
| Photo | Frame info | ☑ |
| | Show original, share, open saved photo, save another copy | ◐ |
| | Exposure and scan editing after capture (**Pro**) | ☑ |
| | Develop a new copy, develop options (**Pro**) | ◐ |
| | Share the original DNG (**Pro**), or save it to the phone, also for many photos at once | ◐ |
| | 32-bit TIFF output (**Pro**); ours is real HDR | ◐ |
| Scan settings | Auto or fixed white balance; auto is the default for every film | ☑ |
| | Film exposure, scan lift | ☑ |
| | Pull presets −1/−2/−3 with matched brightness | ◐ |
| Microscope | Photo and grain views, pan, pinch, orbit, navigator, scale bar | ◐ |
| | Crystals or dye clouds; 3D, top, side; all layers or one; show negative; unexposed crystals | ◐ |
| Saving | Auto-save to Pictures | ☑ |
| | Choose folder | ◐ |

**Note on maximum RAW:** the S23 Ultra lists no 50 MP RAW for normal apps. Samsung's Expert RAW files can be imported if they are uncompressed or losslessly packed. Newer versions of Expert RAW may pack them as JPEG XL, which we cannot read yet. One real file from the phone will tell. Samsung's own entries list a 50 MP RAW stream for the main lens of both phones; whether another app may open it has not been tried. 50 MP RAW is on the [roadmap](PLAN.md#5b-roadmap).

## What we add, and why

| Feature | Why it is worth having | Status |
|---|---|---|
| Live film preview in the viewfinder | You see the finished look before you shoot, 24 to 30 pictures per second | ☑ |
| Live sliders for every edit | AaronFilm needs another minute per change; ours redraws while you drag | ☑ |
| Ten more film stocks: Vision3 50D, 250D and 500T, Portra 160, 400 and 800, Gold 200, Ektar 100, Fuji C200 and Pro 400H | Its users ask for non-tungsten film | ☑ |
| The photo on every film at once, below the picture | Choosing by eye instead of by name | ☑ |
| **Full manual mode, with every film:** exposure lock, white balance on auto, locked or set in kelvin, ISO, shutter, manual focus, EV, metering area | You asked for the controls of a professional camera app | ◐ |
| **Real exposures up to 30 s on all five lenses** | Night scenes. Other apps are told 0.15 s is the limit | ☑ |
| **Night photos from up to 12 frames**, by itself when it is dark; key "Frames" for 1, 4, 8 or 16 | You found AaronFilm and others better in low light. Compared with one frame, colour blotches are 1.7 to 4 times weaker on the S23 Ultra and 2.6 to 6.7 times on the S22, in simulation with their real noise | ☑ both phones, lying still; hand-held in real scenes ◐ |
| Works on any phone that gives apps RAW pictures, from Android 10 on: the first start finds out how its graphics chip calculates right, and Settings can share a report if something looks wrong | You asked for it. The S24 Ultra showed only pure colours, because it reads textures wrong | ☑ S23 Ultra and S22 · ◐ S24 Ultra and all others |
| Every look saved as a picture of its own | Trying a second film must not cost the first picture. "Replace the last saved picture" is in the menu | ☑ |
| **Make your own films**, or copy and change the ones that are there: 1 to 6 layers; for each one the light it sees, speed, contrast, dye, crystals, dye clouds, scatter, glow, and how it holds the others back; film base, negative size, loaded back to front, green tint of neon light; 14 real papers, two ways to look at slides, and the enlarger's filters. All settings of a part in one list with rings and wheels, the colour of dyes and light beside their numbers | You asked for it. Your own photo changes live while you turn a ring. Changing or deleting a film never changes a photo taken with it | ☑ |
| All films made of physical properties, without corrections afterwards | You asked for it. Every number has a source or is marked as an estimate: [film_physics.txt](results/evidence/film_physics.txt). Pro 400H has its real fourth layer, Mono is Tri-X on real black-and-white paper, Redscale is Gold 200 loaded back to front | ☑ |
| **Angels 500T and Angels Mono**, after the film "Fallen Angels": green neon rooms, amber lamps, deep black; and its spoiled black-and-white scenes | You asked for it. Fujifilm's 500 ISO cinema film of 1995 on Fujifilm's cinema print film, colours checked against 59 frames: [angels.txt](results/evidence/angels.txt), [pictures](results/angels.jpg). Made for the night; by day turn the light up by 1 to 2 stops | ◐ |
| **Velvia 100 and Provia 100F**, slide films without paper | You asked for them: [slides.txt](results/evidence/slides.txt), [pictures](results/slides.jpg) | ◐ |
| Change or copy films in the Films menu, opened by the film icon in the photo list | You asked for it | ◐ |
| **Share films**: copy as text, paste, send or open as a file | You asked for it | ◐ |
| Hide films and drag them into your order, for camera and editor | You asked for it. The five set-aside films can be shown again there | ◐ |
| Portra 160, 400, 800, Gold 200 and Ektar 100 are set aside | You found them too much alike. Photos taken with them keep their look | ☑ |
| Hot pixels removed in long exposures | Otherwise coloured dots in every night photo | ◐ |
| **32-bit HDR TIFF export**, also for many photos at once | You asked for it. Lamps, sun and sky keep up to 10 times the brightness of white | ◐ |
| Sensor noise measured instead of believed | The S23 Ultra states up to 20 times too much for its main lens, which cost fine texture, and a third of the truth for its tele lenses, which left colour blotches | ☑ all back lenses of both phones |
| Focus peaking and magnifier, histogram, overexposure warning, grid, level | The aids that make manual settings usable | ☑ histogram, grid, level · ◐ the others |
| Bracketing, burst, interval shots, self-timer | Several exposures of one scene, one of which will be right | ◐ |
| Before/after by holding the photo | Faster than a separate "show original" screen | ◐ |
| Five main settings in the camera, everything else in the Pro panel | You asked for it. The Pro key counts what is switched on | ◐ |
| The photo list keeps its place, and the camera's gallery key opens it; for five seconds after a shot it opens the new photo | You asked for it | ◐ |
| Presets, and copy a look to many photos | Saves repeating the same edits | ◐ |
| Batch import and batch export | One tap for a whole evening | ◐ |
| Grain, punch and halation sliders | Taste differs. Punch goes beyond AaronFilm's contrast and colour, grain down to real film or none | ☑ |
| Keep part of the light's colour | Between neutral white balance and AaronFilm's fixed 3200 K | ☑ |
| Rebuild burnt-out highlights | White skies with detail instead of cyan and pink ones | ☑ |
| Full-resolution colour and wide-gamut (Display P3) JPEG | AaronFilm halves colour resolution and saves in sRGB | ☑ |
| Undo and reset for edits; originals are never changed | Makes experimenting safe | ☑ |
| Low-storage warning | The S23 Ultra has about 21 GB free | ◐ |
| Volume button as shutter | Steadier night shots | ◐ |
| Packed originals | A 25 MB original could take half | ☐ |
| Print on paper or **scan the negative** | You asked for a look that is filmic but does not crush the photo. For every film except Twilight, Redscale and the slides; in the editor, the Pro panel and, with all its settings, in the film creator: [scan.txt](results/evidence/scan.txt), [pictures](results/scan.jpg) | ◐ |
| **Nine lens filters after the video "Strange Filters":** polariser, CD case, screen protector, plastic sleeve and five two-colour filters; live in the viewfinder, with every film | You asked for them. They change the light before the film sees it, so grain, glow and HDR export follow by themselves | ◐ |
| Turn, thickness or tint, strength; move the pattern with a finger; works on sky, water or everything shiny | A real filter is turned and tilted too | ◐ |
| Brush for the filter | The app guesses where the sky is. You have the last word | ◐ |
| **Measuring mode:** real polarisation with a polariser or polarised sunglasses, turned by hand in front of the lens | Exact colours on water, glass and metal, and every filter can be chosen afterwards | ◐ |
| Clips of five seconds in which the filter moves; off until switched on in Settings | Your choice: photos by default | ◐ |
