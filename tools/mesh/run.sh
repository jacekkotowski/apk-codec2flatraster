#!/bin/bash
# The Puppet warp of 0.29 (thin-plate spline) against 0.30's (triangle mesh) on real frames: MediaPipe's face points on the first 8 s of a public
# talking-head clip (aom-test-data, the same bucket as tools/edge), key picture = the frame with the mouth most closed in the first 2 s, every third
# frame warped from it by both versions of PuppetDraw and compared with the real frame. Needs tools/edge/requirements.txt, get_models.sh, libegl1.
# Writes into tools/mesh/out (not committed: faces of real people). Results of 2026-12-17 in PLAN.md, "0.30".
set -e
cd "$(dirname "$0")"; R=$(cd ../.. && pwd); O=out; mkdir -p $O/old $O/new $O/src_old/pl/flatraster
bash ../edge/get_models.sh > /dev/null
[ -s $O/niklas_part.yuv ] || curl -sS -r 0-110591999 -o $O/niklas_part.yuv https://storage.googleapis.com/aom-test-data/niklas_640_480_30.yuv
[ -s $O/pts.npy ] || python3 -I marks.py $O/niklas_part.yuv ../edge/out/models/face_landmarker.task $O 2>/dev/null || [ -s $O/pts.npy ]
git -C $R show ${OLD:-519b41c}:src/pl/flatraster/PuppetDraw.java > $O/src_old/pl/flatraster/PuppetDraw.java     # 0.29, the last spline
javac -nowarn -d $O/old $O/src_old/pl/flatraster/PuppetDraw.java WarpCmp.java 2>&1 | grep -v "^Picked up" || true
javac -nowarn -d $O/new $R/src/pl/flatraster/PuppetDraw.java WarpCmp.java 2>&1 | grep -v "^Picked up" || true
cd $O && python3 -I -c "
import numpy as np
F = np.load('frames.npy'); P = np.load('pts.npy'); gap = P[:, 31] - P[:, 29]; key = int(np.argmin(gap[:60]))
(F[key].astype(np.uint32) @ np.array([1 << 16, 1 << 8, 1], np.uint32) | 0xff000000).astype('<u4').tofile('key.bin')
T = [i for i in range(0, len(F), 3) if i != key]; np.save('T.npy', np.array(T)); open('key.txt', 'w').write(str(key))
open('pts.txt', 'w').write('\n'.join(' '.join('%.3f' % v for v in P[i]) for i in [key] + T) + '\n')"
mkdir -p w_old w_new
echo "0.29 spline: $(java -cp old pl.flatraster.WarpCmp w_old 2>&1 | grep -v '^Picked up')"
echo "0.30 mesh:   $(java -cp new pl.flatraster.WarpCmp w_new 2>&1 | grep -v '^Picked up')"
python3 -I ../measure.py w_old w_new
