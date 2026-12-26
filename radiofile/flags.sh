# Compile flags and sources of the modem library, for build scripts that have set RF to this folder: only the FreeDV modes in use.
RFFLAGS='-DGIT_HASH="310777b" -DFREEDV_MODE_EN_DEFAULT=0 -DFREEDV_MODE_DATAC1_EN=1 -DFREEDV_MODE_DATAC3_EN=1 -DFREEDV_MODE_DATAC4_EN=1'
# Fast arithmetic: a fifth less work in the search for a signal, which is nearly all of it. The same files come through (test/run.sh).
RFFLAGS="$RFFLAGS -O3 -ffast-math -I$RF/codec2-1.2/src -I$RF/codec2-1.2/generated -I$RF/jni"
RFSRCS="$RF/jni/modem.c $RF/jni/fast.c $(ls $RF/codec2-1.2/src/*.c $RF/codec2-1.2/generated/*.c | tr '\n' ' ')"
