#!/bin/bash
# Files through the library's modems and simulated paths, four at a time; each must come back the same. With Codec2 Recorder's repository beside this one,
# also between the library and the Recorder's own code. Needs gcc, a JDK, python3 with numpy. About a minute and a half.
cd "$(dirname "$0")"; bash build.sh || exit 1
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT; export T; R=$(cd ../../../apk-codec2-recorder 2>/dev/null && pwd); [ -f "$R/tests/radio/build.sh" ] && { bash "$R/tests/radio/build.sh" > /dev/null 2>&1; export R; } || R=
python3 -c "
import numpy as np; r=np.random.default_rng(5)
for n,s in (('a.frv',14124),('small.bin',300),('empty.bin',0),('mid.bin',3000)): r.integers(0,256,s,dtype=np.uint8).tofile('$T/'+n)"
one() { # name file speed spare% seed snr path...
  local n=$1 f=$2 m=$3 e=$4; shift 4; local D=$(mktemp -d -p $T) J="java -Xmx400m -Djava.library.path=out -cp out pl.radiofile.RF" O="java -Xmx400m -Djava.library.path=$R/tests/radio/out -cp $R/tests/radio/out pl.dyktafon.RT" a b
  case $m in old*) a=$($O tx ${m#old} $T/$f $D/m $e 2>/dev/null);; *) a=$($J tx ${m#to} $T/$f $D/m $e 2>/dev/null) || a="WRONG LENGTH $a";; esac
  python3 chan.py $D/m $D/c "$@"
  case $m in to*) b=$($O rx $((${m#to} - 1)) $D/c $D/back 2>/dev/null);; *) b=$($J rx $D/c $D/back 2>/dev/null);; esac
  if [ -f $D/back ] && cmp -s $T/$f $D/back && [[ $a != WRONG* ]]; then echo "ok   $n: $a; $b"; else echo "FAIL $n: $a; $b"; fi; rm -rf $D; }
export -f one
{ for m in 1 2; do echo "clean small.bin $m 50 1 99"; done; echo "clean-very-robust empty.bin 3 25 1 99"; echo "clean a.frv 0 25 1 99"
  for s in 1 2 3; do echo "table a.frv 0 50 $s 14 room 10 ppm 60"; echo "handhelds a.frv 0 50 $s 15 room 10 fm room 10 ppm 60"; echo "shortwave a.frv 0 50 $s 10 fade off 30 ppm 30"; echo "shortwave,loudspeakers a.frv 0 50 $s 15 room 10 fade off 30 room 10"; done
  echo "gap-of-15-s a.frv 0 100 1 20 room 10 drop 15"; echo "weak mid.bin 2 100 1 4 fade off 20"
  [ -n "$R" ] && { echo "from-Recorder a.frv old0 50 1 15 room 10 ppm 40"; echo "from-Recorder mid.bin old1 50 2 10 room 10"; echo "to-Recorder a.frv to1 50 3 15 room 10 ppm 40"; echo "to-Recorder mid.bin to2 50 4 10 room 10"; }; } | xargs -P 4 -L 1 bash -c 'one "$@"' _ | tee $T/log
java -Djava.library.path=out -cp out pl.radiofile.RF rx <(python3 -c "
import sys,numpy as np; sys.stdout.buffer.write(np.random.default_rng(1).normal(0,3000,8000*60).astype('<i2').tobytes())") $T/none 2>/dev/null | sed 's/^/noise only: /'
[ -f $T/none ] && { echo "FAIL a file out of noise"; exit 1; }
if grep -q ^FAIL $T/log; then echo FAILED; exit 1; fi; echo "all files came through"
