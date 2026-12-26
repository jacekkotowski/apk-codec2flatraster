package pl.flatraster;

/** The edge net and the line map on a drawn picture, and the rate limit. The net's match with its original (to 0.00001) was checked once with
 *  tools/cues/teed_export.py. Run by tests/nets_test.sh. */
public class NetsTest {
    static int fails;
    static void check(boolean ok, String what) { System.out.println((ok ? "ok   " : "FAIL ") + what); if (!ok) fails++; }

    public static void main(String[] a) throws Exception {
        int w = 320, h = 240; byte[] f = new byte[4 * w * h], cls = new byte[w * h];   // a grey room, a dark box in it, a person in the lower middle
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int c = 190; if (x >= 30 && x < 90 && y >= 40 && y < 110) c = 60;
            if (y > 90 && Math.abs(x - 200) < 50) { c = 110; cls[y * w + x] = 4; }
            for (int k = 0; k < 3; k++) f[4 * (y * w + x) + k] = (byte) c;
        }
        Nets.load(new java.io.FileInputStream(a[0]));
        Nets.Edges e = Nets.start(f, w, h).get(), e2 = Nets.start(f, w, h).get();
        check(e.e != null && e.e.length == e.w * e.h && e.w == w && e.h == h, "edge net: one value a pixel (" + e.w + " x " + e.h + ")");
        check(java.util.Arrays.equals(e.e, e2.e), "edge net: the same picture gives the same edges");
        int side = 0, flat = 0; for (int y = 60; y < 90; y++) { int m = 0; for (int x = 27; x < 34; x++) m = Math.max(m, e.e[y * w + x] & 255); side += m; flat += e.e[y * w + 60] & 255; }
        check(side / 30 > flat / 30 + 60, "edge net: the box's side stands out (" + side / 30 + ") from its inside (" + flat / 30 + ")");
        byte[] m = Nets.map(e, f, w, h, cls, w, h, w, h, 1); int n = 0, box = 0, edge = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if ((m[y * w + x] & 64) != 0) { n++; if (Math.abs(x - 30) < 4 && y > 45 && y < 105) box++; if (Math.abs(x - 150) < 4 && y > 100) edge++; }
        check(box > 40 && edge > 90, "line map: the box's side (" + box + " of 60) and the person's side (" + edge + " of 139) are lines");
        check(n > 0 && n <= Nets.linePixels * (w + h) / 840 * 11 / 10, "line map: within its budget (" + n + " pixels)");
        check(Nets.map(null, f, w, h, cls, w, h, w, h, 1) == null, "line map: none without edges");
        for (int[] s : new int[][]{{640, 480}, {480, 640}, {161, 97}, {64, 64}}) {      // odd shapes: only that nothing is read or written outside
            byte[] g = new byte[4 * s[0] * s[1]]; new java.util.Random(3).nextBytes(g); Nets.Edges q = Nets.start(g, s[0], s[1]).get(); Nets.map(q, g, s[0], s[1], null, 0, 0, s[0] * 3 / 4, s[1] * 3 / 4, 1);
        }
        check(true, "nets: noise at four sizes");

        RateLimit r = new RateLimit(); long sent = 0; int late = 0, held = 0;     // packets that never stop asking, 10 minutes
        for (long t = 0; t < 600_000; t += 167) {
            r.at(t, 8000);
            r.sent(20); sent += 27; if (t % 10_020 == 0) { r.sent(2500); sent += 2507; }
            if (r.fine()) { r.sent(450); sent += 457; late++; } else held++;
        }
        double bps = sent * 8 / 600.0 + RateLimit.VOICE_BPS;
        check(bps < 8000 * 1.03 && bps > 8000 * 0.95 && held > 0, "rate limit: 8000 asked, " + Math.round(bps) + " bit/s over 10 minutes with the voice");
        r = new RateLimit(); r.at(0, 0); r.sent(1_000_000); r.at(1000, 0); check(r.fine() && r.extra(), "rate limit: none, nothing waits");
        r = new RateLimit(); r.at(0, 8000); r.sent((int) (RateLimit.SAVE * (8000 - RateLimit.VOICE_BPS) / 8) + 100); check(!r.fine() && r.extra(), "rate limit: a small debt holds the regular refresh, not a turn's picture");
        System.out.println(fails == 0 ? "ALL OK" : fails + " FAILED"); System.exit(fails == 0 ? 0 : 1);
    }
}
