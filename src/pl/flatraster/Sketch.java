package pl.flatraster;

/** Puppet as ink and watercolour (0.46): the player draws, it does not warp. The face points become brush lines (eyes as lids with a pupil, a
 *  closed eye as one line, brows, nose, lips with the open mouth filled, jaw), the person mask an outline, the key picture two soft washes of
 *  colour (the person's and the room's, kept apart), and the room's ink lines stay on the room's wash. The person's wash and outline follow the
 *  eyes (turn, scale, shift), the room follows the camera. Lines are drawn at a scale above the picture size: they need no pixels from the
 *  sender, so a Sketch recording sends the key as coarse colour squares only and no face picture (PuppetEncoder.sketch).
 *  Looked at first on the owner's recordings (tools/sketch, PLAN.md "Sketch: a look first"): "They read as me". Pure Java, so it runs in tests. */
final class Sketch {
    static final int PAPER = 0xf3ede0, INK = 0x2a2520, CELLS = 16, MAX_PIXELS = 300_000;

    /** What one key picture gives: the room's and the person's washes (w x h, rgb), the person's soft outline weight (null without a mask),
     *  and the face points the key shows. */
    static final class Key { int[] room, person; byte[] alpha, line, pink; float[] ref; float eyeRef; }   // eyeRef: the eyes' usual opening (0.48.5)   // pink: the person's own lines (0.47), drawn with the person

    /** The output is the picture size times this: about MAX_PIXELS, at least the picture, at most 3 times it. */
    static float scale(int w, int h) { return (float) Math.max(1, Math.min(3, Math.sqrt(MAX_PIXELS / (double) (w * h)))); }
    static int outW(int w, int h) { return Math.round(w * scale(w, h)); }
    static int outH(int w, int h) { return Math.round(h * scale(w, h)); }

    /** Washes from a key picture px (argb, w x h) and its person mask (may be null); ink: the room's line map (may be null). The person's
     *  weight (alpha, 0 to 255, softened over about w/120) and outline (line: ink where the weight crosses one half) are made here once. */
    static Key key(int[] px, byte[] mask, int w, int h, float[] ref, byte[] ink, int inkMw, int inkS) { return key(px, mask, w, h, ref, ink, inkMw, inkS, null, null); }

    /** As key, with diffusion colours (0.48): sites from EdgeColours.sites (picture pixels), sc their colours (EdgeColours.decode), or nulls. */
    static Key key(int[] px, byte[] mask, int w, int h, float[] ref, byte[] ink, int inkMw, int inkS, int[] sites, int[] sc) { return key(px, mask, w, h, ref, ink, inkMw, inkS, sites, sc, false); }
    /** rich: Sketch detail Rich's paint (stronger, its colours solved softly). */
    static Key key(int[] px, byte[] mask, int w, int h, float[] ref, byte[] ink, int inkMw, int inkS, int[] sites, int[] sc, boolean rich) {
        Key k = new Key(); k.ref = ref;
        float[] lw = ink != null ? lineWeight(ink, inkMw, inkS, w, h) : null;     // the room's object edges: the colour stops there
        k.room = wash(px, mask, false, w, h, lw, sites, sc, rich);
        if (lw != null) inkLines(k.room, w, h, lw, mask);
        if (mask != null) {
            if (lw != null) k.pink = personInk(lw, mask, ref, w, h);
            float[] pb = null; if (k.pink != null) { pb = new float[w * h]; for (int i = 0; i < pb.length; i++) pb[i] = (k.pink[i] & 255) / 255f; }
            k.person = wash(px, mask, true, w, h, pb, sites, sc, rich);                          // the person's colour stops at its own lines too
            float[] f = new float[w * h]; for (int i = 0; i < f.length; i++) f[i] = mask[i] != 0 ? 1 : 0;
            box(f, w, h, 1, Math.max(1, w / 120));
            k.alpha = new byte[w * h]; k.line = new byte[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int i = y * w + x; float al = f[i]; k.alpha[i] = (byte) Math.round(al * 255);
                if (al <= 0.02f || al >= 0.98f || x == 0 || y == 0 || x == w - 1 || y == h - 1) continue;
                float gm = (float) Math.hypot(f[i + 1] - f[i - 1], f[i + w] - f[i - w]) / 2;
                if (gm > 0.02f) k.line[i] = (byte) Math.round(255 * 0.7f * Math.max(0, Math.min(1, 1.5f - Math.abs(al - 0.5f) / gm)));
            }
        }
        return k;
    }

    /** A strip key (0.49, PuppetDraw "strip keys"): the room of the key before (prev), moved by map (present pixel -> pixel of the key before),
     *  where it is shown (cov), and the strip's own room (fresh) elsewhere, joined over a few pixels; the person, its outline and lines are the
     *  key before's, as the face moves them. */
    static Key strip(Key prev, Key fresh, double[] map, boolean[] cov, int w, int h) {
        Key k = new Key(); k.person = prev.person; k.alpha = prev.alpha; k.line = prev.line; k.pink = prev.pink; k.ref = prev.ref; k.eyeRef = prev.eyeRef;
        float[] wt = new float[w * h]; for (int i = 0; i < wt.length; i++) wt[i] = cov[i] ? 1 : 0;
        box(wt, w, h, 1, 3);                                                  // inside what is shown, a seam of about 4 pixels towards the strip
        int lim = (w - 1) << 16, limY = (h - 1) << 16; k.room = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x; float a = cov[i] ? Math.max(0, Math.min(1, 2 * wt[i] - 1)) : 0;
            if (a <= 0) { k.room[i] = fresh.room[i]; continue; }
            long rx = Math.round((map[0] * x + map[1] * y + map[2]) * 65536), ry = Math.round((map[3] * x + map[4] * y + map[5]) * 65536);
            int c = bil(prev.room, w, (int) Math.max(0, Math.min(lim, rx)), (int) Math.max(0, Math.min(limY, ry)));
            k.room[i] = a >= 1 ? c : mix2(fresh.room[i], c, Math.round(a * 256));
        }
        return k;
    }

    /** The line map as smooth curves (0.49): each line traced cell to cell into a chain (from its ends first, then closed loops), the chain
     *  smoothed (two passes of a 5-point mean, ends fixed; a branch ends on the line it joins), and drawn as a soft stroke about 0.85 cells wide.
     *  0 to 1, 1 where it is surely a line. Before, the cells were read in between (lineWeightCells), which draws a slanting line as steps. */
    static float[] lineWeight(byte[] map, int mw, int s, int w, int h) {
        int mh = map.length / mw; float[] o = new float[w * h]; boolean[] seen = new boolean[map.length];
        int[] nx = {1, 0, -1, 0, 1, -1, -1, 1}, ny = {0, 1, 0, -1, 1, 1, -1, -1};          // the 4 neighbours first, then the corners
        double hw = 0.42 * s; int[] cx = new int[map.length], cy = new int[map.length];
        for (int pass = 0; pass < 2; pass++) for (int j = 0; j < map.length; j++) {
            if (map[j] == 0 || seen[j]) continue;
            int x0 = j % mw, y0 = j / mw;
            if (pass == 0) { int deg = 0; for (int d = 0; d < 8; d++) { int X = x0 + nx[d], Y = y0 + ny[d]; if (X >= 0 && Y >= 0 && X < mw && Y < mh && map[Y * mw + X] != 0) deg++; } if (deg != 1) continue; }
            int n = 0, x = x0, y = y0; seen[j] = true; cx[n] = x; cy[n++] = y;
            while (true) {
                int bx = -1, by = -1, jx = -1, jy = -1;
                for (int d = 0; d < 8 && bx < 0; d++) { int X = x + nx[d], Y = y + ny[d]; if (X < 0 || Y < 0 || X >= mw || Y >= mh || map[Y * mw + X] == 0) continue;
                    if (!seen[Y * mw + X]) { bx = X; by = Y; } else if (jx < 0 && (n < 2 || X != cx[n - 2] || Y != cy[n - 2])) { jx = X; jy = Y; } }
                if (bx < 0) { if (jx >= 0 && n > 1) { cx[n] = jx; cy[n++] = jy; } break; }    // the end: onto the line it joins, if any
                seen[by * mw + bx] = true; cx[n] = bx; cy[n++] = by; x = bx; y = by;
            }
            double[] px = new double[n], py = new double[n];
            for (int i = 0; i < n; i++) { px[i] = (cx[i] + 0.5) * s - 0.5; py[i] = (cy[i] + 0.5) * s - 0.5; }
            for (int it = 0; it < 2; it++) { double[] qx = px.clone(), qy = py.clone();
                for (int i = 1; i < n - 1; i++) { int r = Math.min(2, Math.min(i, n - 1 - i)); double sx = 0, sy = 0; for (int k = -r; k <= r; k++) { sx += qx[i + k]; sy += qy[i + k]; } px[i] = sx / (2 * r + 1); py[i] = sy / (2 * r + 1); } }
            if (n == 1) stroke(o, w, h, px[0], py[0], px[0], py[0], hw);
            for (int i = 0; i + 1 < n; i++) stroke(o, w, h, px[i], py[i], px[i + 1], py[i + 1], hw);
        }
        return o;
    }
    /** A soft stroke from (ax, ay) to (bx, by), half width hw, into o (the larger weight stays). */
    private static void stroke(float[] o, int w, int h, double ax, double ay, double bx, double by, double hw) {
        double dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy, r = hw + 1;
        int x0 = Math.max(0, (int) Math.floor(Math.min(ax, bx) - r)), x1 = Math.min(w - 1, (int) Math.ceil(Math.max(ax, bx) + r)), y0 = Math.max(0, (int) Math.floor(Math.min(ay, by) - r)), y1 = Math.min(h - 1, (int) Math.ceil(Math.max(ay, by) + r));
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
            double t = l2 > 0 ? Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy) / l2)) : 0, ex = ax + t * dx - x, ey = ay + t * dy - y;
            float v = (float) Math.max(0, Math.min(1, hw + 0.5 - Math.sqrt(ex * ex + ey * ey)));
            if (v > o[y * w + x]) o[y * w + x] = v;
        }
    }

    /** The line map read in between its cells (0.46.1 to 0.48.8; kept for comparison): 0 to 1, 1 where it is surely a line. */
    static float[] lineWeightCells(byte[] map, int mw, int s, int w, int h) {
        int mh = map.length / mw; float[] o = new float[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            float fx = Math.max(0, Math.min(mw - 1.001f, (x + 0.5f) / s - 0.5f)), fy = Math.max(0, Math.min(mh - 1.001f, (y + 0.5f) / s - 0.5f));
            int x0 = (int) fx, y0 = (int) fy, j = y0 * mw + x0; float ax = fx - x0, ay = fy - y0;
            float v = (1 - ay) * ((1 - ax) * (map[j] != 0 ? 1 : 0) + ax * (map[j + 1] != 0 ? 1 : 0)) + ay * ((1 - ax) * (map[j + mw] != 0 ? 1 : 0) + ax * (map[j + mw + 1] != 0 ? 1 : 0));
            o[y * w + x] = Math.max(0, Math.min(1, (v - 0.2f) / 0.45f));
        }
        return o;
    }

    /** The person's own lines (Sketch, 0.47: the sender traces them with the person's own thresholds), without the eyes and the mouth, which
     *  move and are drawn from the points each frame; null when there are none. */
    static byte[] personInk(float[] lw, byte[] mask, float[] ref, int w, int h) {
        byte[] o = new byte[w * h]; int n = 0;
        for (int i = 0; i < o.length; i++) if (mask[i] != 0 && lw[i] > 0) { o[i] = (byte) Math.round(lw[i] * 0.85f * 255); n++; }
        if (n == 0) return null;
        if (ref != null && ref.length >= 60) {
            double ed = Math.hypot(ref[6] - ref[0], ref[7] - ref[1]);
            for (int e = 0; e < 2; e++) {                                         // eyes: an ellipse round each, along the eye
                int a = e == 0 ? 0 : 2; double cx = (ref[2 * a] + ref[2 * a + 2]) / 2, cy = (ref[2 * a + 1] + ref[2 * a + 3]) / 2;
                double ux = ref[2 * a + 2] - ref[2 * a], uy = ref[2 * a + 3] - ref[2 * a + 1], l = Math.max(1, Math.hypot(ux, uy)); ux /= l; uy /= l;
                clear(o, w, h, cx, cy, ux, uy, Math.max(l * 0.75, 0.25 * ed), 0.16 * ed);
            }
            int[] lips = {12, 13, 16, 17, 22, 23, 24, 25}; double x0 = 1e9, x1 = -1e9, y0 = 1e9, y1 = -1e9;   // the mouth
            for (int q : lips) { x0 = Math.min(x0, ref[2 * q]); x1 = Math.max(x1, ref[2 * q]); y0 = Math.min(y0, ref[2 * q + 1]); y1 = Math.max(y1, ref[2 * q + 1]); }
            double ux = ref[26] - ref[24], uy = ref[27] - ref[25], l = Math.max(1, Math.hypot(ux, uy));
            clear(o, w, h, (x0 + x1) / 2, (y0 + y1) / 2, ux / l, uy / l, l / 2 + 0.1 * ed, Math.max(0.1 * ed, Math.min(x1 - x0, y1 - y0) / 2 + 0.08 * ed));
        }
        return o;
    }

    private static void clear(byte[] o, int w, int h, double cx, double cy, double ux, double uy, double ra, double rb) {
        int r = (int) Math.ceil(Math.max(ra, rb)) + 1;
        for (int y = Math.max(0, (int) cy - r); y <= Math.min(h - 1, (int) cy + r); y++) for (int x = Math.max(0, (int) cx - r); x <= Math.min(w - 1, (int) cx + r); x++) {
            double dx = x - cx, dy = y - cy, a = (dx * ux + dy * uy) / ra, b = (-dx * uy + dy * ux) / rb;
            if (a * a + b * b <= 1) o[y * w + x] = 0;
        }
    }

    /** The room's lines as ink on its wash. */
    static void inkLines(int[] px, int w, int h, float[] lw, byte[] mask) {
        for (int i = 0; i < px.length; i++) {
            if (mask != null && mask[i] != 0) continue;
            int a = Math.round(lw[i] * 0.8f * 255);
            if (a > 0) px[i] = mix2(px[i], 0xff000000 | INK, a);
        }
    }

    // ---- washes ---------------------------------------------------------------------------------------------------------------------------

    /** The colour under the paint (r, g, b per pixel, a little more colourful than seen), or null when this side has no pixels: with diffusion
     *  colours (sites, sc: 0.48) smooth colour solved from them, walls at the lines; without them the cells' colour blurred within the lines. */
    static float[] colour(int[] px, byte[] mask, boolean personSide, int w, int h, float[] edge, int[] sites, int[] sc) { return colour(px, mask, personSide, w, h, edge, sites, sc, false); }
    /** rich: solved softly (diffuseSoft). */
    private static float[] colour(int[] px, byte[] mask, boolean personSide, int w, int h, float[] edge, int[] sites, int[] sc, boolean rich) {
        int c = Math.max(4, w / CELLS), gw = (w + c - 1) / c, gh = (h + c - 1) / c, n = gw * gh;
        float[] g = new float[n * 3]; int[] cnt = new int[n];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            if (mask != null && (mask[i] != 0) != personSide) continue;
            int j = (y / c) * gw + x / c, v = px[i]; cnt[j]++; g[3 * j] += v >> 16 & 255; g[3 * j + 1] += v >> 8 & 255; g[3 * j + 2] += v & 255;
        }
        boolean any = false;
        for (int j = 0; j < n; j++) if (cnt[j] > 0) { any = true; for (int k = 0; k < 3; k++) g[3 * j + k] /= cnt[j]; }
        if (!any) return null;
        for (boolean grew = true; grew; ) {                                       // empty cells take their neighbours' colour
            grew = false; int[] nc = cnt.clone();
            for (int j = 0; j < n; j++) if (cnt[j] == 0) {
                int x = j % gw, y = j / gw, m = 0; float r = 0, gg = 0, b = 0;
                for (int d = 0; d < 4; d++) {
                    int xx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), yy = y + (d == 2 ? 1 : d == 3 ? -1 : 0);
                    if (xx < 0 || yy < 0 || xx >= gw || yy >= gh || cnt[yy * gw + xx] == 0) continue;
                    int q = yy * gw + xx; r += g[3 * q]; gg += g[3 * q + 1]; b += g[3 * q + 2]; m++;
                }
                if (m > 0) { g[3 * j] = r / m; g[3 * j + 1] = gg / m; g[3 * j + 2] = b / m; nc[j] = 1; grew = true; }
            }
            cnt = nc;
        }
        float[] col = new float[w * h * 3];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            float fx = Math.max(0, Math.min(gw - 1.001f, (x + 0.5f) / c - 0.5f)), fy = Math.max(0, Math.min(gh - 1.001f, (y + 0.5f) / c - 0.5f));
            int x0 = (int) fx, y0 = (int) fy, x1 = Math.min(gw - 1, x0 + 1), y1 = Math.min(gh - 1, y0 + 1); float ax = fx - x0, ay = fy - y0;
            float[] v = new float[3];
            for (int k = 0; k < 3; k++) v[k] = (1 - ay) * ((1 - ax) * g[3 * (y0 * gw + x0) + k] + ax * g[3 * (y0 * gw + x1) + k]) + ay * ((1 - ax) * g[3 * (y1 * gw + x0) + k] + ax * g[3 * (y1 * gw + x1) + k]);
            int i = 3 * (y * w + x); for (int k = 0; k < 3; k++) col[i + k] = v[k];
        }
        if (rich && sites != null) { diffuseSoft(col, mask, personSide, w, h, edge, sites, sc); return stretch(sat(col, 1.08f), personSide ? PIVOT_P : 126); }
        if (sites != null && diffuse(col, px, mask, personSide, w, h, edge, sites, sc)) return sat(col);
        for (int it = 0; it < 3; it++) {                                           // edge-stopped blur (recursive, rows then columns, both ways), wide to narrow
            float a = (float) Math.exp(-Math.sqrt(2) / (2f * c / (1 << it)));
            for (int pass = 0; pass < 2; pass++) {
                int n1 = pass == 0 ? h : w, n2 = pass == 0 ? w : h, s1 = pass == 0 ? w : 1, s2 = pass == 0 ? 1 : w;
                for (int r = 0; r < n1; r++) for (int dir = 0; dir < 2; dir++)
                    for (int q = 1; q < n2; q++) {
                        int qq = dir == 0 ? q : n2 - 1 - q, i = r * s1 + qq * s2, j = dir == 0 ? i - s2 : i + s2;
                        float t = edge != null ? a * (1 - Math.max(edge[i], edge[j])) : a;
                        for (int k = 0; k < 3; k++) col[3 * i + k] += t * (col[3 * j + k] - col[3 * i + k]);
                    }
            }
        }
        return sat(col);
    }

    /** The middle of the person's contrast (0.52): at 126 dim faces came out about 10 levels too dark (tools/cues, face colour error 14.2, at 80 11.9). */
    static float PIVOT_P = 80;
    /** The paper's tint lifts black to about 42 and lowers white to about 205 (tools/cues): taken back before the paint. */
    private static float[] stretch(float[] col, float mid) {
        for (int i = 0; i + 2 < col.length; i += 3) {                           // the light; the colour keeps its strength, as stronger colour turned dark skin red
            float y = 0.3f * col[i] + 0.6f * col[i + 1] + 0.1f * col[i + 2], z = mid + 1.2f * (y - mid), g = Math.max(1, Math.min(1.12f, z / Math.max(1, y)));
            for (int k = 0; k < 3; k++) col[i + k] = Math.max(0, Math.min(255, z + g * (col[i + k] - y)));
        }
        return col;
    }
    private static float[] sat(float[] col) { return sat(col, 1.25f); }
    private static float[] sat(float[] col, float by) {
        for (int i = 0; i < col.length; i += 3) { float grey = (col[i] + col[i + 1] + col[i + 2]) / 3; for (int k = 0; k < 3; k++) col[i + k] = Math.max(0, Math.min(255, grey + by * (col[i + k] - grey))); }
        return col;
    }

    /** Diffusion colours (0.48): known colours at the sites on this side (sc, from the EDGE packet) and at the coarse key's square centres away
     *  from lines and sites; every other pixel the mean of its free neighbours (walls: the lines; for the person, outside it too), solved
     *  coarse to fine. False when this side has no site. */
    static boolean diffuse(float[] col, int[] px, byte[] mask, boolean personSide, int w, int h, float[] edge, int[] sites, int[] sc) {
        int n = w * h; boolean[] known = new boolean[n], free = new boolean[n], near = new boolean[n]; int got = 0;
        for (int i = 0; i < n; i++) free[i] = (edge == null || edge[i] < 0.3f) && (!personSide || mask[i] != 0);
        int B = PuppetDraw.keyBlock(w), r = B / 2;
        java.util.function.IntConsumer mark = i -> { int x = i % w, y = i / w; for (int yy = Math.max(0, y - r); yy <= Math.min(h - 1, y + r); yy++) for (int xx = Math.max(0, x - r); xx <= Math.min(w - 1, x + r); xx++) near[yy * w + xx] = true; };
        for (int j = 0; j < sc.length; j++) {
            int x = sites[2 * j], y = sites[2 * j + 1]; if (x < 0 || sc[j] == 0 || x >= w || y >= h) continue;
            int i = y * w + x; if ((mask != null && (mask[i] != 0) != personSide) || !free[i]) continue;
            known[i] = true; got++; col[3 * i] = sc[j] >> 16 & 255; col[3 * i + 1] = sc[j] >> 8 & 255; col[3 * i + 2] = sc[j] & 255; mark.accept(i);
        }
        if (got == 0) return false;
        if (edge != null) for (int i = 0; i < n; i++) if (edge[i] >= 0.3f) mark.accept(i);
        for (int y = B / 2; y < h; y += B) for (int x = B / 2; x < w; x += B) {
            int i = y * w + x; if (near[i] || !free[i] || known[i]) continue;
            known[i] = true; col[3 * i] = px[i] >> 16 & 255; col[3 * i + 1] = px[i] >> 8 & 255; col[3 * i + 2] = px[i] & 255;
        }
        solve(col, known, free, w, h);
        for (int pass = 0; pass < 2; pass++) for (int i = 0; i < n; i++) if (!free[i]) {     // under the lines (and outside the person): the neighbours' colour
            int x = i % w, y = i / w, m = 0; float s0 = 0, s1 = 0, s2 = 0;
            for (int d = 0; d < 4; d++) {
                int xx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), yy = y + (d == 2 ? 1 : d == 3 ? -1 : 0); if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
                int j = yy * w + xx; if (pass == 0 && !free[j]) continue; s0 += col[3 * j]; s1 += col[3 * j + 1]; s2 += col[3 * j + 2]; m++;
            }
            if (m > 0) { col[3 * i] = s0 / m; col[3 * i + 1] = s1 / m; col[3 * i + 2] = s2 / m; }
        }
        return true;
    }

    /** Rich's diffusion colours: every pixel is drawn a little to the smooth coarse colour (col as it comes) and firmly to the sites' colours, and
     *  otherwise is the mean of its neighbours not across a line. Hard known pixels (diffuse) left a dot at every coarse square's centre. */
    static final float PULL = 0.004f, PULL_SITE = 5f;
    static void diffuseSoft(float[] col, byte[] mask, boolean personSide, int w, int h, float[] edge, int[] sites, int[] sc) {
        int n = w * h; float[] tgt = new float[3 * n], wt = new float[n], open = new float[n];
        for (int i = 0; i < n; i++) { open[i] = personSide && mask[i] == 0 ? 0 : edge == null ? 1 : Math.max(0, 1 - 1.6f * edge[i]); wt[i] = PULL; for (int k = 0; k < 3; k++) tgt[3 * i + k] = PULL * col[3 * i + k]; }
        for (int j = 0; j < sc.length; j++) {
            int x = sites[2 * j], y = sites[2 * j + 1]; if (x < 0 || sc[j] == 0 || x >= w || y >= h) continue;
            int i = y * w + x; if (mask != null && (mask[i] != 0) != personSide) continue;
            wt[i] += PULL_SITE; for (int k = 0; k < 3; k++) tgt[3 * i + k] += PULL_SITE * (sc[j] >> (16 - 8 * k) & 255);
        }
        solveSoft(col, tgt, wt, open, w, h);
    }
    /** (tgt: target times weight.) The half-size problem first, then 12 sweeps here. */
    private static void solveSoft(float[] col, float[] tgt, float[] wt, float[] open, int w, int h) {
        if (w > 12 && h > 12) {
            int w2 = (w + 1) / 2, h2 = (h + 1) / 2, n2 = w2 * h2; float[] c2 = new float[3 * n2], t2 = new float[3 * n2], u2 = new float[n2], o2 = new float[n2]; int[] cn = new int[n2]; java.util.Arrays.fill(o2, 1);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { int i = y * w + x, j = (y / 2) * w2 + x / 2; cn[j]++; u2[j] += wt[i]; o2[j] = Math.min(o2[j], open[i] + 0.001f); for (int k = 0; k < 3; k++) { c2[3 * j + k] += col[3 * i + k]; t2[3 * j + k] += tgt[3 * i + k]; } }
            for (int j = 0; j < n2; j++) for (int k = 0; k < 3; k++) c2[3 * j + k] /= cn[j];
            solveSoft(c2, t2, u2, o2, w2, h2);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { int i = y * w + x, j = (y / 2) * w2 + x / 2; for (int k = 0; k < 3; k++) col[3 * i + k] = c2[3 * j + k]; }
        }
        for (int it = 0; it < 12; it++) for (int q = 0; q < w * h; q++) {
            int i = (it & 1) == 0 ? q : w * h - 1 - q, x = i % w, y = i / w; float s = wt[i], r = tgt[3 * i], g = tgt[3 * i + 1], b = tgt[3 * i + 2], a;
            if (x > 0) { a = open[i - 1] + 0.002f; s += a; r += a * col[3 * i - 3]; g += a * col[3 * i - 2]; b += a * col[3 * i - 1]; }
            if (x < w - 1) { a = open[i + 1] + 0.002f; s += a; r += a * col[3 * i + 3]; g += a * col[3 * i + 4]; b += a * col[3 * i + 5]; }
            if (y > 0) { int j = 3 * (i - w); a = open[i - w] + 0.002f; s += a; r += a * col[j]; g += a * col[j + 1]; b += a * col[j + 2]; }
            if (y < h - 1) { int j = 3 * (i + w); a = open[i + w] + 0.002f; s += a; r += a * col[j]; g += a * col[j + 1]; b += a * col[j + 2]; }
            col[3 * i] = r / s; col[3 * i + 1] = g / s; col[3 * i + 2] = b / s;
        }
    }

    /** Free unknown pixels become the mean of their free neighbours; a half-size problem first gives the start (a coarse cell is free when at
     *  least 3 of its 4 pixels are, so thin walls stay walls). */
    private static void solve(float[] col, boolean[] known, boolean[] free, int w, int h) {
        int n = w * h;
        if (w > 24 && h > 24) {
            int w2 = (w + 1) / 2, h2 = (h + 1) / 2; float[] c2 = new float[w2 * h2 * 3]; boolean[] k2 = new boolean[w2 * h2], f2 = new boolean[w2 * h2]; int[] kc = new int[w2 * h2], fc = new int[w2 * h2];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int i = y * w + x, j = (y / 2) * w2 + x / 2;
                if (free[i]) fc[j]++;
                if (known[i]) { kc[j]++; for (int k = 0; k < 3; k++) c2[3 * j + k] += col[3 * i + k]; }
            }
            for (int j = 0; j < k2.length; j++) { f2[j] = fc[j] >= 3; if (kc[j] > 0) { k2[j] = true; f2[j] = true; for (int k = 0; k < 3; k++) c2[3 * j + k] /= kc[j]; } }
            solve(c2, k2, f2, w2, h2);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { int i = y * w + x, j = (y / 2) * w2 + x / 2; if (!known[i]) for (int k = 0; k < 3; k++) col[3 * i + k] = c2[3 * j + k]; }
        } else {
            float[] m = new float[3]; int c = 0;
            for (int i = 0; i < n; i++) if (known[i]) { for (int k = 0; k < 3; k++) m[k] += col[3 * i + k]; c++; }
            for (int i = 0; i < n; i++) if (!known[i]) for (int k = 0; k < 3; k++) col[3 * i + k] = c > 0 ? m[k] / c : 200;
        }
        for (int it = 0; it < 30; it++) for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x; if (known[i] || !free[i]) continue;
            float r = 0, g = 0, b = 0; int m = 0;
            if (x > 0 && free[i - 1]) { r += col[3 * i - 3]; g += col[3 * i - 2]; b += col[3 * i - 1]; m++; }
            if (x < w - 1 && free[i + 1]) { r += col[3 * i + 3]; g += col[3 * i + 4]; b += col[3 * i + 5]; m++; }
            if (y > 0 && free[i - w]) { int j = 3 * (i - w); r += col[j]; g += col[j + 1]; b += col[j + 2]; m++; }
            if (y < h - 1 && free[i + w]) { int j = 3 * (i + w); r += col[j]; g += col[j + 1]; b += col[j + 2]; m++; }
            if (m > 0) { col[3 * i] = r / m; col[3 * i + 1] = g / m; col[3 * i + 2] = b / m; }
        }
    }

    /** Watercolour (0.46.2, the owner: "you detect edges of objects, not between colour gradients; you blur within"): the mean colour of
     *  cells about w/CELLS wide over the person's pixels (or the room's), enlarged smoothly, a little more colourful, then blurred widely but
     *  stopped at the objects' edges (edge: 0 to 1, may be null), so each object keeps its own colour and the edges stay sharp; the pigment
     *  pools a little along the edges, blooms unevenly and takes light from the paper. */
    static int[] wash(int[] px, byte[] mask, boolean personSide, int w, int h, float[] edge, int[] sites, int[] sc) { return wash(px, mask, personSide, w, h, edge, sites, sc, false); }
    private static int[] wash(int[] px, byte[] mask, boolean personSide, int w, int h, float[] edge, int[] sites, int[] sc, boolean rich) {
        float[] col = colour(px, mask, personSide, w, h, edge, sites, sc, rich);
        if (col == null) { int[] o = new int[w * h]; java.util.Arrays.fill(o, PAPER); return o; }
        int c = Math.max(4, w / CELLS);
        float[] pool = null;
        if (edge != null) { pool = edge.clone(); box(pool, w, h, 1, Math.max(1, c / 6)); }
        int bloom = Math.max(4, w / 6);                                            // uneven pigment: soft blooms about w/6 across
        int[] o = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            float dens = rich ? 0.92f + 0.06f * noise(x / (float) bloom, y / (float) bloom, personSide ? 11 : 5) : 0.62f + 0.22f * noise(x / (float) bloom, y / (float) bloom, personSide ? 11 : 5);
            if (pool != null) dens *= 1 + (rich ? 0.08f : 0.2f) * Math.min(1, 3 * pool[i]);       // darker along the edges
            float grain = (hash(x, y, 3) * 2 - 1) * (rich ? 0.4f : 1);
            int v = 0;
            for (int k = 0; k < 3; k++) {
                float pap = PAPER >> (16 - 8 * k) & 255, absorb = 1 - col[3 * i + k] / 255f;   // paint takes light from the paper
                float a = Math.min(1, absorb * dens * (1 + 0.07f * grain * (0.4f + absorb)));
                v = v << 8 | clamp(pap * (1 - a) + 2 * grain);
            }
            o[i] = v;
        }
        return o;
    }

    /** The face canvas's paint (FaceLines): as wash, all colours from the sites (st, sc), or the coarse colours without them. */
    static int[] faceWash(int[] base, byte[] mask, int cw, int ch, float[] edge, int[] st, int[] sc) { return wash(base, mask, true, cw, ch, edge, st, sc, true); }

    /** The face canvas's colours alone (FaceLines.solved), before the paint. */
    static float[] faceColour(int[] base, byte[] mask, int cw, int ch, float[] edge, int[] st, int[] sc) {
        float[] col = new float[3 * cw * ch]; for (int i = 0; i < cw * ch; i++) for (int k = 0; k < 3; k++) col[3 * i + k] = base[i] >> (16 - 8 * k) & 255;
        diffuseSoft(col, mask, true, cw, ch, edge, st, sc); return col;
    }

    /** Smooth value noise in 0..1 (bilinear between hashed lattice points, smoothstepped). */
    private static float noise(float x, float y, int seed) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y); float fx = x - x0, fy = y - y0;
        fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy);
        float a = hash(x0, y0, seed), b = hash(x0 + 1, y0, seed), c = hash(x0, y0 + 1, seed), d = hash(x0 + 1, y0 + 1, seed);
        return (1 - fy) * ((1 - fx) * a + fx * b) + fy * ((1 - fx) * c + fx * d);
    }

    private static float hash(int x, int y, int seed) { int q = x * 374761393 + y * 668265263 + seed * 1442695041; q = (q ^ (q >>> 13)) * 1274126177; return ((q ^ (q >>> 16)) & 0xffff) / 65535f; }

    /** Box blur of radius r in place, ch channels interleaved, by running sums (cost independent of r). */
    static void box(float[] f, int w, int h, int ch, int r) {
        if (r < 1) return;
        float[] t = new float[f.length];
        for (int y = 0; y < h; y++) for (int k = 0; k < ch; k++) {
            float s = 0; int lo = 0, hi = -1;
            for (int x = 0; x < w; x++) {
                while (hi < Math.min(w - 1, x + r)) { hi++; s += f[ch * (y * w + hi) + k]; }
                while (lo < x - r) { s -= f[ch * (y * w + lo) + k]; lo++; }
                t[ch * (y * w + x) + k] = s / (hi - lo + 1);
            }
        }
        for (int x = 0; x < w; x++) for (int k = 0; k < ch; k++) {
            float s = 0; int lo = 0, hi = -1;
            for (int y = 0; y < h; y++) {
                while (hi < Math.min(h - 1, y + r)) { hi++; s += t[ch * (hi * w + x) + k]; }
                while (lo < y - r) { s -= t[ch * (lo * w + x) + k]; lo++; }
                f[ch * (y * w + x) + k] = s / (hi - lo + 1);
            }
        }
    }

    // ---- one frame ------------------------------------------------------------------------------------------------------------------------

    /** The picture for these points (face may be null) and camera movement (may be null), outW x outH argb. One pass at the output size:
     *  each output pixel reads the room's wash through the camera movement and the person's wash, weight and outline through the eyes'
     *  movement (two affine maps, fixed point), then the face's lines go on top. */
    static int[] frame(Key k, float[] face, float[] cam, int w, int h) { return frame(k, face, cam, null, null, 0, w, h); }

    /** As frame, while a new key fades in: the key before (was, its own camera movement wasCam) still gives a = 256 - fade of the washes,
     *  its outline fades out, and the face's lines are drawn once. */
    static int[] frame(Key k, float[] face, float[] cam, Key was, float[] wasCam, int fade, int w, int h) { return frame(k, face, cam, was, wasCam, fade, null, null, w, h); }

    /** The morph (Sketch detail Rich): the person moved in two parts, head and torso, joined smoothly over the neck, instead of as one stiff
     *  piece, and over it the face's own lines and colours moved by the triangle mesh of the face points (PuppetDraw.field). refBody: the key's body points; body: the present ones; fine: the face as last sent,
     *  fineWas the one before, which fades out (fineFade of 256 is the new one); gaze: where the pupils are now, or null. */
    static final class Morph { float[] refBody, body, gaze, face; /* face: where the person of a key that fades out is (0.56) */ FaceLines.Pic fine, fineWas; int fineFade = 256; }

    /** As frame, with the morph for the key (m) and the key before (mWas), or nulls for the stiff drawing. */
    static int[] frame(Key k, float[] face, float[] cam, Key was, float[] wasCam, int fade, Morph m, Morph mWas, int w, int h) {
        float S = scale(w, h); int W = outW(w, h), H = outH(w, h);
        int[] o = new int[W * H]; byte[] cov = new byte[W * H];
        if (m == null) layer(k, face, cam, w, h, S, W, H, o, cov); else morphLayer(k, face, cam, m, w, h, S, W, H, o, cov);
        if (was != null && fade < 256) {
            int[] o2 = new int[W * H]; byte[] cov2 = new byte[W * H];
            if (mWas == null) layer(was, face, wasCam, w, h, S, W, H, o2, cov2); else morphLayer(was, mWas.face, wasCam, mWas, w, h, S, W, H, o2, cov2);
            for (int i = 0; i < o.length; i++) { o[i] = mix2(o2[i], o[i], fade); int c2 = (cov2[i] & 255) * (256 - fade) >> 8; if (c2 > (cov[i] & 255)) cov[i] = (byte) c2; }
        }
        FaceLines.Pic fp = m != null ? m.fine : null;
        if (face != null && fp != null) eyes(face, m.gaze, fp, o, cov, S, W, H, k);
        if (face != null) features(face, cov, S, W, H, k.pink == null && fp == null, k, fp != null && m.gaze != null);
        for (int i = 0; i < o.length; i++) { int a = cov[i] & 255; if (a != 0) o[i] = mix2(o[i], 0xff000000 | INK, a); }
        return o;
    }

    /** From picture pixels to the key's room (the camera's movement undone). */
    static double[] roomBack(float[] cam, int w, int h) {
        if (cam == null || PuppetDraw.isStill(cam)) return new double[]{1, 0, 0, 0, 1, 0};
        double cx = (w - 1) / 2.0, cy = (h - 1) / 2.0, co = Math.cos(cam[2]) / cam[3], si = Math.sin(cam[2]) / cam[3];
        return new double[]{co, si, cx - co * (cx + cam[0]) - si * (cy + cam[1]), -si, co, cy + si * (cx + cam[0]) - co * (cy + cam[1])};
    }

    /** Too many triangles turned over (a head turned far from the key): the stiff movement looks better than a folded face. */
    static final int FOLDS_MAX = 6;
    /** How steeply the person's outline falls past the key picture's side; and how far above its top a cut head goes on, picture pixels, fading. */
    static float FALL = 1.5f; static final int TOP_FADE = 24;

    /** As layer, the person as head and torso, the face's own lines and colours (m.fine) through its own mesh. */
    private static void morphLayer(Key k, float[] face, float[] cam, Morph m, int w, int h, float S, int W, int H, int[] o, byte[] cov) {
        double[] Ro = roomBack(cam, w, h), Rr = out(Ro, S), Ti = invert(similarity(k.ref, face));
        double[] Bi = null; double cx = 0, cy = 0, vx = 0, vy = 0;              // the torso's way back; the chin, and down from it in parts of the neck
        if (k.person != null && k.ref != null && face != null) {
            double[] hd = headMove(k.ref, face); Ti = invert(hd); Bi = invert(torsoMove(m.refBody, m.body, hd, k.ref));
            double[] L = mid(face, 0, 1), R = mid(face, 2, 3); double ex = R[0] - L[0], ey = R[1] - L[1], l2 = Math.max(9, ex * ex + ey * ey); cx = face[38]; cy = face[39]; double he = Math.sqrt(l2), nx = -ey / 2, ny = (ex + he) / 2, nl = Math.max(0.3 * he, Math.hypot(nx, ny)); vx = nx / nl / he; vy = ny / nl / he;   // half the head's tilt: a tilted head must not take a shoulder with it
        }
        FaceLines.Pic[] fp = {m.fine, m.fineFade < 256 ? m.fineWas : null}; float[][][] G = new float[2][][];
        for (int j = 0; j < 2; j++) if (fp[j] != null && face != null && PuppetDraw.folds(fp[j].ref, face) <= FOLDS_MAX) G[j] = PuppetDraw.field(w, h, fp[j].ref, null, face, null, 1, false);
        if (k.person != null && face == null) Ti = Ro;                          // a person with no face goes with the room (0.56)
        double[][] stiff = new double[2][]; for (int j = 0; j < 2; j++) if (fp[j] != null && face != null && G[j] == null) stiff[j] = invert(similarity(fp[j].ref, face));
        double fx0 = 1e9, fy0 = 1e9, fx1 = -1e9, fy1 = -1e9;                      // where the face canvas can be: the face's box and an eye distance and more round it
        if (face != null) { for (int i = 0; i < 60; i += 2) { fx0 = Math.min(fx0, face[i]); fx1 = Math.max(fx1, face[i]); fy0 = Math.min(fy0, face[i + 1]); fy1 = Math.max(fy1, face[i + 1]); } double r = Math.max(fx1 - fx0, fy1 - fy0); fx0 -= r; fx1 += r; fy0 -= r; fy1 += r; }
        int lim = (w - 1) << 16, limY = (h - 1) << 16; double[] q = new double[2];
        for (int Y = 0; Y < H; Y++) for (int X = 0; X < W; X++) {
            double x = (X + 0.5) / S - 0.5, y = (Y + 0.5) / S - 0.5;
            long rx = Math.round((Rr[0] * X + Rr[1] * Y + Rr[2]) * 65536), ry = Math.round((Rr[3] * X + Rr[4] * Y + Rr[5]) * 65536);
            int jx = (int) Math.max(0, Math.min(lim, rx)), jy = (int) Math.max(0, Math.min(limY, ry));
            int c = rx >= 0 && ry >= 0 && rx <= lim && ry <= limY ? bil(k.room, w, jx, jy) : beyond(k.room, w, jx, jy, ry < 0 || ry > limY, Math.max(Math.abs(rx - jx), Math.abs(ry - jy))), ink = 0;
            if (k.person != null) {
                double sx = Ti[0] * x + Ti[1] * y + Ti[2], sy = Ti[3] * x + Ti[4] * y + Ti[5];
                if (Bi != null) {
                    double t = ((x - cx) * vx + (y - cy) * vy + 0.3) / 1.2; t = t <= 0 ? 0 : t >= 1 ? 1 : t * t * (3 - 2 * t);
                    if (t > 0) { sx += t * (Bi[0] * x + Bi[1] * y + Bi[2] - sx); sy += t * (Bi[3] * x + Bi[4] * y + Bi[5] - sy); }
                }
                long px = Math.round(sx * 65536), py = Math.round(sy * 65536); boolean in = px >= 0 && py >= 0 && px <= lim && py <= limY;
                if (px < 0 || px > lim) py -= (long) (FALL * (px < 0 ? -px : px - lim));   // past the side the outline falls away like a shoulder (0.52: a cut shoulder ran on level, a tilt made it a wedge across the room)
                int ix = (int) Math.max(0, Math.min(lim, px)), iy = (int) Math.max(0, Math.min(limY, py)), a = bilB(k.alpha, w, ix, iy);
                if (py < 0) a = (int) Math.max(0, a + a * (py >> 8) / (TOP_FADE << 8));
                if (a > 0) {
                    c = mix2(c, in ? bil(k.person, w, ix, iy) : along(k.person, w, ix, iy, py < 0 || py > limY), a);
                    if (in && a < 255) ink = bilB(k.line, w, ix, iy);
                    if (in && k.pink != null) ink = Math.max(ink, bilB(k.pink, w, ix, iy) * a >> 8);
                }
            }
            for (int j = 1; j >= 0; j--) {                                      // the face before, then the present one over it
                FaceLines.Pic f = fp[j]; if (f == null || face == null || x < fx0 || x > fx1 || y < fy0 || y > fy1) continue;
                double sx, sy;
                if (G[j] != null) { at(G[j], w, h, x, y, q); sx = x + q[0]; sy = y + q[1]; } else { double[] T = stiff[j]; sx = T[0] * x + T[1] * y + T[2]; sy = T[3] * x + T[4] * y + T[5]; }
                double u = f.m[0] * sx + f.m[1] * sy + f.m[2], v = f.m[3] * sx + f.m[4] * sy + f.m[5];
                if (u < 0 || v < 0 || u >= f.cw - 1 || v >= f.ch - 1) continue;
                int ix = (int) (u * 65536), iy = (int) (v * 65536), a = bilB(f.alpha, f.cw, ix, iy); if (a == 0) continue;
                if (j == 0 && fp[1] != null) a = a * m.fineFade >> 8;
                c = mix2(c, bil(f.wash, f.cw, ix, iy), a);
                ink = (ink * (256 - a) + bilB(f.line, f.cw, ix, iy) * a) >> 8;
            }
            o[Y * W + X] = c; if (ink > 0) cov[Y * W + X] = (byte) Math.min(255, ink);
        }
    }

    /** The head's movement from the key: the turn, size and shift that best carry the key's still face points onto the present ones. Without the
     *  brows and the chin: a raised brow or an open mouth must not move the head and the neck. */
    private static final int[] STILL = {0, 1, 2, 3, 18, 20, 21};
    static double[] headMove(float[] a, float[] b) {
        int n = STILL.length; double ax = 0, ay = 0, bx = 0, by = 0, c = 0, s = 0, q = 0;
        for (int i : STILL) { ax += a[2 * i]; ay += a[2 * i + 1]; bx += b[2 * i]; by += b[2 * i + 1]; }
        ax /= n; ay /= n; bx /= n; by /= n;
        for (int i : STILL) { double px = a[2 * i] - ax, py = a[2 * i + 1] - ay, u = b[2 * i] - bx, v = b[2 * i + 1] - by; c += px * u + py * v; s += px * v - py * u; q += px * px + py * py; }
        if (q < 1e-6) return similarity(a, b);
        c /= q; s /= q; return new double[]{c, -s, bx - c * ax + s * ay, s, c, by - s * ax - c * ay};
    }

    /** The torso's movement from the key: the shoulders' (points 0 and 1), its turn and size held within reason because a shoulder outside the
     *  picture is only guessed; without them half of the head's shift. Elbows and hands are left out: they cross the body and a mesh through them
     *  tore it (tools/cues, 2026-12-25). */
    static double[] torsoMove(float[] a, float[] b, double[] head, float[] ref) {
        if (a == null || b == null) { double x = ref[38], y = ref[39]; return new double[]{1, 0, (head[0] * x + head[1] * y + head[2] - x) / 2, 0, 1, (head[3] * x + head[4] * y + head[5] - y) / 2}; }
        double ax = a[2] - a[0], ay = a[3] - a[1], bx = b[2] - b[0], by = b[3] - b[1], la = Math.hypot(ax, ay), lb = Math.hypot(bx, by);
        double z = la < 1 || lb < 1 ? 1 : Math.max(0.87, Math.min(1.15, lb / la)), t = la < 1 || lb < 1 ? 0 : Math.max(-0.25, Math.min(0.25, Math.atan2(ax * by - ay * bx, ax * bx + ay * by))), c = z * Math.cos(t), s = z * Math.sin(t);
        double mx = (a[0] + a[2]) / 2, my = (a[1] + a[3]) / 2, nx = (b[0] + b[2]) / 2, ny = (b[1] + b[3]) / 2;
        return new double[]{c, -s, nx - c * mx + s * my, s, c, ny - s * mx - c * my};
    }

    /** A movement field read between its pixels, into q. */
    private static void at(float[][] F, int w, int h, double x, double y, double[] q) {
        x = Math.max(0, Math.min(w - 1.001, x)); y = Math.max(0, Math.min(h - 1.001, y));
        int x0 = (int) x, y0 = (int) y, i = y0 * w + x0; double ax = x - x0, ay = y - y0;
        for (int k = 0; k < 2; k++) { float[] f = F[k]; q[k] = (1 - ay) * ((1 - ax) * f[i] + ax * f[i + 1]) + ay * ((1 - ax) * f[i + w] + ax * f[i + w + 1]); }
    }

    /** The open eyes (Rich): white, iris and pupil inside the lids, the pupils where the sender saw them. */
    private static void eyes(float[] f, float[] gaze, FaceLines.Pic p, int[] o, byte[] cov, float S, int W, int H, Key k) {
        if (gaze == null || p.white == 0) return;
        double[] L = mid(f, 0, 1), R = mid(f, 2, 3); double ed = Math.hypot(R[0] - L[0], R[1] - L[1]); if (ed < 3) return;
        double shut = EYE_SHUT * Math.max(EYE_LEAST, Math.max(eyeOpen(f), k.eyeRef * EYE_FORGET)) * ed;
        int white = onPaper(p.white), iris = p.iris != 0 ? p.iris : 0xff50433a;
        double lum = luma(iris) / Math.max(1, 0.6 * luma(p.white)); if (lum > 1) { int v = 0xff; for (int s = 16; s >= 0; s -= 8) v = v << 8 | (int) ((iris >> s & 255) / lum); iris = v; }   // half shut eyes give lid colour here: an iris is darker than the white
        iris = onPaper(iris);
        for (int e = 0; e < 2; e++) {
            int a = e == 0 ? 0 : 2, up = e == 0 ? 4 : 6, lo = e == 0 ? 5 : 7;
            if (Math.hypot(f[2 * up] - f[2 * lo], f[2 * up + 1] - f[2 * lo + 1]) <= shut) continue;
            double[] A = pt(f, a), B = pt(f, a + 1), U = pt(f, up), D = pt(f, lo); double ux = B[0] - A[0], uy = B[1] - A[1], l2 = ux * ux + uy * uy, l = Math.sqrt(l2); if (l < 1) continue;
            double ix = (A[0] + B[0]) / 2 + gaze[0] * ux - gaze[1] * uy, iy = (A[1] + B[1]) / 2 + gaze[0] * uy + gaze[1] * ux, ir = 0.095 * ed, pr = 0.042 * ed;
            double hu = ((U[0] - A[0]) * -uy + (U[1] - A[1]) * ux) / l, hd = ((D[0] - A[0]) * -uy + (D[1] - A[1]) * ux) / l;   // the lids' heights over the line of the corners (up is negative)
            for (int Y = Math.max(0, (int) ((Math.min(A[1], B[1]) - l) * S)); Y <= Math.min(H - 1, (int) ((Math.max(A[1], B[1]) + l) * S)); Y++) for (int X = Math.max(0, (int) ((Math.min(A[0], B[0]) - 1) * S)); X <= Math.min(W - 1, (int) ((Math.max(A[0], B[0]) + 1) * S)); X++) {
                double x = (X + 0.5) / S - 0.5, y = (Y + 0.5) / S - 0.5, t = ((x - A[0]) * ux + (y - A[1]) * uy) / l2, v = (-(x - A[0]) * uy + (y - A[1]) * ux) / l; if (t <= 0 || t >= 1) continue;
                double arc = Math.pow(4 * t * (1 - t), 0.7), top = hu * arc, bot = hd * arc, in = Math.min(v - top, bot - v) * S + 0.5; if (in <= 0) continue;
                double d = Math.hypot(x - ix, y - iy); int cl = white, w8 = (int) (256 * Math.min(1, in)), i = Y * W + X;
                double ai = Math.max(0, Math.min(1, (ir - d) * S + 0.5)), rim = Math.max(0, 1 - Math.abs(d - ir) * S / 1.2), ap = Math.max(0, Math.min(1, (pr - d) * S + 0.5));
                cl = mix2(cl, iris, (int) (255 * ai)); cl = mix2(cl, 0xff000000 | INK, (int) (255 * Math.max(0.6 * rim, 0.92 * ap)));
                o[i] = mix2(o[i], cl, Math.min(255, w8)); cov[i] = (byte) ((cov[i] & 255) * (256 - w8) >> 8);
            }
        }
    }
    private static double luma(int c) { return (3 * (c >> 16 & 255) + 6 * (c >> 8 & 255) + (c & 255)) / 10.0; }
    /** A sent colour as the paint shows it (wash without its noise). */
    private static int onPaper(int c) {
        int v = 0; for (int k = 16; k >= 0; k -= 8) { float pap = PAPER >> k & 255, a = Math.min(1, (1 - Math.max(0, Math.min(255, 126 + 1.2f * ((c >> k & 255) - 126))) / 255f) * 0.95f); v = v << 8 | clamp(pap * (1 - a)); }
        return 0xff000000 | v;
    }

    /** One key's washes into o and its outline into cov, read through the camera movement (room) and the eyes' movement (person). */
    private static void layer(Key k, float[] face, float[] cam, int w, int h, float S, int W, int H, int[] o, byte[] cov) {
        double[] Ti = invert(similarity(k.ref, face)), Ro = {1, 0, 0, 0, 1, 0};           // picture -> person's key picture; picture -> room's key picture
        if (cam != null && !PuppetDraw.isStill(cam)) {
            double cx = (w - 1) / 2.0, cy = (h - 1) / 2.0, co = Math.cos(cam[2]) / cam[3], si = Math.sin(cam[2]) / cam[3];
            Ro = new double[]{co, si, cx - co * (cx + cam[0]) - si * (cy + cam[1]), -si, co, cy + si * (cx + cam[0]) - co * (cy + cam[1])};
        }
        double[] P = out(Ti, S), Rr = out(Ro, S);                                     // the same maps from output pixels
        int lim = (w - 1) << 16, limY = (h - 1) << 16;
        for (int Y = 0; Y < H; Y++) {
            long rx = Math.round((Rr[1] * Y + Rr[2]) * 65536), ry = Math.round((Rr[4] * Y + Rr[5]) * 65536), rdx = Math.round(Rr[0] * 65536), rdy = Math.round(Rr[3] * 65536);
            long px = Math.round((P[1] * Y + P[2]) * 65536), py = Math.round((P[4] * Y + P[5]) * 65536), pdx = Math.round(P[0] * 65536), pdy = Math.round(P[3] * 65536);
            for (int X = 0; X < W; X++, rx += rdx, ry += rdy, px += pdx, py += pdy) {
                int jx = (int) Math.max(0, Math.min(lim, rx)), jy = (int) Math.max(0, Math.min(limY, ry));
                // 0.48.5: past the key picture's edge (a pan) the room goes on as the edge's mean, not its pixels drawn out into streaks
                int c = rx >= 0 && ry >= 0 && rx <= lim && ry <= limY ? bil(k.room, w, jx, jy) : along(k.room, w, jx, jy, ry < 0 || ry > limY, 12, 2);
                if (k.person != null) {
                    // Past the key picture's edge the person goes on as at the edge (0.48.2): a body cut by the picture's border moved up or away
                    // with the face showed the border as a straight cut across the torso. Only the wash goes on, not its lines.
                    boolean in = px >= 0 && py >= 0 && px <= lim && py <= limY;
                    int ix = (int) Math.max(0, Math.min(lim, px)), iy = (int) Math.max(0, Math.min(limY, py)), a = bilB(k.alpha, w, ix, iy);
                    if (a > 0) {
                        c = mix2(c, in ? bil(k.person, w, ix, iy) : along(k.person, w, ix, iy, py < 0 || py > limY), a);
                        if (in && a < 255) { int l = bilB(k.line, w, ix, iy); if (l > 0) cov[Y * W + X] = (byte) l; }
                        if (in && k.pink != null) { int l = bilB(k.pink, w, ix, iy) * a >> 8; if (l > (cov[Y * W + X] & 255)) cov[Y * W + X] = (byte) l; }
                    }
                }
                o[Y * W + X] = c;
            }
        }
    }

    /** The person's wash past the key picture's edge: the mean of 9 samples 6 pixels apart along the edge (across: x), so the edge's details do
     *  not run on as streaks. */
    private static int along(int[] px, int w, int ix, int iy, boolean across) { return along(px, w, ix, iy, across, 4, 6); }

    /** The room d picture pixels past the key picture's edge (0.55, Rich): the mean along the edge over a stretch that widens with the distance, so
     *  what a pan uncovers melts into the edge's colours instead of running on as bands. */
    static float SPREAD = 0.12f;
    private static int beyond(int[] px, int w, int ix, int iy, boolean across, long d) { return alongFine(px, w, ix, iy, across, 12, (2 << 16) + (int) Math.min(24 << 16, d * SPREAD)); }   // d and the step in 1/65536: whole steps showed as ripples

    /** The mean of 2n+1 samples step pixels apart along the edge, weighted as a triangle (the room past the edge after a pan, 0.48.5: n 12, step 2,
     *  so stripes along the edge do not come through as bands). */
    private static int along(int[] px, int w, int ix, int iy, boolean across, int n, int step) { return alongFine(px, w, ix, iy, across, n, step << 16); }
    private static int alongFine(int[] px, int w, int ix, int iy, boolean across, int n, int step) {
        int r = 0, g = 0, b = 0, sum = 0, lim = across ? (w - 1) << 16 : (px.length / w - 1) << 16;
        for (int t = -n; t <= n; t++) {
            int v = (across ? ix : iy) + t * step, wt = n + 1 - Math.abs(t); v = Math.max(0, Math.min(lim, v));
            int c = across ? bil(px, w, v, iy) : bil(px, w, ix, v); r += wt * (c >> 16 & 255); g += wt * (c >> 8 & 255); b += wt * (c & 255); sum += wt;
        }
        return 0xff000000 | (r / sum) << 16 | (g / sum) << 8 | b / sum;
    }

    /** A picture-pixel map m composed with output pixel -> picture pixel ((X + 0.5) / S - 0.5). */
    private static double[] out(double[] m, float S) {
        double b = 0.5 / S - 0.5;
        return new double[]{m[0] / S, m[1] / S, m[0] * b + m[1] * b + m[2], m[3] / S, m[4] / S, m[3] * b + m[4] * b + m[5]};
    }

    /** Bilinear read at 16.16 fixed point (x below (w - 1) << 16, y below (h - 1) << 16). */
    /** A picture read between its pixels (16.16 fixed point), for the player's strip keys. */
    static int pixel(int[] im, int w, int x, int y) { return bil(im, w, x, y); }
    private static int bil(int[] im, int w, int x, int y) {
        int x0 = x >> 16, y0 = y >> 16, ax = (x >> 8) & 255, ay = (y >> 8) & 255, i = y0 * w + x0;
        if (ax == 0 && ay == 0) return im[i];
        int x1 = ax == 0 ? i : i + 1;
        int t = mix2(im[i], im[x1], ax);
        return ay == 0 ? t : mix2(t, mix2(im[i + w], im[x1 + w], ax), ay);
    }

    private static int bilB(byte[] im, int w, int x, int y) {
        int x0 = x >> 16, y0 = y >> 16, ax = (x >> 8) & 255, ay = (y >> 8) & 255, i = y0 * w + x0;
        int a = im[i] & 255, b = ax == 0 ? a : im[i + 1] & 255;
        if (ay == 0) return (a * (256 - ax) + b * ax) >> 8;
        int c = im[i + w] & 255, d = ax == 0 ? c : im[i + w + 1] & 255;
        return ((a * (256 - ax) + b * ax) * (256 - ay) + (c * (256 - ax) + d * ax) * ay) >> 16;
    }

    /** a/256 of q over p (a up to 255), two channels at once. */
    private static int mix2(int p, int q, int a) {
        int na = 256 - a;
        int rb = (((p & 0xff00ff) * na + (q & 0xff00ff) * a) >>> 8) & 0xff00ff, g = (((p & 0xff00) * na + (q & 0xff00) * a) >>> 8) & 0xff00;
        return 0xff000000 | rb | g;
    }

    /** The face as brush lines from the 30 points (Landmarks.FACE_IDX order), into the ink cover cov (W x H, picture pixels times S). all: brows,
     *  nose and jaw too (without the person's own lines; with them only the eyes and the lips, which move). */
    /** The eyes are drawn shut below EYE_SHUT of their usual opening: the larger of the opening now and the usual one times EYE_FORGET, kept
     *  in the key (0.48.5). Before, a fixed 0.09 eye distances shut the eyes of a face whose detector puts the lids close (0.04 to 0.06 with
     *  glasses on, the owner's recordings of 2026-12-20, eyes open); blinks fall to half or less of the usual opening in both. */
    static final float EYE_SHUT = 0.55f, EYE_FORGET = 0.99f, EYE_LEAST = 0.035f;
    static float eyeOpen(float[] f) {
        double ed = Math.hypot((f[4] + f[6] - f[0] - f[2]) / 2, (f[5] + f[7] - f[1] - f[3]) / 2); if (ed < 1e-6) return 0;
        return (float) ((Math.hypot(f[8] - f[10], f[9] - f[11]) + Math.hypot(f[12] - f[14], f[13] - f[15])) / 2 / ed);
    }
    static void features(float[] f, byte[] cov, float S, int W, int H, boolean all, Key k) { features(f, cov, S, W, H, all, k, false); }
    /** ownPupils: the pupils are drawn already (eyes). */
    static void features(float[] f, byte[] cov, float S, int W, int H, boolean all, Key k, boolean ownPupils) {
        Brush b = new Brush(cov, S, W, H);
        double[] L = mid(f, 0, 1), R = mid(f, 2, 3);
        double ed = Math.hypot(R[0] - L[0], R[1] - L[1]); if (ed < 3) return;
        float usual = eyeOpen(f);
        if (k != null) { if (k.eyeRef <= 0 && k.ref != null && k.ref.length >= 16) k.eyeRef = eyeOpen(k.ref); usual = k.eyeRef = Math.max(usual, k.eyeRef * EYE_FORGET); }
        double shut = EYE_SHUT * Math.max(EYE_LEAST, usual) * ed;
        double ux = (R[0] - L[0]) / ed, uy = (R[1] - L[1]) / ed, vx = -uy, vy = ux;          // along the eyes, and down the face
        double wd = Math.max(1.1, 0.028 * ed * S);
        for (int e = 0; e < 2; e++) {                                                          // eyes
            int o = e == 0 ? 0 : 2, up = e == 0 ? 4 : 6, lo = e == 0 ? 5 : 7;
            double open = Math.hypot(f[2 * up] - f[2 * lo], f[2 * up + 1] - f[2 * lo + 1]);
            if (open > shut) { b.spline(new double[][]{pt(f, o), pt(f, up), pt(f, o + 1), pt(f, lo)}, true, wd * 0.8, 0.9); double[] c = mid(f, up, lo); if (!ownPupils) b.disk(c[0], c[1], Math.min(0.075 * ed, 0.42 * open) * S, 0.95); }
            else b.spline(new double[][]{pt(f, o), mid(f, up, lo), pt(f, o + 1)}, false, wd, 0.9);
        }
        int[] outer = {12, 22, 16, 23, 13, 25, 17, 24}, inner = {12, 26, 14, 27, 13, 29, 15, 28};   // lips
        boolean open = Math.hypot(f[28] - f[30], f[29] - f[31]) > 0.07 * ed;
        if (open) b.fill(poly(f, inner), 0.85);
        b.spline(poly(f, outer), true, wd * 0.75, 0.55);
        b.spline(poly(f, open ? inner : new int[]{12, 14, 13}), open, wd, 0.9);
        if (!all) return;
        for (int s = 0; s < 2; s++) {                                                          // brows: outer, middle, the inner end estimated
            double[] out = pt(f, s == 0 ? 8 : 10), md = pt(f, s == 0 ? 9 : 11);
            b.spline(new double[][]{out, md, {md[0] + 0.6 * (md[0] - out[0]) + 0.04 * ed * vx, md[1] + 0.6 * (md[1] - out[1]) + 0.04 * ed * vy}}, false, wd * 1.3, 0.85);
        }
        double[] tip = pt(f, 18), E = {(L[0] + R[0]) / 2, (L[1] + R[1]) / 2};               // nose: a faint bridge and the line under it
        b.spline(new double[][]{{E[0] + 0.45 * (tip[0] - E[0]) + 0.08 * ed * ux, E[1] + 0.45 * (tip[1] - E[1]) + 0.08 * ed * uy}, {tip[0] + 0.07 * ed * ux - 0.05 * ed * vx, tip[1] + 0.07 * ed * uy - 0.05 * ed * vy}}, false, wd * 0.7, 0.45);
        double[][] nq = {{-0.2, -0.04}, {-0.11, 0.05}, {0, 0.08}, {0.11, 0.05}, {0.2, -0.04}}, nose = new double[5][];
        for (int i = 0; i < 5; i++) nose[i] = new double[]{tip[0] + ed * (nq[i][0] * ux + nq[i][1] * vx), tip[1] + ed * (nq[i][0] * uy + nq[i][1] * vy)};
        b.spline(nose, false, wd * 0.8, 0.8);
        double[] c19 = pt(f, 19), s20 = pt(f, 20), s21 = pt(f, 21);                           // jaw: from the sides round to the chin
        b.spline(new double[][]{s20, bulge(s20, c19, tip, 0.62, 0.2 * ed), {c19[0] - 0.22 * ed * ux, c19[1] - 0.22 * ed * uy}, c19,
                {c19[0] + 0.22 * ed * ux, c19[1] + 0.22 * ed * uy}, bulge(s21, c19, tip, 0.62, 0.2 * ed), s21}, false, wd * 1.1, 0.6);
    }

    /** Brush strokes into an ink cover: each pixel keeps the most ink any stroke gives it, so crossings do not darken. */
    private static final class Brush {
        final byte[] cov; final float S; final int W, H;
        Brush(byte[] cov, float S, int W, int H) { this.cov = cov; this.S = S; this.W = W; this.H = H; }

        /** A Catmull-Rom curve through picture points, wd output pixels wide, an open stroke tapered at its ends. */
        void spline(double[][] p, boolean closed, double wd, double op) {
            int n = p.length, segs = closed ? n : n - 1;
            for (int i = 0; i < segs; i++) {
                double[] p0 = p[closed ? (i - 1 + n) % n : Math.max(0, i - 1)], p1 = p[i], p2 = p[(i + 1) % n], p3 = p[closed ? (i + 2) % n : Math.min(n - 1, i + 2)];
                int m = Math.max(2, (int) (Math.hypot(p2[0] - p1[0], p2[1] - p1[1]) * S * 2));
                for (int s = 0; s < m; s++) {
                    double t = s / (double) m, t2 = t * t, t3 = t2 * t;
                    double x = 0.5 * (2 * p1[0] + (p2[0] - p0[0]) * t + (2 * p0[0] - 5 * p1[0] + 4 * p2[0] - p3[0]) * t2 + (3 * p1[0] - p0[0] - 3 * p2[0] + p3[0]) * t3);
                    double y = 0.5 * (2 * p1[1] + (p2[1] - p0[1]) * t + (2 * p0[1] - 5 * p1[1] + 4 * p2[1] - p3[1]) * t2 + (3 * p1[1] - p0[1] - 3 * p2[1] + p3[1]) * t3);
                    disk(x, y, wd / 2 * (closed ? 1 : 0.45 + 0.55 * Math.sin(Math.PI * (i + t) / segs)), op);
                }
            }
        }

        void disk(double px, double py, double r, double op) {
            double X = (px + 0.5) * S - 0.5, Y = (py + 0.5) * S - 0.5; r = Math.max(0.6, r);
            for (int y = Math.max(0, (int) Math.floor(Y - r - 1)); y <= Math.min(H - 1, (int) Math.ceil(Y + r + 1)); y++)
                for (int x = Math.max(0, (int) Math.floor(X - r - 1)); x <= Math.min(W - 1, (int) Math.ceil(X + r + 1)); x++) {
                    int a = (int) (Math.max(0, Math.min(1, r + 0.5 - Math.hypot(x - X, y - Y))) * op * 255);
                    if (a > (cov[y * W + x] & 255)) cov[y * W + x] = (byte) a;
                }
        }

        void fill(double[][] p, double op) {
            double x0 = 1e9, x1 = -1e9, y0 = 1e9, y1 = -1e9;
            for (double[] q : p) { x0 = Math.min(x0, q[0]); x1 = Math.max(x1, q[0]); y0 = Math.min(y0, q[1]); y1 = Math.max(y1, q[1]); }
            for (int Y = Math.max(0, (int) (y0 * S)); Y <= Math.min(H - 1, (int) (y1 * S) + 1); Y++) for (int X = Math.max(0, (int) (x0 * S)); X <= Math.min(W - 1, (int) (x1 * S) + 1); X++) {
                double x = (X + 0.5) / S - 0.5, y = (Y + 0.5) / S - 0.5; boolean in = false;
                for (int i = 0, j = p.length - 1; i < p.length; j = i++) if ((p[i][1] > y) != (p[j][1] > y) && x < (p[j][0] - p[i][0]) * (y - p[i][1]) / (p[j][1] - p[i][1]) + p[i][0]) in = !in;
                if (in && op * 255 > (cov[Y * W + X] & 255)) cov[Y * W + X] = (byte) (op * 255);
            }
        }
    }

    // ---- small things ---------------------------------------------------------------------------------------------------------------------

    /** The point t of the way from a to b, pushed out by d away from the face's middle c. */
    private static double[] bulge(double[] a, double[] b, double[] c, double t, double d) {
        double x = a[0] + t * (b[0] - a[0]), y = a[1] + t * (b[1] - a[1]), nx = a[1] - b[1], ny = b[0] - a[0], n = Math.hypot(nx, ny);
        if (n < 1e-6) return new double[]{x, y};
        nx /= n; ny /= n; if (nx * (x - c[0]) + ny * (y - c[1]) < 0) { nx = -nx; ny = -ny; }
        return new double[]{x + d * nx, y + d * ny};
    }

    private static double[] pt(float[] f, int i) { return new double[]{f[2 * i], f[2 * i + 1]}; }
    private static double[] mid(float[] f, int i, int j) { return new double[]{(f[2 * i] + f[2 * j]) / 2.0, (f[2 * i + 1] + f[2 * j + 1]) / 2.0}; }
    private static double[][] poly(float[] f, int[] ix) { double[][] p = new double[ix.length][]; for (int i = 0; i < ix.length; i++) p[i] = pt(f, ix[i]); return p; }

    /** Key picture -> now: the turn, scale and shift that carry the key's eye centres onto the present ones; none without both. */
    static double[] similarity(float[] a, float[] b) {
        if (a == null || b == null) return new double[]{1, 0, 0, 0, 1, 0};
        double[] la = mid(a, 0, 1), ra = mid(a, 2, 3), lb = mid(b, 0, 1), rb = mid(b, 2, 3);
        double ax = ra[0] - la[0], ay = ra[1] - la[1], bx = rb[0] - lb[0], by = rb[1] - lb[1], d = ax * ax + ay * ay;
        if (d < 1) return new double[]{1, 0, 0, 0, 1, 0};
        double c = (ax * bx + ay * by) / d, s = (ax * by - ay * bx) / d;
        double cxa = (la[0] + ra[0]) / 2, cya = (la[1] + ra[1]) / 2, cxb = (lb[0] + rb[0]) / 2, cyb = (lb[1] + rb[1]) / 2;
        return new double[]{c, -s, cxb - c * cxa + s * cya, s, c, cyb - s * cxa - c * cya};
    }

    private static double[] invert(double[] m) {
        double det = m[0] * m[4] - m[1] * m[3], a = m[4] / det, b = -m[1] / det, c = -m[3] / det, d = m[0] / det;
        return new double[]{a, b, -(a * m[2] + b * m[5]), c, d, -(c * m[2] + d * m[5])};
    }

    private static int clamp(float v) { return Math.max(0, Math.min(255, Math.round(v))); }
}
