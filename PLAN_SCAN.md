# Idea: scan the negative instead of printing it

> **Built in 0.11.** On 31 December 2026 you asked to check the plan for faults and then build it. Seven were found and corrected; they are listed with all measurements in [scan.txt](results/evidence/scan.txt). Most important: the scan's colours are sRGB instead of Display P3, Angels Mono stays black and white, coloured prints keep their tint, and Twilight, Redscale and slides have no scan.
>
> Answers to the open questions: 1. Scans let 10 % of a lamp's colour through instead of 25 %. 2. No measured source found; the starting values stay and are marked as estimates. 3. The bands hardly matter. 4. Films without a recipe have no scan. 5. Checked, black-and-white and four-layer films work. 6. Punch mixes a normal and a hard scanner.
>
> Since 0.11.1 the switch is called "Finish": Paper or Scanner, and it can be saved with a film.
>
> The text below is the plan as it was written before.

Written on 31 December 2026. **Nothing is built, and building it has not been approved yet.** Everything below comes from one rough trial outside the project, made with version 0.9.

## What you asked for

An option that makes photos look like [these](https://x.com/ryo_dg/status/2138266450850910606): "it still looks distinct and filmic enough but effect itself doesnt seem to crush the photo".

They were taken with C-41, an iPhone app by Ryo Nakae. By its own description it builds a virtual negative from the RAW file, as we do, but then inverts it the way a film scanner does. We print the negative on paper.

## Where things stand

| Point | Status |
|---|---|
| You want this look as an option | Said by you |
| A "Paper / Scan" switch, one neutral scan | Proposed, not approved |
| Films keep their present look unless you switch to Scan | Proposed. Twilight, Redscale and Night 500T are matched to looks you chose, so they should not start on Scan |
| No copies of named scanners (Noritsu, Frontier) | Proposed. SOLBE, the project you sent, marks many of its own values for them as low confidence, and you want no guesses |
| Set aside or build | Open. You wanted to come back to it |

## What was found

**The 11 photos of the post**, measured (only numbers were kept):
- Lightness L at 5 / 25 / 50 / 75 / 95 % of all pixels: 3 / 18 / 42 / 60 / 84. So there is real, mostly neutral black, but the middle has normal brightness.
- Fine visible grain, slightly soft detail, lamps that stay warm.
- C-41 also offers background blur and lens flaws. Those belong to the lens looks planned for later.

**The trial:** the same negatives, printed as in the app and scanned.

| Lightness L of a grey wall, stops from middle grey | -4 | -3 | -2 | -1 | 0 | +1 | +2 | +3 | +4 | Stops from L 5 to L 95 |
|---|---|---|---|---|---|---|---|---|---|---|
| Fuji C200 as now | 0 | 1 | 6 | 22 | 48 | 72 | 89 | 98 | 100 | 4.6 |
| Fuji C200 scanned | 3 | 6 | 14 | 29 | 49 | 70 | 85 | 93 | 97 | 6.6 |
| Day 250 as now (hard paper) | 1 | 4 | 15 | 31 | 50 | 67 | 81 | 90 | 95 | 6.8 |
| Day 250 on soft paper (Punch 0) | 2 | 6 | 17 | 33 | 52 | 69 | 82 | 91 | 97 | 6.7 |
| Day 250 scanned | 2 | 5 | 14 | 29 | 49 | 70 | 85 | 93 | 97 | 6.3 |

- Share of nearly black pixels (L below 5) over four test photos: C200 6.9 % printed, 1.5 % scanned; Day 250 3.0 % printed, 2.4 % scanned.
- The gain in softness is large for C200 and absent for Day 250, which is gentle already. There the scan mainly changes colour: greens are fresher and less yellow.
- Other films were not tried.

![Left three: printed. Right two: scanned](results/scan_trial.jpg)

**Closest in the app today:** Day 250 with Punch at 0. Fuji C200 was the most contrasty film compared.

## How the trial worked

1. Develop the negative as always, with grain, glow and layers holding each other back.
2. Measure it in three narrow bands of light, 645, 540 and 450 nm, each 20 nm wide, as density above the clear film. That removes the orange mask.
3. Balance on middle grey and divide by the steepness of each colour's curve between -1.5 and +1.5 stops. The film's own soft ends stay.
4. Turn it into a picture with one S-shaped curve: slope 1.4 at middle grey (18.4 %), deepest black at density 2.2.
5. Take the three channels directly as Display P3.

The two numbers in step 4 and the bands come from SOLBE's scanner profile. They are starting values, not measurements.

```python
# engine/film: m = maker, st = stock; f = m.build(recipe)
band = np.stack([m.bell(c, 20.) for c in (645., 540., 450.)], 1)
T = band * (10 ** -f["base"])[:, None]; T /= T.sum(0)
dens = lambda D: -np.log10(np.maximum(np.exp(-np.log(10) * (np.asarray(D, float) @ f["dye"].T)) @ T, 1e-9))
grey = lambda e: dens(np.stack([np.interp(e, m.GRID, f["D"][:, i]) for i in range(f["n"])], -1))
d0 = grey(np.array([0.]))[0]; lo, hi = grey(np.array([-.45, .45])); g = (hi - lo) / .9
slope, top, mid = 1.4, 2.2, .184
k = slope / (-np.log10(mid) * (1 + np.log10(mid) / top)); c = np.log(top / -np.log10(mid) - 1)
out = lambda x: 10 ** -(top / (1 + np.exp(k * x + c))); black = 10 ** -top
f["paper_at"] = lambda D: (dens(D) - d0) / g
f["screen"] = lambda x: st.encode(st.soft_gamut((out(x) - black) / (1 - black)))
```

## Open questions

1. **Warm light.** With a lamp's full colour let through, the scan turned far too yellow and red. Real scanners balance each picture to some degree. How much should ours?
2. **Contrast and black.** Find sources for the curve, or tune it against real scans.
3. **Bands of light.** Which bands do real scanners use, and how much do they matter?
4. **Films without a recipe.** Portra 160, 400 and 800, Gold 200 and Ektar 100 are set aside and have none, so the switch would not work for them as they are. The same goes for "No film". In the chat I said "every film", which was too much.
5. **Black-and-white and four-layer films** (Mono 400, Angels Mono, Pro 400H): not tried.
6. **The Punch slider** mixes two papers. What should it do on Scan?

## If it gets built

- **Possible short cut, untested:** treat the scanner as one more "paper" in `library.py` and `maker.h`: the three bands as its sensitivity, the S-curve as its curve. More light through the negative makes paper darker, which is just the inversion a scanner does. Then no new shader might be needed. Channels as Display P3 instead of dyes would need a new `kind` in `LibPaper`.
- Since 0.10 slides do something similar: they are "papers" of kind 3 and 4 in `maker.h`, with a finer table and without any new shader. That is a pattern to follow.
- The film files hold two prints, soft and hard. Scan would be a third, or a film file of its own.
- `Look` already has a field called `scan` (the print's brightness), so the switch needs another name.
- "Print on paper or flat scan" in FEATURES.md is still open; this would close it.
- **First step:** try all films with recipes in Python, settle questions 1 and 2, and show you comparison pictures before any app work.

## Related ideas, also not started

- **Digital camera section** with looks of brands like Hasselblad and Sony, and **famous lens looks**: your plan for a later version.
- **Velvia 100 and Provia 100F** were built in 0.10. **Mist filters and lens blur by distance** are still only proposed; see the roadmap in [PLAN.md](PLAN.md).

## Sources

- [The post on X](https://x.com/ryo_dg/status/2138266450850910606) and [C-41 in the App Store](https://apps.apple.com/us/app/c-41-virtual-film-camera/id6813927883)
- [SOLBE](https://github.com/shibten/SOLBE), file `ScannerParams.swift`. GPL: use the ideas and numbers' sources, do not copy its code
