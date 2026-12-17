#!/bin/bash
# 0.31 measurement: the face picture against the face in today's key picture, on four key frames of the clip of tools/mesh (run tools/mesh/run.sh
# first: it fetches the clip and finds the face points). The app's real filter makes the key pictures (KeyDump); face.py is the prototype measured
# before FacePicture.java was written; FaceDump runs the app's FacePicture. Writes into tools/face/out. Results of 2026-12-17 in PLAN.md, "0.31".
set -e
cd "$(dirname "$0")"; R=$(cd ../.. && pwd); M=../mesh/out; O=out; mkdir -p $O
[ -s $M/pts.npy ] || { echo "run tools/mesh/run.sh first"; exit 1; }
JH=$(dirname $(dirname $(readlink -f $(which javac))))
gcc -O2 -fPIC -shared -I$JH/include -I$JH/include/linux -o $O/libflat.so $R/jni/flatjni.c $R/jni/exactjni.c $R/jni/pointsjni.c $R/jni/flat.c $R/jni/flatcode.c $R/jni/motion.c $R/jni/smooth.c -lm
javac -nowarn -d $O $R/src/pl/flatraster/{Flat,Exact,FrvWriter,FrvReader,PuppetDraw,FacePicture}.java KeyDump.java FaceDump.java 2>&1 | grep -v "^Picked up" || true
for k in 43 100 150 200; do
  mkdir -p $O/k$k
  for W in 160 320; do java -Djava.library.path=$O -cp $O pl.flatraster.KeyDump $M/niklas_part.yuv $k $W $((W * 3 / 4)) 8 $O/k$k/key_$W.bin > /dev/null 2>&1; done
  echo "== key frame $k (prototype, face.py)"
  python3 -I face.py $M/niklas_part.yuv $M/pts.npy $k $O/k$k | grep -E "as now|ED 20.*K (8|12) "
done
echo "== the face picture's canvas (0.33, edge.py)"
python3 -I edge.py $O 0
