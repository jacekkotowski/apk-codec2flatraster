package pl.flatraster;

/** FramePacer (0.41): pictures at the asked rate from cameras on a frame grid. */
public class FramePacerTest {
    static int fails;
    static void check(boolean ok, String what) { System.out.println((ok ? "ok   " : "FAIL ") + what); if (!ok) fails++; }

    /** Pictures a second and the longest and shortest spacing, for a camera at camFps with a little jitter, over 20 s. */
    static double[] run(double camFps, double fps, long stallAt) {
        FramePacer p = new FramePacer(); java.util.Random r = new java.util.Random(3);
        long last = -1, lo = Long.MAX_VALUE, hi = 0; int n = 0; double per = 1e9 / camFps;
        for (int i = 0; i * per < 20e9; i++) {
            long t = (long) (i * per + r.nextGaussian() * 1e6);
            if (stallAt > 0 && t > stallAt && t < stallAt + 600_000_000L) continue;     // no frames for 0.6 s
            if (!p.take(t, fps)) continue;
            if (last >= 0) { long d = t - last; if (stallAt == 0 || Math.abs(t - stallAt) > 2_000_000_000L) { lo = Math.min(lo, d); hi = Math.max(hi, d); } }
            last = t; n++;
        }
        return new double[]{n / 20.0, hi / 1e6, lo / 1e6};
    }

    public static void main(String[] a) {
        for (double[] c : new double[][]{{15, 6}, {30, 6}, {10, 6}, {15, 2}, {30, 12}, {24, 5}}) {
            double[] o = run(c[0], c[1], 0);
            check(Math.abs(o[0] - c[1]) < 0.1, String.format(java.util.Locale.ROOT, "camera %.0f a second, %.0f pictures a second asked: %.2f a second, spacing %.0f to %.0f ms", c[0], c[1], o[0], o[2], o[1]));
            check(o[1] - o[2] <= 1000 / c[0] + 10, "  spacing varies by at most one camera frame (and the jitter)");
        }
        double[] s = run(15, 6, 5_000_000_000L);
        check(Math.abs(s[0] - 6 * 19.4 / 20) < 0.15 && s[2] > 100, String.format(java.util.Locale.ROOT, "after a 0.6 s stall no burst of pictures: %.2f a second, shortest spacing away from the stall %.0f ms", s[0], s[2]));
        System.exit(fails == 0 ? 0 : 1);
    }
}
