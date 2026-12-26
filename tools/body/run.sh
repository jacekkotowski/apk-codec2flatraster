#!/bin/bash
# Body in coarse colours (PLAN.md): bash tools/body/run.sh rec.frv... (the owner's recordings are not committed)
set -e
cd "$(dirname "$0")/../.."
O=tools/body/out; mkdir -p $O
JH=$(dirname $(dirname $(readlink -f $(which javac))))
gcc -O2 -fPIC -shared -I$JH/include -I$JH/include/linux -o $O/libflat.so jni/flatjni.c jni/exactjni.c jni/pointsjni.c jni/flat.c jni/flatcode.c jni/motion.c jni/smooth.c -lm
bash tests/dred/build.sh > /dev/null; cp tests/dred/out/libdred.so $O/
javac -nowarn -d $O -cp tests/dred/out src/pl/flatraster/{Flat,Exact,ExactEncoder,Points,PuppetDraw,PuppetPlayback,Sketch,EdgeColours,FaceLines,RateLimit,MouthTrack,Ink,FacePicture,ShiftEstimator,PictureEncoder,FrvWriter,FrvReader,AudioPlan}.java tools/body/BodyRun.java 2>&1 | grep -v "^Picked up" || true
for f in "$@"; do java -Djava.library.path=$O -cp $O:tests/dred/out pl.flatraster.BodyRun "$(readlink -f "$f")" $O/$(basename "$f" .frv) 2>&1 | grep -v "^Picked up"; done
