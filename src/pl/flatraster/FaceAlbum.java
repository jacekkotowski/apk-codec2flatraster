package pl.flatraster;

import java.util.ArrayList;
import java.util.List;

/** The Puppet face album (0.32): never send the same face twice, and let the points that are sent anyway choose what to show. A warp cannot make
 *  pixels the key picture does not have (teeth, the inside of an open mouth, closed eyes), so those are sent once, as album entries: the face picture
 *  of that moment, changed from the key's face picture only round the mouth and the eyes (FacePicture.entry, a delta picture of tens of bytes).
 *  The recorder sends an entry when no face it has sent is near the present one; the player shows, for every frame, the face nearest to the present
 *  points and warps only that short distance. The choice costs no bits. Nearness: how open the mouth and the eyes are, how wide the mouth is, and
 *  where the nose sits between the eyes (head turn and nod), all in canvas pixels, where the eyes are fixed. */
final class FaceAlbum {
    /** The recorder setting "Face album when recording", off by default: measured on two test clips it showed no gain (PLAN.md, 0.32). Off, the
     *  file is as in 0.31. The player always shows entries a file has. */
    static volatile boolean record = false;
    /** An entry is sent when the nearest face is further than SEND; an entry from another key picture counts OTHER further (its light may differ). */
    static volatile double SEND = 3.5;
    static final double OTHER = 0.75;
    static final long GAP_MS = 400;
    static final int MAX_PER_KEY = 12;

    /** What makes faces differ, from the face points in canvas pixels (FacePicture.mapPoints with toCanvas). Weighted, so plain distance works. */
    static double[] describe(float[] pc) {
        int ed = FacePicture.SHAPE;                                       // the across and down positions below are the same in every shape
        return new double[]{
                1.5 * (pc[31] - pc[29]),                                  // inner lips 15 below 14: the mouth opening
                1.0 * (pc[35] - pc[33]),                                  // outer lips 17 below 16
                0.7 * (pc[26] - pc[24]),                                  // mouth corners 13 and 12: its width
                1.0 * (pc[11] - pc[9]), 1.0 * (pc[15] - pc[13]),          // eyelids: lower below upper, each eye
                0.5 * (pc[36] - FacePicture.cw(ed) / 2.0),                // nose tip across: the head turned
                0.5 * (pc[37] - FacePicture.ey(ed))};                     // nose tip below the eyes: the head nodded
    }

    static double dist(double[] a, double[] b) { double s = 0; for (int i = 0; i < a.length; i++) { double d = a[i] - b[i]; s += d * d; } return Math.sqrt(s); }

    /** The present face points (picture pixels) in canvas pixels, or null. */
    static float[] canvasPoints(float[] face) { return canvasPoints(face, FacePicture.SHAPE); }
    static float[] canvasPoints(float[] face, int shape) {
        if (face == null || face.length < 60) return null;
        double[] m = FacePicture.toCanvas(face, shape);
        return m == null ? null : FacePicture.mapPoints(face, m);
    }

    // ---- recorder --------------------------------------------------------------------------------------------------------------------------

    /** Keeps what the player will have: the key's face picture (the base the entries are coded against) and the faces sent so far. */
    static final class Sender {
        private FacePicture.Built base;
        private final List<double[]> sent = new ArrayList<>();
        private final List<Integer> sentKey = new ArrayList<>();
        private int key = -1, perKey;
        private long lastMs = Long.MIN_VALUE / 2;
        int entries, entryBytes;

        /** A key picture was sent: its face picture (or null if there is no face; then no entries until the next key picture). */
        byte[] key(byte[] rgba, int ow, int oh, float[] face, int w, int h) {
            key++; perKey = 0;
            base = FacePicture.build(rgba, ow, oh, face, w, h);
            if (base == null) return null;
            sent.add(describe(base.pc)); sentKey.add(key);
            return base.packet;
        }

        /** After each picture's points: an album entry if this face is new, else null. */
        byte[] picture(byte[] rgba, int ow, int oh, float[] face, int w, int h, long timeMs) {
            if (base == null || perKey >= MAX_PER_KEY || timeMs - lastMs < GAP_MS) return null;
            float[] pc = canvasPoints(face);
            if (pc == null) return null;
            double[] d = describe(pc);
            if (nearest(d) <= SEND) return null;
            byte[] e = FacePicture.entry(base, rgba, ow, oh, face, w, h);
            if (e == null) return null;
            sent.add(d); sentKey.add(key); perKey++; lastMs = timeMs; entries++; entryBytes += e.length;
            return e;
        }

        private double nearest(double[] d) {
            double best = Double.MAX_VALUE;
            for (int i = 0; i < sent.size(); i++) best = Math.min(best, dist(d, sent.get(i)) + (sentKey.get(i) == key ? 0 : OTHER));
            return best;
        }
    }

    // ---- player ----------------------------------------------------------------------------------------------------------------------------

    /** A face the player has: its canvas (argb, FacePicture.OUTSIDE outside the head), its points in canvas pixels, and the key picture it came with. */
    static final class Entry { int key, shape; int[] canvas; int cw, ch; float[] pc; double[] d; }

    /** The entry nearest to the present face (picture pixels) for key picture number key, or -1. */
    static int choose(List<Entry> album, float[] face, int key) {
        float[] pc = canvasPoints(face);
        if (pc == null || album.isEmpty()) return -1;
        double[] d = describe(pc);
        int best = -1; double bd = Double.MAX_VALUE;
        for (int i = 0; i < album.size(); i++) { Entry e = album.get(i); double v = dist(d, e.d) + (e.key == key ? 0 : OTHER); if (v < bd) { bd = v; best = i; } }
        return best;
    }
}
