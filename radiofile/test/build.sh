#!/bin/bash
# Builds the library for this computer into test/out (radiofile/README.md).
set -e
cd "$(dirname "$0")/.."; RF=.; . ./flags.sh; O=test/out; mkdir -p $O/o; JH=$(dirname $(dirname $(readlink -f $(which javac))))
for f in $RFSRCS; do echo $f; done | xargs -P 4 -I{} bash -c 'o='$O'/o/$(basename {} .c).o; [ $o -nt {} ] || gcc -w -fPIC -DNDEBUG '"$(echo "$RFFLAGS" | sed 's/"/\\"/g')"' -I'$JH'/include -I'$JH'/include/linux -c -o $o {}'
gcc -shared -o $O/libradiofile.so $O/o/*.o -lm
javac -encoding UTF-8 -nowarn -d $O src/pl/radiofile/Fountain.java src/pl/radiofile/Modem.java src/pl/radiofile/RadioFile.java test/*.java 2>&1 | grep -v "^Picked up" || true
