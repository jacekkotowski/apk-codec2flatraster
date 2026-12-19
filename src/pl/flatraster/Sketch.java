package pl.flatraster;

/** Puppet as ink and watercolour (0.46): the player draws, it does not warp. The face points become brush lines (eyes as lids with a pupil, a
 *  closed eye as one line, brows, nose, lips with the open mouth filled, jaw), the person mask an outline, the key picture two soft washes of
 *  colour (the person's and the room's, kept apart), and the room's ink lines stay on the room's wash. The person's wash and outline follow the
 *  eyes (turn, scale, shift), the room follows the camera. Lines are drawn at a scale above the picture size: they need no pixels from the
 *  sender, so a Sketch recording sends the key as coarse colour squares only and no face picture (PuppetEncoder.sketch).
 *  Looked at first on the owner's recordings (tools/sketch, PLAN.md "Sketch: a look first"): "They read as me". Pure Java, so it runs in tests. */
final class Sketch {
    static final int PAPER = 0xf3ede0, INK = 0x2a2520, CELLS = 16, COLOURS = 6, MAX_PIXELS = 300_000;

    /** What one key picture gives: the room's and the person's washes (w x h, rgb), the person's soft outline weight (null without a mask),
     *  and the face points the key shows. */
    static final class Key { int[] room, person; byte[] alpha, line; float[] ref; }

    /** The output is the picture size times this: about MAX_PIXELS, at least the picture, at most 3 times it. */
    static float scale(int w, int h) { return (float) Math.max(1, Math.min(3, Math.sqrt(MAX_PIXELS / (double) (w * h)))); }
    static int outW(int w, int h) { return Math.round(w * scale(w, h)); }
    static int outH(int w, int h) { return Math.round(h * scale(w, h)); }

    /** Washes from a key picture px (argb, w x h) and its person mask (may be null); ink: the room's line map (may be null). The person's
     *  weight (alpha, 0 to 255, softened over about w/120) and outline (line: ink where the weight crosses one half) are made here once. */
    static Key key(int[] px, byte[] mask, int w, int h, float[] ref, byte[] ink, int inkMw, int inkS) {
        Key k = new Key(); k.ref = ref;
        k.room = wash(px, mask, false, w, h);
        if (ink != null) inkLines(k.room, w, h, ink, inkMw, inkS, mask);
        if (mask != null) {
            k.person = wash(px, mask, true, w, h);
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

    /** The room's lines as ink on its wash: the line map read in between its cells (smooth, not in blocks), darker where it is surely a line. */
    static void inkLines(int[] px, int w, int h, byte[] map, int mw, int s, byte[] mask) {
        int mh = map.length / mw;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            if (mask != null && mask[i] != 0) continue;
            float fx = Math.max(0, Math.min(mw - 1.001f, (x + 0.5f) / s - 0.5f)), fy = Math.max(0, Math.min(mh - 1.001f, (y + 0.5f) / s - 0.5f));
            int x0 = (int) fx, y0 = (int) fy, j = y0 * mw + x0; float ax = fx - x0, ay = fy - y0;
            float v = (1 - ay) * ((1 - ax) * (map[j] != 0 ? 1 : 0) + ax * (map[j + 1] != 0 ? 1 : 0)) + ay * ((1 - ax) * (map[j + mw] != 0 ? 1 : 0) + ax * (map[j + mw + 1] != 0 ? 1 : 0));
            int a = Math.round(Math.max(0, Math.min(1, (v - 0.2f) / 0.45f)) * 0.8f * 255);
            if (a > 0) px[i] = mix2(px[i], 0xff000000 | INK, a);
        }
    }

    // ---- washes ---------------------------------------------------------------------------------------------------------------------------

    /** The mean colour of cells about w/CELLS wide over the person's pixels (or the room's), COLOURS colours chosen among the cells, enlarged
     *  smoothly and put back to those colours (flat areas), softened so they bleed, a little more colourful, lightened towards the paper, and
     *  a little darker where two colours meet (the pigment at a wash's edge). */
    static volatile int plain;   // tools only (tools/sketch PLAIN=1 or 2), for comparison: 1 blurred colour; 2 the owner's layer recipe (blurred colour, tones to 5 levels, multiplied over paper at 55%)
    static int[] wash(int[] px, byte[] mask, boolean personSide, int w, int h) {
        int c = Math.max(4, w / CELLS), gw = (w + c - 1) / c, gh = (h + c - 1) / c, n = gw * gh;
        float[] g = new float[n * 3]; int[] cnt = new int[n];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            if (mask != null && (mask[i] != 0) != personSide) continue;
            int j = (y / c) * gw + x / c, v = px[i]; cnt[j]++; g[3 * j] += v >> 16 & 255; g[3 * j + 1] += v >> 8 & 255; g[3 * j + 2] += v & 255;
        }
        boolean any = false;
        for (int j = 0; j < n; j++) if (cnt[j] > 0) { any = true; for (int k = 0; k < 3; k++) g[3 * j + k] /= cnt[j]; }
        if (!any) { int[] o = new int[w * h]; java.util.Arrays.fill(o, PAPER); return o; }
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
        if (plain != 0) {                                                              // the plain look: the cell colours, blurred (bilinear between cell centres)
            int[] o = new int[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                float fx = Math.max(0, Math.min(gw - 1, (x + 0.5f) / c - 0.5f)), fy = Math.max(0, Math.min(gh - 1, (y + 0.5f) / c - 0.5f));
                int x0 = (int) fx, y0 = (int) fy, x1 = Math.min(gw - 1, x0 + 1), y1 = Math.min(gh - 1, y0 + 1); float ax = fx - x0, ay = fy - y0; int v = 0;
                for (int k = 0; k < 3; k++) {
                    float t = (g[3 * (y0 * gw + x0) + k] * (1 - ax) + g[3 * (y0 * gw + x1) + k] * ax) * (1 - ay) + (g[3 * (y1 * gw + x0) + k] * (1 - ax) + g[3 * (y1 * gw + x1) + k] * ax) * ay;
                    v = v << 8 | Math.max(0, Math.min(255, Math.round(t)));
                }
                if (plain == 2) {                                                  // Levels: brightness to 5 steps, hue kept; then Multiply at 55% over the paper
                    int r = v >> 16 & 255, gg = v >> 8 & 255, b = v & 255; float L = Math.max(1, (r * 3 + gg * 6 + b) / 10f), Lq = Math.min(255, Math.round(L / 51f + 0.5f) * 51f), f = Lq / L, a = 0.55f;
                    int pr = PAPER >> 16 & 255, pg = PAPER >> 8 & 255, pb = PAPER & 255;
                    r = Math.round(pr * (1 - a + a * Math.min(255, r * f) / 255)); gg = Math.round(pg * (1 - a + a * Math.min(255, gg * f) / 255)); b = Math.round(pb * (1 - a + a * Math.min(255, b * f) / 255));
                    v = r << 16 | gg << 8 | b;
                }
                o[y * w + x] = v;
            }
            return o;
        }
        float[][] cen = centres(g, n, personSide ? 4 : COLOURS);                     // skin in few patches, the room in more
        byte[] lab = new byte[w * h];                                              // each pixel: the nearest of the colours, between cell centres
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            float fx = Math.max(0, Math.min(gw - 1.001f, (x + 0.5f) / c - 0.5f)), fy = Math.max(0, Math.min(gh - 1.001f, (y + 0.5f) / c - 0.5f));
            int x0 = (int) fx, y0 = (int) fy, x1 = Math.min(gw - 1, x0 + 1), y1 = Math.min(gh - 1, y0 + 1); float ax = fx - x0, ay = fy - y0;
            float[] v = new float[3];
            for (int k = 0; k < 3; k++) v[k] = (1 - ay) * ((1 - ax) * g[3 * (y0 * gw + x0) + k] + ax * g[3 * (y0 * gw + x1) + k]) + ay * ((1 - ax) * g[3 * (y1 * gw + x0) + k] + ax * g[3 * (y1 * gw + x1) + k]);
            int best = 0; float bd = Float.MAX_VALUE;
            for (int t = 0; t < cen.length; t++) { float d = 0; for (int k = 0; k < 3; k++) d += (v[k] - cen[t][k]) * (v[k] - cen[t][k]); if (d < bd) { bd = d; best = t; } }
            lab[y * w + x] = (byte) best;
        }
        // distance to the patch's edge (city blocks, two passes): the pigment pools at a wash's rim
        int far = Math.max(2, c / 3); int[] dist = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x, l = lab[i];
            boolean edge = (x > 0 && lab[i - 1] != l) || (x < w - 1 && lab[i + 1] != l) || (y > 0 && lab[i - w] != l) || (y < h - 1 && lab[i + w] != l);
            dist[i] = edge ? 0 : far;
        }
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { int i = y * w + x; if (x > 0) dist[i] = Math.min(dist[i], dist[i - 1] + 1); if (y > 0) dist[i] = Math.min(dist[i], dist[i - w] + 1); }
        for (int y = h - 1; y >= 0; y--) for (int x = w - 1; x >= 0; x--) { int i = y * w + x; if (x < w - 1) dist[i] = Math.min(dist[i], dist[i + 1] + 1); if (y < h - 1) dist[i] = Math.min(dist[i], dist[i + w] + 1); }
        float[] col = new float[w * h * 3];
        for (int i = 0; i < w * h; i++) {
            float[] q = cen[lab[i]]; float grey = (q[0] + q[1] + q[2]) / 3;
            for (int k = 0; k < 3; k++) col[3 * i + k] = Math.max(0, Math.min(255, grey + 1.3f * (q[k] - grey)));
        }
        box(col, w, h, 3, Math.max(1, c / 8));                                    // only the patch edges are softened (wet on dry)
        int bloom = Math.max(4, w / 6);                                            // uneven pigment: soft blooms about w/6 across
        int[] o = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            float dens = 0.62f + 0.22f * noise(x / (float) bloom, y / (float) bloom, personSide ? 11 : 5);
            dens *= 1 + 0.16f * Math.max(0, 1 - dist[i] / (float) far);           // darker at the rim
            float grain = hash(x, y, 3) * 2 - 1;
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

    /** Smooth value noise in 0..1 (bilinear between hashed lattice points, smoothstepped). */
    private static float noise(float x, float y, int seed) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y); float fx = x - x0, fy = y - y0;
        fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy);
        float a = hash(x0, y0, seed), b = hash(x0 + 1, y0, seed), c = hash(x0, y0 + 1, seed), d = hash(x0 + 1, y0 + 1, seed);
        return (1 - fy) * ((1 - fx) * a + fx * b) + fy * ((1 - fx) * c + fx * d);
    }

    private static float hash(int x, int y, int seed) { int q = x * 374761393 + y * 668265263 + seed * 1442695041; q = (q ^ (q >>> 13)) * 1274126177; return ((q ^ (q >>> 16)) & 0xffff) / 65535f; }

    /** up to want centres of the cells' colours (k-means, spread start, fixed seed). */
    private static float[][] centres(float[] g, int n, int want) {
        int k = Math.min(want, n); float[][] cen = new float[k][];
        java.util.Random rnd = new java.util.Random(7);
        for (int t = 0; t < k; t++) { int j = rnd.nextInt(n); cen[t] = new float[]{g[3 * j], g[3 * j + 1], g[3 * j + 2]}; }
        for (int it = 0; it < 10; it++) {
            float[][] s = new float[k][3]; int[] m = new int[k];
            for (int j = 0; j < n; j++) {
                int b = 0; float bd = Float.MAX_VALUE;
                for (int t = 0; t < k; t++) { float d = 0; for (int q = 0; q < 3; q++) { float e = g[3 * j + q] - cen[t][q]; d += e * e; } if (d < bd) { bd = d; b = t; } }
                m[b]++; for (int q = 0; q < 3; q++) s[b][q] += g[3 * j + q];
            }
            for (int t = 0; t < k; t++) if (m[t] > 0) for (int q = 0; q < 3; q++) cen[t][q] = s[t][q] / m[t];
        }
        return cen;
    }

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
    static int[] frame(Key k, float[] face, float[] cam, Key was, float[] wasCam, int fade, int w, int h) {
        float S = scale(w, h); int W = outW(w, h), H = outH(w, h);
        int[] o = new int[W * H]; byte[] cov = new byte[W * H];
        layer(k, face, cam, w, h, S, W, H, o, cov);
        if (was != null && fade < 256) {
            int[] o2 = new int[W * H]; byte[] cov2 = new byte[W * H];
            layer(was, face, wasCam, w, h, S, W, H, o2, cov2);
            for (int i = 0; i < o.length; i++) { o[i] = mix2(o2[i], o[i], fade); int c2 = (cov2[i] & 255) * (256 - fade) >> 8; if (c2 > (cov[i] & 255)) cov[i] = (byte) c2; }
        }
        if (face != null) features(face, cov, S, W, H);
        for (int i = 0; i < o.length; i++) { int a = cov[i] & 255; if (a != 0) o[i] = mix2(o[i], 0xff000000 | INK, a); }
        return o;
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
                int c = bil(k.room, w, (int) Math.max(0, Math.min(lim, rx)), (int) Math.max(0, Math.min(limY, ry)));
                if (k.person != null && px >= 0 && py >= 0 && px <= lim && py <= limY) {
                    int ix = (int) px, iy = (int) py, a = bilB(k.alpha, w, ix, iy);
                    if (a > 0) {
                        c = mix2(c, bil(k.person, w, ix, iy), a);
                        if (a < 255) { int l = bilB(k.line, w, ix, iy); if (l > 0) cov[Y * W + X] = (byte) l; }
                    }
                }
                o[Y * W + X] = c;
            }
        }
    }

    /** A picture-pixel map m composed with output pixel -> picture pixel ((X + 0.5) / S - 0.5). */
    private static double[] out(double[] m, float S) {
        double b = 0.5 / S - 0.5;
        return new double[]{m[0] / S, m[1] / S, m[0] * b + m[1] * b + m[2], m[3] / S, m[4] / S, m[3] * b + m[4] * b + m[5]};
    }

    /** Bilinear read at 16.16 fixed point (x below (w - 1) << 16, y below (h - 1) << 16). */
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

    /** The face as brush lines from the 30 points (Landmarks.FACE_IDX order), into the ink cover cov (W x H, picture pixels times S). */
    static void features(float[] f, byte[] cov, float S, int W, int H) {
        Brush b = new Brush(cov, S, W, H);
        double[] L = mid(f, 0, 1), R = mid(f, 2, 3);
        double ed = Math.hypot(R[0] - L[0], R[1] - L[1]); if (ed < 3) return;
        double ux = (R[0] - L[0]) / ed, uy = (R[1] - L[1]) / ed, vx = -uy, vy = ux;          // along the eyes, and down the face
        double wd = Math.max(1.1, 0.028 * ed * S);
        for (int e = 0; e < 2; e++) {                                                          // eyes
            int o = e == 0 ? 0 : 2, up = e == 0 ? 4 : 6, lo = e == 0 ? 5 : 7;
            double open = Math.hypot(f[2 * up] - f[2 * lo], f[2 * up + 1] - f[2 * lo + 1]);
            if (open > 0.09 * ed) { b.spline(new double[][]{pt(f, o), pt(f, up), pt(f, o + 1), pt(f, lo)}, true, wd * 0.8, 0.9); double[] c = mid(f, up, lo); b.disk(c[0], c[1], Math.min(0.075 * ed, 0.42 * open) * S, 0.95); }
            else b.spline(new double[][]{pt(f, o), mid(f, up, lo), pt(f, o + 1)}, false, wd, 0.9);
        }
        for (int s = 0; s < 2; s++) {                                                          // brows: outer, middle, the inner end estimated
            double[] out = pt(f, s == 0 ? 8 : 10), md = pt(f, s == 0 ? 9 : 11);
            b.spline(new double[][]{out, md, {md[0] + 0.6 * (md[0] - out[0]) + 0.04 * ed * vx, md[1] + 0.6 * (md[1] - out[1]) + 0.04 * ed * vy}}, false, wd * 1.3, 0.85);
        }
        double[] tip = pt(f, 18), E = {(L[0] + R[0]) / 2, (L[1] + R[1]) / 2};               // nose: a faint bridge and the line under it
        b.spline(new double[][]{{E[0] + 0.45 * (tip[0] - E[0]) + 0.08 * ed * ux, E[1] + 0.45 * (tip[1] - E[1]) + 0.08 * ed * uy}, {tip[0] + 0.07 * ed * ux - 0.05 * ed * vx, tip[1] + 0.07 * ed * uy - 0.05 * ed * vy}}, false, wd * 0.7, 0.45);
        double[][] nq = {{-0.2, -0.04}, {-0.11, 0.05}, {0, 0.08}, {0.11, 0.05}, {0.2, -0.04}}, nose = new double[5][];
        for (int i = 0; i < 5; i++) nose[i] = new double[]{tip[0] + ed * (nq[i][0] * ux + nq[i][1] * vx), tip[1] + ed * (nq[i][0] * uy + nq[i][1] * vy)};
        b.spline(nose, false, wd * 0.8, 0.8);
        int[] outer = {12, 22, 16, 23, 13, 25, 17, 24}, inner = {12, 26, 14, 27, 13, 29, 15, 28};   // lips
        boolean open = Math.hypot(f[28] - f[30], f[29] - f[31]) > 0.07 * ed;
        if (open) b.fill(poly(f, inner), 0.85);
        b.spline(poly(f, outer), true, wd * 0.75, 0.55);
        b.spline(poly(f, open ? inner : new int[]{12, 14, 13}), open, wd, 0.9);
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
