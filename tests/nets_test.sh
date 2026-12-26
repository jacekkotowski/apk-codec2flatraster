#!/bin/bash
# The light nets' own code (0.52: jni/teed.h, jni/netlines.h, Nets.java) and the rate limit on a computer, with memory checks (NetsTest.java).
set -e
cd "$(dirname "$0")/.."
O=$(mktemp -d); JH=$(dirname $(dirname $(readlink -f $(which javac))))
gcc -O1 -ffast-math -g -Wall -Wno-unused-function -fPIC -shared -fsanitize=address,undefined -fno-sanitize-recover=undefined -I$JH/include -I$JH/include/linux -o $O/libflat.so jni/netsjni.c -lm -lpthread
javac -nowarn -d $O src/pl/flatraster/{Nets,RateLimit}.java tools/cues/stub/pl/flatraster/Landmarks.java $(find tools/cues/stub/android -name '*.java') -sourcepath src:tools/cues/stub tests/NetsTest.java 2>&1 | grep -v "^Picked up\|^Note" || true
LD_PRELOAD=$(gcc -print-file-name=libasan.so) ASAN_OPTIONS=detect_leaks=0 java -Djava.library.path=$O -cp $O pl.flatraster.NetsTest assets/teed.bin 2>&1 | grep -v "^Picked up"
exit ${PIPESTATUS[0]}
