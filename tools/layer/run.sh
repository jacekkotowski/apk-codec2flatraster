#!/bin/bash
# The Puppet warp in one layer (0.36) against two layers (0.37: the person moved by the points, the room still) on the talking-head clip of
# tools/mesh (run tools/mesh/run.sh first: frames and face points), with person masks and body points from MediaPipe's pose model (pose.py).
# The key picture is the frame with the mouth most closed in the first 2 s, its room reduced to a coarse colour map as the phone's key is.
# Writes into tools/layer/out (not committed: faces of real people). Results of 2026-12-18 in PLAN.md, "0.37".
set -e
cd "$(dirname "$0")"; R=$(cd ../.. && pwd); O=out; mkdir -p $O/models $O/cls
[ -s $O/models/pose_landmarker_lite.task ] || curl -sS -o $O/models/pose_landmarker_lite.task https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/latest/pose_landmarker_lite.task
[ -s $O/masks.npy ] || python3 -I pose.py ../mesh/out/niklas_part.yuv $O/models/pose_landmarker_lite.task $O 2>/dev/null || [ -s $O/masks.npy ]
cp ../mesh/out/frames.npy ../mesh/out/pts.npy $O/
JH=$(dirname $(dirname $(readlink -f $(which javac))))
gcc -O2 -fPIC -shared -I$JH/include -I$JH/include/linux -o $O/cls/libflat.so $R/jni/{flatjni,exactjni,pointsjni,flat,flatcode,motion,smooth}.c -lm
javac -nowarn -d $O/cls $R/src/pl/flatraster/{PuppetDraw,PuppetPlayback,Sketch,EdgeColours,FaceLines,RateLimit,MouthTrack,Ink,FacePicture,Points,Exact,Flat,FrvWriter,FrvReader,PictureEncoder,ExactEncoder}.java LayerCmp.java 2>&1 | grep -v "^Picked up" || true
cd $O && python3 -I -c "
import numpy as np
F = np.load('frames.npy'); P = np.load('pts.npy'); B = np.load('body.npy'); M = np.load('masks.npy')
gap = P[:, 31] - P[:, 29]; key = int(np.nanargmin(gap[:60])); b = 8
img = F[key].astype(np.int64).copy(); m = M[key]
for y in range(0, 120, b):
    for x in range(0, 160, b):
        bg = m[y:y + b, x:x + b] == 0
        if bg.any(): blk = img[y:y + b, x:x + b]; blk[bg] = blk[bg].mean(0).astype(np.int64)
(img.astype(np.uint32) @ np.array([1 << 16, 1 << 8, 1], np.uint32) | 0xff000000).astype('<u4').tofile('key.bin'); m.astype(np.uint8).tofile('mask.bin')
ok = ~np.isnan(P[:, 0]) & ~np.isnan(B[:, 0])
T = [i for i in range(0, len(F), 3) if i != key and ok[i]]; np.save('T.npy', np.array(T)); open('key.txt', 'w').write(str(key))
open('pts.txt', 'w').write('\n'.join(' '.join('%.3f' % v for v in np.concatenate([P[i], B[i]])) for i in [key] + T) + '\n')"
java -Djava.library.path=cls -cp cls pl.flatraster.LayerCmp 2>&1 | grep -v "^Picked up"
python3 -I ../measure.py
# 0.38: calm points and the lip gain guard (Steps.java, measure_steps.py), at 6 and 2 pictures a second
python3 -I -c "
import numpy as np
P = np.load('pts.npy'); B = np.load('body.npy')
open('allpts.txt', 'w').write('\n'.join('nan' if np.isnan(P[i, 0]) or np.isnan(B[i, 0]) else ' '.join('%.3f' % v for v in np.concatenate([P[i], B[i]])) for i in range(len(P))) + '\n')"
javac -nowarn -cp cls -d cls ../Steps.java 2>&1 | grep -v "^Picked up" || true
for n in 5 15; do
    echo "== every $n frames"
    java -Djava.library.path=cls -cp cls pl.flatraster.Steps $n 2>&1 | grep -v "^Picked up"
    python3 -I ../measure_steps.py raw calm g1.3 g1.6 g2.4 safe1.6 safe2.4 calm_safe1.6 calm_safe1.3
done
