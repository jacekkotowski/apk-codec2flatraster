package pl.flatraster;
import java.nio.file.*;
/** Diffusion colours (PLAN.md "Diffusion colours: measurement"): for one prepared key (tools/ink run folder with map_<k>.bin from InkRun
 *  "person" and face_<k>.txt), the EDGE packet's bytes and the colour's error against the camera picture, 0.47's wash against diffusion,
 *  within 3 pixels of a line and over the picture. The coarse key is made here as square means per side (the app uses the decoded key).
 *  Usage: dir k w h step [out.ppm]  Prints: bytes sites errNearOld errNearNew errAllOld errAllNew */
public class EdgeRun {
    public static void main(String[] a) throws Exception {
        String d = a[0]; int k = Integer.parseInt(a[1]), w = Integer.parseInt(a[2]), h = Integer.parseInt(a[3]); EdgeColours.step = Integer.parseInt(a[4]);
        byte[] rgba = Files.readAllBytes(Paths.get(d, "rgba_" + k + ".bin")), mask = Files.readAllBytes(Paths.get(d, "mask_" + k + ".bin")), map = Files.readAllBytes(Paths.get(d, "map_" + k + ".bin"));
        if (mask.length != w * h) { int pw = (int) Math.round(Math.sqrt(mask.length * (double) w / h)), ph = mask.length / pw; byte[] big = new byte[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) big[y * w + x] = mask[(y * ph / h) * pw + x * pw / w]; mask = big; }
        int[] cam = new int[w * h]; for (int i = 0; i < cam.length; i++) cam[i] = 0xff000000 | (rgba[4 * i] & 255) << 16 | (rgba[4 * i + 1] & 255) << 8 | (rgba[4 * i + 2] & 255);
        int B = PuppetDraw.keyBlock(w); int[] key = new int[w * h];                    // coarse key: square means, person and room apart
        for (int by = 0; by < h; by += B) for (int bx = 0; bx < w; bx += B) for (int side = 0; side < 2; side++) {
            long r = 0, g = 0, b = 0; int n = 0;
            for (int y = by; y < Math.min(h, by + B); y++) for (int x = bx; x < Math.min(w, bx + B); x++) { int i = y * w + x; if ((mask[i] != 0 ? 1 : 0) != side) continue; r += cam[i] >> 16 & 255; g += cam[i] >> 8 & 255; b += cam[i] & 255; n++; }
            if (n == 0) continue; int c = 0xff000000 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
            for (int y = by; y < Math.min(h, by + B); y++) for (int x = bx; x < Math.min(w, bx + B); x++) if ((mask[y * w + x] != 0 ? 1 : 0) == side) key[y * w + x] = c;
        }
        final int[] cm = cam; final int W = w, H = h;
        java.util.function.IntBinaryOperator col = (x, y) -> { long r = 0, g = 0, b = 0; int n = 0; for (int yy = Math.max(0, y - 1); yy <= Math.min(H - 1, y + 1); yy++) for (int xx = Math.max(0, x - 1); xx <= Math.min(W - 1, x + 1); xx++) { int c = cm[yy * W + xx]; r += c >> 16 & 255; g += c >> 8 & 255; b += c & 255; n++; } return 0xff000000 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n); };
        int mw = (int) Math.round(Math.sqrt(map.length * (double) w / h)), s = w / mw;
        int[] sites = EdgeColours.sites(map, mw, map.length / mw, s); byte[] pk = EdgeColours.encode(sites, 0, col, key, w); int[] sc = EdgeColours.decode(pk, sites, key, w);
        float[] face = null; Path fp = Paths.get(d, "face_" + k + ".txt");
        if (Files.exists(fp)) { String[] t = new String(Files.readAllBytes(fp)).trim().split("\\s+"); face = new float[t.length]; for (int i = 0; i < t.length; i++) face[i] = Float.parseFloat(t[i]); }
        float[] lw = Sketch.lineWeight(map, mw, s, w, h); byte[] pink = Sketch.personInk(lw, mask, face, w, h);
        float[] pb = null; if (pink != null) { pb = new float[w * h]; for (int i = 0; i < pb.length; i++) pb[i] = (pink[i] & 255) / 255f; }
        double[][] err = new double[2][2]; int[] cnt = new int[2];
        boolean[] near = new boolean[w * h]; for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (map[(y / s) * mw + x / s] != 0) for (int yy = Math.max(0, y - 3); yy <= Math.min(h - 1, y + 3); yy++) for (int xx = Math.max(0, x - 3); xx <= Math.min(w - 1, x + 3); xx++) near[yy * w + xx] = true;
        for (int v = 0; v < 2; v++) {
            float[] room = Sketch.colour(key, mask, false, w, h, lw, v == 1 ? sites : null, sc), per = Sketch.colour(key, mask, true, w, h, pb, v == 1 ? sites : null, sc);
            for (int i = 0; i < w * h; i++) {
                if (map[((i / w) / s) * mw + (i % w) / s] != 0) continue;           // under the ink: not seen
                float[] f = mask[i] != 0 && per != null ? per : room; int c = col.applyAsInt(i % w, i / w);
                double e = ycc(f[3 * i], f[3 * i + 1], f[3 * i + 2], c);
                err[v][1] += e; if (v == 0) cnt[1]++;
                if (near[i]) { err[v][0] += e; if (v == 0) cnt[0]++; }
            }
        }
        int ns = 0; for (int i = 0; i < sites.length; i += 2) if (sites[i] >= 0) ns++;
        System.out.printf(java.util.Locale.ROOT, "%d %d %.1f %.1f %.1f %.1f%n", pk == null ? 0 : pk.length, ns, err[0][0] / cnt[0], err[1][0] / cnt[0], err[0][1] / cnt[1], err[1][1] / cnt[1]);
        for (int t = 0; t < 3; t++) { long t0 = System.nanoTime(); Sketch.key(key, mask, w, h, face, map, mw, s, sites, sc); long t1 = System.nanoTime(); Sketch.key(key, mask, w, h, face, map, mw, s, null, null); long t2 = System.nanoTime();
            if (t == 2) System.out.printf(java.util.Locale.ROOT, "key drawing: %.0f ms with diffusion, %.0f ms without (this computer)%n", (t1 - t0) / 1e6, (t2 - t1) / 1e6); }
        if (a.length > 5) {
            Sketch.Key sk = Sketch.key(key, mask, w, h, face, map, mw, s, sites, sc); int[] o = Sketch.frame(sk, face, null, w, h);
            int OW = Sketch.outW(w, h), OH = Sketch.outH(w, h); java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(); bo.write(("P6\n" + OW + " " + OH + "\n255\n").getBytes());
            for (int v : o) { bo.write(v >> 16 & 255); bo.write(v >> 8 & 255); bo.write(v & 255); }
            Files.write(Paths.get(a[5]), bo.toByteArray());
        }
    }
    /** The colour's error: |dY| + |dCb| + |dCr| (Y = (3r + 6g + b) / 10; Cb = b - Y; Cr = r - Y), before the paint's extra colour is taken out. */
    static double ycc(float r, float g, float b, int c) {
        float grey = (r + g + b) / 3; r = grey + (r - grey) / 1.25f; g = grey + (g - grey) / 1.25f; b = grey + (b - grey) / 1.25f;   // undo sat()
        int R = c >> 16 & 255, G = c >> 8 & 255, Bc = c & 255; double y1 = (3 * r + 6 * g + b) / 10, y2 = (3 * R + 6 * G + Bc) / 10.0;
        return Math.abs(y1 - y2) + Math.abs((b - y1) - (Bc - y2)) + Math.abs((r - y1) - (R - y2));
    }
}
