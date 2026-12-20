package pl.flatraster;

import java.io.*;
import java.util.*;

/** Body in coarse colours (PLAN.md "Body in coarse colours: measurement"): every key of a Puppet recording is coded again with the person outside
 *  the head simplified. From the file alone, as the player has it: the key picture, its person mask, and the face points of the first picture.
 *  Prints bytes per variant; writes the first key of each variant as out/NAME_v.ppm when asked (never committed: it is a face). */
public class BodyRun {
    public static void main(String[] a) throws Exception {
        FrvReader r = new FrvReader(new File(a[0]));
        String dump = a.length > 1 ? a[1] : null;
        int w = r.width, h = r.height, B = PuppetDraw.keyBlock(w);
        List<FrvReader.Packet> list = new ArrayList<>(r.packets);
        list.sort((x, y) -> Long.compare(x.timeMs, y.timeMs));
        String[] names = {"a as now", "b squares " + Math.max(2, B / 3), "c rounded r2", "d rounded r3", "e squares " + B, "f one colour", "g head+body sq " + Math.max(2, B / 3), "h person one colour", "i 0.45: face area coarse " + B, "j sketch: person squares " + B};
        long[] tot = new long[10]; int keys = 0; double personSh = 0, headSh = 0;
        Points pd = new Points(PuppetDraw.SIZES, r.version >= FrvWriter.VERSION_COARSE);
        int[] px = new int[w * h]; byte[] mask = null; boolean want = false; long sum0 = 0; FrvReader.Packet pend = null; int[] cover = null; int coverEd = 0;
        try (Exact ex = new Exact(w, h)) {
            for (FrvReader.Packet p : list) {
                if (p.type == FrvWriter.KEY) { pd.reset(); want = ex.decode(FrvWriter.KEY, p.data, px); mask = null; pend = null; cover = null; sum0 += p.data.length; continue; }
                if (p.type == FrvWriter.MASK && want) { mask = PuppetDraw.decodeMask(p.data, w, h); continue; }
                if (p.type == FrvWriter.FACE && pend != null) { cover = FacePicture.decode(p.data); coverEd = p.data[0] & 127; }
                else if (p.type != FrvWriter.POINTS || !want) continue;
                if (p.type == FrvWriter.POINTS) { pend = p; continue; }
                if (cover == null) continue;
                FrvReader.Packet pp = pend; pend = null; p = pp;
                int[] present = new int[PuppetDraw.SIZES.length], units = new int[pd.points * 2];
                if (!pd.decode(p.data, present, units)) continue;
                want = false;
                float[] f = PuppetDraw.unitsToPixels(units, 0, PuppetDraw.SIZES[0], present[0] != 0, w);
                if (f == null || mask == null) continue;
                // the key as palette indexes
                Map<Integer, Integer> idx = new LinkedHashMap<>(); byte[] lab = new byte[w * h];
                for (int i = 0; i < lab.length; i++) { Integer k = idx.get(px[i]); if (k == null) { k = idx.size(); idx.put(px[i], k); } lab[i] = (byte) (int) k; }
                int k = idx.size(); byte[] pal = new byte[3 * k]; int t = 0;
                for (int c : idx.keySet()) { pal[3 * t] = (byte) (c >> 16); pal[3 * t + 1] = (byte) (c >> 8); pal[3 * t + 2] = (byte) c; t++; }
                // the head: the face picture's outline in picture pixels, widened by a quarter of the eye distance
                double ed = Math.hypot((f[4] + f[6] - f[0] - f[2]) / 2, (f[5] + f[7] - f[1] - f[3]) / 2);
                boolean[] hull = FacePicture.mask(f, new double[]{1, 0, 0, 0, 1, 0}, w, h);
                byte[] lev = new byte[w * h]; int rad = (int) Math.round(ed / 4), np = 0, nh = 0;
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                    int i = y * w + x; if (mask[i] == 0) continue; np++;
                    boolean hd = false;
                    for (int dy = -rad; dy <= rad && !hd; dy += Math.max(1, rad / 2)) for (int dx = -rad; dx <= rad && !hd; dx += Math.max(1, rad / 2)) {
                        int xx = x + dx, yy = y + dy; if (xx >= 0 && yy >= 0 && xx < w && yy < h && hull[yy * w + xx]) hd = true;
                    }
                    lev[i] = (byte) (hd ? 2 : 1); if (hd) nh++;
                }
                personSh += np / (double) (w * h); headSh += nh / (double) (w * h); keys++;
                byte[] all = lev.clone(); for (int i = 0; i < all.length; i++) if (all[i] != 0) all[i] = 1;
                byte[] fl = new byte[w * h]; { int[] wt = new int[w * h]; int[] cn = cover.clone(); for (int i = 0; i < cn.length; i++) if (cn[i] != FacePicture.OUTSIDE) cn[i] = 0xffffffff;
                    double[] m = FacePicture.toCanvas(f, coverEd); FacePicture.pasteCanvas(wt, w, h, m, cn, FacePicture.cw(coverEd), FacePicture.ch(coverEd));
                    for (int i = 0; i < fl.length; i++) fl[i] = (byte) (mask[i] == 0 ? 0 : (wt[i] & 255) >= 250 ? 2 : 1); }
                for (int v = 0; v < 10; v++) {
                    byte[] l = lab.clone();
                    if (v == 1) squares(l, lev, w, h, Math.max(2, B / 3), k);
                    if (v == 4) squares(l, lev, w, h, B, k);
                    if (v == 5) squares(l, lev, w, h, Math.max(w, h), k);
                    if (v == 6) squares(l, all, w, h, Math.max(2, B / 3), k);
                    if (v == 7) squares(l, all, w, h, Math.max(w, h), k);
                    if (v == 8) { byte[] two = new byte[w * h]; for (int i = 0; i < two.length; i++) two[i] = (byte) (fl[i] == 2 ? 1 : 0); squares(l, two, w, h, B, k); }
                    if (v == 9) squares(l, all, w, h, B, k);
                    if (v == 2 || v == 3) for (int pass = 0; pass < 2; pass++) rounded(l, lev, w, h, v == 2 ? 2 : 3, k);
                    byte[] c = Exact.encodeMap(l, pal, k, w, h);
                    tot[v] += c.length;
                    if (dump != null && keys == 1) ppm(dump + "_" + (char) ('a' + v) + ".ppm", l, pal, w, h);
                }
            }
        } finally { pd.close(); }
        System.out.printf(Locale.ROOT, "%s: %dx%d, %d keys (file's keys %d B, re-coded as now %d B); person %.0f%% of the picture, head %.0f%%%n",
                new File(a[0]).getName(), w, h, keys, sum0, tot[0], 100 * personSh / keys, 100 * headSh / keys);
        for (int v = 0; v < 10; v++) System.out.printf(Locale.ROOT, "  %-14s %6d B per key  %+5.0f%%%n", names[v], tot[v] / Math.max(1, keys), 100.0 * (tot[v] - tot[0]) / tot[0]);
    }

    /** Body pixels (lev 1) take the most common body colour of their s x s square. */
    static void squares(byte[] l, byte[] lev, int w, int h, int s, int k) {
        int[] cnt = new int[k];
        for (int by = 0; by < h; by += s) for (int bx = 0; bx < w; bx += s) {
            Arrays.fill(cnt, 0); boolean any = false;
            for (int y = by; y < Math.min(h, by + s); y++) for (int x = bx; x < Math.min(w, bx + s); x++) if (lev[y * w + x] == 1) { cnt[l[y * w + x]]++; any = true; }
            if (!any) continue;
            int best = 0; for (int i = 1; i < k; i++) if (cnt[i] > cnt[best]) best = i;
            for (int y = by; y < Math.min(h, by + s); y++) for (int x = bx; x < Math.min(w, bx + s); x++) if (lev[y * w + x] == 1) l[y * w + x] = (byte) best;
        }
    }

    /** Body pixels take the most common colour of the person's pixels within radius r (a round window): small patches go, edges round off. */
    static void rounded(byte[] l, byte[] lev, int w, int h, int r, int k) {
        byte[] o = l.clone(); int[] cnt = new int[k];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            if (lev[y * w + x] != 1) continue;
            Arrays.fill(cnt, 0);
            for (int dy = -r; dy <= r; dy++) for (int dx = -r; dx <= r; dx++) {
                int xx = x + dx, yy = y + dy;
                if (dx * dx + dy * dy > r * r + r || xx < 0 || yy < 0 || xx >= w || yy >= h || lev[yy * w + xx] == 0) continue;
                cnt[l[yy * w + xx]]++;
            }
            int best = l[y * w + x]; for (int i = 0; i < k; i++) if (cnt[i] > cnt[best]) best = i;
            o[y * w + x] = (byte) best;
        }
        System.arraycopy(o, 0, l, 0, l.length);
    }

    static void ppm(String fn, byte[] l, byte[] pal, int w, int h) throws IOException {
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(fn))) {
            o.write(("P6\n" + w + " " + h + "\n255\n").getBytes());
            for (byte b : l) o.write(pal, 3 * b, 3);
        }
    }
}
