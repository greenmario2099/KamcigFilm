#!/bin/bash
# Speed check on the connected phone: complete photos, from RAW file to saved JPEG, then the quick sizes for sliders and viewfinder.
# Removes its files afterwards.
export MSYS_NO_PATHCONV=1; D=/data/local/tmp/film; E="$(dirname "$0")"; R=${1:-15}
export ANDROID_SERIAL=${ANDROID_SERIAL:-$(adb devices -l | grep -m1 "model:SM_S" | cut -d" " -f1)}; [ -n "$ANDROID_SERIAL" ] || { echo "no Galaxy phone connected"; exit 1; }      # never another device, such as a VR headset
adb shell mkdir -p $D && adb push $E/assets $E/build/filmcli_android $E/../testdata/chart/chart.dng $E/../testdata/galaxys10/galaxys10.dng $E/../testdata/pixel4a/pixel4a.dng $D/ 2>&1 | tail -1
adb shell "cd $D && chmod 755 filmcli_android; for f in chart galaxys10 pixel4a; do echo \"--- \$f\"; ./filmcli_android assets \$f.dng out.jpg twilight640 reps=$R; done; echo '--- another film'; ./filmcli_android assets pixel4a.dng o2.jpg night500 reps=$R; for b in 2 4 8; do echo \"--- 1/\$b size\"; ./filmcli_android assets pixel4a.dng o3.jpg twilight640 bin=\$b reps=$R; done; dumpsys thermalservice | grep -m1 'Thermal Status'"
adb pull $D/out.jpg $E/build/phone_out.jpg >/dev/null 2>&1; adb shell rm -r /data/local/tmp/film
