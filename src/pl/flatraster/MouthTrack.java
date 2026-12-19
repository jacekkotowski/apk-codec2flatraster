package pl.flatraster;

import java.util.ArrayList;
import java.util.List;

/** The mouth between pictures (0.42), for lip reading: a p, b or m shuts the lips for 100 to 200 ms, often between two pictures at 6 a second.
 *  The recorder runs the face model alone on the camera frames between pictures and measures the mouth opening (inner lips apart, across the face,
 *  divided by the eye distance). Of those samples it sends only the ones the player could not guess by drawing a straight line between the two
 *  pictures (Douglas-Peucker, THR of the eye distance), in a MOUTH packet after the later picture's POINTS packet: per sample one byte "this many
 *  10 ms before the packet" and one byte the opening in 1/256 of the eye distance. The player opens or shuts the interpolated lips to the line through
 *  the pictures and the samples: the lower lip and the chin take two thirds of the change, the upper lip one third. Pure Java, tested on a computer. */
final class MouthTrack {
    /** A sample is sent if the straight line misses it by more than this share of the eye distance (about 1 pixel at an eye distance of 36). */
    static final float THR = 0.03f;
    static final int[] UPPER = {14, 26, 27, 16, 22, 23}, LOWER = {15, 28, 29, 17, 24, 25, 19};
    private static final float UP_SHARE = 1f / 3;

    /** Unit vector down the face (across the eye line, towards the chin), or null. Face points in pixels (PuppetDraw face subset). */
    static float[] down(float[] f) {
        if (f == null || f.length < 60) return null;
        float lx = (f[0] + f[2]) / 2, ly = (f[1] + f[3]) / 2, rx = (f[4] + f[6]) / 2, ry = (f[5] + f[7]) / 2;
        float ex = rx - lx, ey = ry - ly, e = (float) Math.hypot(ex, ey);
        if (!(e > 1e-3f)) return null;
        float dx = -ey / e, dy = ex / e;
        if (dx * (f[38] - (lx + rx) / 2) + dy * (f[39] - (ly + ry) / 2) < 0) { dx = -dx; dy = -dy; }   // towards the chin (point 19)
        return new float[]{dx, dy, e};
    }

    /** Mouth opening divided by the eye distance (inner lips 14 and 15, measured down the face, never below 0); NaN without a face. */
    static float ratio(float[] f) {
        float[] d = down(f);
        if (d == null) return Float.NaN;
        return Math.max(0f, (d[0] * (f[30] - f[28]) + d[1] * (f[31] - f[29])) / d[2]);
    }

    /** The samples worth sending between the pictures at t0 (opening r0) and t1 (r1), as a MOUTH packet, or null if the line through the two pictures
     *  already passes within THR of all of them. ts ascending, all between t0 and t1; at most 255 x 10 ms before t1. */
    static byte[] encode(long t0, float r0, long t1, float r1, long[] ts, float[] rs, int n) {
        if (n <= 0 || Float.isNaN(r0) || Float.isNaN(r1) || t1 <= t0) return null;
        long[] t = new long[n + 2]; float[] r = new float[n + 2]; int m = 0;
        t[m] = t0; r[m++] = r0;
        for (int i = 0; i < n; i++) if (ts[i] > t0 && ts[i] < t1 && t1 - ts[i] <= 2550 && !Float.isNaN(rs[i])) { t[m] = ts[i]; r[m++] = Math.min(255 / 256f, rs[i]); }
        t[m] = t1; r[m++] = r1;
        boolean[] keep = new boolean[m];
        simplify(t, r, 0, m - 1, keep);
        int k = 0; for (int i = 1; i < m - 1; i++) if (keep[i]) k++;
        if (k == 0) return null;
        byte[] out = new byte[2 * k]; int o = 0;
        for (int i = 1; i < m - 1; i++) if (keep[i]) {
            out[o++] = (byte) Math.max(1, Math.min(255, Math.round((t1 - t[i]) / 10f)));
            out[o++] = (byte) Math.round(r[i] * 256);
        }
        return out;
    }

    private static void simplify(long[] t, float[] r, int a, int b, boolean[] keep) {
        if (b - a < 2) return;
        float worst = THR; int at = -1;
        for (int i = a + 1; i < b; i++) {
            float line = r[a] + (r[b] - r[a]) * (t[i] - t[a]) / (float) (t[b] - t[a]);
            float miss = Math.abs(r[i] - line);
            if (miss > worst) { worst = miss; at = i; }
        }
        if (at < 0) return;
        keep[at] = true;
        simplify(t, r, a, at, keep); simplify(t, r, at, b, keep);
    }

    /** A MOUTH packet read back: sample times (ascending) and openings. */
    static final class Samples { final long[] t; final float[] r; Samples(long[] t, float[] r) { this.t = t; this.r = r; } }
    static Samples decode(byte[] d, long t1) {
        if (d == null || d.length < 2) return null;
        int n = d.length / 2; List<long[]> l = new ArrayList<>();
        for (int i = 0; i < n; i++) l.add(new long[]{t1 - 10L * (d[2 * i] & 255), d[2 * i + 1] & 255});
        l.sort((x, y) -> Long.compare(x[0], y[0]));
        long[] t = new long[n]; float[] r = new float[n];
        for (int i = 0; i < n; i++) { t[i] = l.get(i)[0]; r[i] = l.get(i)[1] / 256f; }
        return new Samples(t, r);
    }

    /** The opening at time `ms` between the pictures at ta (ra) and tb (rb), along the line through them and the samples. */
    static float at(long ms, long ta, float ra, long tb, float rb, Samples s) {
        long pt = ta; float pr = ra;
        int n = s == null ? 0 : s.t.length;
        for (int i = 0; i <= n; i++) {
            long nt = i < n ? s.t[i] : tb; float nr = i < n ? s.r[i] : rb;
            if (nt <= pt) continue;
            if (ms <= nt) return pr + (nr - pr) * Math.max(0, ms - pt) / (float) (nt - pt);
            pt = nt; pr = nr;
        }
        return rb;
    }

    /** The face points with the mouth opened or shut to opening `r` (a copy); the points as they are if there is no face. */
    static float[] apply(float[] f, float r) {
        float[] d = down(f);
        if (d == null || Float.isNaN(r)) return f;
        float cur = ratio(f), delta = (r - cur) * d[2];
        float[] o = f.clone();
        for (int i : UPPER) { o[2 * i] -= d[0] * delta * UP_SHARE; o[2 * i + 1] -= d[1] * delta * UP_SHARE; }
        for (int i : LOWER) { o[2 * i] += d[0] * delta * (1 - UP_SHARE); o[2 * i + 1] += d[1] * delta * (1 - UP_SHARE); }
        return o;
    }
}
