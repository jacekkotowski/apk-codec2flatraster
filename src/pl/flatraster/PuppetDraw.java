package pl.flatraster;

/** Draws the puppet: the key picture faded, and over it the face (eyes, brows, nose, mouth, jaw) and the upper body (shoulders, arms,
 *  hands, hips) from the landmark points. Pure Java, no Android, so it runs in tests. Everything drawn here is the puppet, not the camera:
 *  the picture gets an orange frame so nobody takes it for video of the person. */
final class PuppetDraw {
    /** Points per object: the face subset (marks.FACE_IDX of tools/edge, 22 points of MediaPipe's face mesh) and eight BlazePose points (BODY_IDX). */
    static final int FACE = 30, BODY = 8, CAM = 2, UNITS = 320, CAM_ZERO = 512;   // UNITS: integer coordinate units across the picture width (PuppetEncoder)
    /** BlazePose points kept for the body: shoulders 11, 12, elbows 13, 14, wrists 15, 16, hips 23, 24 (in this order, local numbers 0 to 7). */
    static final int[] BODY_IDX = {11, 12, 13, 14, 15, 16, 23, 24};
    static final int[] SIZES_RICH = {FACE, BODY, CAM, 1};   // Sketch detail Rich: and where the pupils are (FaceLines.gaze; 512 + GAZE_STEPS an eye width)
    static final int[] SIZES = {FACE, BODY, CAM};   // the third object is two points: the background's movement since the key picture (shift; turn and zoom, 0.36), see camToUnits
    /** Face subset order: 0,1 left eye corners, 2,3 right eye corners, 4,5 left lids (upper, lower), 6,7 right lids, 8,9 left brow, 10,11 right brow,
     *  12,13 mouth corners, 14,15 inner lips (upper, lower), 16,17 outer lips (upper, lower), 18 nose tip, 19 chin, 20,21 face sides,
     *  22,23 outer upper lip left and right of 16, 24,25 outer lower lip left and right of 17, 26,27 inner upper lip left and right of 14, 28,29 inner lower lip left and right of 15. */
    private static final int[][] FACE_LINES = {{0, 4}, {4, 1}, {1, 5}, {5, 0}, {2, 6}, {6, 3}, {3, 7}, {7, 2}, {8, 9}, {10, 11},
            {12, 22}, {22, 16}, {16, 23}, {23, 13}, {13, 25}, {25, 17}, {17, 24}, {24, 12},      // outer lips
            {12, 26}, {26, 14}, {14, 27}, {27, 13}, {13, 29}, {29, 15}, {15, 28}, {28, 12},       // inner lips: the opening
            {20, 19}, {19, 21}, {18, 18}};
    private static final int[][] BODY_LINES = {{0, 1}, {0, 2}, {2, 4}, {1, 3}, {3, 5}, {0, 6}, {1, 7}, {6, 7}};   // shoulders, arms, torso (local numbers)
    static final int ORANGE = 0xffff8c00;

    /** base: the key picture (argb, w x h) or null for a plain light picture. face: 22 (x, y) pairs or null; body: 8 pairs or null; all in
     *  picture pixels. Returns a new picture. */
    /** Which lines are drawn (the Puppet lines setting): 0 none, 1 mouth and eyes, 2 all, 3 (0.36, the default) mouth and eyes as a faint trace:
     *  the moved picture carries the face, the lines only hint at it. The orange frame is always there. */
    static volatile int lines = 3;
    /** Face lines of mode 1: eyes, brows and the lips (indices into FACE_LINES). */
    private static boolean eyesAndMouth(int[] l) { return l[0] != 20 && l[0] != 19 && l[0] != l[1]; }

    static int[] draw(int[] base, int w, int h, float[] face, float[] body) {
        int[] o = new int[w * h];
        for (int i = 0; i < o.length; i++) {
            int p = base == null ? 0xffe0e0e0 : base[i];
            o[i] = 0xff000000 | (p & 0xffffff);                                  // the key picture at full colour: the cut-out left no ghost to hide
        }
        int t = Math.max(1, h / 120);                                   // line width in pixels: 1 at 160 x 120 (the screen enlarges it with the picture)
        int mode = lines;
        if (body != null && mode == 2) {
            for (int[] l : BODY_LINES) line(o, w, h, body[l[0] * 2], body[l[0] * 2 + 1], body[l[1] * 2], body[l[1] * 2 + 1], t, ALPHA_BODY);
            for (int i = 0; i <= 5; i++) dot(o, w, h, body[i * 2], body[i * 2 + 1], t, ALPHA_BODY);
        }
        if (face != null && mode >= 1) {
            float al = mode == 3 ? ALPHA_TRACE : ALPHA_FACE;
            for (int[] l : FACE_LINES) {
                if (mode != 2 && !eyesAndMouth(l)) continue;
                if (l[0] == l[1]) dot(o, w, h, face[l[0] * 2], face[l[0] * 2 + 1], t, al);
                else line(o, w, h, face[l[0] * 2], face[l[0] * 2 + 1], face[l[1] * 2], face[l[1] * 2 + 1], t, al);
            }
        }
        int b = Math.max(2, h / 60);                                  // the frame that says "puppet"
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (x < b || y < b || x >= w - b || y >= h - b) o[y * w + x] = ORANGE;
        return o;
    }

    /** The points of one object (n points from point number `from` of the decoded units) in picture pixels, or null if the object is absent. */
    static float[] unitsToPixels(int[] units, int from, int n, boolean present, int width) {
        if (!present) return null;
        float[] f = new float[n * 2];
        for (int i = 0; i < n * 2; i++) f[i] = units[from * 2 + i] * (width / (float) UNITS);
        return f;
    }

    // ---- the limited warp of the key picture: a triangle mesh -----------------------------------------------------------------------------

    /** Moves the key picture the way the points moved since the key. The present points are joined into triangles (Delaunay); inside a triangle
     *  each pixel is moved by the mix of its three corners' movements (barycentric weights), so a pixel never moves further than the corners do,
     *  a point moves only the triangles it is a corner of (the lips do not move the eyes) and nothing bulges between points (the thin-plate spline
     *  of 0.25 to 0.29 overshot: the dent over the head of 0.26). Outside the triangles a pixel takes the movement of the nearest point on their
     *  outline. Then, as before, the movement fades to nothing further than R2 from the nearest present point (the background stays still) and is
     *  never longer than MAXMOVE of the width (if it would be, the whole movement is scaled down together). Objects missing in the key's points or
     *  the present ones are left out. Colours are taken as they are (nearest pixel), so the flat colours stay flat. */
    static final float R1 = 0.10f, R2 = 0.22f, MAXMOVE = 0.25f;
    static final int GRID = 4;

    static int[] warp(int[] base, int w, int h, float[] refFace, float[] refBody, float[] curFace, float[] curBody) {
        float[][] f = field(w, h, refFace, refBody, curFace, curBody);
        if (f == null) return base;
        float[] ddx = f[0], ddy = f[1];
        int[] o = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            int sx = Math.max(0, Math.min(w - 1, Math.round(x + ddx[i]))), sy = Math.max(0, Math.min(h - 1, Math.round(y + ddy[i])));
            o[i] = base[sy * w + sx];
        }
        return o;
    }

    /** The movement field of warp: for each pixel of the present picture, where in the key picture (x + dx, y + dy) its colour comes from. Null when there is nothing to move by. */
    static float[][] field(int w, int h, float[] refFace, float[] refBody, float[] curFace, float[] curBody) { return field(w, h, refFace, refBody, curFace, curBody, MAXMOVE); }
    /** limit: the longest movement, part of the width (Sketch lets the head go anywhere: its keys do not wait for a warp). */
    static float[][] field(int w, int h, float[] refFace, float[] refBody, float[] curFace, float[] curBody, float limit) { return field(w, h, refFace, refBody, curFace, curBody, limit, true); }
    /** fade: the movement dies away from the points (a picture of one layer); false: it goes on as at the nearest point (the person's own layer). */
    static float[][] field(int w, int h, float[] refFace, float[] refBody, float[] curFace, float[] curBody, float limit, boolean fade) {
        java.util.ArrayList<float[]> cur = new java.util.ArrayList<>(), ref = new java.util.ArrayList<>();
        addPairs(cur, ref, curFace, refFace); addPairs(cur, ref, curBody, refBody);
        headAnchors(cur, ref, refFace, curFace);
        int n = 0; double[] cx = new double[cur.size()], cy = new double[cur.size()], mx = new double[cur.size()], my = new double[cur.size()];
        for (int i = 0; i < cur.size(); i++) {                         // two present points on one spot (closed lips) would break the triangles: the first one stays
            double x = cur.get(i)[0], y = cur.get(i)[1]; boolean dup = false;
            for (int j = 0; j < n && !dup; j++) dup = Math.abs(cx[j] - x) < 0.25 && Math.abs(cy[j] - y) < 0.25;
            if (dup) continue;
            cx[n] = x; cy[n] = y; mx[n] = ref.get(i)[0] - x; my[n] = ref.get(i)[1] - y; n++;
        }
        if (n < 3) return null;
        int[] tri = delaunay(cx, cy, n);
        if (tri == null || tri.length == 0) return null;
        float[] ddx = new float[w * h], ddy = new float[w * h];
        boolean[] in = new boolean[w * h];
        for (int t = 0; t < tri.length; t += 3) {                     // inside the triangles: the corners' movements mixed by barycentric weights
            int a = tri[t], b = tri[t + 1], c = tri[t + 2];
            double d = (cy[b] - cy[c]) * (cx[a] - cx[c]) + (cx[c] - cx[b]) * (cy[a] - cy[c]);
            if (Math.abs(d) < 1e-9) continue;
            int x0 = Math.max(0, (int) Math.ceil(Math.min(cx[a], Math.min(cx[b], cx[c])))), x1 = Math.min(w - 1, (int) Math.floor(Math.max(cx[a], Math.max(cx[b], cx[c]))));
            int y0 = Math.max(0, (int) Math.ceil(Math.min(cy[a], Math.min(cy[b], cy[c])))), y1 = Math.min(h - 1, (int) Math.floor(Math.max(cy[a], Math.max(cy[b], cy[c]))));
            for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
                int i = y * w + x; if (in[i]) continue;
                double la = ((cy[b] - cy[c]) * (x - cx[c]) + (cx[c] - cx[b]) * (y - cy[c])) / d, lb = ((cy[c] - cy[a]) * (x - cx[c]) + (cx[a] - cx[c]) * (y - cy[c])) / d, lc = 1 - la - lb;
                if (la < -1e-7 || lb < -1e-7 || lc < -1e-7) continue;
                ddx[i] = (float) (la * mx[a] + lb * mx[b] + lc * mx[c]); ddy[i] = (float) (la * my[a] + lb * my[b] + lc * my[c]); in[i] = true;
            }
        }
        java.util.HashMap<Long, Integer> count = new java.util.HashMap<>();      // the outline: edges that belong to one triangle only
        for (int t = 0; t < tri.length; t += 3) for (int k = 0; k < 3; k++) count.merge(edgeKey(tri[t + k], tri[t + (k + 1) % 3]), 1, Integer::sum);
        java.util.ArrayList<int[]> rim = new java.util.ArrayList<>();
        for (java.util.Map.Entry<Long, Integer> e : count.entrySet()) if (e.getValue() == 1) rim.add(new int[]{(int) (e.getKey() >> 32), (int) (long) e.getKey()});
        float r1 = R1 * w, r2 = R2 * w, maxMove = limit * w;
        int gw = (w + GRID - 1) / GRID + 1, gh = (h + GRID - 1) / GRID + 1;   // the fade, and the movement outside the triangles, on a coarse grid (both change slowly)
        float[] gwt = new float[gw * gh], gdx = new float[gw * gh], gdy = new float[gw * gh];
        for (int gy = 0; gy < gh; gy++) for (int gx = 0; gx < gw; gx++) {
            int x = Math.min(w - 1, gx * GRID), y = Math.min(h - 1, gy * GRID), i = y * w + x, g = gy * gw + gx;
            double bx = ddx[i], by = ddy[i];
            if (!in[i]) {                                                 // outside: the movement of the nearest point on the outline
                double best = Double.MAX_VALUE;
                for (int[] e : rim) {
                    int a = e[0], b = e[1]; double ex = cx[b] - cx[a], ey = cy[b] - cy[a], l2 = ex * ex + ey * ey;
                    double s = l2 > 0 ? Math.max(0, Math.min(1, ((x - cx[a]) * ex + (y - cy[a]) * ey) / l2)) : 0;
                    double px = cx[a] + s * ex - x, py = cy[a] + s * ey - y, dd = px * px + py * py;
                    if (dd < best) { best = dd; bx = mx[a] + s * (mx[b] - mx[a]); by = my[a] + s * (my[b] - my[a]); }
                }
            }
            double near = Double.MAX_VALUE;
            for (int j = 0; j < n; j++) { double ex = cx[j] - x, ey = cy[j] - y; near = Math.min(near, ex * ex + ey * ey); }
            near = Math.sqrt(near);
            double wgt = !fade || near <= r1 ? 1 : near >= r2 ? 0 : (r2 - near) / (r2 - r1);
            gwt[g] = (float) wgt; gdx[g] = (float) (bx * wgt); gdy[g] = (float) (by * wgt);
        }
        double maxLen = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            float fx = (float) x / GRID, fy = (float) y / GRID; int gx = (int) fx, gy = (int) fy; float ax = fx - gx, ay = fy - gy;
            int g00 = gy * gw + gx, g10 = g00 + 1, g01 = g00 + gw, g11 = g01 + 1;
            float k00 = (1 - ax) * (1 - ay), k10 = ax * (1 - ay), k01 = (1 - ax) * ay, k11 = ax * ay;
            if (in[i]) { float wgt = k00 * gwt[g00] + k10 * gwt[g10] + k01 * gwt[g01] + k11 * gwt[g11]; ddx[i] *= wgt; ddy[i] *= wgt; }   // inside: exact, per pixel (the lips need it)
            else { ddx[i] = k00 * gdx[g00] + k10 * gdx[g10] + k01 * gdx[g01] + k11 * gdx[g11]; ddy[i] = k00 * gdy[g00] + k10 * gdy[g10] + k01 * gdy[g01] + k11 * gdy[g11]; }
            maxLen = Math.max(maxLen, Math.hypot(ddx[i], ddy[i]));
        }
        if (maxLen > maxMove) {                                         // too much movement: scale the whole field, which keeps its shape (a per-pixel cap made dents)
            float k = (float) (maxMove / maxLen);
            for (int i = 0; i < ddx.length; i++) { ddx[i] *= k; ddy[i] *= k; }
        }
        return new float[][]{ddx, ddy};
    }

    private static long edgeKey(int a, int b) { return a < b ? ((long) a << 32) | b : ((long) b << 32) | a; }

    /** Delaunay triangles of the first n points (Bowyer and Watson: add the points one by one into a huge triangle, each time removing the triangles
     *  whose circumcircle holds the new point and joining the hole's edges to it). Returns three point numbers per triangle, or null. */
    static int[] delaunay(double[] x, double[] y, int n) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (int i = 0; i < n; i++) { minX = Math.min(minX, x[i]); maxX = Math.max(maxX, x[i]); minY = Math.min(minY, y[i]); maxY = Math.max(maxY, y[i]); }
        double span = Math.max(Math.max(maxX - minX, maxY - minY), 1), mx = (minX + maxX) / 2, my = (minY + maxY) / 2;
        double[] px = new double[n + 3], py = new double[n + 3];
        System.arraycopy(x, 0, px, 0, n); System.arraycopy(y, 0, py, 0, n);
        px[n] = mx - 1000 * span; py[n] = my - 1000 * span; px[n + 1] = mx + 1000 * span; py[n + 1] = my - 1000 * span; px[n + 2] = mx; py[n + 2] = my + 1000 * span;
        java.util.ArrayList<int[]> tris = new java.util.ArrayList<>();
        tris.add(new int[]{n, n + 1, n + 2});
        for (int p = 0; p < n; p++) {
            java.util.ArrayList<int[]> bad = new java.util.ArrayList<>();
            for (int[] t : tris) if (inCircle(px, py, t, px[p], py[p])) bad.add(t);
            java.util.HashMap<Long, int[]> edges = new java.util.HashMap<>();
            for (int[] t : bad) for (int k = 0; k < 3; k++) {
                int a = t[k], b = t[(k + 1) % 3]; long key = edgeKey(a, b);
                if (edges.remove(key) == null) edges.put(key, new int[]{a, b});
                else edges.put(key, null);                               // shared by two bad triangles: inside the hole
            }
            tris.removeAll(bad);
            for (int[] e : edges.values()) if (e != null) tris.add(new int[]{e[0], e[1], p});
        }
        int m = 0; for (int[] t : tris) if (t[0] < n && t[1] < n && t[2] < n) m++;
        int[] out = new int[m * 3]; int k = 0;
        for (int[] t : tris) if (t[0] < n && t[1] < n && t[2] < n) { out[k++] = t[0]; out[k++] = t[1]; out[k++] = t[2]; }
        return out;
    }

    private static boolean inCircle(double[] x, double[] y, int[] t, double qx, double qy) {
        double ax = x[t[0]] - qx, ay = y[t[0]] - qy, bx = x[t[1]] - qx, by = y[t[1]] - qy, cx = x[t[2]] - qx, cy = y[t[2]] - qy;
        double det = (ax * ax + ay * ay) * (bx * cy - cx * by) - (bx * bx + by * by) * (ax * cy - cx * ay) + (cx * cx + cy * cy) * (ax * by - bx * ay);
        double orient = (x[t[1]] - x[t[0]]) * (y[t[2]] - y[t[0]]) - (y[t[1]] - y[t[0]]) * (x[t[2]] - x[t[0]]);
        return orient > 0 ? det > 0 : det < 0;
    }

    /** Nothing in the face points holds the forehead and the hair, so the warp alone bends them (the owner saw, with the spline of 0.26, the top of the face go concave, and a heart
     *  shape when he raised his head). Anchors above the face, placed in the key's face and carried to the present by the affine map (shift, turn, scale,
     *  and the foreshortening of a nod) that best maps the key's face points onto the present ones: the top of the head then moves as one piece with the
     *  face, and shrinks with it when the head tilts back. */
    /** Face points that move with the skull, not with the expression (0.30): eye corners, brows, nose tip, chin (less the mouth opening) and the face's
     *  sides. In 0.26 to 0.29 all 30 points were fitted, so an opening mouth stretched the fit and lifted the top of the head by about 3 pixels. */
    static final int[] SKULL = {0, 1, 2, 3, 8, 9, 10, 11, 18, 19, 20, 21};

    private static void headAnchors(java.util.List<float[]> cur, java.util.List<float[]> ref, float[] rf, float[] cf) {
        if (rf == null || cf == null || rf.length != cf.length || rf.length < 44) return;
        int n = SKULL.length;
        double ox = (cf[30] - cf[28]) - (rf[30] - rf[28]), oy = (cf[31] - cf[29]) - (rf[31] - rf[29]);     // how much more the mouth is open than in the key (inner lips 14, 15)
        double sxx = 0, sxy = 0, syy = 0, sx = 0, sy = 0, bx0 = 0, bx1 = 0, bx2 = 0, by0 = 0, by1 = 0, by2 = 0;     // normal equations of c = m0 x + m1 y + m2
        for (int i : SKULL) {
            double x = rf[2 * i], y = rf[2 * i + 1], cx = cf[2 * i], cy = cf[2 * i + 1];
            if (i == 19) { cx -= ox; cy -= oy; }                          // the chin goes down with the jaw when the mouth opens: take that off
            sxx += x * x; sxy += x * y; syy += y * y; sx += x; sy += y;
            bx0 += x * cx; bx1 += y * cx; bx2 += cx; by0 += x * cy; by1 += y * cy; by2 += cy;
        }
        double[][] N = {{sxx, sxy, sx, bx0, by0}, {sxy, syy, sy, bx1, by1}, {sx, sy, n, bx2, by2}};
        for (int c = 0; c < 3; c++) {                                    // Gauss elimination, two right-hand sides
            int p = c; for (int r = c + 1; r < 3; r++) if (Math.abs(N[r][c]) > Math.abs(N[p][c])) p = r;
            if (Math.abs(N[p][c]) < 1e-9) return;
            double[] t = N[c]; N[c] = N[p]; N[p] = t;
            for (int r = 0; r < 3; r++) if (r != c) { double f = N[r][c] / N[c][c]; for (int k = c; k < 5; k++) N[r][k] -= f * N[c][k]; }
        }
        double[] mx = {N[0][3] / N[0][0], N[1][3] / N[1][1], N[2][3] / N[2][2]}, my = {N[0][4] / N[0][0], N[1][4] / N[1][1], N[2][4] / N[2][2]};
        double bx = (rf[16] + rf[18] + rf[20] + rf[22]) / 4, by = (rf[17] + rf[19] + rf[21] + rf[23]) / 4;     // between the brows (subset points 8 to 11)
        double ux = bx - rf[38], uy = by - rf[39];                       // from the chin (19) up to the brows
        double[][] v = {{bx + 0.5 * ux, by + 0.5 * uy}, {bx + 1.1 * ux, by + 1.1 * uy},
                {rf[40] + 0.5 * ux, rf[41] + 0.5 * uy}, {rf[42] + 0.5 * ux, rf[43] + 0.5 * uy}};              // and above the two sides of the face (20, 21)
        for (double[] p : v) {
            cur.add(new float[]{(float) (mx[0] * p[0] + mx[1] * p[1] + mx[2]), (float) (my[0] * p[0] + my[1] * p[1] + my[2])});
            ref.add(new float[]{(float) p[0], (float) p[1]});
        }
    }

    // ---- layers (0.37): the person moved by the points, the room only by the camera -----------------------------------------------------

    /** How far the head has turned or bent away from the key picture in a way the flat warp can only squash (0.37): the skull points' movement left
     *  over after the best shift, turn and scale from the key's face points to the present ones, root mean square, divided by the key's eye distance.
     *  0 for a face that only moved, turned in the picture or came nearer. On a public talking-head clip it follows the warped face's error closely
     *  (correlation 0.92, tools/layer/keys.py). Any units, the same for both; -1 if a face is missing. */
    /** Above this stretch the recorder sends a new key picture (PuppetEncoder.turnKeys; tools/layer/keys.py: 0.10, at least 2 s apart, was best). */
    static final double STRETCH_KEY = 0.10;

    /** A key picture also when the face has grown or shrunk by more than this factor against the key's (0.43.1): the owner came 1.5 times closer
     *  and the warp kept stretching the old head for 3.5 s into a pointed top; stretch() leaves the size out. */
    static final double SCALE_KEY = 1.2;
    /** How much larger the face is in cur than in ref (the skull points' best fit of size and turn), or -1. */
    static double faceScale(float[] ref, float[] cur) {
        if (ref == null || cur == null || ref.length < 44 || cur.length != ref.length) return -1;
        int n = SKULL.length; double ax = 0, ay = 0, bx = 0, by = 0;
        for (int i : SKULL) { ax += ref[2 * i]; ay += ref[2 * i + 1]; bx += cur[2 * i]; by += cur[2 * i + 1]; }
        ax /= n; ay /= n; bx /= n; by /= n;
        double sr = 0, si = 0, aa = 0;
        for (int i : SKULL) { double px = ref[2 * i] - ax, py = ref[2 * i + 1] - ay, qx = cur[2 * i] - bx, qy = cur[2 * i + 1] - by; sr += px * qx + py * qy; si += px * qy - py * qx; aa += px * px + py * py; }
        return aa < 1e-9 ? -1 : Math.hypot(sr, si) / aa;
    }
    /** Whether the face in cur has turned, bent or changed size too far from the key's ref for the warp: time for a key picture. */
    static boolean keyNeeded(float[] ref, float[] cur) { return keyNeeded(ref, cur, STRETCH_KEY, SCALE_KEY); }

    /** Sketch (0.46.1) follows the head's turn, size and place by itself; it needs a key only when the face has changed much more. */
    static final double STRETCH_KEY_SKETCH = 0.25, SCALE_KEY_SKETCH = 1.5;

    static boolean keyNeeded(float[] ref, float[] cur, double maxStretch, double maxScale) {
        double sc = faceScale(ref, cur);
        return stretch(ref, cur) > maxStretch || (sc > 0 && (sc > maxScale || sc < 1 / maxScale));
    }

    static double stretch(float[] ref, float[] cur) {
        if (ref == null || cur == null || ref.length < 44 || cur.length != ref.length) return -1;
        int n = SKULL.length; double ax = 0, ay = 0, bx = 0, by = 0;
        for (int i : SKULL) { ax += ref[2 * i]; ay += ref[2 * i + 1]; bx += cur[2 * i]; by += cur[2 * i + 1]; }
        ax /= n; ay /= n; bx /= n; by /= n;
        double sr = 0, si = 0, aa = 0;                                       // the best s (complex: scale and turn) with cur - b = s (ref - a)
        for (int i : SKULL) { double px = ref[2 * i] - ax, py = ref[2 * i + 1] - ay, qx = cur[2 * i] - bx, qy = cur[2 * i + 1] - by; sr += px * qx + py * qy; si += px * qy - py * qx; aa += px * px + py * py; }
        if (aa < 1e-9) return -1;
        sr /= aa; si /= aa;
        double e = 0;
        for (int i : SKULL) { double px = ref[2 * i] - ax, py = ref[2 * i + 1] - ay, qx = cur[2 * i] - bx, qy = cur[2 * i + 1] - by; double dx = qx - (sr * px - si * py), dy = qy - (si * px + sr * py); e += dx * dx + dy * dy; }
        double ed = Math.hypot((ref[0] + ref[2]) / 2 - (ref[4] + ref[6]) / 2, (ref[1] + ref[3]) / 2 - (ref[5] + ref[7]) / 2);
        return ed < 1e-9 ? -1 : Math.sqrt(e / n) / ed;
    }

    /** Side of the squares of the key picture's coarse background (PuppetEncoder, Exact.encodeMasked). */
    static int keyBlock(int w) { return Math.max(4, w / 20); }

    /** The key picture's person mask (w*h bytes, 1 = person) coded as a two-colour map (the Exact coder; tens of bytes, the outline is all it costs), or null. */
    static byte[] encodeMask(byte[] mask, int w, int h) {
        byte[] lab = new byte[w * h];
        for (int i = 0; i < lab.length; i++) lab[i] = (byte) (mask[i] != 0 ? 1 : 0);
        return Exact.encodeMap(lab, new byte[]{0, 0, 0, (byte) 255, (byte) 255, (byte) 255}, 2, w, h);
    }

    /** The mask back from encodeMask's bytes, or null if they don't decode. */
    static byte[] decodeMask(byte[] data, int w, int h) {
        int[] px = new int[w * h];
        try (Exact ex = new Exact(w, h)) { if (!ex.decode(FrvWriter.KEY, data, px)) return null; }
        byte[] m = new byte[w * h];
        for (int i = 0; i < m.length; i++) m[i] = (byte) ((px[i] & 255) > 127 ? 1 : 0);
        return m;
    }

    /** The key picture's room without the person: the key's background is a coarse colour map of block x block squares (Exact.encodeMasked), so a
     *  person pixel takes its square's background colour, and a square that is all person takes the colour of the nearest square that has some
     *  background (spread square by square). What the person uncovers when they move is then filled with the colours of the room around them. */
    static int[] fillBackground(int[] key, byte[] mask, int w, int h, int block) {
        int bw = (w + block - 1) / block, bh = (h + block - 1) / block;
        int[] col = new int[bw * bh]; boolean[] has = new boolean[bw * bh];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (mask[y * w + x] == 0) { int b = (y / block) * bw + x / block; if (!has[b]) { has[b] = true; col[b] = key[y * w + x]; } }
        boolean any = false; for (boolean v : has) any |= v;
        if (!any) return key;
        for (boolean grew = true; grew; ) {                                   // spread to squares without background, one ring at a time
            grew = false; boolean[] nh = has.clone();
            for (int by = 0; by < bh; by++) for (int bx = 0; bx < bw; bx++) {
                int b = by * bw + bx; if (has[b]) continue;
                int[][] nb = {{bx - 1, by}, {bx + 1, by}, {bx, by - 1}, {bx, by + 1}};
                for (int[] q : nb) if (q[0] >= 0 && q[1] >= 0 && q[0] < bw && q[1] < bh && has[q[1] * bw + q[0]]) { col[b] = col[q[1] * bw + q[0]]; nh[b] = true; grew = true; break; }
            }
            has = nh;
        }
        int[] o = key.clone();
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (mask[y * w + x] != 0) o[y * w + x] = col[(y / block) * bw + x / block];
        return o;
    }

    /** As warp, in two layers: a pixel whose source (by the same movement field) is a person pixel of `mask` takes the person's colour from `base`,
     *  any other pixel the room `room` at its own place. So the room is never dragged or bent with the person (the 0.36 warp moved everything near the
     *  points, the room between head and shoulders too) and what the person uncovers shows the room. base, mask and room: already moved by the camera. */
    static int[] warpLayered(int[] base, byte[] mask, int[] room, int w, int h, float[] refFace, float[] refBody, float[] curFace, float[] curBody) {
        float[][] f = field(w, h, refFace, refBody, curFace, curBody);
        int[] o = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x, s = i;
            if (f != null) s = Math.max(0, Math.min(h - 1, Math.round(y + f[1][i]))) * w + Math.max(0, Math.min(w - 1, Math.round(x + f[0][i])));
            o[i] = mask[s] != 0 ? base[s] : room[i];
        }
        return o;
    }

    /** A mask moved by the camera like move() (nearest pixel). */
    static byte[] moveMask(byte[] mask, int w, int h, float[] m) {
        if (isStill(m)) return mask;
        double cx = (w - 1) / 2.0, cy = (h - 1) / 2.0, co = Math.cos(m[2]) / m[3], si = Math.sin(m[2]) / m[3];
        byte[] o = new byte[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            double ux = x - cx - m[0], uy = y - cy - m[1];
            int px = (int) Math.round(cx + co * ux + si * uy), py = (int) Math.round(cy - si * ux + co * uy);
            o[y * w + x] = mask[Math.max(0, Math.min(h - 1, py)) * w + Math.max(0, Math.min(w - 1, px))];
        }
        return o;
    }

    // ---- background movement, lip gain --------------------------------------------------------------------------------------------------------

    /** The picture moved by the camera's movement m = {dx, dy, turn, zoom} (ShiftEstimator's model in picture pixels: content at p appears at
     *  c + zoom * R(turn) (p - c) + (dx, dy), c the picture's centre). A plain whole-pixel shift copies pixels; anything else reads in between
     *  (bilinear), so a turned edge stays smooth. The edges repeat. */
    static int[] move(int[] base, int w, int h, float[] m) {
        if (isStill(m)) return base;
        int[] o = new int[w * h];
        boolean plain = m[2] == 0 && m[3] == 1 && m[0] == Math.round(m[0]) && m[1] == Math.round(m[1]);
        if (plain) {
            int sx = Math.round(m[0]), sy = Math.round(m[1]);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) o[y * w + x] = base[Math.max(0, Math.min(h - 1, y - sy)) * w + Math.max(0, Math.min(w - 1, x - sx))];
            return o;
        }
        double cx = (w - 1) / 2.0, cy = (h - 1) / 2.0, co = Math.cos(m[2]) / m[3], si = Math.sin(m[2]) / m[3];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            double ux = x - cx - m[0], uy = y - cy - m[1];
            double px = Math.max(0, Math.min(w - 1, cx + co * ux + si * uy)), py = Math.max(0, Math.min(h - 1, cy - si * ux + co * uy));
            int x0 = Math.min(w - 2, (int) px), y0 = Math.min(h - 2, (int) py), ax = (int) ((px - x0) * 256), ay = (int) ((py - y0) * 256), i = y0 * w + x0;
            o[y * w + x] = PuppetPlayback.mix(PuppetPlayback.mix(base[i], base[i + 1], ax), PuppetPlayback.mix(base[i + w], base[i + w + 1], ax), ay);
        }
        return o;
    }

    /** Points (x, y pairs in picture pixels) carried by the same movement as move(); the same array when there is none. */
    static float[] movePoints(float[] p, int w, int h, float[] m) {
        if (p == null || isStill(m)) return p;
        double cx = (w - 1) / 2.0, cy = (h - 1) / 2.0, co = Math.cos(m[2]) * m[3], si = Math.sin(m[2]) * m[3];
        float[] o = new float[p.length];
        for (int i = 0; i < p.length; i += 2) {
            double ux = p[i] - cx, uy = p[i + 1] - cy;
            o[i] = (float) (cx + co * ux - si * uy + m[0]); o[i + 1] = (float) (cy + si * ux + co * uy + m[1]);
        }
        return o;
    }

    // ---- strip keys (0.49) --------------------------------------------------------------------------------------------------------------
    // A pan used to send a whole key about every second. A strip key sends only what the key before does not show: the STRIP packet (before its
    // KEY) gives the camera movement since the key before, the KEY codes what the key before shows as one colour (mask 3), the INK keeps the lines
    // there as they were (moved), the EDGE has colours only in the strip; the player takes the room of the key before, moved, and paints the
    // strip, and keeps the person of the key before. Sketch only.
    /** Whether a strip key may stand on the key before (0.49.1): the key's grey picture moved by mv (gw x gh grey pixels) must fit the present
     *  one outside the person's box, at most STRIP_FIT of the misfit with no movement and at most STRIP_FIT_MAX grey levels, and at most
     *  STRIP_NEW of the picture may be new. A wrong movement (a pan faster than the search) or a flat wall gives a whole key. */
    static final double STRIP_FIT = 0.6, STRIP_FIT_MAX = 16, STRIP_NEW = 0.5;
    static boolean stripFits(byte[] key, byte[] cur, int gw, int gh, int[] box, float[] mv) { return stripFits(key, cur, gw, gh, box, mv, null, null); }
    static boolean stripFits(byte[] key, byte[] cur, int gw, int gh, int[] box, float[] mv, byte[] ko, byte[] co) {
        if (key == null || cur == null || mv == null || uncovered(mv, gw, gh) > STRIP_NEW) return false;
        double fit = ShiftEstimator.residual(key, cur, gw, gh, box, mv, ko, co), still = ShiftEstimator.residual(key, cur, gw, gh, box, new float[]{0, 0, 0, 1}, ko, co);
        return fit != Double.MAX_VALUE && still != Double.MAX_VALUE && fit < STRIP_FIT * still && fit <= STRIP_FIT_MAX;
    }
    static final int STRIP_MAX = 5;                                    // strip keys in a row before a whole key (each moved copy blurs a little)

    /** The STRIP packet: the movement (ShiftEstimator, grey pixels at gw) in the points' camera units, 4 x 2 bytes. */
    static byte[] stripPacket(float[] move, int gw) {
        int[] u = new int[4]; camToUnits(move, gw, u, 0); byte[] d = new byte[8];
        for (int i = 0; i < 4; i++) { d[2 * i] = (byte) (u[i] >> 8); d[2 * i + 1] = (byte) u[i]; }
        return d;
    }
    /** The movement a STRIP packet gives, in picture pixels of a picture w wide (as the player reads the points' camera), or null. */
    static float[] stripMove(byte[] d, int w) {
        if (d == null || d.length < 8) return null;
        int[] u = new int[4]; for (int i = 0; i < 4; i++) u[i] = (short) ((d[2 * i] & 255) << 8 | (d[2 * i + 1] & 255));
        return camFromUnits(u, 0, w);
    }
    /** Present picture pixel -> pixel of the key picture, for the movement m (picture pixels): {a, b, c, d, e, f}, x' = a x + b y + c. */
    static double[] roomMap(float[] m, int w, int h) {
        double cx = (w - 1) / 2.0, cy = (h - 1) / 2.0, co = Math.cos(m[2]) / m[3], si = Math.sin(m[2]) / m[3];
        return new double[]{co, si, cx - co * (cx + m[0]) - si * (cy + m[1]), -si, co, cy + si * (cx + m[0]) - co * (cy + m[1])};
    }
    /** What the key before shows (w x h): pixels the movement m (picture pixels) maps at least a pixel inside it. */
    static boolean[] covered(float[] m, int w, int h) {
        boolean[] c = new boolean[w * h]; double[] r = roomMap(m, w, h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { double kx = r[0] * x + r[1] * y + r[2], ky = r[3] * x + r[4] * y + r[5]; c[y * w + x] = kx >= 1 && ky >= 1 && kx <= w - 2 && ky <= h - 2; }
        return c;
    }

    /** 0.48.8: the person mask's edge set by colour. The pose model's mask is coarse at its edge and often takes a strip of the room round the
     *  head (the owner: "the head is orange, the background usually blue or green"). Pixels within r of the edge (a window of side 2r + 1
     *  holds both) go to the side whose mean colour nearby (window of side 4r + 1, sure pixels only, outside the band) is nearer, in YCbCr with
     *  the brightness at half weight, and only when clearly nearer (REFINE_CLEAR); where one side has no sure pixels nearby the mask stays. m: mw x mh, 1 = person; rgba: ow x oh, the frame
     *  the mask was made from (read at the same place). Returns a new mask, or m itself if r < 1. */
    static final int REFINE_PART = 30;                                             // the edge band: a thirtieth of the mask's width each way
    static final double REFINE_CLEAR = 0.5, REFINE_SEP = 12;                       // REFINE_SEP: the sides' mean colours at least this far apart                                        // squared distances: about 0.7 of the distance
    static byte[] refineMask(byte[] m, int mw, int mh, byte[] rgba, int ow, int oh, int r) {
        if (m == null || rgba == null || r < 1 || mw < 2 || mh < 2) return m;
        byte[] o = refineOnce(m, mw, mh, rgba, ow, oh, r);
        return refineOnce(o, mw, mh, rgba, ow, oh, r);                        // again from the new edge: narrow pockets (between neck and shoulder) need it
    }
    private static byte[] refineOnce(byte[] m, int mw, int mh, byte[] rgba, int ow, int oh, int r) {
        int n = mw * mh, W1 = mw + 1;
        float[] y = new float[n], cb = new float[n], cr = new float[n];
        for (int j = 0; j < mh; j++) for (int i = 0; i < mw; i++) {
            int o = 4 * (Math.min(oh - 1, j * oh / mh) * ow + Math.min(ow - 1, i * ow / mw)); float R = rgba[o] & 255, G = rgba[o + 1] & 255, B = rgba[o + 2] & 255;
            y[j * mw + i] = 0.5f * (0.299f * R + 0.587f * G + 0.114f * B); cb[j * mw + i] = -0.169f * R - 0.331f * G + 0.5f * B; cr[j * mw + i] = 0.5f * R - 0.419f * G - 0.081f * B;
        }
        int[] im = new int[W1 * (mh + 1)];                                      // integral of the mask: the band
        for (int j = 0; j < mh; j++) for (int i = 0; i < mw; i++) im[(j + 1) * W1 + i + 1] = m[j * mw + i] + im[j * W1 + i + 1] + im[(j + 1) * W1 + i] - im[j * W1 + i];
        boolean[] band = new boolean[n];
        for (int j = 0; j < mh; j++) for (int i = 0; i < mw; i++) { int a = box(im, W1, mw, mh, i, j, r), all = area(mw, mh, i, j, r); band[j * mw + i] = a > 0 && a < all; }
        double[][] ip = new double[4][W1 * (mh + 1)], ir = new double[4][W1 * (mh + 1)];   // sums of y, cb, cr and the count, sure person and sure room
        for (int j = 0; j < mh; j++) for (int i = 0; i < mw; i++) {
            int k = j * mw + i, q = (j + 1) * W1 + i + 1; boolean sp = !band[k] && m[k] != 0, sr = !band[k] && m[k] == 0;
            float[] v = {y[k], cb[k], cr[k], 1};
            for (int c = 0; c < 4; c++) { ip[c][q] = (sp ? v[c] : 0) + ip[c][q - W1] + ip[c][q - 1] - ip[c][q - W1 - 1]; ir[c][q] = (sr ? v[c] : 0) + ir[c][q - W1] + ir[c][q - 1] - ir[c][q - W1 - 1]; }
        }
        byte[] o = m.clone();
        for (int j = 0; j < mh; j++) for (int i = 0; i < mw; i++) {
            int k = j * mw + i; if (!band[k]) continue;
            double np = boxD(ip[3], W1, mw, mh, i, j, 2 * r), nr = boxD(ir[3], W1, mw, mh, i, j, 2 * r); if (np < 1 || nr < 1) continue;
            double dp = 0, dr = 0, sep = 0;
            for (int c = 0; c < 3; c++) { float v = c == 0 ? y[k] : c == 1 ? cb[k] : cr[k]; double mp = boxD(ip[c], W1, mw, mh, i, j, 2 * r) / np, mr = boxD(ir[c], W1, mw, mh, i, j, 2 * r) / nr; dp += (v - mp) * (v - mp); dr += (v - mr) * (v - mr); sep += (mp - mr) * (mp - mr); }
            if (sep < REFINE_SEP * REFINE_SEP) continue;                       // the two sides look alike here: colour cannot tell them apart
            if (m[k] != 0 ? dr < REFINE_CLEAR * dp : dp < REFINE_CLEAR * dr) o[k] = (byte) (1 - m[k]);   // only when clearly nearer the other side
        }
        return o;
    }
    private static int box(int[] s, int W1, int w, int h, int x, int y, int r) {
        int x0 = Math.max(0, x - r), x1 = Math.min(w, x + r + 1), y0 = Math.max(0, y - r), y1 = Math.min(h, y + r + 1);
        return s[y1 * W1 + x1] - s[y0 * W1 + x1] - s[y1 * W1 + x0] + s[y0 * W1 + x0];
    }
    private static double boxD(double[] s, int W1, int w, int h, int x, int y, int r) {
        int x0 = Math.max(0, x - r), x1 = Math.min(w, x + r + 1), y0 = Math.max(0, y - r), y1 = Math.min(h, y + r + 1);
        return s[y1 * W1 + x1] - s[y0 * W1 + x1] - s[y1 * W1 + x0] + s[y0 * W1 + x0];
    }
    private static int area(int w, int h, int x, int y, int r) { return (Math.min(w, x + r + 1) - Math.max(0, x - r)) * (Math.min(h, y + r + 1) - Math.max(0, y - r)); }

    /** 0.48.5: the person mask (mw x mh, 1 = person) cut to the parts joined to the face (points in picture fractions): mask pixels inside the
     *  face points' box and all mask pixels joined to them (4 neighbours). Null without a face or with no mask pixel in its box. The pose model
     *  alone took a heap of clothes for a person while the camera panned over the room (the owner's m1): a grey person band through the room. */
    static byte[] personOnly(byte[] m, int mw, int mh, float[] face) {
        if (m == null || face == null || mw < 1 || mh < 1) return null;
        float x0 = 1, y0 = 1, x1 = 0, y1 = 0;
        for (int i = 0; i + 1 < face.length; i += 2) { x0 = Math.min(x0, face[i]); x1 = Math.max(x1, face[i]); y0 = Math.min(y0, face[i + 1]); y1 = Math.max(y1, face[i + 1]); }
        int ax = Math.max(0, (int) (x0 * mw)), bx = Math.min(mw - 1, (int) (x1 * mw)), ay = Math.max(0, (int) (y0 * mh)), by = Math.min(mh - 1, (int) (y1 * mh));
        byte[] o = new byte[mw * mh]; int[] st = new int[mw * mh]; int n = 0;
        for (int y = ay; y <= by; y++) for (int x = ax; x <= bx; x++) { int i = y * mw + x; if (m[i] != 0) { o[i] = 1; st[n++] = i; } }
        if (n == 0) return null;
        while (n > 0) {
            int i = st[--n], x = i % mw;
            if (x > 0 && m[i - 1] != 0 && o[i - 1] == 0) { o[i - 1] = 1; st[n++] = i - 1; }
            if (x < mw - 1 && m[i + 1] != 0 && o[i + 1] == 0) { o[i + 1] = 1; st[n++] = i + 1; }
            if (i >= mw && m[i - mw] != 0 && o[i - mw] == 0) { o[i - mw] = 1; st[n++] = i - mw; }
            if (i + mw < o.length && m[i + mw] != 0 && o[i + mw] == 0) { o[i + mw] = 1; st[n++] = i + mw; }
        }
        return o;
    }

    /** The share of the present picture (w x h) the key picture does not cover, for the background movement m since the key (the same map the
     *  player uses: present pixel -> key pixel). 16 x 16 samples. 0.48.5: a pan of the camera asks for a key above PAN_SHARE, early enough
     *  that the movement is still inside what the encoder's shift search reaches (0.49.1: the search follows the pan, ShiftEstimator.Tracker). */
    static final float PAN_SHARE = 0.1f;
    static float uncovered(float[] m, int w, int h) {
        if (isStill(m) || w < 2 || h < 2) return 0;
        double[] r = roomMap(m, w, h); double a = r[0], b = r[1], c = r[2], d = r[3], e = r[4], f = r[5];
        int out = 0;
        for (int j = 0; j < 16; j++) for (int i = 0; i < 16; i++) {
            double x = (i + 0.5) * w / 16, y = (j + 0.5) * h / 16, kx = a * x + b * y + c, ky = d * x + e * y + f;
            if (kx < 0 || ky < 0 || kx > w - 1 || ky > h - 1) out++;
        }
        return out / 256f;
    }

    /** The movement `a` and after it the movement `b`, as one {dx, dy, turn, zoom} (movePoints). */
    static float[] then(float[] a, float[] b) {
        if (a == null || isStill(a)) return b; if (b == null || isStill(b)) return a;
        double co = Math.cos(b[2]) * b[3], si = Math.sin(b[2]) * b[3];
        return new float[]{(float) (co * a[0] - si * a[1] + b[0]), (float) (si * a[0] + co * a[1] + b[1]), a[2] + b[2], a[3] * b[3]};
    }

    static boolean isStill(float[] m) { return m == null || (Math.abs(m[0]) < 0.05f && Math.abs(m[1]) < 0.05f && Math.abs(m[2]) < 1e-4f && Math.abs(m[3] - 1) < 1e-4f); }

    /** Camera movement in the point coder's units (the third object, two points): (CAM_ZERO + dx, CAM_ZERO + dy) in units of width / UNITS, then
     *  (CAM_ZERO + turn * TURN_UNITS, CAM_ZERO + (zoom - 1) * ZOOM_UNITS). gw: the width the movement was measured at (pixels). */
    static final int TURN_UNITS = 256, ZOOM_UNITS = 256;
    static void camToUnits(float[] m, int gw, int[] units, int u) {
        units[u] = CAM_ZERO + clamp(Math.round(m[0] * UNITS / Math.max(1, gw)));
        units[u + 1] = CAM_ZERO + clamp(Math.round(m[1] * UNITS / Math.max(1, gw)));
        units[u + 2] = CAM_ZERO + clamp(Math.round(m[2] * TURN_UNITS));
        units[u + 3] = CAM_ZERO + clamp(Math.round((m[3] - 1) * ZOOM_UNITS));
    }
    /** The movement in picture pixels of a picture w wide from the four units at u. */
    static float[] camFromUnits(int[] units, int u, int w) {
        return new float[]{(units[u] - CAM_ZERO) * (w / (float) UNITS), (units[u + 1] - CAM_ZERO) * (w / (float) UNITS), (units[u + 2] - CAM_ZERO) / (float) TURN_UNITS, 1 + (units[u + 3] - CAM_ZERO) / (float) ZOOM_UNITS};
    }
    private static int clamp(int v) { return Math.max(-500, Math.min(500, v)); }

    /** Tremble taken out of recorded points (0.38). The player has the whole file, so it can look at the pictures before and after: where a point
     *  steps out and back (its offset from the middle of its neighbours is small), that zig-zag is the detector's tremble and is removed; where it
     *  moves on (a large offset: a real movement, a mouth opening), it is kept. Full removal below CALM_A of the width, none above CALM_B, a straight
     *  fall between. Returns b itself if a neighbour is missing. a, b, c: one object's points at three recorded pictures in a row. only: the point
     *  numbers to calm, or null for all.
     *  0.38.1: only the points that move with the skull are calmed (CALM_FACE), never the lips, lids or chin: when speaking, the mouth opens and shuts
     *  from one picture to the next by 1 to 2 pixels at 160 x 120, the same zig-zag as tremble, and 0.38 took it out (the owner: the lips did not
     *  move at some pictures-per-second settings; at 2 a second the pictures are too far apart to be calmed). */
    static final float CALM_A = 0.004f, CALM_B = 0.012f;
    static final int[] CALM_FACE = {0, 1, 2, 3, 8, 9, 10, 11, 18, 20, 21};      // eye corners, brows, nose tip, face sides
    static float[] calm(float[] a, float[] b, float[] c, int w, int[] only) {
        if (a == null || b == null || c == null || a.length != b.length || c.length != b.length) return b;
        float lo = CALM_A * w, hi = CALM_B * w, k = 0;
        float[] o = b.clone();
        int n = only != null ? only.length : b.length / 2;
        for (int j = 0; j < n; j++) {
            int i = 2 * (only != null ? only[j] : j);
            float dx = b[i] - (a[i] + c[i]) / 2, dy = b[i + 1] - (a[i + 1] + c[i + 1]) / 2, d = (float) Math.hypot(dx, dy);
            k = d <= lo ? 1 : d >= hi ? 0 : (hi - d) / (hi - lo);
            o[i] -= k * dx; o[i + 1] -= k * dy;
        }
        return o;
    }

    /** Lip points that are exaggerated (face subset numbers: mouth corners 12, 13, inner lips 14, 15, outer lips 16, 17, extra lip points 22 to 29). */
    static final int[] LIPS = {12, 13, 14, 15, 16, 17, 22, 23, 24, 25, 26, 27, 28, 29};
    /** How much the mouth movement is exaggerated when playing (the Lip movement setting): 1 as recorded. The movement is real but small at 160 x 120. */
    static volatile float lipGain = 1.3f;   // 1.6 until 0.37; 0.38: 1.3, the face picture shows the mouth now and 1.6 folded the mesh (lipsStrongerSafe)

    /** The face points with the lips' movement since the key picture multiplied: up and down by `gain`, sideways by half as much extra. */
    static float[] lipsStronger(float[] ref, float[] cur, float gain) {
        if (cur == null || ref == null || ref.length != cur.length || gain == 1f) return cur;
        float[] o = cur.clone();
        float gx = 1 + 0.5f * (gain - 1);
        for (int i : LIPS) { o[2 * i] = ref[2 * i] + gx * (cur[2 * i] - ref[2 * i]); o[2 * i + 1] = ref[2 * i + 1] + gain * (cur[2 * i + 1] - ref[2 * i + 1]); }
        return o;
    }

    /** As lipsStronger, but never folding the face (0.38): on a public talking-head clip the gain 1.6 nearly tripled the face triangles that lie the
     *  other way round in the key (8 to 21 in 42 pictures; 2.4: 94), and a folded triangle shows the key's picture turned inside out. The gain is
     *  lowered for this picture, step by step towards 1, until no more triangles fold than with the points as recorded. */
    static float[] lipsStrongerSafe(float[] ref, float[] cur, float gain) {
        if (cur == null || ref == null || ref.length != cur.length || cur.length < 60 || gain <= 1f) return lipsStronger(ref, cur, gain);
        int plain = folds(ref, cur);
        for (int step = 0; step < 6; step++) {
            float[] o = lipsStronger(ref, cur, gain);
            if (folds(ref, o) <= plain) return o;
            gain = 1 + (gain - 1) * 0.6f;
        }
        return cur;
    }

    /** Triangles of the present face points (Delaunay over the 30 face points) whose corners lie the other way round in the key's points. */
    static int folds(float[] ref, float[] cur) {
        int n = 30; double[] x = new double[n], y = new double[n];
        for (int i = 0; i < n; i++) { x[i] = cur[2 * i]; y[i] = cur[2 * i + 1]; }
        int[] t = delaunay(x, y, n); if (t == null) return 0;
        int f = 0;
        for (int i = 0; i < t.length; i += 3) {
            int A = t[i], B = t[i + 1], C = t[i + 2];
            double oc = (x[B] - x[A]) * (y[C] - y[A]) - (y[B] - y[A]) * (x[C] - x[A]);
            double orr = (ref[2 * B] - ref[2 * A]) * (ref[2 * C + 1] - ref[2 * A + 1]) - (ref[2 * B + 1] - ref[2 * A + 1]) * (ref[2 * C] - ref[2 * A]);
            if (oc * orr < 0) f++;
        }
        return f;
    }

    private static void addPairs(java.util.List<float[]> cur, java.util.List<float[]> ref, float[] c, float[] r) {
        if (c == null || r == null || c.length != r.length) return;
        for (int i = 0; i < c.length; i += 2) { cur.add(new float[]{c[i], c[i + 1]}); ref.add(new float[]{r[i], r[i + 1]}); }
    }

    /** Lines are thin, semi-transparent and contrast-adaptive, as landmark overlays usually are: where the picture underneath is light the ink is dark,
     *  where it is dark the ink is light, mixed in at ALPHA, so the line shows on any skin, hair or wall colour without hiding what is under it. */
    static final float ALPHA_FACE = 0.62f, ALPHA_BODY = 0.5f, ALPHA_TRACE = 0.2f;   // TRACE: the faint trace (lines setting 3)

    private static void dot(int[] o, int w, int h, float x, float y, int r, float alpha) {
        int cx = Math.round(x), cy = Math.round(y);
        for (int dy = -r / 2; dy <= r / 2; dy++) for (int dx = -r / 2; dx <= r / 2; dx++) put(o, w, h, cx + dx, cy + dy, alpha);
    }

    private static void line(int[] o, int w, int h, float x0, float y0, float x1, float y1, int t, float alpha) {
        float dx = x1 - x0, dy = y1 - y0;
        int n = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy))));
        for (int i = 0; i <= n; i++) dot(o, w, h, x0 + dx * i / n, y0 + dy * i / n, t, alpha);
    }

    private static void put(int[] o, int w, int h, int x, int y, float alpha) {
        if (x < 0 || y < 0 || x >= w || y >= h) return;
        int p = o[y * w + x], r = p >> 16 & 255, g = p >> 8 & 255, b = p & 255;
        int ink = (r * 299 + g * 587 + b * 114) / 1000 > 140 ? 0x18 : 0xf4;                 // dark on light, light on dark
        o[y * w + x] = 0xff000000 | (int) (r + (ink - r) * alpha) << 16 | (int) (g + (ink - g) * alpha) << 8 | (int) (b + (ink - b) * alpha);
    }
}
