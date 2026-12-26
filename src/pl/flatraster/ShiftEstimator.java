package pl.flatraster;

/** How the background has moved between two grey pictures (the key picture's camera frame and the present one): the camera moved, turned or zoomed.
 *  Brute-force search of whole-pixel shifts by the mean absolute difference over the part that overlaps, left out inside a box (the person); then
 *  turns and zooms near the best shifts (0.36), refined by small steps with in-between pixels read by bilinear interpolation. A shift alone gets a
 *  parabola through the three best neighbours for a fraction of a pixel, as before. Pure Java so it is tested on a computer. */
final class ShiftEstimator {
    /** Turns (degrees) and zooms tried around the best shifts; the refinement then goes in between and a little beyond. */
    private static final int[] TURNS = {-9, -6, -3, 0, 3, 6, 9};
    private static final double[] ZOOMS = {0.88, 0.94, 1.0, 1.06, 1.12};

    /** Returns {dx, dy, turn, zoom}: the content of `key` at p appears in `cur` at c + zoom * R(turn) (p - c) + (dx, dy), c the picture's centre
     *  ((w - 1) / 2, (h - 1) / 2), turn in radians (positive: clockwise on the screen, y pointing down). box: {x0, y0, x1, y1} in pixels to leave out,
     *  or null. range: pixels searched each way. Returns {0, 0, 0, 1} when no movement fits clearly better than none (a flat or noisy background
     *  must not wander), and a plain shift (turn 0, zoom 1) unless the turn or zoom fits clearly better than the best shift. */
    static float[] estimate(byte[] key, byte[] cur, int w, int h, int[] box, int range) { return estimate(key, cur, w, h, box, range, 0, 0); }

    /** The same, the shifts searched range pixels each way around (ox, oy) instead of around no movement (0.49.1: a fast pan, Tracker). */
    static float[] estimate(byte[] key, byte[] cur, int w, int h, int[] box, int range, int ox, int oy) { return estimate(key, cur, w, h, box, range, ox, oy, null, null); }

    /** The same with the person's shape left out instead of a box (0.55): ko marks its pixels in key, co in cur (non-zero), either may be null. A box
     *  round a person close to the camera left nothing to measure, so a pan away from them was not seen at all. */
    static float[] estimate(byte[] key, byte[] cur, int w, int h, int[] box, int range, int ox, int oy, byte[] ko, byte[] co) {
        int n = 2 * range + 1;
        double[][] sad = new double[n][n];
        double best = Double.MAX_VALUE; int bx = ox, by = oy;
        for (int dy = oy - range; dy <= oy + range; dy++) for (int dx = ox - range; dx <= ox + range; dx++) {
            double m = shiftCost(key, cur, w, h, box, ko, co, dx, dy);
            sad[dy - oy + range][dx - ox + range] = m;
            if (m < best) { best = m; bx = dx; by = dy; }
        }
        double zero = ox == 0 && oy == 0 && range >= 0 ? sad[range][range] : shiftCost(key, cur, w, h, box, ko, co, 0, 0);
        if (zero == Double.MAX_VALUE) return new float[]{0, 0, 0, 1};
        boolean shiftFits = best != Double.MAX_VALUE && best <= zero * 0.9 - 0.5;
        float fx = bx, fy = by;
        int ix = bx - ox + range, iy = by - oy + range;                     // the best shift's place in sad
        if (ix > 0 && ix < n - 1) fx += parabola(sad[iy][ix - 1], sad[iy][ix], sad[iy][ix + 1]);
        if (iy > 0 && iy < n - 1) fy += parabola(sad[iy - 1][ix], sad[iy][ix], sad[iy + 1][ix]);
        // turns and zooms: tried near the two best shifts that are local minima (a turned picture's best plain shift can be a little off)
        int[][] cand = new int[2][]; double[] cv = {Double.MAX_VALUE, Double.MAX_VALUE};
        for (int jy = 0; jy < n; jy++) for (int jx = 0; jx < n; jx++) {
            double v = sad[jy][jx]; boolean min = v != Double.MAX_VALUE;
            for (int ey = -1; ey <= 1 && min; ey++) for (int ex = -1; ex <= 1; ex++) {
                int yy = jy + ey, xx = jx + ex;
                if ((ex != 0 || ey != 0) && yy >= 0 && yy < n && xx >= 0 && xx < n && sad[yy][xx] < v) { min = false; break; }
            }
            if (!min) continue;
            int[] at = {jx - range + ox, jy - range + oy};
            if (v < cv[0]) { cv[1] = cv[0]; cand[1] = cand[0]; cv[0] = v; cand[0] = at; }
            else if (v < cv[1]) { cv[1] = v; cand[1] = at; }
        }
        if (cand[0] == null) cand[0] = new int[]{ox, oy};
        double cx = (w - 1) / 2.0, cy = (h - 1) / 2.0;
        double[] m = {0, 0, 0, 1}; double mv = Double.MAX_VALUE;
        for (int[] cs : cand) {
            if (cs == null) continue;
            for (int t : TURNS) for (double z : ZOOMS) {
                if (t == 0 && z == 1.0) continue;
                for (int ey = -1; ey <= 1; ey++) for (int ex = -1; ex <= 1; ex++) {
                    double[] q = {cs[0] + ex, cs[1] + ey, Math.toRadians(t), z};
                    double v = cost(key, cur, w, h, box, ko, co, cx, cy, q, 2, false);
                    if (v < mv) { mv = v; m = q; }
                }
            }
        }
        if (mv == Double.MAX_VALUE) return shiftFits ? new float[]{fx, fy, 0, 1} : new float[]{0, 0, 0, 1};
        double[] steps = {0.5, 0.5, Math.toRadians(1.5), 0.03};
        double mc = cost(key, cur, w, h, box, ko, co, cx, cy, m, 2, true);
        for (int round = 0; round < 4; round++) {
            int st = round < 2 ? 2 : 1;                                       // the first rounds on every other pixel, the fine ones on all
            if (round == 2) mc = cost(key, cur, w, h, box, ko, co, cx, cy, m, 1, true);
            boolean moved = true;
            for (int it = 0; it < 6 && moved; it++) {
                moved = false;
                for (int k = 0; k < 4; k++) for (int sg = -1; sg <= 1; sg += 2) {
                    double[] q = m.clone(); q[k] += sg * steps[k];
                    double v = cost(key, cur, w, h, box, ko, co, cx, cy, q, st, true);
                    if (v < mc) { mc = v; m = q; moved = true; }
                }
            }
            for (int k = 0; k < 4; k++) steps[k] /= 2;
        }
        double shiftCost = shiftFits ? cost(key, cur, w, h, box, ko, co, cx, cy, new double[]{fx, fy, 0, 1}, 1, true) : zero;
        boolean turnFits = mc != Double.MAX_VALUE && mc <= zero * 0.9 - 0.5 && mc <= shiftCost * 0.92 - 0.3;
        if (turnFits) return new float[]{(float) m[0], (float) m[1], (float) m[2], (float) m[3]};
        return shiftFits ? new float[]{fx, fy, 0, 1} : new float[]{0, 0, 0, 1};
    }

    /** Mean absolute difference of `cur` against `key` shifted by whole pixels (dx, dy) over the part that overlaps, outside the box; MAX_VALUE
     *  when less than an eighth of the picture is left to judge. */
    private static double shiftCost(byte[] key, byte[] cur, int w, int h, int[] box, byte[] ko, byte[] co, int dx, int dy) {
        double s = 0; long c = 0;
        for (int y = Math.max(0, dy); y < Math.min(h, h + dy); y++) for (int x = Math.max(0, dx); x < Math.min(w, w + dx); x++) {
            if (box != null && x >= box[0] && x < box[2] && y >= box[1] && y < box[3]) continue;
            if (co != null && co[y * w + x] != 0 || ko != null && ko[(y - dy) * w + (x - dx)] != 0) continue;
            s += Math.abs((cur[y * w + x] & 255) - (key[(y - dy) * w + (x - dx)] & 255)); c++;
        }
        return c > w * h / 8 ? s / c : Double.MAX_VALUE;
    }

    /** How well the movement m {dx, dy, turn, zoom} explains `cur` from `key`: the mean absolute difference outside the box (grey levels), every
     *  pixel, in-between pixels read; MAX_VALUE when too little overlaps. */
    static double residual(byte[] key, byte[] cur, int w, int h, int[] box, float[] m) { return residual(key, cur, w, h, box, m, null, null); }
    static double residual(byte[] key, byte[] cur, int w, int h, int[] box, float[] m, byte[] ko, byte[] co) {
        return cost(key, cur, w, h, box, ko, co, (w - 1) / 2.0, (h - 1) / 2.0, new double[]{m[0], m[1], m[2], m[3]}, 1, true);
    }

    /** Follows the background through a pan (0.49.1): each picture's search starts where the room should be, the last estimate against the same
     *  key plus the last picture's movement (after a new key: that movement alone, the key being the picture before). The same key and picture
     *  asked again give the same answer. */
    static final class Tracker {
        private byte[] key, cur; private float[] est; private float vx, vy;
        /** The last answer was not believed: this one stands in its place, and the next search starts there (0.55). */
        void set(float[] m) { est = m.clone(); vx = 0; vy = 0; }
        float[] estimate(byte[] k, byte[] c, int w, int h, int[] box, int range) { return estimate(k, c, w, h, box, range, null, null); }
        float[] estimate(byte[] k, byte[] c, int w, int h, int[] box, int range, byte[] ko, byte[] co) {
            if (k == c) return new float[]{0, 0, 0, 1};
            if (k == key && c == cur && est != null) return est.clone();
            boolean same = k == key && est != null;
            float px = same ? est[0] + vx : vx, py = same ? est[1] + vy : vy;
            int lx = Math.max(0, w / 2 - range), ly = Math.max(0, h / 2 - range);
            int ox = Math.max(-lx, Math.min(lx, Math.round(px))), oy = Math.max(-ly, Math.min(ly, Math.round(py)));
            float[] m = ShiftEstimator.estimate(k, c, w, h, box, range, ox, oy, ko, co);
            boolean none = m[0] == 0 && m[1] == 0 && m[2] == 0 && m[3] == 1;
            if (none) { vx = 0; vy = 0; } else if (same) { vx = m[0] - est[0]; vy = m[1] - est[1]; } else { vx = m[0]; vy = m[1]; }
            key = k; cur = c; est = m;
            return m.clone();
        }
    }

    /** Mean absolute difference of `cur` against `key` moved by the model m {dx, dy, turn, zoom} over every step-th pixel outside the box whose source
     *  falls inside the key picture; MAX_VALUE when less than an eighth of the picture is left. smooth: bilinear reading, else the nearest pixel. */
    private static double cost(byte[] key, byte[] cur, int w, int h, int[] box, byte[] ko, byte[] cu, double cx, double cy, double[] m, int step, boolean smooth) {
        double co = Math.cos(m[2]) / m[3], si = Math.sin(m[2]) / m[3];        // the inverse: p = c + R(-turn) (q - c - t) / zoom
        double s = 0; long c = 0, all = 0;
        int bx0 = box != null ? box[0] : 0, bx1 = box != null ? box[2] : 0, by0 = box != null ? box[1] : 0, by1 = box != null ? box[3] : 0;
        double dxs = co * step, dys = -si * step, wm = w - 1, hm = h - 1;     // how the source moves for each step along a row
        for (int y = 0; y < h; y += step) {
            double uy = y - cy - m[1], ux = -cx - m[0];
            double px = cx + co * ux + si * uy, py = cy - si * ux + co * uy;  // the source of (0, y)
            boolean inRows = y >= by0 && y < by1;
            for (int x = 0; x < w; x += step, px += dxs, py += dys) {
                all++;
                if (inRows && x >= bx0 && x < bx1) continue;
                if (px < 0 || py < 0 || px > wm || py > hm) continue;
                if (cu != null && cu[y * w + x] != 0 || ko != null && ko[(int) (py + 0.5) * w + (int) (px + 0.5)] != 0) continue;
                int v;
                if (smooth) {
                    int x0 = (int) px, y0 = (int) py; if (x0 > w - 2) x0 = w - 2; if (y0 > h - 2) y0 = h - 2;
                    int ax = (int) ((px - x0) * 256), ay = (int) ((py - y0) * 256), o = y0 * w + x0;
                    int top = (key[o] & 255) * (256 - ax) + (key[o + 1] & 255) * ax, bot = (key[o + w] & 255) * (256 - ax) + (key[o + w + 1] & 255) * ax;
                    v = (top * (256 - ay) + bot * ay + 32768) >> 16;
                } else v = key[(int) (py + 0.5) * w + (int) (px + 0.5)] & 255;
                s += Math.abs((cur[y * w + x] & 255) - v); c++;
            }
        }
        return c > all / 8 ? s / c : Double.MAX_VALUE;
    }

    private static float parabola(double a, double b, double c) {
        if (a == Double.MAX_VALUE || c == Double.MAX_VALUE) return 0;
        double d = a - 2 * b + c;
        return d <= 1e-9 ? 0 : (float) Math.max(-0.5, Math.min(0.5, 0.5 * (a - c) / d));
    }

    /** Grey picture of gw x gh from RGBA (ow x oh): the mean of each block. */
    static byte[] grey(byte[] rgba, int ow, int oh, int gw, int gh) {
        byte[] g = new byte[gw * gh];
        for (int y = 0; y < gh; y++) for (int x = 0; x < gw; x++) {
            int x0 = x * ow / gw, x1 = Math.max(x0 + 1, (x + 1) * ow / gw), y0 = y * oh / gh, y1 = Math.max(y0 + 1, (y + 1) * oh / gh), s = 0, c = 0;
            for (int yy = y0; yy < y1; yy++) for (int xx = x0; xx < x1; xx++) { int o = (yy * ow + xx) * 4; s += ((rgba[o] & 255) * 299 + (rgba[o + 1] & 255) * 587 + (rgba[o + 2] & 255) * 114) / 1000; c++; }
            g[y * gw + x] = (byte) (s / c);
        }
        return g;
    }
}
