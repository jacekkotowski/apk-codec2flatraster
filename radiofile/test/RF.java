package pl.radiofile;

import java.io.*;
import java.nio.*;
import java.nio.file.*;

/** tx MODE FILE OUT.raw EXTRA_PCT | rx IN.raw OUT_FILE | len: file to sound, sound to file, and the estimate against the real length. */
public class RF {
    static void write(OutputStream o, short[] s, int n) throws IOException { byte[] b = new byte[n * 2]; ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(s, 0, n); o.write(b); }
    public static void main(String[] a) throws Exception {
        int[] rc = {0}; Exception[] ex = {null};
        Thread t = RadioFile.thread(() -> { try { rc[0] = run(a); } catch (Exception e) { ex[0] = e; } }, "rf"); t.start(); t.join(); if (ex[0] != null) throw ex[0]; System.exit(rc[0]);
    }
    static int run(String[] a) throws Exception {
        if (a[0].equals("tx")) {
            byte[] f = Files.readAllBytes(Paths.get(a[2])); long[] n = {0};
            try (RadioFile.Sender s = new RadioFile.Sender(Integer.parseInt(a[1]), new File(a[2]).getName(), f, Integer.parseInt(a[4])); OutputStream o = new BufferedOutputStream(new FileOutputStream(a[3]))) {
                s.run((b, c) -> { write(o, b, c); n[0] += c; }, () -> false, false);
                System.out.printf("tx %d bytes, %d frames of which %d needed, %.1f s, said %.1f s%n", f.length, s.frames, s.needed, n[0] / 8000.0, s.seconds);
                return Math.abs(n[0] / 8000.0 - s.seconds) < 0.2 ? 0 : 1;
            }
        }
        byte[] b = Files.readAllBytes(Paths.get(a[1])); short[] in = new short[b.length / 2]; ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(in); int at = -1, files = 0; long t0 = System.nanoTime();
        try (RadioFile.Receiver r = new RadioFile.Receiver()) {
            short[] c = new short[1000]; for (int p = 0; p < in.length; p += 777) { int n = Math.min(777, in.length - p); System.arraycopy(in, p, c, 0, n); if (r.feed(c, n)) { files++; if (at < 0) at = p; Files.write(Paths.get(a[2]), r.file); } }
            System.out.printf("rx %s, speed %d, %d good frames, %d of %d, %d files, whole after %d s, %.0f dB, %.1f%% of real time%n", files > 0 ? "WHOLE " + r.name : "NOT WHOLE", r.mode, r.framesOk, r.got, r.needed, files, at / 8000, r.snr, (System.nanoTime() - t0) / 1e7 / (in.length / 8000.0));
        }
        return files > 0 ? 0 : 2;
    }
}
