# Quality score on the shared test chart

> Measured with version 0.6.1 or earlier. Since 0.8 the films are calculated from physical properties; the scores were not measured again.

Same RAW file, default settings, saved JPEGs. Made by `engine/tests/score.py`.

## Twilight 640T, made to match AaronFilm's look

Its colours copy AaronFilm's on purpose, errors included, so only detail is scored.

| Measure | Ours | AaronFilm | Better |
|---|---|---|---|
| Shadow detail still visible (stops below middle grey) | 4.5 | 4.5 | same |
| Sharpness: detail kept at a quarter cycle per pixel | 0.65 | 0.61 | **ours** |
| Sharpness limit, MTF50 (cycles per pixel) | 0.34 | 0.32 | **ours** |
| False colour in fine detail, up to the finest a picture can hold | 10.7 | 18.8 | **ours** |
| False colour from detail finer than one pixel | 61.9 | 62.1 | same |

At least as good on 5 of 5 measures.

Colour difference to AaronFilm on the 24 patches: typical 1.4, largest 3.9 (1 = just visible).

| Grain, average from +1.5 to -1.5 stops | Ours | AaronFilm |
|---|---|---|
| Brightness, seen at 1 pixel | 6.52 | 6.60 |
| Brightness, seen at 2 pixels | 3.91 | 3.90 |
| Brightness, seen at 4 pixels | 2.15 | 2.11 |
| Brightness, seen at 8 pixels | 1.12 | 1.11 |
| Colour, seen at 1 pixel | 11.32 | 8.85 |
| Colour, seen at 2 pixels | 9.28 | 8.40 |
| Colour, seen at 4 pixels | 5.98 | 5.70 |
| Colour, seen at 8 pixels | 3.31 | 3.32 |

## Night 500T, made for true colour

| Measure | Ours | AaronFilm | Better |
|---|---|---|---|
| Strongest tint in neutral greys (0 = neutral) | 4.8 | 15.8 | **ours** |
| Typical hue error on 18 real colours (degrees) | 7 | 13 | **ours** |
| Worst hue error (degrees) | 14 | 43 | **ours** |
| Typical colour difference on 24 patches (dE) | 9.9 | 15.8 | **ours** |
| Shadow detail still visible (stops below middle grey) | 4.5 | 4.5 | same |
| Sharpness: detail kept at a quarter cycle per pixel | 0.75 | 0.61 | **ours** |
| Sharpness limit, MTF50 (cycles per pixel) | 0.37 | 0.32 | **ours** |
| False colour in fine detail, up to the finest a picture can hold | 11.8 | 18.8 | **ours** |
| False colour from detail finer than one pixel | 87.5 | 62.1 | AaronFilm |

At least as good on 8 of 9 measures.

Grain is not scored any more: it is as strong as AaronFilm's by choice. In stops at 48 um (red, green, blue): Twilight 0.151/0.138/0.109, Night 0.131/0.127/0.126, AaronFilm 0.156/0.149/0.126, real Kodak 500T 0.044/0.047/0.123.
