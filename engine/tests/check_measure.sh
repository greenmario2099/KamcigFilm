#!/bin/bash
# The measuring mode in simulated scenes: real photos, known polarisation, a hand that shakes and turns unevenly. Each line: case | what came out.
# Cases that must fail (nobody turns the filter) have to say so. One case at a time, three threads, lowest priority: four at once overheated this PC on 29 December.
# Results are kept in build/measure.txt; cases that are already there are skipped, so an interrupted run can be continued. Start with "new" to begin again.
cd "$(dirname "$0")/.."; export PATH=$PATH:/c/cygwin/bin; S=../testdata/sky; V=../testdata/pixel6pro/pixel6pro.dng; P=../testdata/galaxys10/galaxys10.dng; F=../testdata/pixel4a/pixel4a.dng; O=build/measure.txt; [ "$1" = new ] && rm -f $O; touch $O
run() { grep -qF "$1 | " $O && return; local r; r=$(nice -n 19 ./build/measuretest.exe assets "$2" "${@:3}" 2>&1 | tr '\n' ' '); printf '%s | %s\n' "$1" "$r" | sed 's/ of the picture off by more than 0.15//; s/finished picture behind a CD case/picture/; s/ from the one made with the true polarisation (the filter itself changes it by/ (effect/; s/share of polarised light/share/; s/ of the pixels off by more than 12/ of pixels off by more than 12/; s/ off on average//' >> $O; sleep 1; }
run "valley" $V; run "valley, shake 60 px" $V shake=60; run "valley, three times the noise" $V noise=3; run "valley, 8 frames" $V frames=8
run "valley, 40 frames" $V frames=40; run "valley, a quarter turn" $V span=90; run "valley, light wobbles 1 %" $V wobble=1; run "valley, a part sways 8 px" $V move=8
run "church" $S/church/church.dng; run "bridge" $S/bridge/bridge.dng; run "branches" $S/branches/branches.dng; run "lake" $S/lake/lake.dng
run "sunset" $S/sunset/sunset.dng; run "glass" $S/glass/glass.dng; run "dead tree, shake 30" $S/deadtree/deadtree.dng shake=30; run "coffee pot (one direction)" $P
run "forest (one direction)" $F; run "coffee pot, a quarter turn" $P span=80; run "valley, blurred by up to 12 px" $V blur=12; run "church, blurred by up to 12 px" $S/church/church.dng blur=12; run "valley, blurred, noise x 3" $V blur=12 noise=3; run "valley, blurred, another hand" $V blur=12 seed=2; run "lake, blurred, a third hand" $S/lake/lake.dng blur=12 seed=3; run "valley, filter rests at the end" $V still=6 frames=20 blur=6
run "valley, not turned: must fail" $V span=0; run "coffee pot, not turned: must fail" $P span=0
cat $O
