#!/bin/bash
# Times a 12 MP frame on the connected phone and checks its output against the PC's.
cd "$(dirname "$0")/build"; mkdir -p phone; export MSYS_NO_PATHCONV=1; D=/data/local/tmp/film
python - <<'E'
import sys, numpy as np; sys.path.insert(0,'..')
import film_model as fm
for ss,r in ((1,1),(2,2),(3,2)): fm.write_stock(f'phone/stock{ss}.bin', 36000/4080/ss, r)
e=np.zeros((512*7,512,4),np.float16)
for i,v in enumerate((-1,0,1,2,3,4,6)): e[i*512:(i+1)*512,:,:3]=v
e.tofile('phone/flat.f16')
# synthetic 12 MP night scene: dark sky, gradients and lights, about 13 stops
h,w=3060,4080; rng=np.random.default_rng(3); y,x=np.mgrid[:h,:w].astype(np.float32)
g=-3+5*(y/h)+1.2*np.sin(x/170)*np.sin(y/130)
for _ in range(160):
    cx,cy,r,a=rng.uniform(0,w),rng.uniform(h*.3,h),rng.uniform(4,60),rng.uniform(3,9)
    y0,y1,x0,x1=[int(v) for v in (max(cy-6*r,0),min(cy+6*r,h),max(cx-6*r,0),min(cx+6*r,w))]
    g[y0:y1,x0:x1]+=a*np.exp(-((x[y0:y1,x0:x1]-cx)**2+(y[y0:y1,x0:x1]-cy)**2)/(2*r*r))
e=np.zeros((h,w,4),np.float16); e[...,0]=g+.3; e[...,1]=g; e[...,2]=g-.4; e.tofile('phone/scene.f16')
E
adb shell mkdir -p $D
adb push bench_android develop.spv phone/stock1.bin phone/stock2.bin phone/stock3.bin phone/flat.f16 phone/scene.f16 $D/ 2>&1 | tail -1
adb shell "cd $D && chmod 755 bench_android; dumpsys thermalservice | grep -m1 'Thermal Status'
runb() { ./bench_android --spv develop.spv --in scene.f16 --reps 7 \$@; }
runb --stock stock1.bin --ss 1 --radius 1 --group 32x16
runb --stock stock1.bin --ss 1 --radius 1 --group 16x16
runb --stock stock2.bin --ss 2 --radius 2 --group 32x16
runb --stock stock2.bin --ss 2 --radius 2 --group 16x16
runb --stock stock3.bin --ss 3 --radius 2 --group 24x24
runb --stock stock3.bin --ss 3 --radius 2 --group 24x12
./bench_android --spv develop.spv --in flat.f16 --size 512x3584 --stock stock2.bin --ss 2 --radius 2 --group 32x16 --float 1 --reps 1 --out flat.out"
adb pull $D/flat.out phone/flat_phone.out 2>&1 | tail -1
PATH=/c/cygwin/bin:$PATH ./bench.exe --spv develop.spv --in phone/flat.f16 --size 512x3584 --stock phone/stock2.bin --ss 2 --radius 2 --group 32x16 --float 1 --reps 1 --out phone/flat_pc.out
python - <<'E'
import numpy as np
a,b=[np.fromfile(f'phone/flat_{n}.out',np.float32).reshape(7,512,512,4)[...,:3] for n in ('phone','pc')]
d=np.abs(a-b); print('phone vs PC, same seed: biggest pixel difference', d.max(), 'typical', d.mean(), 'pixels off by >0.002:', (d.max(-1)>.002).mean())
print('grain strength ratio phone/PC per patch', (a.std((1,2))/b.std((1,2))).round(4).min(), (a.std((1,2))/b.std((1,2))).round(4).max())
E
