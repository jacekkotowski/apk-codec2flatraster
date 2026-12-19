package pl.flatraster;

import java.io.*;

/** A Puppet recording drawn as the player draws it in Sketch (0.46; PLAN.md "Sketch"): PuppetPlayback with Sketch on, a frame every 1/fps s,
 *  written as PPM for ffmpeg. Usage: SketchRun rec.frv outdir fps. The frames show a person: never committed. */
public class SketchRun {
    public static void main(String[] a) throws Exception {
        FrvReader r = new FrvReader(new File(a[0]));
        File out = new File(a[1]); out.mkdirs();
        int fps = Integer.parseInt(a[2]), n = 0;
        PuppetPlayback.sketch = true; Sketch.plain = Integer.getInteger("plain", 0);
        PuppetPlayback pb = new PuppetPlayback(r);
        long tf = 0;
        for (long ms = 0; ms <= r.durationMs(); ms += 1000 / fps) {
            long t1 = System.nanoTime(); int[] f = pb.frameAt(ms); tf += System.nanoTime() - t1;
            if (f == null) continue;
            try (OutputStream o = new BufferedOutputStream(new FileOutputStream(new File(out, String.format("f%05d.ppm", n++))))) {
                o.write(("P6\n" + pb.outW + " " + pb.outH + "\n255\n").getBytes());
                for (int v : f) { o.write(v >> 16 & 255); o.write(v >> 8 & 255); o.write(v & 255); }
            }
        }
        System.out.printf("%d frames, %d x %d, %.1f ms to draw a frame (on this computer)%n", n, pb.outW, pb.outH, tf / 1e6 / Math.max(1, n));
    }
}
