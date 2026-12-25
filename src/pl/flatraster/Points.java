package pl.flatraster;

/** The landmark point coder in jni/motion.c (byte-identical with tools/edge/motion.py). Objects of n[o] points; coordinates are integer units;
 *  one instance codes, or decodes, one stream of pictures: reset() at every key picture on both sides. */
final class Points implements java.io.Closeable {
    static { System.loadLibrary("flat"); }
    private static native long create(int[] n, int alpha);
    private static native void destroy(long h);
    private static native void reset(long h);
    private static native int encode(long h, int[] present, int[] units, byte[] out);
    private static native int decode(long h, byte[] data, int len, int[] present, int[] units);

    final int objects, points;
    private final int[] sizes;
    private long handle;
    private final byte[] buf = new byte[4096];
    private final int[][] step;

    /** units as the decoder will get them back (each point rounded to its step), without coding. */
    void round(int[] present, int[] units) { scale(present, units, true); scale(present, units, false); }

    /** units of the present objects (in order) into coded steps (to: true) or back. */
    private void scale(int[] present, int[] units, boolean to) {
        int k = 0;
        for (int o = 0; o < objects; o++) {
            if (present[o] == 0) continue;
            for (int j = 0; j < sizes[o]; j++) for (int c = 0; c < 2; c++, k++) {
                if (k >= units.length) return;
                int s = step[o][j]; if (s == 1) continue;
                units[k] = to ? (int) Math.round(units[k] / (double) s) : Math.min(1023, units[k] * s);
            }
        }
    }

    Points(int[] sizes) { this(sizes, java.util.Arrays.equals(sizes, PuppetDraw.SIZES) || java.util.Arrays.equals(sizes, PuppetDraw.SIZES_RICH)); }

    /** coarse (0.48.3, Puppet files of version 8): the face's points are coded in steps of 2 units (the eyelids 4 to 7, 0.48.4, and the mouth
     *  corners and inner lips 12 to 15 in single units: the owner saw his open eyes drawn shut) and the body's in steps of 4, so the detector's
     *  scatter costs fewer bits (on the owner's recordings 26% fewer bytes;
     *  each point within 1 unit of the detector's on the face, 2 on the body). */
    Points(int[] sizes, boolean coarse) {
        this.sizes = sizes.clone(); objects = sizes.length;
        step = new int[objects][];
        for (int o = 0; o < objects; o++) { step[o] = new int[sizes[o]]; java.util.Arrays.fill(step[o], 1); }
        if (coarse) { for (int j = 0; j < sizes[0]; j++) step[0][j] = (j >= 4 && j <= 7) || (j >= 12 && j <= 15) ? 1 : 2; if (objects > 1) java.util.Arrays.fill(step[1], 4); }
        int t = 0; for (int s : sizes) t += s; points = t;
        handle = create(sizes, 0);
        if (handle == 0) throw new IllegalStateException("could not make the point coder");
    }

    void reset() { reset(handle); }

    /** present[o]: object o is in this picture; units: the points of the present objects in order (x, y each). Returns the coded bytes, or null.
     *  units is changed to what the decoder gets back (coarse: each point rounded to its step). */
    byte[] encode(int[] present, int[] units) {
        scale(present, units, true);
        int n = encode(handle, present, units, buf);
        scale(present, units, false);
        return n < 0 ? null : java.util.Arrays.copyOf(buf, n);
    }

    /** Decodes into present (length = objects) and units (length at least points * 2; only the present objects' points are filled, in order). */
    boolean decode(byte[] data, int[] present, int[] units) {
        if (units.length < points * 2 || decode(handle, data, data.length, present, units) != 0) return false;
        scale(present, units, false); return true;
    }

    @Override public void close() { if (handle != 0) { destroy(handle); handle = 0; } }
}
