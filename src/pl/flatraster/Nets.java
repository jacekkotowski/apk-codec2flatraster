package pl.flatraster;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** The sender's light nets for Rich Sketch's full pictures (0.52, PLAN.md "Rich Sketch and light nets", test B): TEED's edges (58 thousand weights,
 *  jni/teed.h, assets/teed.bin) in place of the app's own edge finder, and MediaPipe's segmentation into hair, skin and clothes (Landmarks) for the
 *  cut-out and the borders between them. This class: the edge net on its own thread, and the line map made of both. */
final class Nets {
    static { System.loadLibrary("flat"); }
    /** The setting "Light nets" (on by default); only used with Rich. */
    static volatile boolean on = true;
    /** Line pixels a full picture at a map of 480 x 360 (the byte budget; in proportion to the map's sides for other sizes). */
    static int linePixels = 5000;
    /** The net sees the frame with this long side. */
    static int LONG = 480;

    private static native byte[] edges(float[] weights, byte[] rgba, int fw, int fh, int w, int h);
    private static native byte[] lines(byte[] rgba, int fw, int fh, byte[] edges, int ew, int eh, byte[] cls, int cw, int ch, int w, int h, int pixels);

    static final class Edges { byte[] e; int w, h; long ms; }

    private static float[] weights;
    static synchronized void load(java.io.InputStream in) throws java.io.IOException {
        if (weights != null) { in.close(); return; }
        try (java.io.DataInputStream d = new java.io.DataInputStream(new java.io.BufferedInputStream(in))) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream(); byte[] t = new byte[8192]; for (int r; (r = d.read(t)) > 0; ) b.write(t, 0, r);
            java.nio.FloatBuffer f = java.nio.ByteBuffer.wrap(b.toByteArray()).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer(); float[] w = new float[f.remaining()]; f.get(w); weights = w;
        }
    }

    private static final ExecutorService pool = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "edges"); t.setDaemon(true); return t; });

    /** Starts the edge net on a frame (not changed until the result is taken). */
    static Future<Edges> start(byte[] rgba, int fw, int fh) {
        return pool.submit(() -> {
            long t0 = System.nanoTime(); Edges r = new Edges(); double s = Math.min(1, (double) LONG / Math.max(fw, fh));
            r.w = Math.max(16, (int) Math.round(fw * s / 8) * 8); r.h = Math.max(16, (int) Math.round(fh * s / 8) * 8);
            float[] w = weights; r.e = w == null ? null : edges(w, rgba, fw, fh, r.w, r.h); r.ms = (System.nanoTime() - t0) / 1_000_000; return r;
        });
    }

    /** The classes of a full frame into r, and the person (every class but the room) as a mask at the models' size (r's long side 320). */
    static void setClasses(Landmarks.Result r, byte[] c, int w, int h) {
        for (int i = 0; i < c.length; i++) if (c[i] < 0 || c[i] > 5) c[i] = 0;
        double s = Math.min(1, 320.0 / Math.max(w, h)); int mw = Math.max(2, (int) Math.round(w * s)), mh = Math.max(2, (int) Math.round(h * s)); byte[] m = new byte[mw * mh];
        for (int y = 0; y < mh; y++) for (int x = 0; x < mw; x++) {
            int n = 0, p = 0; for (int v = y * h / mh; v < Math.max(y * h / mh + 1, (y + 1) * h / mh); v++) for (int u = x * w / mw; u < Math.max(x * w / mw + 1, (x + 1) * w / mw); u++) { n++; if (c[v * w + u] != 0) p++; }
            m[y * mw + x] = (byte) (2 * p > n ? 1 : 0);
        }
        r.classes = c; r.cw = w; r.ch = h; r.mask = m; r.mw = mw; r.mh = mh; r.maskNote = "segmentation " + w + "x" + h;
    }

    /** The line map for Ink (mw x mh: 64 a line, 128 set in all), or null. cls: the segmentation's classes (0 the room), cw x ch, or null. */
    static byte[] map(Edges e, byte[] rgba, int fw, int fh, byte[] cls, int cw, int ch, int mw, int mh, float part) {   // part: of the line pixels (a light picture, 0.57)
        if (e == null || e.e == null) return null;
        return lines(rgba, fw, fh, e.e, e.w, e.h, cls, cw, ch, mw, mh, (int) (linePixels * part) * (mw + mh) / 840);
    }
}
