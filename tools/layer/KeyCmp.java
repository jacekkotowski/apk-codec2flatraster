package pl.flatraster;
import java.io.*; import java.nio.*; import java.nio.file.*;
/** In the work folder: keys/key_<f>.bin and keys/mask_<f>.bin for every frame f used as a key picture, and a points file (argument 1) with one line
 *  per target: the key's frame number, the key's 76 numbers (30 face points, 8 body points), the target's 76. Writes <argument 2>/warp_<k>.bin
 *  (two layers, as the 0.37 player). */
public class KeyCmp {
    public static void main(String[] a) throws Exception {
        int w = 160, h = 120; new File(a[1]).mkdirs();
        java.util.List<String> L = Files.readAllLines(Paths.get(a[0]));
        for (int k = 0; k < L.size(); k++) {
            String[] p = L.get(k).trim().split(" "); int f = Integer.parseInt(p[0]);
            int[] key = LayerCmp.ints(Files.readAllBytes(Paths.get("keys/key_" + f + ".bin"))); byte[] mask = Files.readAllBytes(Paths.get("keys/mask_" + f + ".bin"));
            int[] room = PuppetDraw.fillBackground(key, mask, w, h, PuppetDraw.keyBlock(w));
            float[][] r = pts(p, 1), c = pts(p, 77);
            LayerCmp.write(a[1] + "/warp_" + (k + 1) + ".bin", PuppetDraw.warpLayered(key, mask, room, w, h, r[0], r[1], c[0], c[1]));
        }
    }
    static float[][] pts(String[] p, int o) { float[] f = new float[60], b = new float[16]; for (int i = 0; i < 60; i++) f[i] = Float.parseFloat(p[o + i]); for (int i = 0; i < 16; i++) b[i] = Float.parseFloat(p[o + 60 + i]); return new float[][]{f, b}; }
}
