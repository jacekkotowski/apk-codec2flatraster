package pl.flatraster;
import java.io.*; import java.nio.*; import java.nio.file.*;
/** The app's real filter on the first frames of a 640 x 480 I420 clip, as the camera would feed it: writes the posterized picture of frame `key`
 *  (w x h argb, little endian) and prints the bytes of that picture as a plain Exact key. Usage: KeyDump clip.yuv key w h colours out.bin */
public class KeyDump {
    public static void main(String[] a) throws Exception {
        int key = Integer.parseInt(a[1]), w = Integer.parseInt(a[2]), h = Integer.parseInt(a[3]), k = Integer.parseInt(a[4]), fs = 640 * 480 * 3 / 2;
        long flat = Flat.create(w, h, k); byte[] i420 = new byte[w * h * 3 / 2]; int[] argb = new int[w * h]; byte[] f = new byte[fs];
        ByteBuffer y = ByteBuffer.allocateDirect(640 * 480), u = ByteBuffer.allocateDirect(640 * 480 / 4), v = ByteBuffer.allocateDirect(640 * 480 / 4);
        try (RandomAccessFile in = new RandomAccessFile(a[0], "r")) {
            for (int t = Math.max(0, key - 30); t <= key; t++) {
                in.seek((long) t * fs); in.readFully(f);
                y.clear(); u.clear(); v.clear(); y.put(f, 0, 640 * 480); u.put(f, 640 * 480, 640 * 480 / 4); v.put(f, 640 * 480 * 5 / 4, 640 * 480 / 4); y.rewind(); u.rewind(); v.rewind();
                Flat.process(flat, y, 640, u, v, 320, 1, 640, 480, 0, false, 2, 12, 1, 0, i420, argb);    // the app's defaults: smooth 2, hold 12, clean 1
            }
        }
        Exact ex = new Exact(w, h); Exact.Coded c = ex.encode(flat, true);
        ByteBuffer ob = ByteBuffer.allocate(4 * w * h).order(ByteOrder.LITTLE_ENDIAN); for (int p : argb) ob.putInt(p);
        Files.write(Paths.get(a[5]), ob.array());
        System.out.println(c.data.length);
        ex.close(); Flat.destroy(flat);
    }
}
