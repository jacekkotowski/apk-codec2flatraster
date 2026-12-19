#!/bin/bash
# Ink lines on the Puppet background against today's coarse colour room (PLAN.md "Ink lines"). Needs the clips of tools/mesh and tools/pan
# (run their run.sh first) and the pose model of tools/layer. Writes tools/ink/out (not committed: people in the clips).
set -e
cd "$(dirname "$0")"; R=$(cd ../.. && pwd); O=out; mkdir -p $O/cls
JH=$(dirname $(dirname $(readlink -f $(which javac))))
gcc -O2 -fPIC -shared -I$JH/include -I$JH/include/linux -o $O/cls/libflat.so $R/jni/{flatjni,exactjni,pointsjni,flat,flatcode,motion,smooth}.c -lm
javac -nowarn -d $O/cls $R/src/pl/flatraster/{Exact,FrvWriter,Flat,Ink}.java InkBytes.java InkRun.java 2>&1 | grep -v "^Picked up" || true
python3 -I ink.py "$(pwd)/$O" 2>&1 | grep -v -E "^(W0000|I0000|INFO|WARNING)" 
python3 -I ink2.py "$(pwd)/$O" 2>&1 | grep -v -E "^(W0000|I0000|INFO|WARNING)"
python3 -I ink3.py "$(pwd)/$O" 2>&1 | grep -v -E "^(W0000|I0000|INFO|WARNING)"
