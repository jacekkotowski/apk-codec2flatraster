package pl.flatraster;

/** The Puppet face picture (0.31): at each key picture the face is also sent as its own small picture with its own colours, because the key picture's
 *  colours are spent on the whole scene and leave the face one or two flat colours (no eyes, no mouth). The camera frame the models see is turned and
 *  scaled so the eye centres land at fixed places of a small canvas (eye distance ED pixels, canvas 3 ED x 5 ED since 0.33, see SHAPE), smoothed, cut to K colours of its
 *  own, and everything outside the head outline (the face points and the anchors above the face, as PuppetDraw.headAnchors places them) is one more
 *  colour; the Exact coder codes it (about 300 bytes). The player pastes it into the key picture once, with a soft edge, before the warp.
 *  Measured before it was built (tools/face/face.py, PLAN.md "0.31"). Both sides place the canvas from the face points as the receiver decodes them,
 *  so they agree to the bit. Pure Java except the coder, so it runs in tests. */
final class FacePicture {
    static final int ED = 20, K = 12;
    static final float SIGMA_COLOR = 24, SIGMA_SPACE = 3;
    /** An album entry changes a pixel of the base only where its colour is further than this from the base's (RGB distance; tools/face/AlbumSim). */
    static volatile double CHANGE = 45;

    /** The canvas's shape, the FACE packet's first byte less the album flag: the eye distance, plus 64 for the tall canvas of 0.33 (3 ED x 5 ED,
     *  eyes 2 ED from the top: forehead to chin; 0.31 and 0.32 used 2.4 ED x 3 ED with the eyes 1.25 ED from the top, which cut the face with
     *  straight lines across the forehead and under the mouth). Players before 0.33 refuse a shape above 64 and show the key picture alone. */
    static final int SHAPE = 64 + ED;
    static int ed(int shape) { return shape & 63; }
    static boolean tall(int shape) { return (shape & 64) != 0; }
    static int cw(int shape) { return Math.round(ed(shape) * (tall(shape) ? 3.0f : 2.4f)); }
    static int ch(int shape) { return Math.round(ed(shape) * (tall(shape) ? 5.0f : 3.0f)); }
    static int ey(int shape) { return Math.round(ed(shape) * (tall(shape) ? 2.0f : 1.25f)); }

    /** Picture pixels to canvas pixels, a similarity (turn and scale): cx = m0 x + m1 y + m2, cy = m3 x + m4 y + m5. The eye centres (points 0, 1
     *  and 2, 3) go to (cw/2 -+ ed/2, ey). Null if the eyes are on one spot. */
    static double[] toCanvas(float[] face, int shape) {
        int ed = ed(shape);
        double lx = (face[0] + face[2]) / 2.0, ly = (face[1] + face[3]) / 2.0, rx = (face[4] + face[6]) / 2.0, ry = (face[5] + face[7]) / 2.0;
        double dx = rx - lx, dy = ry - ly, d2 = dx * dx + dy * dy;
        if (d2 < 1e-6) return null;
        double a = ed * dx / d2, b = ed * dy / d2, ex = cw(shape) / 2.0 - ed / 2.0, ey = ey(shape);
        return new double[]{a, b, ex - a * lx - b * ly, -b, a, ey + b * lx - a * ly};
    }

    /** Canvas pixels back to picture pixels (the inverse of toCanvas). */
    static double[] toPicture(double[] m) {
        double a = m[0], b = m[1], s = a * a + b * b, ia = a / s, ib = b / s;      // inverse of [[a, b], [-b, a]] is [[a, -b], [b, a]] / s
        return new double[]{ia, -ib, -(ia * m[2] - ib * m[5]), ib, ia, -(ib * m[2] + ia * m[5])};
    }

    /** Inside the head outline, per canvas pixel: the convex hull of the face points and the four anchors above the face, in canvas pixels. */
    static boolean[] mask(float[] face, double[] m, int cw, int ch) {
        int n = face.length / 2;
        double bx = (face[16] + face[18] + face[20] + face[22]) / 4, by = (face[17] + face[19] + face[21] + face[23]) / 4;     // between the brows (8 to 11)
        double ux = bx - face[38], uy = by - face[39];                                                                      // from the chin (19) up to the brows
        double[][] p = new double[n + 4][];
        for (int i = 0; i < n; i++) p[i] = new double[]{face[2 * i], face[2 * i + 1]};
        p[n] = new double[]{bx + 0.5 * ux, by + 0.5 * uy}; p[n + 1] = new double[]{bx + 1.1 * ux, by + 1.1 * uy};
        p[n + 2] = new double[]{face[40] + 0.5 * ux, face[41] + 0.5 * uy}; p[n + 3] = new double[]{face[42] + 0.5 * ux, face[43] + 0.5 * uy};
        for (double[] q : p) { double x = q[0], y = q[1]; q[0] = m[0] * x + m[1] * y + m[2]; q[1] = m[3] * x + m[4] * y + m[5]; }
        double[][] hull = hull(p);
        boolean[] in = new boolean[cw * ch];
        for (int y = 0; y < ch; y++) for (int x = 0; x < cw; x++) {
            boolean ok = hull.length >= 3;
            for (int i = 0; i < hull.length && ok; i++) {
                double[] a = hull[i], b = hull[(i + 1) % hull.length];
                ok = (b[0] - a[0]) * (y - a[1]) - (b[1] - a[1]) * (x - a[0]) >= -1e-9;     // left of every edge (counter-clockwise hull)
            }
            in[y * cw + x] = ok;
        }
        return in;
    }

    /** Convex hull, counter-clockwise in a y-down picture's maths (Andrew's monotone chain). */
    private static double[][] hull(double[][] p) {
        double[][] s = p.clone();
        java.util.Arrays.sort(s, (u, v) -> u[0] != v[0] ? Double.compare(u[0], v[0]) : Double.compare(u[1], v[1]));
        double[][] h = new double[2 * s.length][]; int k = 0;
        for (double[] q : s) { while (k >= 2 && cross(h[k - 2], h[k - 1], q) <= 0) k--; h[k++] = q; }
        for (int i = s.length - 2, t = k + 1; i >= 0; i--) { double[] q = s[i]; while (k >= t && cross(h[k - 2], h[k - 1], q) <= 0) k--; h[k++] = q; }
        return java.util.Arrays.copyOf(h, Math.max(0, k - 1));
    }

    private static double cross(double[] o, double[] a, double[] b) { return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0]); }

    // ---- sender ----------------------------------------------------------------------------------------------------------------------------

    /** A face picture as the sender keeps it: the packet, and the map and palette the album's entries are coded against. pc: the face points in
     *  canvas pixels. Outside the head the colour is OUTSIDE (black); no colour of the head is exactly black, so the player can tell them apart. */
    static final class Built { byte[] packet; byte[] lab; byte[] pal; int k, ed, cw, ch; float[] pc; }
    static final int OUTSIDE = 0xff000000;

    /** The FACE packet: one byte, the shape (SHAPE), then the canvas as an Exact key picture. rgba: the frame the models saw (ow x oh, the picture's view);
     *  face: the face points in picture pixels as the receiver will decode them; w, h: the picture's size. Null if there is no face to send. */
    static byte[] make(byte[] rgba, int ow, int oh, float[] face, int w, int h) { Built b = build(rgba, ow, oh, face, w, h); return b == null ? null : b.packet; }

    static Built build(byte[] rgba, int ow, int oh, float[] face, int w, int h) { return build(rgba, ow, oh, face, w, h, SHAPE); }
    /** shape: SHAPE, or ED for the canvas of 0.31 and 0.32 (tests). */
    static Built build(byte[] rgba, int ow, int oh, float[] face, int w, int h, int shape) {
        if (rgba == null || face == null || face.length < 44) return null;
        int ed = shape, cw = cw(ed), ch = ch(ed);                     // ed here and below: the shape code
        double[] m = toCanvas(face, ed);
        if (m == null) return null;
        boolean[] in = mask(face, m, cw, ch);
        float[] sm = bilateral(canvas(rgba, ow, oh, m, w, h, cw, ch), cw, ch);
        byte[] lab = new byte[cw * ch]; byte[] pal = new byte[3 * (K + 1)];
        int k = quantize(sm, in, cw, ch, K, lab, pal);
        if (k < 1) return null;
        Built b = new Built(); b.k = k; b.ed = ed; b.cw = cw; b.ch = ch; b.lab = lab; b.pal = java.util.Arrays.copyOf(pal, 3 * (k + 1)); b.pc = mapPoints(face, m);
        byte[] coded = Exact.encodeMap(lab, b.pal, k + 1, cw, ch);
        if (coded == null) return null;
        b.packet = new byte[coded.length + 1];
        b.packet[0] = (byte) ed; System.arraycopy(coded, 0, b.packet, 1, coded.length);
        return b;
    }

    /** An album entry (0.32): the present face in the base's canvas and colours, changed from the base only around the mouth and the eyes, coded as
     *  a delta picture against the base. Packet: one byte 128 + the shape, then the delta. Null if there is nothing to send. */
    static byte[] entry(Built base, byte[] rgba, int ow, int oh, float[] face, int w, int h) {
        if (base == null || rgba == null || face == null || face.length < 60) return null;
        int cw = base.cw, ch = base.ch, k = base.k;
        double[] m = toCanvas(face, base.ed);
        if (m == null) return null;
        boolean[] in = mask(face, m, cw, ch);
        float[] sm = bilateral(canvas(rgba, ow, oh, m, w, h, cw, ch), cw, ch);
        boolean[] keep = expression(mapPoints(face, m), cw, ch);
        double[] sn = new double[3], sb = new double[3]; int cnt = 0;              // the light of the moment, matched to the base's on the face outside the boxes:
        for (int i = 0; i < in.length; i++) if (in[i] && !keep[i] && base.lab[i] != k) {   // an entry carries the expression, not the light (else the boxes show)
            cnt++; for (int c = 0; c < 3; c++) { sn[c] += sm[i * 3 + c]; sb[c] += base.pal[3 * (base.lab[i] & 255) + c] & 255; }
        }
        if (cnt > 50) for (int c = 0; c < 3; c++) { float g = (float) Math.max(0.5, Math.min(2.0, sb[c] / Math.max(1, sn[c]))); for (int i = c; i < sm.length; i += 3) sm[i] *= g; }
        byte[] lab = new byte[cw * ch];
        for (int i = 0; i < lab.length; i++) {                                   // the base's colours, nearest
            if (!in[i]) { lab[i] = (byte) k; continue; }
            int best = 0; double bd = Double.MAX_VALUE;
            for (int t = 0; t < k; t++) { double dr = sm[i * 3] - (base.pal[3 * t] & 255), dg = sm[i * 3 + 1] - (base.pal[3 * t + 1] & 255), db = sm[i * 3 + 2] - (base.pal[3 * t + 2] & 255), dd = dr * dr + dg * dg + db * db; if (dd < bd) { bd = dd; best = t; } }
            lab[i] = (byte) best;
        }
        majority(lab, in, cw, ch, k);
        boolean[] chg = new boolean[lab.length];                                  // only what really changed: a new colour, far from the base's there
        for (int i = 0; i < lab.length; i++) {
            if (!keep[i] || lab[i] == base.lab[i] || lab[i] == k || base.lab[i] == k) continue;
            int t = base.lab[i]; double dr = sm[i * 3] - (base.pal[3 * t] & 255), dg = sm[i * 3 + 1] - (base.pal[3 * t + 1] & 255), db = sm[i * 3 + 2] - (base.pal[3 * t + 2] & 255);
            chg[i] = dr * dr + dg * dg + db * db > CHANGE * CHANGE;
        }
        for (int i = 0; i < lab.length; i++) {                                    // a change is a patch, not a lone pixel: two changed neighbours at least
            if (!chg[i]) { lab[i] = base.lab[i]; continue; }
            int x = i % cw, y = i / cw, nb = 0;
            for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) { int xx = x + dx, yy = y + dy; if ((dx != 0 || dy != 0) && xx >= 0 && yy >= 0 && xx < cw && yy < ch && chg[yy * cw + xx]) nb++; }
            if (nb < 2) lab[i] = base.lab[i];
        }
        byte[] d = Exact.encodeMapDelta(base.lab, lab, k + 1, cw, ch);
        if (d == null) return null;
        byte[] out = new byte[d.length + 1];
        out[0] = (byte) (128 + base.ed); System.arraycopy(d, 0, out, 1, d.length);
        return out;
    }

    /** The parts of the face that change with the expression, in canvas pixels: boxes round the mouth (padded 3) and round each eye with its brow (padded 2). */
    static boolean[] expression(float[] pc, int cw, int ch) {
        boolean[] o = new boolean[cw * ch];
        int[][] groups = {{12, 13, 14, 15, 16, 17, 22, 23, 24, 25, 26, 27, 28, 29}, {0, 1, 4, 5, 8, 9}, {2, 3, 6, 7, 10, 11}};
        int[] pad = {3, 2, 2};
        for (int g = 0; g < groups.length; g++) {
            float x0 = 1e9f, y0 = 1e9f, x1 = -1e9f, y1 = -1e9f;
            for (int i : groups[g]) { x0 = Math.min(x0, pc[2 * i]); x1 = Math.max(x1, pc[2 * i]); y0 = Math.min(y0, pc[2 * i + 1]); y1 = Math.max(y1, pc[2 * i + 1]); }
            for (int y = Math.max(0, (int) Math.floor(y0 - pad[g])); y <= Math.min(ch - 1, (int) Math.ceil(y1 + pad[g])); y++)
                for (int x = Math.max(0, (int) Math.floor(x0 - pad[g])); x <= Math.min(cw - 1, (int) Math.ceil(x1 + pad[g])); x++) o[y * cw + x] = true;
        }
        return o;
    }

    /** Points (x, y pairs) mapped by a 2 x 3 map. */
    static float[] mapPoints(float[] p, double[] m) {
        float[] o = new float[p.length];
        for (int i = 0; i < p.length; i += 2) { o[i] = (float) (m[0] * p[i] + m[1] * p[i + 1] + m[2]); o[i + 1] = (float) (m[3] * p[i] + m[4] * p[i + 1] + m[5]); }
        return o;
    }

    /** The canvas (cw x ch, rgb floats) cut from the frame: 2 x 2 samples per canvas pixel, bilinear in the frame. */
    static float[] canvas(byte[] rgba, int ow, int oh, double[] m, int w, int h, int cw, int ch) {
        double[] inv = toPicture(m);
        float[] can = new float[cw * ch * 3];
        double sx = ow / (double) w, sy = oh / (double) h;
        for (int y = 0; y < ch; y++) for (int x = 0; x < cw; x++) {
            float r = 0, g = 0, b = 0;
            for (int s = 0; s < 4; s++) {
                double cx = x + ((s & 1) == 0 ? -0.25 : 0.25), cy = y + ((s & 2) == 0 ? -0.25 : 0.25);
                double px = (inv[0] * cx + inv[1] * cy + inv[2]) * sx, py = (inv[3] * cx + inv[4] * cy + inv[5]) * sy;
                float[] c = sample(rgba, ow, oh, px, py); r += c[0]; g += c[1]; b += c[2];
            }
            int i = (y * cw + x) * 3; can[i] = r / 4; can[i + 1] = g / 4; can[i + 2] = b / 4;
        }
        return can;
    }

    private static float[] sample(byte[] rgba, int w, int h, double x, double y) {
        x = Math.max(0, Math.min(w - 1, x)); y = Math.max(0, Math.min(h - 1, y));
        int x0 = (int) x, y0 = (int) y, x1 = Math.min(w - 1, x0 + 1), y1 = Math.min(h - 1, y0 + 1); float fx = (float) (x - x0), fy = (float) (y - y0);
        float[] c = new float[3];
        for (int k = 0; k < 3; k++) {
            float a = rgba[(y0 * w + x0) * 4 + k] & 255, b = rgba[(y0 * w + x1) * 4 + k] & 255, d = rgba[(y1 * w + x0) * 4 + k] & 255, e = rgba[(y1 * w + x1) * 4 + k] & 255;
            c[k] = (1 - fy) * ((1 - fx) * a + fx * b) + fy * ((1 - fx) * d + fx * e);
        }
        return c;
    }

    /** Edge-keeping smoothing, 5 x 5: neighbours are averaged in when they are near and of a similar colour (the skin gets even, the eyes stay). */
    static float[] bilateral(float[] c, int w, int h) {
        float[] o = new float[c.length];
        double is = 1 / (2.0 * SIGMA_SPACE * SIGMA_SPACE), ic = 1 / (2.0 * SIGMA_COLOR * SIGMA_COLOR);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = (y * w + x) * 3; double r = 0, g = 0, b = 0, sw = 0;
            for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++) {
                if (dx * dx + dy * dy > 4) continue;                                   // a round window of radius 2
                int xx = Math.max(0, Math.min(w - 1, x + dx)), yy = Math.max(0, Math.min(h - 1, y + dy)), j = (yy * w + xx) * 3;
                double dr = c[j] - c[i], dg = c[j + 1] - c[i + 1], db = c[j + 2] - c[i + 2];
                double wt = Math.exp(-(dx * dx + dy * dy) * is - (dr * dr + dg * dg + db * db) * ic);
                r += wt * c[j]; g += wt * c[j + 1]; b += wt * c[j + 2]; sw += wt;
            }
            o[i] = (float) (r / sw); o[i + 1] = (float) (g / sw); o[i + 2] = (float) (b / sw);
        }
        return o;
    }

    /** K colours of the head's own (k-means, the first centres spread out as in k-means++, fixed seed), ordered dark to light; lone pixels follow
     *  the majority of their 3 x 3 neighbours; outside the head the extra colour k (black). Returns the number of colours used, or 0. */
    static int quantize(float[] c, boolean[] in, int w, int h, int kWant, byte[] lab, byte[] pal) {
        int n = 0; for (boolean b : in) if (b) n++;
        int k = Math.min(kWant, n);
        if (k < 1) return 0;
        int[] idx = new int[n]; n = 0; for (int i = 0; i < in.length; i++) if (in[i]) idx[n++] = i;
        double[][] cen = new double[k][3];
        java.util.Random rnd = new java.util.Random(31);
        int first = idx[rnd.nextInt(n)]; cen[0] = new double[]{c[first * 3], c[first * 3 + 1], c[first * 3 + 2]};
        double[] d = new double[n];
        for (int j = 1; j < k; j++) {
            double sum = 0;
            for (int q = 0; q < n; q++) { d[q] = Double.MAX_VALUE; for (int t = 0; t < j; t++) d[q] = Math.min(d[q], dist(c, idx[q], cen[t])); sum += d[q]; }
            double pick = rnd.nextDouble() * sum; int q = 0;
            while (q < n - 1 && (pick -= d[q]) > 0) q++;
            cen[j] = new double[]{c[idx[q] * 3], c[idx[q] * 3 + 1], c[idx[q] * 3 + 2]};
        }
        int[] as = new int[n];
        for (int it = 0; it < 15; it++) {
            double[][] s = new double[k][3]; int[] cnt = new int[k];
            for (int q = 0; q < n; q++) {
                int best = 0; double bd = Double.MAX_VALUE;
                for (int t = 0; t < k; t++) { double dd = dist(c, idx[q], cen[t]); if (dd < bd) { bd = dd; best = t; } }
                as[q] = best; cnt[best]++; for (int ch = 0; ch < 3; ch++) s[best][ch] += c[idx[q] * 3 + ch];
            }
            for (int t = 0; t < k; t++) if (cnt[t] > 0) for (int ch = 0; ch < 3; ch++) cen[t][ch] = s[t][ch] / cnt[t];
        }
        Integer[] order = new Integer[k]; for (int t = 0; t < k; t++) order[t] = t;
        final double[][] cc = cen;
        java.util.Arrays.sort(order, (u, v) -> Double.compare(luma(cc[u]), luma(cc[v])));
        int[] rank = new int[k]; for (int t = 0; t < k; t++) rank[order[t]] = t;
        java.util.Arrays.fill(lab, (byte) k);
        for (int q = 0; q < n; q++) lab[idx[q]] = (byte) rank[as[q]];
        majority(lab, in, w, h, k);
        for (int t = 0; t < k; t++) for (int ch = 0; ch < 3; ch++) pal[3 * t + ch] = (byte) Math.max(0, Math.min(255, Math.round(cen[order[t]][ch])));
        for (int t = 0; t < k; t++) if (pal[3 * t] == 0 && pal[3 * t + 1] == 0 && pal[3 * t + 2] == 0) pal[3 * t + 2] = 1;   // black is OUTSIDE only
        pal[3 * k] = pal[3 * k + 1] = pal[3 * k + 2] = 0;
        return k;
    }

    /** 3 x 3 majority inside the head: lone pixels cost the most bits and say the least. k is the outside colour. */
    static void majority(byte[] lab, boolean[] in, int w, int h, int k) {
        byte[] cl = lab.clone();
        int[] votes = new int[k + 1];
        for (int i = 0; i < lab.length; i++) {
            if (!in[i]) continue;
            int x = i % w, y = i / w; java.util.Arrays.fill(votes, 0);
            for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) votes[lab[Math.max(0, Math.min(h - 1, y + dy)) * w + Math.max(0, Math.min(w - 1, x + dx))]]++;
            int best = 0; for (int t = 1; t <= k; t++) if (votes[t] > votes[best]) best = t;
            if (votes[best] >= 5 && best < k) cl[i] = (byte) best;
        }
        System.arraycopy(cl, 0, lab, 0, lab.length);
    }

    private static double dist(float[] c, int i, double[] m) { double a = c[i * 3] - m[0], b = c[i * 3 + 1] - m[1], d = c[i * 3 + 2] - m[2]; return a * a + b * b + d * d; }
    private static double luma(double[] m) { return 0.3 * m[0] + 0.59 * m[1] + 0.11 * m[2]; }

    // ---- receiver --------------------------------------------------------------------------------------------------------------------------

    /** Pastes a FACE packet into the key picture px (w x h, argb) in place, placed by the key's face points (picture pixels). The canvas is sampled
     *  bilinearly with its outline's softened edge as the weight, and only pixels inside the head count, so the outside colour never bleeds in
     *  (the measurement's first version drew a dark line round the face that way). False if the packet can't be decoded. */
    static boolean paste(int[] px, int w, int h, float[] face, byte[] data) {
        int[] can = decode(data, null);
        if (can == null || face == null || face.length < 44) return false;
        int ed = data[0] & 127;
        double[] m = toCanvas(face, ed);
        if (m == null) return false;
        pasteCanvas(px, w, h, m, can, cw(ed), ch(ed));
        return true;
    }

    /** A FACE packet's canvas (argb, OUTSIDE where the head is not), or null. An album entry (first byte 128 + the shape) needs its base packet. */
    static int[] decode(byte[] data, byte[] base) {
        if (data == null || data.length < 2) return null;
        boolean entry = (data[0] & 128) != 0; int ed = data[0] & 127;
        if (ed(ed) < 8 || ed > 127 || (entry && (base == null || base.length < 2 || (base[0] & 255) != ed))) return null;
        int cw = cw(ed), ch = ch(ed); int[] can = new int[cw * ch];
        try (Exact ex = new Exact(cw, ch)) {
            if (!ex.decode(FrvWriter.KEY, java.util.Arrays.copyOfRange(entry ? base : data, 1, (entry ? base : data).length), can)) return null;
            if (entry && !ex.decode(FrvWriter.DELTA, java.util.Arrays.copyOfRange(data, 1, data.length), can)) return null;
        }
        return can;
    }

    /** Pastes a canvas into the picture px (w x h) in place; m maps picture pixels to the canvas. Bilinear, the head's softened edge as the weight,
     *  and only pixels inside the head count, so the outside colour never bleeds in (the measurement's first version drew a dark line that way). */
    static void pasteCanvas(int[] px, int w, int h, double[] m, int[] can, int cw, int ch) {
        boolean[] in = new boolean[cw * ch];
        for (int i = 0; i < in.length; i++) in[i] = can[i] != OUTSIDE;
        float[] a = soften(in, cw, ch);
        double[] inv = toPicture(m);
        double x0 = 1e9, y0 = 1e9, x1 = -1e9, y1 = -1e9;                        // the canvas's corners in the picture
        for (int[] q : new int[][]{{0, 0}, {cw - 1, 0}, {0, ch - 1}, {cw - 1, ch - 1}}) {
            double x = inv[0] * q[0] + inv[1] * q[1] + inv[2], y = inv[3] * q[0] + inv[4] * q[1] + inv[5];
            x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y);
        }
        for (int y = Math.max(0, (int) Math.floor(y0)); y <= Math.min(h - 1, (int) Math.ceil(y1)); y++)
            for (int x = Math.max(0, (int) Math.floor(x0)); x <= Math.min(w - 1, (int) Math.ceil(x1)); x++) {
                double cx = m[0] * x + m[1] * y + m[2], cy = m[3] * x + m[4] * y + m[5];
                int gx = (int) Math.floor(cx), gy = (int) Math.floor(cy); double fx = cx - gx, fy = cy - gy;
                double sa = 0, r = 0, g = 0, b = 0;
                for (int s = 0; s < 4; s++) {
                    int xx = gx + (s & 1), yy = gy + (s >> 1);
                    if (xx < 0 || yy < 0 || xx >= cw || yy >= ch) continue;
                    double wt = ((s & 1) == 1 ? fx : 1 - fx) * ((s >> 1) == 1 ? fy : 1 - fy) * a[yy * cw + xx];
                    if (wt <= 0 || !in[yy * cw + xx]) continue;
                    int c = can[yy * cw + xx]; sa += wt; r += wt * (c >> 16 & 255); g += wt * (c >> 8 & 255); b += wt * (c & 255);
                }
                if (sa <= 1e-6) continue;
                double al = Math.min(1, sa); r /= sa; g /= sa; b /= sa;
                int o = px[y * w + x];
                int rr = (int) Math.round((o >> 16 & 255) * (1 - al) + r * al), gg = (int) Math.round((o >> 8 & 255) * (1 - al) + g * al), bb = (int) Math.round((o & 255) * (1 - al) + b * al);
                px[y * w + x] = 0xff000000 | rr << 16 | gg << 8 | bb;
            }
    }

    /** The outline's weight: 1 inside, softened over about a canvas pixel (3 x 3 Gaussian, sigma 0.8). */
    private static float[] soften(boolean[] in, int w, int h) {
        final float k0 = 0.2390f, k1 = 0.5220f;
        float[] t = new float[w * h], o = new float[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            float l = in[y * w + Math.max(0, x - 1)] ? 1 : 0, c = in[y * w + x] ? 1 : 0, r = in[y * w + Math.min(w - 1, x + 1)] ? 1 : 0;
            t[y * w + x] = k0 * l + k1 * c + k0 * r;
        }
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) o[y * w + x] = k0 * t[Math.max(0, y - 1) * w + x] + k1 * t[y * w + x] + k0 * t[Math.min(h - 1, y + 1) * w + x];
        return o;
    }
}
