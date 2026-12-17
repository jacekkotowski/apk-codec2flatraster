package pl.flatraster;
import java.io.*; import java.nio.*; import java.nio.file.*;
/** key.bin: 160x120 argb ints (little endian); pts.txt: first line the key's 60 numbers, then one line per target. Writes warp_i.bin. Prints ms per warp. */
public class WarpCmp {
    public static void main(String[] a) throws Exception {
        int w = 160, h = 120; ByteBuffer bb = ByteBuffer.wrap(Files.readAllBytes(Paths.get("key.bin"))).order(ByteOrder.LITTLE_ENDIAN);
        int[] key = new int[w * h]; for (int i = 0; i < key.length; i++) key[i] = bb.getInt();
        java.util.List<String> L = Files.readAllLines(Paths.get("pts.txt")); float[] ref = parse(L.get(0));
        long t0 = System.nanoTime(); int runs = 0;
        for (int k = 1; k < L.size(); k++) {
            float[] cur = parse(L.get(k)); int[] o = null;
            for (int r = 0; r < 20; r++) { o = PuppetDraw.warp(key, w, h, ref, null, cur, null); runs++; }
            ByteBuffer ob = ByteBuffer.allocate(4 * w * h).order(ByteOrder.LITTLE_ENDIAN); for (int v : o) ob.putInt(v);
            Files.write(Paths.get(a[0] + "/warp_" + k + ".bin"), ob.array());
        }
        System.out.printf("%.2f ms per warp%n", (System.nanoTime() - t0) / 1e6 / runs);
    }
    static float[] parse(String s) { String[] p = s.trim().split(" "); float[] f = new float[p.length]; for (int i = 0; i < p.length; i++) f[i] = Float.parseFloat(p[i]); return f; }
}
