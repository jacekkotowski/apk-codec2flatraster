package pl.flatraster;
import java.io.*; import java.nio.*; import java.nio.file.*;
/** The Puppet recorder on a real clip without MediaPipe (the face points come from tools/mesh), then the app's player on the file it wrote.
 *  Frames: 640 x 480 I420 clip (the filter, as the camera feeds it) and det.rgba (320 x 240 rgba per frame, what the models see); pts.txt: one line of
 *  60 numbers per frame, face points in 160 x 120 pixels. Every `step`-th frame is a picture, a key picture every `keyEvery` frames. Prints the bytes
 *  by kind and, for album on and off, the error in the mouth box and the head outline against the real frame; writes frames named in `dump`.
 *  Usage: AlbumSim clip.yuv det.rgba pts.txt w h step keyEvery outDir [frame ...] */
public class AlbumSim {
    public static void main(String[] a) throws Exception {
        FacePicture.CHANGE = Double.parseDouble(System.getProperty("chg", "" + FacePicture.CHANGE)); FaceAlbum.SEND = Double.parseDouble(System.getProperty("send", "" + FaceAlbum.SEND));
        String clip = a[0], detf = a[1], ptsf = a[2], out = a[7]; int w = Integer.parseInt(a[3]), h = Integer.parseInt(a[4]), step = Integer.parseInt(a[5]), keyEvery = Integer.parseInt(a[6]);
        java.util.List<String> P = Files.readAllLines(Paths.get(ptsf)); int n = P.size(), fs = 640 * 480 * 3 / 2, ds = 320 * 240 * 4;
        long flat = Flat.create(w, h, 8); byte[] i420 = new byte[w * h * 3 / 2]; int[] argb = new int[w * h]; byte[] f = new byte[fs], det = new byte[ds];
        ByteBuffer y = ByteBuffer.allocateDirect(640 * 480), u = ByteBuffer.allocateDirect(640 * 480 / 4), v = ByteBuffer.allocateDirect(640 * 480 / 4);
        ByteArrayOutputStream bo = new ByteArrayOutputStream(); FrvWriter wr = new FrvWriter(bo, FrvWriter.PUPPET, w, h, FrvReader.BITSTREAM, 9);
        Exact ex = new Exact(w, h); Points pts = new Points(PuppetDraw.SIZES); FaceAlbum.Sender album = new FaceAlbum.Sender();
        int keyB = 0, ptB = 0, faceB = 0, entB = 0, ents = 0, pics = 0;
        try (RandomAccessFile in = new RandomAccessFile(clip, "r"); RandomAccessFile dr = new RandomAccessFile(detf, "r")) {
            int start = Integer.getInteger("start", 0);
            for (int t = start; t < n; t += step) {
                in.seek((long) t * fs); in.readFully(f); dr.seek((long) t * ds); dr.readFully(det);
                y.clear(); u.clear(); v.clear(); y.put(f, 0, 640 * 480); u.put(f, 640 * 480, 640 * 480 / 4); v.put(f, 640 * 480 * 5 / 4, 640 * 480 / 4); y.rewind(); u.rewind(); v.rewind();
                Flat.process(flat, y, 640, u, v, 320, 1, 640, 480, 0, false, 2, 12, 1, 0, i420, argb);
                long ms = t * 1000L / 30; boolean key = (t - start) % keyEvery == 0;
                if (key) { Exact.Coded c = ex.encode(flat, true); wr.write(FrvWriter.KEY, ms, c.data, 0, c.data.length); keyB += c.data.length; pts.reset(); }
                String[] q = P.get(t).trim().split("\\s+"); int[] un = new int[64];
                for (int i = 0; i < 60; i += 2) { un[i] = (int) Math.rint(Double.parseDouble(q[i]) / 160 * PuppetDraw.UNITS); un[i + 1] = (int) Math.rint(Double.parseDouble(q[i + 1]) / 120 * PuppetDraw.UNITS * h / w); }
                un[60] = un[61] = un[62] = un[63] = PuppetDraw.CAM_ZERO;
                byte[] b = pts.encode(new int[]{1, 0, 1}, un); wr.write(FrvWriter.POINTS, ms, b, 0, b.length); ptB += b.length; pics++;
                float[] fp = PuppetDraw.unitsToPixels(un, 0, PuppetDraw.FACE, true, w);
                byte[] fc = key ? album.key(det, 320, 240, fp, w, h) : album.picture(det, 320, 240, fp, w, h, ms);
                if (fc != null) { wr.write(FrvWriter.FACE, ms, fc, 0, fc.length); if (key) faceB += fc.length; else { entB += fc.length; ents++; System.out.println("entry at frame " + t + ", " + fc.length + " B"); } }
            }
        }
        wr.close(); byte[] file = bo.toByteArray(); Files.write(Paths.get(out, "sim.frv"), file);
        System.out.printf("%d pictures (%.1f s at %d a second), keys %d B, points %d B, key faces %d B, album %d entries %d B (%.0f B each), file %d B%n",
                pics, pics * step / 30.0, 30 / step, keyB, ptB, faceB, ents, entB, ents > 0 ? entB / (double) ents : 0, file.length);
        PuppetDraw.lines = 0; PuppetDraw.lipGain = 1f;
        java.util.Set<Integer> dump = new java.util.HashSet<>(); for (int i = 8; i < a.length; i++) dump.add(Integer.parseInt(a[i]));
        for (int on = 0; on < 2; on++) {
            PuppetPlayback.useAlbum = on == 1; PuppetPlayback pb = new PuppetPlayback(new FrvReader(file));
            for (int t = Integer.getInteger("start", 0); t < n; t += step) {
                int[] fr = pb.frameAt(t * 1000L / 30);
                ByteBuffer ob = ByteBuffer.allocate(4 * w * h).order(ByteOrder.LITTLE_ENDIAN); for (int p : fr) ob.putInt(p);
                if (dump.contains(t) || dump.isEmpty()) Files.write(Paths.get(out, (on == 1 ? "on_" : "off_") + t + ".bin"), ob.array());
            }
            pb.close();
        }
        ex.close(); pts.close(); Flat.destroy(flat);
    }
}
