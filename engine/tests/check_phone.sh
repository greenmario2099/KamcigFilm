#!/bin/bash
# Does the phone make the same pictures as the PC? Same photo, same settings, every size, four films and filters, difference in 8-bit steps.
export MSYS_NO_PATHCONV=1; cd "$(dirname "$0")/.."; D=/data/local/tmp/film; O=build/same; mkdir -p $O; rm -f $O/phone_*.jpg $O/pc_*.jpg; EXE=$(ls build/filmcli build/filmcli.exe 2>/dev/null | head -1)
export ANDROID_SERIAL=${ANDROID_SERIAL:-$(adb devices -l | grep -m1 "model:SM_S" | cut -d" " -f1)}; [ -n "$ANDROID_SERIAL" ] || { echo "no Galaxy phone connected"; exit 1; }      # never another device, such as a VR headset
adb shell mkdir -p $D; adb push assets build/filmcli_android build/checktest_android ../testdata/pixel4a/pixel4a.dng ../testdata/galaxys10/galaxys10.dng ../testdata/pixel6pro/pixel6pro.dng $D/ 2>&1 | tail -1
L=("pixel4a twilight640 1" "pixel4a twilight640 2" "pixel4a twilight640 4" "pixel4a twilight640 8" "galaxys10 night500 1" "galaxys10 night500 4" "galaxys10 mono400 1" "galaxys10 plain 4"
   "pixel6pro day250 1 filter=2 turn=30" "pixel6pro day250 4 filter=2 turn=30" "pixel6pro twilight640 1 filter=5 turn=90" "pixel6pro mono400 2 filter=1" "galaxys10 day50 1 filter=3 where=2"
   "galaxys10 fuji400h 1" "pixel4a fuji400h 4" "pixel6pro fuji400h 1 filter=2 turn=30" "pixel4a redscale 1" "galaxys10 portra400 2" "galaxys10 angels500 1" "galaxys10 angelsmono 1" "pixel4a angels500 4" "pixel4a velvia100 1" "galaxys10 provia100 4")      # photo, film, 1/size, options
name() { echo "$*" | tr " =" "_-"; }
for l in "${L[@]}"; do set -- $l; echo "./filmcli_android assets $1.dng $(name $l).jpg $2 bin=$3 quality=98 ${*:4} >/dev/null || echo failed: $l"; done > $O/run.sh
adb push $O/run.sh $D/ >/dev/null; adb shell "cd $D && chmod 755 filmcli_android checktest_android && sh run.sh; echo self-check: \$(./checktest_android assets | tail -2); echo as an unknown phone: \$(FILM_UNKNOWN=1 ./checktest_android assets | tail -2)"; for l in "${L[@]}"; do set -- $l; adb pull $D/$(name $l).jpg $O/phone_$(name $l).jpg >/dev/null || echo "not fetched: $l"; ./$EXE assets ../testdata/$1/$1.dng $O/pc_$(name $l).jpg $2 bin=$3 quality=98 ${*:4} >/dev/null; done; adb shell rm -r $D
python - "${L[@]}" <<'PY'
import sys, numpy as np; from PIL import Image
bad = 0
for l in sys.argv[1:]:
    n = "_".join(l.split()).replace("=", "-")
    if not all(__import__("os").path.exists(f"build/same/{k}_{n}.jpg") for k in ("phone", "pc")): print("BAD", n, "is missing"); bad += 1; continue
    a, b = (np.asarray(Image.open(f"build/same/{k}_{n}.jpg").convert("RGB"), np.float32) for k in ("phone", "pc")); d = a - b; h, w = d.shape[:2]
    area = lambda z: np.abs(d[:h // z * z, :w // z * z].reshape(h // z, z, w // z, z, 3).mean((1, 3))); ok = a.shape == b.shape and area(8).mean() < .3 and area(32).max() < 1; bad += not ok      # single pixels differ by about 1 because JPEG rounds; before saving, 91 % of all values are identical (check_phone_steps.py)
    print(f"{'ok ' if ok else 'BAD'} {n:44s} {w}x{h}  areas of 8 px: typical {area(8).mean():.2f}, 32 px: worst {area(32).max():.2f}  (single pixels {np.abs(d).mean():.2f})")
sys.exit(bad > 0)
PY
