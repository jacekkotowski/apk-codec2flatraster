#!/bin/bash
# Ink and watercolour drawn from a Puppet recording (PLAN.md "Sketch"): bash tools/sketch/run.sh rec.frv... -> tools/sketch/out/NAME.mp4 (PLAIN=1: blurred colour fill; PLAIN=2: the owner's layer recipe)
# The output shows a person: out/ is never committed.
set -e
cd "$(dirname "$0")/../.."
O=tools/sketch/out; mkdir -p $O
bash tests/dred/build.sh > /dev/null; cp tests/dred/out/libdred.so $O/
JH=$(dirname $(dirname $(readlink -f $(which javac))))
gcc -O2 -fPIC -shared -I$JH/include -I$JH/include/linux -o $O/libflat.so jni/flatjni.c jni/exactjni.c jni/pointsjni.c jni/flat.c jni/flatcode.c jni/motion.c jni/smooth.c -lm
javac -nowarn -d $O -cp tests/dred/out src/pl/flatraster/{Flat,Exact,ExactEncoder,Points,PuppetDraw,PuppetPlayback,Sketch,MouthTrack,Ink,FacePicture,ShiftEstimator,PictureEncoder,FrvWriter,FrvReader,AudioPlan}.java tools/sketch/SketchRun.java 2>&1 | grep -v "^Picked up" || true
for f in "$@"; do
  n=$(basename "$f" .frv)${PLAIN:+_plain$PLAIN}; mkdir -p "$O/$n"; find "$O/$n" -name 'f*.ppm' -delete
  java ${PLAIN:+-Dplain=$PLAIN} -Djava.library.path=$O -cp $O:tests/dred/out pl.flatraster.SketchRun "$(readlink -f "$f")" "$O/$n" 25 2>&1 | grep -v "^Picked up"
  ffmpeg -loglevel error -y -framerate 25 -i "$O/$n/f%05d.ppm" -pix_fmt yuv420p -vf "scale=trunc(iw/2)*2:trunc(ih/2)*2" "$O/$n.mp4"
done
