#!/bin/bash
# The lens filters on the phone: speed of a whole photo with and without a filter, of the viewfinder, and of a measurement with a (simulated) polariser.
# The clock speed of the phone changes a lot, so the versions take turns; compare only numbers from one run.
export MSYS_NO_PATHCONV=1; cd "$(dirname "$0")/.."; D=/data/local/tmp/film; T=../testdata
export ANDROID_SERIAL=${ANDROID_SERIAL:-$(adb devices -l | grep -m1 "model:SM_S" | cut -d" " -f1)}; [ -n "$ANDROID_SERIAL" ] || { echo "no Galaxy phone connected"; exit 1; }      # never another device, such as a VR headset
adb shell mkdir -p $D/out; adb push assets build/filmcli_android build/studiotest_android build/measuretest_android $T/pixel6pro/pixel6pro.dng $T/sky/church/church.dng $D/ 2>&1 | tail -1
cat > build/phone_filters.sh <<'EOS'
cd /data/local/tmp/film; chmod 755 *_android
for r in 1 2 3; do for f in 0 1 2 5; do echo "photo filter=$f: $(./filmcli_android assets pixel6pro.dng out.jpg day250 filter=$f reps=6 | grep "file to saved")"; done; done
for p in pixel6pro church; do echo "== viewfinder, magnifier, brush, clip on $p"; ./studiotest_android assets $p.dng out | grep -E "viewfinder: one|^filter|microscope with|video|measured photo|FAILED|thumbnail"; done
echo "== measuring"; for t in 1 2; do ./measuretest_android assets pixel6pro.dng frames=16 threads=4; done
EOS
adb push build/phone_filters.sh $D/run.sh >/dev/null; adb shell "sh $D/run.sh"; adb shell rm -r $D
