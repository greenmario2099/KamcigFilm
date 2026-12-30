#!/bin/bash
# Full-size renders for the comparison page. Twilight is compared with AaronFilm at AaronFilm's fixed 3200 K; in the film sheets every film has its own
# default settings, for Twilight too, which since 29 December starts with automatic white balance. The *_before.jpg files are the version of 29 December
# before the look was matched to AaronFilm; they are kept, not rendered again.
R="$(cd "$(dirname "$0")/../.." && pwd)"; export W=$(cygpath -m "$R" 2>/dev/null || echo "$R"); export PATH=/c/cygwin/bin:$PATH; export X="$R/engine/build/filmcli.exe"
one() { "$X" "$W/engine/assets" "$W/testdata/$1/$1.dng" "$W/results/compare/$3.jpg" "$2" quality=${4:-97} $5 $6 | sed -n 1p; }
for n in pixel4a galaxys10 pixel6pro chart; do one $n twilight640 full/${n}_ours 97 kelvin=3200 mood=1; done
[ "$1" = "films" ] && for n in pixel4a galaxys10; do for s in twilight640 night500 inverse500 mono400 redscale cine500 day250 day50 portra160 portra400 portra800 gold200 ektar100 fuji200 fuji400h; do one $n $s stocks/${n}_$s 92 >/dev/null; done; done
exit 0
