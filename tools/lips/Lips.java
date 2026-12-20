package pl.flatraster;

import java.io.*;
import java.util.*;
import pl.dyktafon.VoiceBridge;

/** Sound and mouth of a Puppet recording, for timing the lips against the voice (PLAN.md, lips step 1).
 *  java -Djava.library.path=OUT -cp OUT pl.flatraster.Lips in.frv out.raw out.csv
 *  out.raw: the voice, 16 kHz 16-bit mono, on the recording's time line (sample 0 = time 0).
 *  out.csv: one line per picture as recorded (no calming): time, inner lip gap, outer lip gap, mouth width, eye distance, in pixels, and k=1 on a key's first picture. */
public class Lips {
    public static void main(String[] a) throws Exception {
        FrvReader r = new FrvReader(new File(a[0]));
        int w = r.width, ka = 0, pa = 0, au = 0;
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(a[1])); VoiceBridge.Decoder d = new VoiceBridge.Decoder()) {
            for (AudioPlan.Item it : AudioPlan.of(r.packets)) {
                for (long s = 0; s < it.silence; s++) { o.write(0); o.write(0); }
                int m = Math.min(it.samples, d.block(it.block, it.block.length));
                for (int k = 0; k < m; k++) { o.write(d.pcm[k]); o.write(d.pcm[k] >> 8); }
                au++;
            }
        }
        List<FrvReader.Packet> list = new ArrayList<>(r.packets);
        list.sort((x, y) -> Long.compare(x.timeMs, y.timeMs));
        Points pd = new Points(PuppetDraw.SIZES, r.version >= FrvWriter.VERSION_COARSE);
        try (PrintWriter out = new PrintWriter(a[2])) {
            out.println("t,gap_in,gap_out,width,eyes,key");
            boolean first = false;
            for (FrvReader.Packet p : list) {
                if (p.type == FrvWriter.KEY) { pd.reset(); first = true; ka++; continue; }
                if (p.type != FrvWriter.POINTS) continue;
                int[] present = new int[PuppetDraw.SIZES.length], units = new int[pd.points * 2];
                if (!pd.decode(p.data, present, units)) continue;
                float[] f = PuppetDraw.unitsToPixels(units, 0, PuppetDraw.SIZES[0], present[0] != 0, w);
                pa++;
                if (f == null) { out.println(p.timeMs + ",,,,," + (first ? 1 : 0)); first = false; continue; }
                double gi = Math.hypot(f[30] - f[28], f[31] - f[29]), go = Math.hypot(f[34] - f[32], f[35] - f[33]);
                double mw = Math.hypot(f[26] - f[24], f[27] - f[25]), ey = Math.hypot((f[4] + f[6] - f[0] - f[2]) / 2, (f[5] + f[7] - f[1] - f[3]) / 2);
                out.printf(Locale.ROOT, "%d,%.2f,%.2f,%.2f,%.2f,%d%n", p.timeMs, gi, go, mw, ey, first ? 1 : 0);
                first = false;
            }
        } finally { pd.close(); }
        long[] by = new long[16]; int[] cn = new int[16]; int samples = 0;
        for (FrvReader.Packet p : r.packets) { if (p.type < 16) { by[p.type] += p.data.length; cn[p.type]++; } if (p.type == FrvWriter.MOUTH) samples += p.data.length / 2; }
        String[] nm = {"", "config", "key", "delta", "audio", "points", "face", "mask", "mouth", "ink"};
        StringBuilder sb = new StringBuilder("packets:");
        for (int t = 1; t < nm.length; t++) if (cn[t] > 0) sb.append(String.format(Locale.ROOT, " %s %d (%d B, %.0f bit/s)", nm[t], cn[t], by[t], by[t] * 8000.0 / Math.max(1, r.durationMs())));
        System.out.println(sb + "; mouth samples " + samples + "; file " + new File(a[0]).length() + " B, " + String.format(Locale.ROOT, "%.2f kbit/s", new File(a[0]).length() * 8.0 / Math.max(1, r.durationMs())));
        System.out.println("size " + w + " x " + r.height + ", " + ka + " key pictures, " + pa + " pictures with points, " + au + " sound blocks, " + r.durationMs() + " ms");
    }
}
