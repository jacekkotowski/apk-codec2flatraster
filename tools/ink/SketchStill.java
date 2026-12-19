package pl.flatraster;
import java.nio.file.*;
/** One Sketch frame from a prepared key (tools/ink run folder): rgba_<k>.bin (picture w x h), mask_<k>.bin, map_<k>.bin (InkRun's line map,
 *  person lines included), face_<k>.txt (the 30 face points in picture pixels, x y). Writes a PPM. Usage: dir k w h out.ppm */
public class SketchStill {
    public static void main(String[] a) throws Exception {
        String d = a[0]; int k = Integer.parseInt(a[1]), w = Integer.parseInt(a[2]), h = Integer.parseInt(a[3]);
        byte[] rgba = Files.readAllBytes(Paths.get(d, "rgba_" + k + ".bin")), mask = Files.readAllBytes(Paths.get(d, "mask_" + k + ".bin")), map = Files.readAllBytes(Paths.get(d, "map_" + k + ".bin"));
        if (mask.length != w * h) { int pw = (int) Math.round(Math.sqrt(mask.length * (double) w / h)), ph = mask.length / pw; byte[] big = new byte[w * h];   // a smaller mask, enlarged
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) big[y * w + x] = mask[(y * ph / h) * pw + x * pw / w]; mask = big; }
        int[] px = new int[w * h]; for (int i = 0; i < px.length; i++) px[i] = 0xff000000 | (rgba[4 * i] & 255) << 16 | (rgba[4 * i + 1] & 255) << 8 | (rgba[4 * i + 2] & 255);
        float[] face = null; Path fp = Paths.get(d, "face_" + k + ".txt");
        if (Files.exists(fp)) { String[] t = new String(Files.readAllBytes(fp)).trim().split("\\s+"); face = new float[t.length]; for (int i = 0; i < t.length; i++) face[i] = Float.parseFloat(t[i]); }
        int mw = (int) Math.round(Math.sqrt(map.length * (double) w / h)), s = w / mw;
        Sketch.Key key = Sketch.key(px, mask, w, h, face, map, mw, s);
        int[] o = Sketch.frame(key, face, null, w, h); int W = Sketch.outW(w, h), H = Sketch.outH(w, h);
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream(); b.write(("P6\n" + W + " " + H + "\n255\n").getBytes());
        for (int v : o) { b.write(v >> 16 & 255); b.write(v >> 8 & 255); b.write(v & 255); }
        Files.write(Paths.get(a[4]), b.toByteArray());
    }
}
