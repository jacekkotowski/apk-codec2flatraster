package pl.flatraster;

import java.io.*;
import java.util.*;

/** The mouth between pictures (0.42, MouthTrack) on real face points: every frame of a talking-head clip at 30 a second, pictures every
 *  `step` frames, mouth samples on the frames between (as the recorder would take them, at most one per 30 ms). The lip opening shown by the player
 *  with straight lines only and with the mouth track, against the real one, and the bytes the track costs.
 *  java -cp OUT pl.flatraster.MouthSim points.txt FPS STEP   (one line per frame: 60 numbers in pixels, or nan) */
public class MouthSim {
    public static void main(String[] a) throws Exception {
        List<float[]> fr = new ArrayList<>();
        for (String l : java.nio.file.Files.readAllLines(new File(a[0]).toPath())) {
            if (l.trim().equals("nan")) { fr.add(null); continue; }
            String[] p = l.trim().split(" "); float[] f = new float[60];
            for (int i = 0; i < 60; i++) f[i] = Float.parseFloat(p[i]);
            fr.add(f);
        }
        double fps = Double.parseDouble(a[1]); int step = Integer.parseInt(a[2]);
        int n = fr.size(); long[] t = new long[n]; float[] r = new float[n]; float ed = 0; int edn = 0;
        for (int i = 0; i < n; i++) { t[i] = Math.round(i * 1000 / fps); r[i] = MouthTrack.ratio(fr.get(i)); float[] d = MouthTrack.down(fr.get(i)); if (d != null) { ed += d[2]; edn++; } }
        ed /= Math.max(1, edn);
        double eLin = 0, eTrk = 0, mLin = 0, mTrk = 0; int cnt = 0, shut = 0, missLin = 0, missTrk = 0, sent = 0, packets = 0;
        for (int p0 = 0; p0 + step < n; p0 += step) {
            int p1 = p0 + step;
            if (Float.isNaN(r[p0]) || Float.isNaN(r[p1])) continue;
            long[] ts = new long[step]; float[] rs = new float[step]; int k = 0; long lastS = -1000;
            for (int i = p0 + 1; i < p1; i++) if (t[i] - lastS >= 30) { ts[k] = t[i]; rs[k++] = r[i]; lastS = t[i]; }
            byte[] m = MouthTrack.encode(t[p0], r[p0], t[p1], r[p1], ts, rs, k);
            MouthTrack.Samples s = MouthTrack.decode(m, t[p1]);
            if (m != null) { sent += m.length / 2; packets++; }
            for (int i = p0 + 1; i < p1; i++) {
                if (Float.isNaN(r[i])) continue;
                float lin = MouthTrack.at(t[i], t[p0], r[p0], t[p1], r[p1], null), trk = MouthTrack.at(t[i], t[p0], r[p0], t[p1], r[p1], s);
                double el = Math.abs(lin - r[i]), et = Math.abs(trk - r[i]);
                eLin += el; eTrk += et; mLin = Math.max(mLin, el); mTrk = Math.max(mTrk, et); cnt++;
                if (r[i] < 0.04f) { shut++; if (lin > 0.08f) missLin++; if (trk > 0.08f) missTrk++; }
            }
        }
        double sec = n / fps, bytes = sent * 2 + packets * 6.0;   // 6: a short packet's header and check sum
        System.out.printf(Locale.ROOT, "%d frames at %.0f a second, pictures every %d frames (%.1f a second), eye distance %.1f px%n", n, fps, step, fps / step, ed);
        System.out.printf(Locale.ROOT, "between pictures: lip opening error (eye distances) straight lines %.4f mean, %.3f worst; mouth track %.4f mean, %.3f worst (in pixels: %.2f / %.2f mean)%n", eLin / cnt, mLin, eTrk / cnt, mTrk, eLin / cnt * ed, eTrk / cnt * ed);
        System.out.printf(Locale.ROOT, "shut lips between pictures (opening < 0.04): %d frames; shown open (> 0.08) by straight lines %d, by the mouth track %d%n", shut, missLin, missTrk);
        System.out.printf(Locale.ROOT, "mouth track: %d samples sent in %d packets, %.0f bytes a second (%.2f kbit/s)%n", sent, packets, bytes / sec, bytes * 8 / sec / 1000);
    }
}
