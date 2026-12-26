#!/bin/bash
# The camera turned away from a person and back, a face the model misses, a change of light (0.55): the app's sender and player on a drawn scene (PanTest.java).
set -e
cd "$(dirname "$0")/.."
O=$(mktemp -d); trap 'rm -rf "$O"' EXIT; mkdir $O/b $O/d
bash tools/cues/build.sh $O/b; javac -nowarn -d $O/b -cp $O/b tests/PanTest.java 2>&1 | grep -v "^Picked up\|^Note" || true
java -Djava.library.path=$O/b -cp $O/b pl.flatraster.PanTest assets/teed.bin $O/d 2>&1 | grep -v "^Picked up"
exit ${PIPESTATUS[0]}
