#!/bin/bash
# The app's sender and player on a computer with stand-ins for the camera and the models: build.sh outdir [commit] (a commit: that version's code)
set -e
R=$(cd "$(dirname "$0")/../.." && pwd); O=$1; S=$R; mkdir -p $O
if [ -n "$2" ]; then S=$O/src; mkdir -p $S; git -C $R archive $2 src jni | tar x -C $S; fi
JH=$(dirname $(dirname $(readlink -f $(which javac))))
NC=""; [ -f $S/jni/netsjni.c ] && { gcc -O3 -ffast-math -fPIC -I$JH/include -I$JH/include/linux -c -o $O/nets.o $S/jni/netsjni.c; NC=$O/nets.o; }
gcc -O2 -fPIC -shared -I$JH/include -I$JH/include/linux -o $O/libflat.so $S/jni/{flatjni,exactjni,pointsjni,flat,flatcode,motion,smooth}.c $NC -lm -lpthread
F=""; for c in Flat Exact ExactEncoder Points PuppetDraw PuppetPlayback PuppetEncoder CameraAware Sketch EdgeColours FaceLines Nets RateLimit MouthTrack Ink FacePicture ShiftEstimator PictureEncoder FrvWriter FrvReader; do [ -f $S/src/pl/flatraster/$c.java ] && F="$F $S/src/pl/flatraster/$c.java"; done
T=$R/tools/cues
[ -f $S/src/pl/flatraster/FaceLines.java ] || true
javac -nowarn -d $O $F $(find $T/stub -name '*.java') $T/*.java 2>&1 | grep -v "^Picked up\|^Note" || true
