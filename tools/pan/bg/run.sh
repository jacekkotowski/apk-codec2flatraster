#!/bin/bash
# The Puppet background movement of 0.36 (shift, turn, zoom) against 0.35's (shift only) on the clips of tools/pan/out (make them first with
# tools/pan's own steps and synth.py): Follow.java (how well the moved key picture matches later frames) and CamBytes.java (bytes of the camera
# object in the point coder). Results of 2026-12-18 in PLAN.md, "0.36".
set -e
cd "$(dirname "$0")"; R=$(cd ../../.. && pwd); O=$(mktemp -d); P=$R/tools/pan/out
git -C $R show 6db5af2:src/pl/flatraster/ShiftEstimator.java | sed 's/final class ShiftEstimator/final class OldShift/' > $O/OldShift.java
JH=$(dirname $(dirname $(readlink -f $(which javac))))
gcc -O2 -fPIC -shared -I$JH/include -I$JH/include/linux -o $O/libflat.so $R/jni/{flatjni,exactjni,pointsjni,flat,flatcode,motion,smooth}.c -lm
javac -nowarn -d $O $R/src/pl/flatraster/{ShiftEstimator,PuppetDraw,PuppetPlayback,Sketch,EdgeColours,FaceLines,RateLimit,MouthTrack,Ink,FacePicture,Points,Exact,Flat,FrvWriter,FrvReader,PictureEncoder,ExactEncoder}.java $O/OldShift.java Follow.java CamBytes.java 2>&1 | grep -v "^Picked up" || true
for c in "s_turn_5.yuv 480 360" "s_hand_5.yuv 480 360" "s_pan_5.yuv 480 360" "s_shake_5.yuv 480 360" "s_still_5.yuv 480 360" "s_stillturn_5.yuv 480 360" "pixel_part.yuv 320 240" "tacoma_part.yuv 640 480" "kirland_part.yuv 640 480"; do
    set -- $c; [ -s $P/$1 ] || continue
    java -cp $O pl.flatraster.Follow $P/$1 $2 $3 5 60 2>&1 | grep -v "^Picked up"
    java -Djava.library.path=$O -cp $O pl.flatraster.CamBytes $P/$1 $2 $3 5 60 2>&1 | grep -v "^Picked up"
done
