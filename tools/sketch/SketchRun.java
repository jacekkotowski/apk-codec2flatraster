package pl.flatraster;

import java.io.*;
import java.util.*;

/** Ink and watercolour from a Puppet recording, as a player could draw it (PLAN.md "Sketch: a look first"): nothing new is sent. The face points
 *  become brush lines (eyes with a pupil, brows, nose, lips, jaw), the person mask its outline, the key picture a few soft washes of colour, the
 *  room lines (INK) stay. Lines are drawn at scale x the picture size: they need no pixels from the sender. Writes frames as PPM at fps a second,
 *  holding the latest picture. Usage: SketchRun rec.frv outdir fps scale. The frames show a person: never committed. */
public class SketchRun {
    static final int PAPER = 0xf3ede0, INK = 0x2a2520, CELLS = 16, COLOURS = 6;
    static int w, h, S, W, H;

    public static void main(String[] a) throws Exception {
        FrvReader r = new FrvReader(new File(a[0]));
        File out = new File(a[1]); out.mkdirs();
        int fps = Integer.parseInt(a[2]); S = Integer.parseInt(a[3]);
        w = r.width; h = r.height; W = w * S; H = h * S;
        List<FrvReader.Packet> list = new ArrayList<>(r.packets);
        list.sort((x, y) -> Long.compare(x.timeMs, y.timeMs));
        Points pd = new Points(PuppetDraw.SIZES);
        Ink.Reader ink = new Ink.Reader(w, h);
        int[] keyPx = new int[w * h]; byte[] mask = null; float[] ref = null;
        int[] room = null, person = null; float[] alpha = null;
        long next = 0; int frame = 0;
        float[] face = null, cam = null; boolean have = false;
        float[] grain = new float[W * H]; for (int i = 0; i < grain.length; i++) { int q = i * 1103515245 + 12345; q ^= q >>> 13; grain[i] = ((q & 255) - 128) / 128f; }
        try (Exact ex = new Exact(w, h)) {
            for (FrvReader.Packet p : list) {
                while (have && next < p.timeMs) { write(new File(out, String.format("f%05d.ppm", frame++)), draw(room, person, alpha, ref, face, cam, grain)); next += 1000 / fps; }
                if (p.type == FrvWriter.KEY) { pd.reset(); ink.key(); if (ex.decode(FrvWriter.KEY, p.data, keyPx)) { mask = null; ref = null; room = null; } }
                else if (p.type == FrvWriter.MASK) mask = PuppetDraw.decodeMask(p.data, w, h);
                else if (p.type == FrvWriter.INK) { byte[] m = ink.decode(p.data); if (m != null && room == null) { room = wash(keyPx, mask, false); Ink.draw(room, w, h, m, ink.mw, ink.s, mask); } }
                else if (p.type == FrvWriter.POINTS) {
                    int[] present = new int[PuppetDraw.SIZES.length], units = new int[pd.points * 2];
                    if (!pd.decode(p.data, present, units)) continue;
                    int from = 0;
                    face = PuppetDraw.unitsToPixels(units, from, PuppetDraw.SIZES[0], present[0] != 0, w); if (present[0] != 0) from += PuppetDraw.SIZES[0];
                    if (present[1] != 0) from += PuppetDraw.SIZES[1];
                    cam = present[2] != 0 ? PuppetDraw.camFromUnits(units, from * 2, w) : null;
                    if (ref == null) {                                       // the key's first picture: the washes and the outline
                        ref = face;
                        if (room == null) room = wash(keyPx, mask, false);
                        person = mask != null ? wash(keyPx, mask, true) : null;
                        alpha = mask != null ? soft(mask) : null;
                    }
                    if (next == 0) next = p.timeMs;
                    have = true;
                }
            }
        } finally { pd.close(); ink.close(); }
        System.out.println(frame + " frames, " + W + " x " + H);
    }

    // ---- washes ---------------------------------------------------------------------------------------------------------------------------

    /** A watercolour wash of the key: the mean colour of cells about w/CELLS wide over the person (or the room), cut to COLOURS colours,
     *  enlarged smoothly, posterised and blurred so the colours bleed, lightened towards the paper, a little darker where colours meet. */
    static int[] wash(int[] px, byte[] mask, boolean personSide) {
        int c = Math.max(4, w / CELLS), gw = (w + c - 1) / c, gh = (h + c - 1) / c;
        float[] g = new float[gw * gh * 3]; int[] n = new int[gw * gh];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x; boolean pp = mask != null && mask[i] != 0;
            if (mask != null && pp != personSide) continue;
            int j = (y / c) * gw + x / c, v = px[i]; n[j]++; g[3 * j] += v >> 16 & 255; g[3 * j + 1] += v >> 8 & 255; g[3 * j + 2] += v & 255;
        }
        for (int j = 0; j < n.length; j++) if (n[j] > 0) for (int k = 0; k < 3; k++) g[3 * j + k] /= n[j];
        for (int it = 0; it < gw + gh; it++) {                                    // empty cells take their neighbours' colour
            boolean any = false;
            for (int j = 0; j < n.length; j++) if (n[j] == 0) {
                int x = j % gw, y = j / gw; float[] s = new float[3]; int m = 0;
                for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) { int xx = x + d[0], yy = y + d[1]; if (xx < 0 || yy < 0 || xx >= gw || yy >= gh || n[yy * gw + xx] <= 0) continue; int q = yy * gw + xx; for (int k = 0; k < 3; k++) s[k] += g[3 * q + k]; m++; }
                if (m > 0) { for (int k = 0; k < 3; k++) g[3 * j + k] = s[k] / m; n[j] = -1; any = true; }
            }
            for (int j = 0; j < n.length; j++) if (n[j] == -1) n[j] = 1;
            if (!any) break;
        }
        float[] up = new float[w * h * 3];                                        // bilinear, cell centres
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            float fx = Math.max(0, Math.min(gw - 1.001f, (x + 0.5f) / c - 0.5f)), fy = Math.max(0, Math.min(gh - 1.001f, (y + 0.5f) / c - 0.5f));
            int x0 = (int) fx, y0 = (int) fy, x1 = Math.min(gw - 1, x0 + 1), y1 = Math.min(gh - 1, y0 + 1); float ax = fx - x0, ay = fy - y0;
            for (int k = 0; k < 3; k++) up[3 * (y * w + x) + k] = (1 - ay) * ((1 - ax) * g[3 * (y0 * gw + x0) + k] + ax * g[3 * (y0 * gw + x1) + k]) + ay * ((1 - ax) * g[3 * (y1 * gw + x0) + k] + ax * g[3 * (y1 * gw + x1) + k]);
        }
        quantize(up, w * h); blur(up, c / 3); blur(up, c / 3);                   // flat areas with soft borders
        int[] o = new int[w * h];
        for (int i = 0; i < w * h; i++) {
            float edge = 0; if (i % w > 0 && i >= w) for (int k = 0; k < 3; k++) edge += Math.abs(up[3 * i + k] - up[3 * (i - 1) + k]) + Math.abs(up[3 * i + k] - up[3 * (i - w) + k]);
            int v = 0; float gy = (up[3 * i] + up[3 * i + 1] + up[3 * i + 2]) / 3;
            for (int k = 0; k < 3; k++) up[3 * i + k] = gy + 1.3f * (up[3 * i + k] - gy);
            for (int k = 0; k < 3; k++) {
                float pap = PAPER >> (16 - 8 * k) & 255, col = 0.62f * up[3 * i + k] + 0.38f * pap - Math.min(40, edge * 0.9f);
                v = v << 8 | Math.max(0, Math.min(255, Math.round(col)));
            }
            o[i] = v;
        }
        return o;
    }

    /** k-means of the colours to COLOURS centres, in place. */
    static void quantize(float[] g, int n) {
        int k = Math.min(COLOURS, n); float[][] cen = new float[k][3]; Random rnd = new Random(7);
        for (int t = 0; t < k; t++) { int j = rnd.nextInt(n); for (int c = 0; c < 3; c++) cen[t][c] = g[3 * j + c]; }
        int[] as = new int[n];
        for (int it = 0; it < 10; it++) {
            float[][] s = new float[k][3]; int[] cnt = new int[k];
            for (int j = 0; j < n; j++) { int b = 0; float bd = 1e9f; for (int t = 0; t < k; t++) { float d = 0; for (int c = 0; c < 3; c++) { float e = g[3 * j + c] - cen[t][c]; d += e * e; } if (d < bd) { bd = d; b = t; } } as[j] = b; cnt[b]++; for (int c = 0; c < 3; c++) s[b][c] += g[3 * j + c]; }
            for (int t = 0; t < k; t++) if (cnt[t] > 0) for (int c = 0; c < 3; c++) cen[t][c] = s[t][c] / cnt[t];
        }
        for (int j = 0; j < n; j++) for (int c = 0; c < 3; c++) g[3 * j + c] = cen[as[j]][c];
    }

    static void blur(float[] f, int r) {
        if (r < 1) return;
        float[] t = new float[f.length];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) for (int k = 0; k < 3; k++) { float s = 0; int m = 0; for (int d = -r; d <= r; d++) { int xx = x + d; if (xx < 0 || xx >= w) continue; s += f[3 * (y * w + xx) + k]; m++; } t[3 * (y * w + x) + k] = s / m; }
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) for (int k = 0; k < 3; k++) { float s = 0; int m = 0; for (int d = -r; d <= r; d++) { int yy = y + d; if (yy < 0 || yy >= h) continue; s += t[3 * (yy * w + x) + k]; m++; } f[3 * (y * w + x) + k] = s / m; }
    }

    static float[] soft(byte[] mask) {
        float[] f = new float[w * h * 3]; for (int i = 0; i < w * h; i++) f[3 * i] = mask[i];
        blur(f, Math.max(1, w / 120));
        float[] a = new float[w * h]; for (int i = 0; i < a.length; i++) a[i] = f[3 * i]; return a;
    }

    // ---- one frame ------------------------------------------------------------------------------------------------------------------------

    static int[] draw(int[] room, int[] person, float[] alpha, float[] ref, float[] face, float[] cam, float[] grain) {
        int[] rm = room == null ? null : cam != null ? PuppetDraw.move(room, w, h, cam) : room;
        double[] Ti = invert(similarity(ref, face));                               // now -> key picture, from the eyes: the person's wash and outline follow it
        float[] inkCov = new float[W * H];
        int[] o = new int[W * H];
        for (int Y = 0; Y < H; Y++) for (int X = 0; X < W; X++) {
            float x = (X + 0.5f) / S - 0.5f, y = (Y + 0.5f) / S - 0.5f;
            float[] c = rm != null ? sample(rm, x, y) : rgb(PAPER);
            if (person != null) {
                float kx = (float) (Ti[0] * x + Ti[1] * y + Ti[2]), ky = (float) (Ti[3] * x + Ti[4] * y + Ti[5]);
                float al = sampleA(alpha, kx, ky);
                if (al > 0) { float[] pc = sample(person, kx, ky); for (int k = 0; k < 3; k++) c[k] = c[k] * (1 - al) + pc[k] * al; }
                if (al > 0.02f && al < 0.98f) {                                    // the outline: a band where the soft mask crosses one half
                    float gx = sampleA(alpha, kx + 0.5f, ky) - sampleA(alpha, kx - 0.5f, ky), gy = sampleA(alpha, kx, ky + 0.5f) - sampleA(alpha, kx, ky - 0.5f);
                    float gm = (float) Math.hypot(gx, gy);                         // per picture pixel
                    if (gm > 0.02f) { float d = Math.abs(al - 0.5f) / gm * S; float a = Math.max(0, Math.min(1, 1.6f - d)) * 0.7f; if (a > inkCov[Y * W + X]) inkCov[Y * W + X] = a; }
                }
            }
            float gr = grain[Y * W + X] * 5;
            o[Y * W + X] = pack(c[0] + gr, c[1] + gr, c[2] + gr);
        }
        if (face != null) features(face, inkCov);
        for (int i = 0; i < o.length; i++) {
            float a = inkCov[i]; if (a <= 0) continue;
            int v = o[i]; o[i] = pack((v >> 16 & 255) * (1 - a) + (INK >> 16 & 255) * a, (v >> 8 & 255) * (1 - a) + (INK >> 8 & 255) * a, (v & 255) * (1 - a) + (INK & 255) * a);
        }
        return o;
    }

    /** The face as brush lines from the 30 points (Landmarks.FACE_IDX order). */
    static void features(float[] f, float[] cov) {
        double[] L = mid(f, 0, 1), R = mid(f, 2, 3);
        double ed = Math.hypot(R[0] - L[0], R[1] - L[1]); if (ed < 3) return;
        double ux = (R[0] - L[0]) / ed, uy = (R[1] - L[1]) / ed, vx = -uy, vy = ux;          // along the eyes, and down the face
        double wd = Math.max(1.1, 0.028 * ed * S);
        for (int e = 0; e < 2; e++) {                                                          // eyes: lids as an almond, a pupil if open
            int o = e == 0 ? 0 : 2, up = e == 0 ? 4 : 6, lo = e == 0 ? 5 : 7;
            double open = Math.hypot(f[2 * up] - f[2 * lo], f[2 * up + 1] - f[2 * lo + 1]);
            if (open > 0.09 * ed) { spline(new double[][]{pt(f, o), pt(f, up), pt(f, o + 1), pt(f, lo)}, true, wd * 0.8, 0.9, cov); double[] c = mid(f, up, lo); disk(c[0], c[1], Math.min(0.075 * ed, 0.42 * open) * S, 0.95, cov); }
            else spline(new double[][]{pt(f, o), mid(f, up, lo), pt(f, o + 1)}, false, wd, 0.9, cov);
        }
        for (int b = 0; b < 2; b++) {                                                          // brows: outer, middle, and the inner end estimated
            double[] out = pt(f, b == 0 ? 8 : 10), md = pt(f, b == 0 ? 9 : 11);
            double[] in = {md[0] + 0.6 * (md[0] - out[0]) + 0.04 * ed * vx, md[1] + 0.6 * (md[1] - out[1]) + 0.04 * ed * vy};
            spline(new double[][]{out, md, in}, false, wd * 1.3, 0.85, cov);
        }
        double[] tip = pt(f, 18), E = {(L[0] + R[0]) / 2, (L[1] + R[1]) / 2};               // nose: a faint bridge and the line under it
        spline(new double[][]{{E[0] + 0.45 * (tip[0] - E[0]) + 0.08 * ed * ux, E[1] + 0.45 * (tip[1] - E[1]) + 0.08 * ed * uy}, {tip[0] + 0.07 * ed * ux - 0.05 * ed * vx, tip[1] + 0.07 * ed * uy - 0.05 * ed * vy}}, false, wd * 0.7, 0.45, cov);
        double[][] nq = {{-0.2, -0.04}, {-0.11, 0.05}, {0, 0.08}, {0.11, 0.05}, {0.2, -0.04}}, nose = new double[5][];
        for (int i = 0; i < 5; i++) nose[i] = new double[]{tip[0] + ed * (nq[i][0] * ux + nq[i][1] * vx), tip[1] + ed * (nq[i][0] * uy + nq[i][1] * vy)};
        spline(nose, false, wd * 0.8, 0.8, cov);
        int[] outer = {12, 22, 16, 23, 13, 25, 17, 24}, inner = {12, 26, 14, 27, 13, 29, 15, 28};   // lips
        boolean open = Math.hypot(f[28] - f[30], f[29] - f[31]) > 0.07 * ed;
        if (open) fill(poly(f, inner), 0.85, cov);
        spline(poly(f, outer), true, wd * 0.75, 0.55, cov);
        spline(poly(f, open ? inner : new int[]{12, 14, 13}), open, wd, 0.9, cov);
        double[] c19 = pt(f, 19), s20 = pt(f, 20), s21 = pt(f, 21);                           // jaw: sides, round to the chin
        double[] j1 = bulge(s20, c19, tip, 0.62, 0.2 * ed), j2 = bulge(s21, c19, tip, 0.62, 0.2 * ed);   // a jaw, not a V
        double[] k1 = {c19[0] - 0.22 * ed * ux, c19[1] - 0.22 * ed * uy}, k2 = {c19[0] + 0.22 * ed * ux, c19[1] + 0.22 * ed * uy};
        spline(new double[][]{s20, j1, k1, c19, k2, j2, s21}, false, wd * 1.1, 0.6, cov);
    }

    /** The point t of the way from a to b, pushed out by d away from the face's middle c. */
    static double[] bulge(double[] a, double[] b, double[] c, double t, double d) {
        double x = a[0] + t * (b[0] - a[0]), y = a[1] + t * (b[1] - a[1]), nx = -(b[1] - a[1]), ny = b[0] - a[0], n = Math.hypot(nx, ny);
        if (n < 1e-6) return new double[]{x, y};
        nx /= n; ny /= n; if (nx * (x - c[0]) + ny * (y - c[1]) < 0) { nx = -nx; ny = -ny; }
        return new double[]{x + d * nx, y + d * ny};
    }

    static double[] pt(float[] f, int i) { return new double[]{f[2 * i], f[2 * i + 1]}; }
    static double[] mid(float[] f, int i, int j) { return new double[]{(f[2 * i] + f[2 * j]) / 2.0, (f[2 * i + 1] + f[2 * j + 1]) / 2.0}; }
    static double[][] poly(float[] f, int[] ix) { double[][] p = new double[ix.length][]; for (int i = 0; i < ix.length; i++) p[i] = pt(f, ix[i]); return p; }

    /** A Catmull-Rom curve through picture points, stamped as a brush of width wd output pixels, tapered at the ends of an open stroke. */
    static void spline(double[][] p, boolean closed, double wd, double op, float[] cov) {
        int n = p.length, segs = closed ? n : n - 1;
        for (int i = 0; i < segs; i++) {
            double[] p0 = p[closed ? (i - 1 + n) % n : Math.max(0, i - 1)], p1 = p[i], p2 = p[(i + 1) % n], p3 = p[closed ? (i + 2) % n : Math.min(n - 1, i + 2)];
            int m = Math.max(2, (int) (Math.hypot(p2[0] - p1[0], p2[1] - p1[1]) * S * 2));
            for (int s = 0; s < m; s++) {
                double t = s / (double) m, t2 = t * t, t3 = t2 * t;
                double x = 0.5 * (2 * p1[0] + (-p0[0] + p2[0]) * t + (2 * p0[0] - 5 * p1[0] + 4 * p2[0] - p3[0]) * t2 + (-p0[0] + 3 * p1[0] - 3 * p2[0] + p3[0]) * t3);
                double y = 0.5 * (2 * p1[1] + (-p0[1] + p2[1]) * t + (2 * p0[1] - 5 * p1[1] + 4 * p2[1] - p3[1]) * t2 + (-p0[1] + 3 * p1[1] - 3 * p2[1] + p3[1]) * t3);
                double u = (i + t) / segs, taper = closed ? 1 : 0.45 + 0.55 * Math.sin(Math.PI * u);
                disk(x, y, wd / 2 * taper, op, cov);
            }
        }
    }

    static void disk(double px, double py, double r, double op, float[] cov) {
        double X = (px + 0.5) * S - 0.5, Y = (py + 0.5) * S - 0.5; r = Math.max(0.6, r);
        for (int y = (int) Math.floor(Y - r - 1); y <= (int) Math.ceil(Y + r + 1); y++) for (int x = (int) Math.floor(X - r - 1); x <= (int) Math.ceil(X + r + 1); x++) {
            if (x < 0 || y < 0 || x >= W || y >= H) continue;
            double a = Math.max(0, Math.min(1, r + 0.5 - Math.hypot(x - X, y - Y))) * op;
            if (a > cov[y * W + x]) cov[y * W + x] = (float) a;
        }
    }

    static void fill(double[][] p, double op, float[] cov) {
        double x0 = 1e9, x1 = -1e9, y0 = 1e9, y1 = -1e9;
        for (double[] q : p) { x0 = Math.min(x0, q[0]); x1 = Math.max(x1, q[0]); y0 = Math.min(y0, q[1]); y1 = Math.max(y1, q[1]); }
        for (int Y = (int) (y0 * S); Y <= (int) (y1 * S) + 1; Y++) for (int X = (int) (x0 * S); X <= (int) (x1 * S) + 1; X++) {
            if (X < 0 || Y < 0 || X >= W || Y >= H) continue;
            double x = (X + 0.5) / S - 0.5, y = (Y + 0.5) / S - 0.5; boolean in = false;
            for (int i = 0, j = p.length - 1; i < p.length; j = i++) if ((p[i][1] > y) != (p[j][1] > y) && x < (p[j][0] - p[i][0]) * (y - p[i][1]) / (p[j][1] - p[i][1]) + p[i][0]) in = !in;
            if (in && op > cov[Y * W + X]) cov[Y * W + X] = (float) op;
        }
    }

    // ---- small things ---------------------------------------------------------------------------------------------------------------------

    /** Key picture -> now: turn, scale and shift that carry the key's eye centres onto the present ones. */
    static double[] similarity(float[] a, float[] b) {
        if (a == null || b == null) return new double[]{1, 0, 0, 0, 1, 0};
        double[] la = mid(a, 0, 1), ra = mid(a, 2, 3), lb = mid(b, 0, 1), rb = mid(b, 2, 3);
        double ax = ra[0] - la[0], ay = ra[1] - la[1], bx = rb[0] - lb[0], by = rb[1] - lb[1], d = ax * ax + ay * ay;
        if (d < 1) return new double[]{1, 0, 0, 0, 1, 0};
        double c = (ax * bx + ay * by) / d, s = (ax * by - ay * bx) / d;
        double cxa = (la[0] + ra[0]) / 2, cya = (la[1] + ra[1]) / 2, cxb = (lb[0] + rb[0]) / 2, cyb = (lb[1] + rb[1]) / 2;
        return new double[]{c, -s, cxb - c * cxa + s * cya, s, c, cyb - s * cxa - c * cya};
    }

    static double[] invert(double[] m) {
        double det = m[0] * m[4] - m[1] * m[3], a = m[4] / det, b = -m[1] / det, c = -m[3] / det, d = m[0] / det;
        return new double[]{a, b, -(a * m[2] + b * m[5]), c, d, -(c * m[2] + d * m[5])};
    }

    static float[] rgb(int v) { return new float[]{v >> 16 & 255, v >> 8 & 255, v & 255}; }
    static int pack(float r, float g, float b) { return Math.max(0, Math.min(255, Math.round(r))) << 16 | Math.max(0, Math.min(255, Math.round(g))) << 8 | Math.max(0, Math.min(255, Math.round(b))); }

    static float[] sample(int[] im, float x, float y) {
        x = Math.max(0, Math.min(w - 1.001f, x)); y = Math.max(0, Math.min(h - 1.001f, y));
        int x0 = (int) x, y0 = (int) y; float ax = x - x0, ay = y - y0; float[] c = new float[3];
        int a = im[y0 * w + x0], b = im[y0 * w + x0 + 1], d = im[(y0 + 1) * w + x0], e = im[(y0 + 1) * w + x0 + 1];
        for (int k = 0, sh = 16; k < 3; k++, sh -= 8) c[k] = (1 - ay) * ((1 - ax) * (a >> sh & 255) + ax * (b >> sh & 255)) + ay * ((1 - ax) * (d >> sh & 255) + ax * (e >> sh & 255));
        return c;
    }

    static float sampleA(float[] im, float x, float y) {
        if (x < 0 || y < 0 || x > w - 1 || y > h - 1) return 0;
        x = Math.min(w - 1.001f, x); y = Math.min(h - 1.001f, y);
        int x0 = (int) x, y0 = (int) y; float ax = x - x0, ay = y - y0;
        return (1 - ay) * ((1 - ax) * im[y0 * w + x0] + ax * im[y0 * w + x0 + 1]) + ay * ((1 - ax) * im[(y0 + 1) * w + x0] + ax * im[(y0 + 1) * w + x0 + 1]);
    }

    static void write(File f, int[] px) throws IOException {
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(f))) {
            o.write(("P6\n" + W + " " + H + "\n255\n").getBytes());
            for (int v : px) { o.write(v >> 16 & 255); o.write(v >> 8 & 255); o.write(v & 255); }
        }
    }
}
