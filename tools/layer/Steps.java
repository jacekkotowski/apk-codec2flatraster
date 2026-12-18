package pl.flatraster;
import java.io.*; import java.nio.file.*;
/** Steps 3 and 4 of 0.37's analysis on the talking-head clip (work folder of tools/layer/run.sh): the points of every n-th frame (argument 1) are
 *  quantized as the point coder sends them (width / 320), then (a) taken as they are or calmed (PuppetDraw.calm), (b) with the lip gain 1, 1.3,
 *  1.6, 2.4. Writes s_<variant>/warp_<k>.bin (two layers, from the key of run.sh) for measure_steps.py, and prints zig-zag and fold-over counts.
 *  allpts.txt: one line per frame, 76 numbers (30 face points, 8 body points) or "nan". */
public class Steps {
    public static void main(String[] a) throws Exception {
        int w = 160, h = 120, n = Integer.parseInt(a[0]), key = Integer.parseInt(new String(Files.readAllBytes(Paths.get("key.txt"))).trim());
        int[] kp = LayerCmp.ints(Files.readAllBytes(Paths.get("key.bin"))), room = LayerCmp.ints(Files.readAllBytes(Paths.get("room.bin"))); byte[] mask = Files.readAllBytes(Paths.get("mask.bin"));
        java.util.List<String> L = Files.readAllLines(Paths.get("allpts.txt"));
        float[][] ref = q(LayerCmp.parse(L.get(key)), w);
        java.util.List<Integer> T = new java.util.ArrayList<>(); java.util.List<float[][]> P = new java.util.ArrayList<>();
        for (int t = 30; t < L.size(); t += n) { if (L.get(t).startsWith("nan")) continue; T.add(t); P.add(q(LayerCmp.parse(L.get(t)), w)); }
        PrintWriter tl = new PrintWriter("steps_T.txt"); for (int t : T) tl.println(t); tl.close();
        String[] vars = {"raw", "calm", "g1.3", "g1.6", "g2.4", "safe1.6", "safe2.4", "calm_safe1.6", "calm_safe1.3"};
        for (String v : vars) {
            new File("s_" + v).mkdirs(); double zig = 0; int zc = 0, folds = 0;
            float gain = v.startsWith("g") || v.contains("_g") ? Float.parseFloat(v.substring(v.indexOf('g') + 1)) : 1f; boolean calm = v.startsWith("calm");
            float[][] faces = new float[P.size()][];
            for (int k = 0; k < P.size(); k++) faces[k] = calm && k > 0 && k + 1 < P.size() ? PuppetDraw.calm(P.get(k - 1)[0], P.get(k)[0], P.get(k + 1)[0], w, PuppetDraw.CALM_FACE) : P.get(k)[0];
            for (int k = 0; k < P.size(); k++) {
                float[] body = calm && k > 0 && k + 1 < P.size() ? PuppetDraw.calm(P.get(k - 1)[1], P.get(k)[1], P.get(k + 1)[1], w, null) : P.get(k)[1];
                float[] f = v.contains("safe") ? PuppetDraw.lipsStrongerSafe(ref[0], faces[k], Float.parseFloat(v.substring(v.indexOf("safe") + 4))) : PuppetDraw.lipsStronger(ref[0], faces[k], gain);
                if (k > 0 && k + 1 < P.size()) for (int i = 0; i < 60; i++) { zig += Math.abs(faces[k][i] - (faces[k - 1][i] + faces[k + 1][i]) / 2); zc++; }
                folds += PuppetDraw.folds(ref[0], f);
                LayerCmp.write("s_" + v + "/warp_" + (k + 1) + ".bin", PuppetDraw.warpLayered(kp, mask, room, w, h, ref[0], ref[1], f, body));
            }
            System.out.printf("%-10s zig-zag %.3f px, folded face triangles %d in %d pictures%n", v, zig / zc, folds, P.size());
        }
    }
    /** As the point coder sends them: steps of width / 320. */
    static float[][] q(float[][] p, int w) { for (float[] a : p) for (int i = 0; i < a.length; i++) a[i] = Math.round(a[i] * PuppetDraw.UNITS / w) * (w / (float) PuppetDraw.UNITS); return p; }
}
