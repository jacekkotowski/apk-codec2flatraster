package pl.flatraster;

/** The face's own lines and colours in Sketch (Sketch detail Rich): the camera's full frame cut to the face's upright canvas (FacePicture.toCanvas,
 *  the eyes always at the same two places), so a head that moves or tilts changes nothing in it and a refresh sends only what changed. Sent after
 *  the POINTS of its picture, with each key picture and every EVERY_MS between: FINE packet (type 12):
 *    1 byte   the canvas shape (FacePicture.SHAPE's layout: 64 + eye distance in canvas pixels, 24 to 56 by how large the camera sees the face)
 *    2 bytes  the length of the line map that follows
 *    the line map as an INK packet (jni/ink.h: fresh, or a change against the map before when the shape is the same)
 *    the colours beside those lines, on a grid and at fixed places of the face, as an EDGE packet against the key picture's
 *             coarse colours (fresh lines) or the face before's colours (a change)
 *  The player draws it moved by the morph from the points of its picture to the present ones. Pure Java but for the coders. */
final class FaceLines {
    static final int ED_MIN = 24, ED_MAX = 56;
    static int everyMs = 3000, maxBytes = 1600, lineStep = 7, gridStep = 12, midStep = 6;   // midStep: the grid over the brows, eyes, nose and mouth, where a likeness is

    /** The canvas shape for a face whose eyes are ed camera pixels apart; the shape before is kept while it still fits. */
    static int shapeFor(double ed, int before) {
        int was = FacePicture.ed(before);
        if (before != 0 && ed > was - 7 && (ed < was + 9 || was == ED_MAX)) return before;
        return 64 + Math.max(ED_MIN, Math.min(ED_MAX, (int) Math.round(ed / 8) * 8));
    }

    /** Where the pupils are in the eyes: {across, down} from the middle between the corners, in eye widths, the mean of both eyes. Corners as in
     *  FACE_IDX order (0, 1 the one eye, 2, 3 the other), iris {x, y, x, y} in the same units, y and x at one scale. */
    static float[] gaze(float[] f, float[] iris) {
        double gx = 0, gy = 0;
        for (int e = 0; e < 2; e++) {
            double ax = f[4 * e], ay = f[4 * e + 1], ux = f[4 * e + 2] - ax, uy = f[4 * e + 3] - ay, l2 = ux * ux + uy * uy; if (l2 < 1e-9) return null;
            double dx = iris[2 * e] - ax - ux / 2, dy = iris[2 * e + 1] - ay - uy / 2;
            gx += (dx * ux + dy * uy) / l2 / 2; gy += (-dx * uy + dy * ux) / l2 / 2;
        }
        return new float[]{(float) gx, (float) gy};
    }
    static final int GAZE_STEPS = 24;                                        // units an eye width (the pupil moves about a quarter of it each way)

    /** One face as the player draws it: the canvas's paint (rgb), its lines and its weight (0 to 255), the points it was made at (picture pixels),
     *  the map from the picture to the canvas, the eyes' white and iris. */
    static final class Pic { long t; float[] ref; double[] m; int cw, ch; int[] wash; byte[] line, alpha; int white, iris; }

    /** The part of the canvas that is sent: a head's shape round the face points (c, in canvas pixels), from the crown to just under the chin and
     *  out to the ears. The points' own outline has the chin and two sides only, so it cut the jaws off in a V. */
    static boolean[] head(float[] c, int cw, int ch, int ed) {
        double mx = (c[40] + c[42]) / 2, my = (c[41] + c[43]) / 2, rx = Math.max(Math.abs(c[42] - c[40]) / 2 * 1.06, 0.8 * ed), down = Math.max(ed, c[39] - my + 0.12 * ed), up = 1.2 * down, lean = (c[38] - mx) / down;
        boolean[] in = new boolean[cw * ch];
        for (int y = 0; y < ch; y++) for (int x = 0; x < cw; x++) {
            double dy = y - my, dx = x - mx - lean * dy, r = dy > 0 ? down : up;
            in[y * cw + x] = Math.pow(Math.abs(dx) / rx, 2.4) + Math.pow(Math.abs(dy) / r, 2.4) <= 1;
        }
        return in;
    }

    /** head, but only what the camera saw (0.52): the canvas past the picture's edge held the edge's pixels drawn out into stripes. m: picture to
     *  canvas; the picture is w x h. */
    static boolean[] seen(boolean[] in, double[] m, int cw, int ch, int w, int h) {
        double[] v = FacePicture.toPicture(m);
        for (int y = 0; y < ch; y++) for (int x = 0; x < cw; x++) {
            double px = v[0] * x + v[1] * y + v[2], py = v[3] * x + v[4] * y + v[5];
            if (px < 1 || py < 1 || px > w - 2 || py > h - 2) in[y * cw + x] = false;
        }
        return in;
    }

    /** The key's coarse colours under the canvas: the colours are sent as corrections to them. */
    static int[] base(int[] key, int w, int h, float[] keyFace, int shape) {
        double[] m = FacePicture.toCanvas(keyFace, shape); if (m == null) return null;
        double[] inv = FacePicture.toPicture(m); int cw = FacePicture.cw(shape), ch = FacePicture.ch(shape); int[] o = new int[cw * ch];
        for (int y = 0; y < ch; y++) for (int x = 0; x < cw; x++) {
            int px = (int) Math.floor(inv[0] * x + inv[1] * y + inv[2] + 0.5), py = (int) Math.floor(inv[3] * x + inv[4] * y + inv[5] + 0.5);
            o[y * cw + x] = key[Math.max(0, Math.min(h - 1, py)) * w + Math.max(0, Math.min(w - 1, px))];
        }
        return o;
    }

    /** The colour places: beside the lines, on a grid where no line place is near, and FIXED places last (eyes, lips). c: the face points in the canvas. */
    static final int FIXED = 26;
    static int[] sites(byte[] map, boolean[] in, float[] c, int cw, int ch) {
        int[] a = EdgeColours.sites(map, cw, ch, 1, lineStep, 3); boolean[] near = new boolean[cw * ch]; int r = midStep / 2;
        for (int i = 0; i < a.length; i += 2) if (a[i] >= 0) {
            if (!in[a[i + 1] * cw + a[i]]) { a[i] = a[i + 1] = -1; continue; }
            for (int y = Math.max(0, a[i + 1] - r); y <= Math.min(ch - 1, a[i + 1] + r); y++) for (int x = Math.max(0, a[i] - r); x <= Math.min(cw - 1, a[i] + r); x++) near[y * cw + x] = true;
        }
        double el = (c[4] + c[6] - c[0] - c[2]) / 2, x0 = Math.min(c[16], c[20]) - 0.1 * el, x1 = Math.max(c[16], c[20]) + 0.1 * el, top = Math.min(c[19], c[23]) - 0.25 * el, bot = c[35] + 0.25 * el;
        int[] g = new int[2 * (cw / midStep + 1) * (ch / midStep + 1)]; int n = 0;
        for (int y = midStep / 2; y < ch; y += midStep) for (int x = midStep / 2; x < cw; x += midStep)
            if (((x >= x0 && x <= x1 && y >= top && y <= bot) || (x % gridStep == midStep / 2 && y % gridStep == midStep / 2)) && in[y * cw + x] && !near[y * cw + x] && map[y * cw + x] == 0) { g[n++] = x; g[n++] = y; }
        int[] f = new int[2 * FIXED]; int k = 0;
        for (int e = 0; e < 2; e++) for (double t : new double[]{0.18, 0.82}) k = at(f, k, c[4 * e] + t * (c[4 * e + 2] - c[4 * e]), c[4 * e + 1] + t * (c[4 * e + 3] - c[4 * e + 1]), cw, ch);   // the whites
        for (int e = 0; e < 2; e++) k = at(f, k, (c[8 + 4 * e] + c[10 + 4 * e]) / 2, (c[9 + 4 * e] + c[11 + 4 * e]) / 2, cw, ch);                                          // the irises (their colour)
        int[][] lip = {{16, 14}, {22, 26}, {23, 27}, {17, 15}, {24, 28}, {25, 29}};                                                                                        // between the lips' outer and inner edge
        for (int[] q : lip) k = at(f, k, (c[2 * q[0]] + c[2 * q[1]]) / 2, (c[2 * q[0] + 1] + c[2 * q[1] + 1]) / 2, cw, ch);
        for (int b = 8; b < 12; b += 2) for (double t : new double[]{0.1, 0.5, 1, 1.5}) k = at(f, k, c[2 * b] + t * (c[2 * b + 2] - c[2 * b]), c[2 * b + 1] + t * (c[2 * b + 3] - c[2 * b + 1]), cw, ch);   // along the brows
        double e = (c[4] + c[6] - c[0] - c[2]) / 2;
        for (double[] q : new double[][]{{-0.22, 0.02}, {0, -0.12}, {0.22, 0.02}, {-0.09, 0.09}, {0.09, 0.09}, {0, 0.2}}) k = at(f, k, c[36] + q[0] * e, c[37] + q[1] * e, cw, ch);          // the nose: sides, tip, nostrils, under it
        return EdgeColours.join(EdgeColours.join(a, java.util.Arrays.copyOf(g, n)), f);
    }
    private static int at(int[] f, int k, double x, double y, int cw, int ch) {
        int X = (int) Math.round(x), Y = (int) Math.round(y); boolean ok = X >= 0 && Y >= 0 && X < cw && Y < ch;
        f[k++] = ok ? X : -1; f[k++] = ok ? Y : -1; return k;
    }

    /** The canvas's colours as both sides have them: solved from the sites (Sketch.faceColour), rgb. The next change is coded against them. */
    private static int[] solved(int[] base, boolean[] in, int cw, int ch, byte[] map, int[] st, int[] sc) {
        float[] col = Sketch.faceColour(base, bytes(in), cw, ch, Sketch.lineWeight(map, cw, 1, cw, ch), st, sc); int[] o = new int[cw * ch];
        for (int i = 0; i < o.length; i++) { int v = 0xff; for (int k = 0; k < 3; k++) v = v << 8 | Math.max(0, Math.min(255, (int) (col[3 * i + k] + 0.5f))); o[i] = v; }
        return o;
    }
    private static byte[] bytes(boolean[] in) { byte[] m = new byte[in.length]; for (int i = 0; i < m.length; i++) m[i] = (byte) (in[i] ? 1 : 0); return m; }

    /** The sender's state: the map the player holds too. */
    static final class Writer {
        private byte[] prev; private int[] before; private int shape; private boolean have; int inkBytes, colourBytes; boolean change;
        void reset() { have = false; }
        int shape() { return shape; }

        /** The FINE packet, or null. rgba: the full frame (ow x oh); face: the points as just sent and keyFace the key's, picture pixels (w x h);
         *  key: the key as the player decodes it. */
        byte[] encode(byte[] rgba, int ow, int oh, float[] face, float[] keyFace, int[] key, int w, int h) {
            if (rgba == null || face == null || keyFace == null || face.length < 60) return null;
            double ed = Math.hypot((face[4] + face[6] - face[0] - face[2]) / 2, (face[5] + face[7] - face[1] - face[3]) / 2) * ow / w;
            if (ed < 10) return null;
            int sh = shapeFor(ed, shape); double[] m = FacePicture.toCanvas(face, sh); int[] base = base(key, w, h, keyFace, sh);
            if (m == null || base == null) return null;
            int cw = FacePicture.cw(sh), ch = FacePicture.ch(sh);
            if (sh != shape || prev == null) { shape = sh; prev = new byte[cw * ch]; have = false; }
            float[] can = FacePicture.canvas(rgba, ow, oh, m, w, h, cw, ch); byte[] cr = new byte[4 * cw * ch];
            for (int i = 0; i < cw * ch; i++) for (int k = 0; k < 3; k++) cr[4 * i + k] = (byte) Math.max(0, Math.min(255, Math.round(can[3 * i + k])));
            float[] c = FacePicture.mapPoints(face, m); boolean[] in = seen(head(c, cw, ch, FacePicture.ed(sh)), m, cw, ch, w, h); byte[] mk = new byte[cw * ch];
            for (int i = 0; i < mk.length; i++) mk[i] = (byte) (in[i] ? 5 : 4);
            byte[] out = new byte[cw * ch * 2 + 64];
            int r = Exact.encodeInk(cr, cw, ch, mk, cw, ch, prev, have, new byte[4], maxBytes, out);
            if (r < 0) { have = false; return null; }
            have = true; change = out[0] == 1;
            int[] st = sites(prev, in, c, cw, ch), from = change && before != null ? before : base; if (change && before == null) { have = false; return null; }
            byte[] eb = EdgeColours.encode(st, 0, (x, y) -> {
                int s0 = 0, s1 = 0, s2 = 0, n = 0;
                for (int yy = Math.max(0, y - 1); yy <= Math.min(ch - 1, y + 1); yy++) for (int xx = Math.max(0, x - 1); xx <= Math.min(cw - 1, x + 1); xx++) { int i = 4 * (yy * cw + xx); s0 += cr[i] & 255; s1 += cr[i + 1] & 255; s2 += cr[i + 2] & 255; n++; }
                return 0xff000000 | s0 / n << 16 | s1 / n << 8 | s2 / n;
            }, from, cw);
            if (eb == null) { have = false; return null; }
            before = solved(from, in, cw, ch, prev, st, EdgeColours.decode(eb, st, from, cw));
            byte[] p = new byte[3 + r + eb.length]; p[0] = (byte) sh; p[1] = (byte) (r >> 8); p[2] = (byte) r;
            System.arraycopy(out, 0, p, 3, r); System.arraycopy(eb, 0, p, 3 + r, eb.length);
            inkBytes += r; colourBytes += eb.length;
            return p;
        }
    }

    /** The player's side, packets of a file in order. */
    static final class Reader implements java.io.Closeable {
        private Ink.Reader ink; private int shape; private int[] before;
        /** What one packet shows, or null (damaged, or a change whose base is missing). */
        Pic decode(byte[] d, float[] face, float[] keyFace, int[] key, int w, int h) {
            if (d == null || d.length < 5 || face == null || keyFace == null) return null;
            int sh = d[0] & 255, n = (d[1] & 255) << 8 | (d[2] & 255), ed = FacePicture.ed(sh);
            if (sh > 127 || !FacePicture.tall(sh) || ed < ED_MIN || ed > ED_MAX || 3 + n > d.length) return null;
            int cw = FacePicture.cw(sh), ch = FacePicture.ch(sh);
            if (ink == null || sh != shape) { if (ink != null) ink.close(); ink = new Ink.Reader(cw, ch); shape = sh; before = null; }
            byte[] map = ink.decode(java.util.Arrays.copyOfRange(d, 3, 3 + n)); double[] m = FacePicture.toCanvas(face, sh); int[] base = base(key, w, h, keyFace, sh);
            if (map == null || m == null || base == null) return null;
            if (d[3] == 1) { if (before == null) return null; base = before; }
            float[] c = FacePicture.mapPoints(face, m); boolean[] in = seen(head(c, cw, ch, ed), m, cw, ch, w, h);
            int[] st = sites(map, in, c, cw, ch), sc = d.length > 3 + n ? EdgeColours.decode(java.util.Arrays.copyOfRange(d, 3 + n, d.length), st, base, cw) : null;
            Pic p = new Pic(); p.ref = face; p.m = m; p.cw = cw; p.ch = ch;
            byte[] mk = new byte[cw * ch]; for (int i = 0; i < mk.length; i++) mk[i] = (byte) (in[i] ? 1 : 0);
            if (sc == null) { before = null; return null; }
            before = solved(base, in, cw, ch, map, st, sc);
            float[] lw = Sketch.lineWeight(map, cw, 1, cw, ch);
            p.white = p.iris = 0;
            if (sc != null) {
                int f = sc.length - FIXED; p.white = mean(sc, f, 4); p.iris = mean(sc, f + 4, 2);
                for (int i = f; i < f + 6; i++) st[2 * i] = st[2 * i + 1] = -1;     // the eyes are painted by themselves each frame, not diffused into the lids
            }
            p.wash = Sketch.faceWash(base, mk, cw, ch, lw, sc != null ? st : null, sc);
            byte[] l = Sketch.personInk(lw, mk, c, cw, ch); if (l != null) for (int i = 0; i < l.length; i++) l[i] = (byte) ((l[i] & 255) * 3 / 4); p.line = l != null ? l : new byte[cw * ch];
            float[] a = new float[cw * ch]; for (int i = 0; i < a.length; i++) a[i] = in[i] ? 1 : 0;
            int r = Math.max(3, ed / 6);
            for (int y = 0; y < ch; y++) for (int x = 0; x < cw; x++) if (x < r || y < r || x >= cw - r || y >= ch - r) a[y * cw + x] = 0;   // nothing left at the canvas's own border (0.52: a wide or turned head was cut straight there)
            Sketch.box(a, cw, ch, 1, r);             // soft towards the inside, so the edge of the canvas is never seen
            p.alpha = new byte[cw * ch]; for (int i = 0; i < a.length; i++) p.alpha[i] = (byte) Math.round(255 * Math.max(0, Math.min(1, 2 * a[i] - 1)));
            return p;
        }
        private static int mean(int[] c, int from, int n) {
            int r = 0, g = 0, b = 0, k = 0; for (int i = from; i < from + n; i++) if (c[i] != 0) { r += c[i] >> 16 & 255; g += c[i] >> 8 & 255; b += c[i] & 255; k++; }
            return k == 0 ? 0 : 0xff000000 | r / k << 16 | g / k << 8 | b / k;
        }
        @Override public void close() { if (ink != null) ink.close(); }
    }
}
