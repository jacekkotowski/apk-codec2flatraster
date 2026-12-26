package pl.radiofile;

/** The modems (jni/modem.c). All audio is 8 kHz, 16 bit, mono. Needs a thread with a large stack: RadioFile.thread. */
final class Modem {
    static { System.loadLibrary("radiofile"); }
    /** Modes as in RadioFile: 0 fast, 1 to 3 FreeDV's DATAC1, DATAC3 and DATAC4. 0 when it fails. */
    static native long open(int mode, int framesPerBurst);
    static native void close(long h);
    /** Bytes in a frame, samples in a frame, and samples in a burst's opening. The closing (edge returns its length) and the silence after it fill three of these. */
    static native int payload(long h);
    static native int frameN(long h);
    static native int stepN(long h);
    static native int edge(long h, boolean end, short[] out);
    static native int frame(long h, byte[] payload, short[] out);
    /** Takes n samples; writes whole good frames to out, returns how many. */
    static native int receive(long h, short[] in, int n, byte[] out);
    static native boolean sync(long h);
    static native float snr(long h);
}
