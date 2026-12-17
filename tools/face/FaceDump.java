package pl.flatraster;
import java.nio.*; import java.nio.file.*;
/** The app's FacePicture on a real frame: det.rgba (320 x 240 rgba, the models' frame), key.bin (w x h argb from KeyDump), pts.txt (60 numbers,
 *  face points in picture pixels). The points go through units as the recorder sends them. Writes out.bin (the key with the face picture pasted) and
 *  prints the FACE packet's bytes. Usage: FaceDump det.rgba key.bin pts.txt w h out.bin */
public class FaceDump {
    public static void main(String[] a) throws Exception {
        int w = Integer.parseInt(a[3]), h = Integer.parseInt(a[4]);
        byte[] det = Files.readAllBytes(Paths.get(a[0]));
        ByteBuffer kb = ByteBuffer.wrap(Files.readAllBytes(Paths.get(a[1]))).order(ByteOrder.LITTLE_ENDIAN); int[] key = new int[w * h]; for (int i = 0; i < key.length; i++) key[i] = kb.getInt();
        String[] t = new String(Files.readAllBytes(Paths.get(a[2]))).trim().split("\\s+"); int[] u = new int[60];
        for (int i = 0; i < 60; i += 2) {               // as PuppetEncoder.put: fractions to units (x * 320, y * 320 * h / w)
            double fx = Double.parseDouble(t[i]) / w, fy = Double.parseDouble(t[i + 1]) / h;
            u[i] = (int) Math.rint(fx * PuppetDraw.UNITS); u[i + 1] = (int) Math.rint(fy * PuppetDraw.UNITS * h / w);
        }
        float[] face = PuppetDraw.unitsToPixels(u, 0, 30, true, w);
        long t0 = System.nanoTime(); byte[] f = FacePicture.make(det, 320, 240, face, w, h); long t1 = System.nanoTime();
        FacePicture.paste(key, w, h, face, f); long t2 = System.nanoTime();
        ByteBuffer ob = ByteBuffer.allocate(4 * w * h).order(ByteOrder.LITTLE_ENDIAN); for (int p : key) ob.putInt(p);
        Files.write(Paths.get(a[5]), ob.array());
        System.out.printf("%d %.1f %.1f%n", f.length, (t1 - t0) / 1e6, (t2 - t1) / 1e6);
    }
}
