package pl.flatraster;
import java.io.*; import java.nio.*; import java.nio.file.*; import java.util.*;
/** A clip through the app's filter, PuppetEncoder, file writer, reader and Sketch player (PLAN.md "Rich Sketch and light nets").
 *  Usage: RunClip clip.yuv workdir out.frv rich|plain [frames.rgb every]   -Dset=key=value,... changes FaceLines, Ink and EdgeColours numbers.
 *  Prints the bytes of each packet kind as kbit/s; frames.rgb: a picture for every `every`th clip frame, raw RGB at the player's size. */
public class RunClip {
    public static void main(String[] a) throws Exception {
        int w = Integer.getInteger("w", 480), h = Integer.getInteger("h", 360), W = 640, H = 480, fb = W * H * 3 / 2; Landmarks.clip = a[0]; Landmarks.dir = a[1];
        try { PuppetEncoder.class.getDeclaredField("holdPictures").setInt(null, Integer.getInteger("hold", 2)); } catch (NoSuchFieldException old) { }   // 0.56: a full picture takes two pictures, as on the phone
        boolean rich = a[3].equals("rich"); int one = (int) (Files.size(Paths.get(a[0])) / fb), n = one * Integer.getInteger("loops", 1);   // -Dloops=3: the clip over and over (the rate limit)
        try { PuppetEncoder.class.getDeclaredField("richDetail").setBoolean(null, rich); FrvWriter.class.getDeclaredField("puppetVersion").setInt(null, rich ? 9 : 8); } catch (NoSuchFieldException old) { if (rich) throw old; }   // 0.50 has neither
        for (String s : System.getProperty("set", "").split(",")) if (s.contains("=")) { String[] k = s.split("="); String[] c = k[0].split("\\."); java.lang.reflect.Field q = Class.forName("pl.flatraster." + c[0]).getDeclaredField(c[1]); if (q.getType() == float.class) q.setFloat(null, Float.parseFloat(k[1])); else if (q.getType() == boolean.class) q.setBoolean(null, k[1].equals("true")); else q.setInt(null, Integer.parseInt(k[1])); }
        long fl = Flat.create(w, h, 8); Flat.setRound(fl, 1); Flat.setTrack(fl, 0, 2); byte[] i420 = new byte[w * h * 3 / 2]; int[] argb = new int[w * h];
        long[] by = new long[16]; int[] cnt = new int[16]; File out = new File(a[2]); long total; String note; StringBuilder log = new StringBuilder();
        try (RandomAccessFile rf = new RandomAccessFile(a[0], "r")) {
            FrvWriter wr = new FrvWriter(out, FrvWriter.PUPPET, w, h, FrvReader.BITSTREAM, 9);
            PuppetEncoder en = new PuppetEncoder(null, fl, w, h, 10, (t, ms, d) -> { long b0 = wr.bytes; wr.write(t, ms, d, 0, d.length); by[t] += wr.bytes - b0; cnt[t]++; if (t != 5 && t != 8) log.append(ms + ":" + t + "=" + d.length + " "); });
            byte[] fr = new byte[fb]; ByteBuffer y = ByteBuffer.allocateDirect(W * H), u = ByteBuffer.allocateDirect(W * H / 4), v = ByteBuffer.allocateDirect(W * H / 4);
            long enc = 0; int pics = 0, lost = Integer.getInteger("lost", 0), keys = 0, gone = 0;
            for (int i = 0; i < n; i++) {
                if (i % one == 0) rf.seek(0); rf.readFully(fr); y.clear(); y.put(fr, 0, W * H).flip(); u.clear(); u.put(fr, W * H, W * H / 4).flip(); v.clear(); v.put(fr, W * H * 5 / 4, W * H / 4).flip();
                long t = i * 1000L / 30; android.media.Image im = new android.media.Image(i % one);
                if (i % 5 != 0) { en.mouthFrame(im, 0, false, t, false); Thread.sleep(1); Flat.gather(fl, y, W, u, v, W / 2, 1, W, H, 0, false); continue; }
                if (lost > 0 && cnt[2] > keys) { if (++gone >= lost) { keys = cnt[2]; gone = 0; } continue; }   // up to 0.55 the phone took no pictures while it made a full one: -Dlost=2
                Flat.process(fl, y, W, u, v, W / 2, 1, W, H, 0, false, 2, 12, 1, 0, i420, argb);
                long t0 = System.nanoTime(); en.cameraFrame(im, 0, false, t); en.encode(i420, t); enc += System.nanoTime() - t0; pics++;
            }
            note = en.describe(); en.close(); wr.close(); total = wr.bytes; System.out.printf(Locale.ROOT, "encode %.1f ms a picture%n", enc / 1e6 / pics);
        }
        double sec = n / 30.0; String[] nm = {"", "", "key", "", "voice", "points", "face", "mask", "mouth", "ink", "edge", "strip", "fine", "", "", ""};
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "%s %s total %.2f kbit/s with voice:", new File(a[1]).getName(), a[3], total * 8 / sec / 1000 + 1.10));
        for (int i = 0; i < 16; i++) if (by[i] > 0) sb.append(String.format(Locale.ROOT, " %s %.2f (%d)", nm[i], by[i] * 8 / sec / 1000, cnt[i]));
        System.out.println(sb); if (Boolean.getBoolean("v")) { System.out.println(note); System.out.println(log); }
        if (a.length > 5) {
            PuppetPlayback.sketch = true; PuppetPlayback pb = new PuppetPlayback(new FrvReader(out)); int ev = Integer.parseInt(a[5]); long dt = 0, mx = 0; int k = 0; byte[] rgb = null;
            try (OutputStream o = new BufferedOutputStream(new FileOutputStream(a[4]), 1 << 20)) {
                for (int i = 0; i < n; i += ev) { long t0 = System.nanoTime(); int[] f = pb.frameAt(i * 1000L / 30); long d = System.nanoTime() - t0; dt += d; mx = Math.max(mx, d); k++;
                    if (rgb == null) rgb = new byte[f.length * 3]; for (int j = 0; j < f.length; j++) { rgb[3 * j] = (byte) (f[j] >> 16); rgb[3 * j + 1] = (byte) (f[j] >> 8); rgb[3 * j + 2] = (byte) f[j]; } o.write(rgb); }
            }
            System.out.printf(Locale.ROOT, "%d frames %dx%d, %.1f ms a frame, longest %.0f%n", k, pb.outW, pb.outH, dt / 1e6 / k, mx / 1e6);
        }
        Flat.destroy(fl);
    }
}
