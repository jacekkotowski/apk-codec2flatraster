#!/bin/bash
# Room lines for Sketch (PLAN.md "Room lines for Sketch: measurement"): the app's line coder on the five clips at 320 x 240, by variant.
# Needs out/run_<clip> from run.sh (ink3.py). Prints first key bytes, later keys' median bytes, and line pixels of the first and last map.
set -e
cd "$(dirname "$0")"; R=$(cd ../.. && pwd); O=out; mkdir -p $O/cls
JH=$(dirname $(dirname $(readlink -f $(which javac))))
javac -nowarn -d $O/cls $R/src/pl/flatraster/{Exact,FrvWriter,Flat,Ink}.java InkBytes.java InkRun.java 2>&1 | grep -v "^Picked up" || true
# name | label | C flags | byte cap | map long side
while IFS='|' read -r name label flags cap map; do
  L=$O/lib_$name; mkdir -p $L
  gcc -O2 -fPIC -shared $flags -I$JH/include -I$JH/include/linux -o $L/libflat.so $R/jni/{flatjni,exactjni,pointsjni,flat,flatcode,motion,smooth}.c -lm
  for c in niklas thal kirland tacoma pixel; do
    java -Djava.library.path=$L -cp $O/cls pl.flatraster.InkRun $O/run_$c 320 240 $cap $map 2>/dev/null | awk -v c=$c '{b[NR]=$1; p[NR]=$4} END {printf "%s %d %s %d %d\n", c, b[1], "x", p[1], p[NR]; for(i=2;i<=NR;i++) printf "L %d\n", b[i]}'
  done > $O/lines_$name.txt
  python3 -I - "$O/lines_$name.txt" "$label" <<'PY'
import sys, statistics as st
first, later, p1, p2 = [], [], [], []
for l in open(sys.argv[1]):
    f = l.split()
    if f[0] == 'L': later.append(int(f[1]))
    else: first.append(int(f[1])); p1.append(int(f[3])); p2.append(int(f[4]))
print('%-26s first key %4d B (max %4d) | later median %4d B (max %4d) | line pixels first %5d, last %5d (medians)' % (sys.argv[2], st.median(first), max(first), st.median(later), max(later), st.median(p1), st.median(p2)))
PY
done <<'V'
a|now| |400|160
b|fine map| |400|320
c|more lines| -DINK_LEN=5 -DINK_HI_K10=14|400|160
d|fine map, cap 800| |800|320
e|fine, short, cap 800| -DINK_LEN=5|800|320
f|fine, short, low, cap 800| -DINK_LEN=5 -DINK_HI_K10=14|800|320
V
