package pl.flatraster;

/** Diffusion colours (0.48, PLAN.md "Diffusion colours"): the colours just beside the lines, on both sides, so the player's colour stops at a
 *  line with the right colour on each side (diffusion curves, Orzan et al. 2008; edge-based coding, Mainberger and Weickert 2011). The sites
 *  come from the decoded line map on both sides (no positions are sent): in each STEP x STEP cell of the map that holds a line, the line pixel
 *  nearest the cell's centre, and two sites R map pixels to either side across the line's direction there. Each site's colour is sent as a
 *  correction to the coarse key's colour at that pixel (YCbCr in steps of QY and QC), by an adaptive range coder. EDGE packet (type 10):
 *    the range-coded corrections, sites in order, Y then Cb then Cr; a site on a line or outside the picture is skipped by both sides. */
final class EdgeColours {
    static int step = 10;   // PLAN.md "Diffusion colours: measurement": median 511 B a fresh key at 320 x 240 (6: 976, 8: 673)
    /** Rich's line map is twice as fine: the same density on a coarse room would cost four times as much. */
    static int stepRich = 14;
    static int stepFor(boolean rich) { return rich ? stepRich : step; }
    static int offFor(boolean rich) { return rich ? 4 : R; }
    static final int R = 2, QY = 8, QC = 12, LIM = 15;

    /** The sites of a line map (mw x mh, 1 = line, s picture pixels a map pixel) in picture pixels: x, y per site, two sites (one per side) per
     *  cell with a line; -1, -1 where a site falls on a line or outside. */
    static int[] sites(byte[] map, int mw, int mh, int s) { return sites(map, mw, mh, s, step, R); }
    /** st: the cell; off: how far beside the line, map pixels (a fine map needs more: at 2 the edge's own slope is still there). */
    static int[] sites(byte[] map, int mw, int mh, int s, int st, int off) {
        int[] o = new int[16]; int n = 0;
        for (int cy = 0; cy < mh; cy += st) for (int cx = 0; cx < mw; cx += st) {
            double mx = cx + (st - 1) / 2.0, my = cy + (st - 1) / 2.0, bd = 1e9; int bx = -1, by = -1;
            for (int y = cy; y < Math.min(mh, cy + st); y++) for (int x = cx; x < Math.min(mw, cx + st); x++)
                if (map[y * mw + x] != 0) { double d = (x - mx) * (x - mx) + (y - my) * (y - my); if (d < bd) { bd = d; bx = x; by = y; } }
            if (bx < 0) continue;
            double sxx = 0, syy = 0, sxy = 0;                                     // the line's direction: the spread of its pixels nearby
            for (int dy = -3; dy <= 3; dy++) for (int dx = -3; dx <= 3; dx++) {
                int x = bx + dx, y = by + dy;
                if (x >= 0 && y >= 0 && x < mw && y < mh && map[y * mw + x] != 0) { sxx += dx * dx; syy += dy * dy; sxy += dx * dy; }
            }
            double a = 0.5 * Math.atan2(2 * sxy, sxx - syy), nx = -Math.sin(a), ny = Math.cos(a);
            if (nx < -1e-9 || (Math.abs(nx) <= 1e-9 && ny < 0)) { nx = -nx; ny = -ny; }
            if (n + 4 > o.length) o = java.util.Arrays.copyOf(o, o.length * 2);
            for (int side = 1; side >= -1; side -= 2) {
                int x = (int) Math.round(bx + side * off * nx), y = (int) Math.round(by + side * off * ny);
                boolean ok = x >= 0 && y >= 0 && x < mw && y < mh && map[y * mw + x] == 0;
                o[n++] = ok ? x * s + s / 2 : -1; o[n++] = ok ? y * s + s / 2 : -1;
            }
        }
        return java.util.Arrays.copyOf(o, n);
    }

    /** Rich: colour places on both sides of the person's outline, OUT picture pixels from it, one pair a cell of stepRich. Both sides know the mask,
     *  so only the colours are sent. Without them the coarse squares of the wall colour the hair along a thin head (tools/cues, 2026-12-25). */
    static final int OUT = 5;
    static int[] rimSites(byte[] m, int w, int h) {
        if (m == null) return new int[0];
        int[] o = new int[64]; int n = 0, st = stepRich;
        for (int cy = 0; cy < h; cy += st) for (int cx = 0; cx < w; cx += st) {
            double mx = cx + (st - 1) / 2.0, my = cy + (st - 1) / 2.0, bd = 1e9; int bx = -1, by = -1;
            for (int y = Math.max(1, cy); y < Math.min(h - 1, cy + st); y++) for (int x = Math.max(1, cx); x < Math.min(w - 1, cx + st); x++) {
                int i = y * w + x; if (m[i] == 0 || (m[i - 1] != 0 && m[i + 1] != 0 && m[i - w] != 0 && m[i + w] != 0)) continue;
                double d = (x - mx) * (x - mx) + (y - my) * (y - my); if (d < bd) { bd = d; bx = x; by = y; }
            }
            if (bx < 0) continue;
            double nx = 0, ny = 0;                                                // towards the person
            for (int dy = -4; dy <= 4; dy++) for (int dx = -4; dx <= 4; dx++) { int x = bx + dx, y = by + dy; if (x >= 0 && y >= 0 && x < w && y < h) { int v = m[y * w + x] != 0 ? 1 : -1; nx += v * dx; ny += v * dy; } }
            double l = Math.hypot(nx, ny); if (l < 1) continue;
            if (n + 4 > o.length) o = java.util.Arrays.copyOf(o, 2 * o.length);
            for (int side = 1; side >= -1; side -= 2) {
                int x = (int) Math.round(bx + side * OUT * nx / l), y = (int) Math.round(by + side * OUT * ny / l); boolean ok = x >= 0 && y >= 0 && x < w && y < h && (m[y * w + x] != 0) == (side > 0);
                o[n++] = ok ? x : -1; o[n++] = ok ? y : -1;
            }
        }
        return java.util.Arrays.copyOf(o, n);
    }

    /** Line sites, then face sites (0.48.1): fixed places of the face from the key's face points (or none), so its shading is kept where it
     *  has no lines (the owner: the shade on the upper lid under the brow). */
    static int[] join(int[] a, int[] b) { int[] o = java.util.Arrays.copyOf(a, a.length + b.length); System.arraycopy(b, 0, o, a.length, b.length); return o; }

    /** The number of face sites the sender appended (the packet's first byte): the player uses its own face sites only if it has as many, else
     *  the line sites alone (the face sites come last, so their colours are simply not read). */
    /** The sites outside keep (w x h) only (a strip key, 0.49): the others become -1, -1, as both sides do. */
    static int[] only(int[] sites, boolean[] keep, int w) {
        int[] o = sites.clone();
        for (int i = 0; i + 1 < o.length; i += 2) if (o[i] >= 0 && keep[o[i + 1] * w + o[i]]) { o[i] = -1; o[i + 1] = -1; }
        return o;
    }
    static int faces(byte[] d) { int v = d == null || d.length == 0 ? -1 : d[0] & 255; return v == 0 || v == FACE_SITES ? v : -1; }
    /** faceSites' count. A first byte other than 0 or this: a packet made by 0.48, without the byte (read as such, without face sites). */
    static final int FACE_SITES = 12;

    /** Places on the face (Landmarks.FACE_IDX order, picture pixels): each upper lid under its brow (twice), under each eye, beside the nose,
     *  the cheeks, the chin, the forehead; -1, -1 outside the picture. */
    static int[] faceSites(float[] f, int w, int h) {
        if (f == null || f.length < 60) return new int[0];
        double lx = (f[0] + f[2]) / 2, ly = (f[1] + f[3]) / 2, rx = (f[4] + f[6]) / 2, ry = (f[5] + f[7]) / 2, ed = Math.hypot(rx - lx, ry - ly);
        if (ed < 4) return new int[0];
        double ux = (rx - lx) / ed, uy = (ry - ly) / ed, vx = -uy, vy = ux;                 // along the eyes, and down the face
        double[][] p = {
            {(f[18] + f[8]) / 2, (f[19] + f[9]) / 2}, {(f[22] + f[10]) / 2, (f[23] + f[11]) / 2},         // upper lids under the brows (middle)
            {(f[16] + f[0]) / 2, (f[17] + f[1]) / 2}, {(f[20] + f[6]) / 2, (f[21] + f[7]) / 2},           // and towards the outer corners
            {f[10] + 0.28 * ed * vx, f[11] + 0.28 * ed * vy}, {f[14] + 0.28 * ed * vx, f[15] + 0.28 * ed * vy},   // under the eyes
            {f[36] - 0.28 * ed * ux, f[37] - 0.28 * ed * uy}, {f[36] + 0.28 * ed * ux, f[37] + 0.28 * ed * uy},   // beside the nose
            {f[24] - 0.3 * ed * ux - 0.35 * ed * vx, f[25] - 0.3 * ed * uy - 0.35 * ed * vy}, {f[26] + 0.3 * ed * ux - 0.35 * ed * vx, f[27] + 0.3 * ed * uy - 0.35 * ed * vy},   // cheeks
            {(f[34] + f[38]) / 2, (f[35] + f[39]) / 2},                                                     // chin
            {(lx + rx) / 2 - 0.75 * ed * vx, (ly + ry) / 2 - 0.75 * ed * vy}};                               // forehead
        int[] o = new int[2 * FACE_SITES];
        for (int i = 0; i < p.length; i++) {
            int x = (int) Math.round(p[i][0]), y = (int) Math.round(p[i][1]); boolean ok = x >= 0 && y >= 0 && x < w && y < h;
            o[2 * i] = ok ? x : -1; o[2 * i + 1] = ok ? y : -1;
        }
        return o;
    }

    private static int[] ycc(int c) { int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255, y = (r * 3 + g * 6 + b) / 10; return new int[]{y, b - y, r - y}; }
    private static int rgb(int y, int cb, int cr) {
        int r = cr + y, b = cb + y, g = (10 * y - 3 * r - b) / 6;
        return 0xff000000 | clamp(r) << 16 | clamp(g) << 8 | clamp(b);
    }
    private static int clamp(int v) { return v < 0 ? 0 : v > 255 ? 255 : v; }

    /** The EDGE packet: sites from sites(); col(x, y) the camera's colour there (argb); key the coarse key picture as the player has it (w wide).
     *  Returns null when there are no sites. */
    static byte[] encode(int[] sites, int nFace, java.util.function.IntBinaryOperator col, int[] key, int w) {
        if (sites.length == 0) return null;
        Rc.Enc e = new Rc.Enc(); e.out.write(nFace); Rc.Model[] m = models(); int[] prev = new int[3];
        for (int i = 0; i < sites.length; i += 2) {
            if (sites[i] < 0) continue;
            int[] v = ycc(col.applyAsInt(sites[i], sites[i + 1])), p = ycc(key[sites[i + 1] * w + sites[i]]);
            for (int k = 0; k < 3; k++) {
                int q = Math.max(-LIM, Math.min(LIM, Math.round((v[k] - p[k]) / (float) (k == 0 ? QY : QC))));
                e.put(m[3 * k + Math.min(2, Math.abs(prev[k]))], q + LIM); prev[k] = q;
            }
        }
        return e.finish();
    }

    /** The colours at the sites (argb, 0 for a skipped site), or null for a damaged packet. */
    static int[] decode(byte[] d, int[] sites, int[] key, int w) {
        if (d == null) return null;
        int[] o = new int[sites.length / 2]; Rc.Dec r = new Rc.Dec(d, faces(d) >= 0 ? 1 : 0); Rc.Model[] m = models(); int[] prev = new int[3];
        for (int i = 0; i < sites.length; i += 2) {
            if (sites[i] < 0) continue;
            int[] p = ycc(key[sites[i + 1] * w + sites[i]]), v = new int[3];
            for (int k = 0; k < 3; k++) { int q = r.get(m[3 * k + Math.min(2, Math.abs(prev[k]))]) - LIM; prev[k] = q; v[k] = p[k] + q * (k == 0 ? QY : QC); }
            o[i / 2] = rgb(v[0], v[1], v[2]);
        }
        return r.bad ? null : o;
    }

    private static Rc.Model[] models() { Rc.Model[] m = new Rc.Model[9]; for (int i = 0; i < 9; i++) m[i] = new Rc.Model(2 * LIM + 1); return m; }

    /** A small adaptive range coder (carry-less, after Subbotin) for this packet. */
    static final class Rc {
        static final long TOP = 1L << 24, BOT = 1L << 16, MASK = 0xffffffffL;
        static final class Model {
            final int[] f; int tot;
            Model(int n) { f = new int[n]; java.util.Arrays.fill(f, 1); tot = n; }
            void up(int s) { f[s] += 24; tot += 24; if (tot > BOT - 32) { tot = 0; for (int i = 0; i < f.length; i++) { f[i] = (f[i] + 1) >> 1; tot += f[i]; } } }
        }
        static final class Enc {
            long low, range = MASK; final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            void put(Model m, int s) {
                int c = 0; for (int i = 0; i < s; i++) c += m.f[i];
                range /= m.tot; low = (low + c * range) & MASK; range *= m.f[s]; norm(); m.up(s);
            }
            private void norm() {
                while (true) {
                    if (((low ^ (low + range)) & MASK) >= TOP) { if (range >= BOT) break; range = (-low) & (BOT - 1); }
                    out.write((int) (low >>> 24)); low = (low << 8) & MASK; range = (range << 8) & MASK;
                }
            }
            byte[] finish() { for (int i = 0; i < 4; i++) { out.write((int) (low >>> 24)); low = (low << 8) & MASK; } return out.toByteArray(); }
        }
        static final class Dec {
            final byte[] d; int pos; long low, range = MASK, code; boolean bad;
            Dec(byte[] d, int from) { this.d = d; pos = from; for (int i = 0; i < 4; i++) code = (code << 8) | next(); }
            private int next() { if (pos < d.length) return d[pos++] & 255; if (pos++ > d.length + 4) bad = true; return 0; }
            int get(Model m) {
                range /= m.tot; long v = ((code - low) & MASK) / range;
                if (v >= m.tot) { bad = true; v = m.tot - 1; }
                int s = 0, c = 0; while (c + m.f[s] <= v) c += m.f[s++];
                low = (low + c * range) & MASK; range *= m.f[s];
                while (true) {
                    if (((low ^ (low + range)) & MASK) >= TOP) { if (range >= BOT) break; range = (-low) & (BOT - 1); }
                    code = ((code << 8) | next()) & MASK; low = (low << 8) & MASK; range = (range << 8) & MASK;
                }
                m.up(s); return s;
            }
        }
    }
}
