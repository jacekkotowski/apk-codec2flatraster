package pl.flatraster;
import java.io.*; import java.nio.*; import java.nio.file.*;
/** In the work folder: key.bin (160x120 argb, little endian), mask.bin (the key's mask, bytes), pts.txt (first line the key's 76 numbers: 30 face
 *  points then 8 body points, then one line per target). Writes room.bin, one/warp_k.bin (0.36: one layer) and two/warp_k.bin (0.37: two layers). */
public class LayerCmp {
    public static void main(String[] a) throws Exception {
        int w = 160, h = 120; int[] key = ints(Files.readAllBytes(Paths.get("key.bin"))); byte[] mask = Files.readAllBytes(Paths.get("mask.bin"));
        byte[] coded = PuppetDraw.encodeMask(mask, w, h); byte[] back = PuppetDraw.decodeMask(coded, w, h);
        System.out.println("mask " + coded.length + " bytes, decodes exactly: " + java.util.Arrays.equals(back, mask));
        int[] room = PuppetDraw.fillBackground(key, mask, w, h, PuppetDraw.keyBlock(w)); write("room.bin", room);
        java.util.List<String> L = Files.readAllLines(Paths.get("pts.txt")); float[][] ref = parse(L.get(0));
        new File("one").mkdirs(); new File("two").mkdirs();
        for (int k = 1; k < L.size(); k++) {
            float[][] cur = parse(L.get(k));
            write("one/warp_" + k + ".bin", PuppetDraw.warp(key, w, h, ref[0], ref[1], cur[0], cur[1]));
            write("two/warp_" + k + ".bin", PuppetDraw.warpLayered(key, mask, room, w, h, ref[0], ref[1], cur[0], cur[1]));
        }
    }
    static int[] ints(byte[] b) { ByteBuffer bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); int[] o = new int[b.length / 4]; for (int i = 0; i < o.length; i++) o[i] = bb.getInt(); return o; }
    static void write(String p, int[] v) throws IOException { ByteBuffer ob = ByteBuffer.allocate(4 * v.length).order(ByteOrder.LITTLE_ENDIAN); for (int x : v) ob.putInt(x); Files.write(Paths.get(p), ob.array()); }
    static float[][] parse(String s) { String[] p = s.trim().split(" "); float[] f = new float[60], b = new float[16]; for (int i = 0; i < 60; i++) f[i] = Float.parseFloat(p[i]); for (int i = 0; i < 16; i++) b[i] = Float.parseFloat(p[60 + i]); return new float[][]{f, b}; }
}
