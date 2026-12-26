#!/bin/bash
# Lip timing against the voice in a Puppet recording (PLAN.md, lips step 1): bash tools/lips/run.sh rec.frv
set -e
cd "$(dirname "$0")/../.."
F=$(readlink -f "$1"); O=tools/lips/out; mkdir -p $O
bash tests/dred/build.sh > /dev/null
JH=$(dirname $(dirname $(readlink -f $(which javac))))
gcc -O2 -fPIC -shared -I$JH/include -I$JH/include/linux -o $O/libflat.so jni/flatjni.c jni/exactjni.c jni/pointsjni.c jni/flat.c jni/flatcode.c jni/motion.c jni/smooth.c -lm
cp tests/dred/out/libdred.so $O/
javac -nowarn -d $O -cp tests/dred/out src/pl/flatraster/{Flat,Exact,ExactEncoder,Points,PuppetDraw,PuppetPlayback,Sketch,EdgeColours,FaceLines,RateLimit,MouthTrack,Ink,FacePicture,ShiftEstimator,PictureEncoder,FrvWriter,FrvReader,AudioPlan}.java tools/lips/Lips.java 2>&1 | grep -v "^Picked up" || true
java -Djava.library.path=$O -cp $O:tests/dred/out pl.flatraster.Lips "$F" $O/voice.raw $O/mouth.csv 2>&1 | grep -v "^Picked up"
python3 tools/lips/timing.py $O/voice.raw $O/mouth.csv
