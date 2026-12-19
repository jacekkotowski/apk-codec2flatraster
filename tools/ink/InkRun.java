package pl.flatraster;
import java.io.*; import java.nio.file.*;
/** The app's ink lines (Ink, jni/ink.h) over a clip's key frames: argument 1 a folder with n.txt (count, frame width, height, picture width,
 *  height), rgba_<i>.bin, mask_<i>.bin (picture size, 1 = person), cam.txt (one line a key after the first: dx dy turn zoom, measured at the
 *  line map's width). Prints each packet's size and kind, writes map_<i>.bin (what the player draws). */
public class InkRun {
    public static void main(String[] a) throws Exception {
        String d = a[0]; String[] p = new String(Files.readAllBytes(Paths.get(d, "n.txt"))).trim().split(" ");
        int n = Integer.parseInt(p[0]), ow = Integer.parseInt(p[1]), oh = Integer.parseInt(p[2]), w = Integer.parseInt(p[3]), h = Integer.parseInt(p[4]);
        int pw = w, ph = h;                                                    // optional: arguments 2 and 3 a larger picture (the mask is enlarged), 4 and 5 the byte cap and map long side, 6 "person" (Sketch: the person's own lines)
        if (a.length >= 3) { w = Integer.parseInt(a[1]); h = Integer.parseInt(a[2]); }
        if (a.length >= 5) { Ink.maxBytes = Integer.parseInt(a[3]); Ink.mapLong = Integer.parseInt(a[4]); }
        java.util.List<String> cams = Files.readAllLines(Paths.get(d, "cam.txt"));
        Ink e = new Ink(w, h); e.person = a.length >= 6 && a[5].equals("person"); Ink.Reader r = new Ink.Reader(w, h);
        for (int i = 0; i < n; i++) {
            float[] cam = null;
            if (i > 0) { String[] c = cams.get(i - 1).trim().split(" "); cam = new float[]{Float.parseFloat(c[0]), Float.parseFloat(c[1]), Float.parseFloat(c[2]), Float.parseFloat(c[3])}; }
            long t0 = System.nanoTime();
            byte[] mk = Files.readAllBytes(Paths.get(d, "mask_" + i + ".bin"));
            if (w != pw) { byte[] big = new byte[w * h]; for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) big[y * w + x] = mk[(y * ph / h) * pw + x * pw / w]; mk = big; }
            byte[] pk = e.encode(Files.readAllBytes(Paths.get(d, "rgba_" + i + ".bin")), ow, oh, mk, cam, pw);
            long t1 = System.nanoTime();
            r.key(); byte[] m = r.decode(pk);
            int lp = 0; if (m != null) for (byte b : m) if (b != 0) lp++;
            System.out.println((pk == null ? -1 : pk.length) + " " + (pk == null ? "none" : pk[0] == 1 ? "change" : "fresh") + " " + String.format(java.util.Locale.ROOT, "%.1f", (t1 - t0) / 1e6) + " " + lp * e.s * e.s);
            Files.write(Paths.get(d, "map_" + i + ".bin"), m == null ? new byte[0] : m);
        }
        r.close();
    }
}
