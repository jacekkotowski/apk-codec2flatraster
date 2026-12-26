package pl.flatraster;
import java.io.*; import java.nio.*; import java.util.*;
/** The camera turned away from a person and back (0.55), through the app's own PuppetEncoder and player with the stand-ins of tools/cues: a drawn
 *  scene (a textured room and a head with shoulders that fill the picture), its face points and cut-out. PanTest teed.bin tmpdir */
public class PanTest {
    static final int W = 640, H = 480, FB = W * H * 3 / 2, w = 480, h = 360; static int fails;
    static void check(boolean ok, String what) { System.out.println((ok ? "ok   " : "FAIL ") + what); if (!ok) fails++; }
    interface View { double at(double t); } interface Seen { boolean at(double t); }
    /** The points of the test face, picture fractions of the person's own frame (centre 320, 190; 60 pixels between the eyes' middles). */
    static float[] face(double dx) {
        double[][] p = {{-45, 0}, {-15, 0}, {45, 0}, {15, 0}, {-30, -5}, {-30, 5}, {30, -5}, {30, 5}, {-45, -20}, {-20, -22}, {45, -20}, {20, -22}, {-22, 62}, {22, 62}, {0, 60}, {0, 63}, {0, 54}, {0, 70}, {0, 35}, {0, 105}, {-68, 10}, {68, 10}, {0, -70}, {-11, 55}, {11, 55}, {-11, 69}, {11, 69}, {-11, 60}, {11, 60}, {-11, 63}};
        float[] f = new float[60]; for (int i = 0; i < 30; i++) { f[2 * i] = (float) ((320 + dx + p[i][0]) / W); f[2 * i + 1] = (float) ((190 + p[i][1]) / H); } return f;
    }
    /** The body's points, arms wide; the model goes on finding a body when the camera has turned to the room (cushions, in the owner's recordings). */
    static float[] body(double dx) { double[] q = {-130, 360, 130, 360, -230, 440, 230, 440, -290, 380, 290, 380, -90, 560, 90, 560}; float[] f = new float[16]; for (int i = 0; i < 8; i++) { f[2 * i] = (float) ((320 + dx + q[2 * i]) / W); f[2 * i + 1] = (float) (q[2 * i + 1] / H); } return f; }
    static boolean person(double x, double y) { double a = (x - 320) / 85, b = (y - 195) / 115; return a * a + b * b < 1 || y > 330 && Math.abs(x - 320) < 150 + (y - 330) * 0.5; }

    /** Records the scene for sec seconds: the view's left edge over the room (the person's frame at 0), the face found or not, light added. */
    static FrvReader run(String dir, double sec, View view, Seen found, View light, int limit) throws Exception {
        int n = (int) (sec * 6); float nan = Float.NaN;
        try (RandomAccessFile yuv = new RandomAccessFile(dir + "/c.yuv", "rw"); DataOutputStream cat = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(dir + "/cat.u8"))); DataOutputStream msk = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(dir + "/mask.u8")))) {
            yuv.setLength((long) n * 5 * FB); ByteBuffer ff = ByteBuffer.allocate(n * 5 * 240).order(ByteOrder.LITTLE_ENDIAN), bf = ByteBuffer.allocate(n * 5 * 64).order(ByteOrder.LITTLE_ENDIAN), gf = ByteBuffer.allocate(n * 5 * 8).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < n; i++) {
                double t = i / 6.0, v = view.at(t), li = light.at(t); byte[] f = new byte[FB], c = new byte[W * H], m = new byte[320 * 240]; Arrays.fill(f, W * H, FB, (byte) 128);
                for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
                    double X = x + v; boolean in = person(X, y); double g = in ? (y > 330 ? 60 : 170 + 20 * Math.sin(X / 9) * Math.sin(y / 11.0)) : texture(X / 7 + 40, y / 7.0) - (ruled && things(X, y) ? 70 : 0);
                    f[y * W + x] = (byte) Math.max(16, Math.min(235, 16 + (g - 16) * dim + li)); c[y * W + x] = (byte) (in ? y > 330 ? 4 : 3 : 0); if (((x | y) & 1) == 0) m[y / 2 * 320 + x / 2] = (byte) (in ? 1 : 0);
                }
                yuv.seek((long) i * 5 * FB); yuv.write(f); cat.write(c); msk.write(m);
                float[] p = face(-v), b = body(Math.abs(v) < 400 ? -v : 0); boolean ok = found.at(t);
                for (int k = 0; k < 5; k++) { for (int j = 0; j < 60; j++) ff.putFloat(ok ? p[j] : nan); for (int j = 0; j < 16; j++) bf.putFloat(b[j]); gf.putFloat(0); gf.putFloat(0); }
            }
            for (Object[] o : new Object[][]{{"face.f32", ff}, {"body.f32", bf}, {"gaze.f32", gf}}) try (FileOutputStream o2 = new FileOutputStream(dir + "/" + o[0])) { o2.write(((ByteBuffer) o[1]).array()); }
        }
        Landmarks.clip = dir + "/c.yuv"; Landmarks.dir = dir; PuppetEncoder.richDetail = true; FrvWriter.puppetVersion = 9; PuppetEncoder.limitBps = limit; File out = new File(dir, "o.frv");
        long fl = Flat.create(w, h, 8); Flat.setRound(fl, 1); Flat.setTrack(fl, 0, 2); byte[] i420 = new byte[w * h * 3 / 2]; int[] argb = new int[w * h];
        FrvWriter wr = new FrvWriter(out, FrvWriter.PUPPET, w, h, FrvReader.BITSTREAM, 9); PuppetEncoder en = new PuppetEncoder(null, fl, w, h, 10, (ty, ms, d) -> wr.write(ty, ms, d, 0, d.length)); taken = n;
        try (RandomAccessFile rf = new RandomAccessFile(dir + "/c.yuv", "r")) {
            byte[] fr = new byte[FB]; ByteBuffer y = ByteBuffer.allocateDirect(W * H), u = ByteBuffer.allocateDirect(W * H / 4), v = ByteBuffer.allocateDirect(W * H / 4);
            for (int i = 0; i < n; i++) {
                rf.seek((long) i * 5 * FB); rf.readFully(fr); y.clear(); y.put(fr, 0, W * H).flip(); u.clear(); u.put(fr, W * H, W * H / 4).flip(); v.clear(); v.put(fr, W * H * 5 / 4, W * H / 4).flip();
                Flat.process(fl, y, W, u, v, W / 2, 1, W, H, 0, false, 2, 12, 1, 0, i420, argb); long t = i * 1000L / 6; en.cameraFrame(new android.media.Image(i * 5), 0, false, t); en.encode(i420, t);
            }
        }
        en.close(); wr.close(); Flat.destroy(fl); return new FrvReader(out);
    }
    /** A smooth texture defined everywhere (PuppetTest's). */
    static double texture(double x, double y) { double gx = (x + 60) / 5, gy = (y + 60) / 5; int ix = (int) Math.floor(gx), iy = (int) Math.floor(gy); double ax = gx - ix, ay = gy - iy; return (1 - ay) * ((1 - ax) * grid(ix, iy) + ax * grid(ix + 1, iy)) + ay * ((1 - ax) * grid(ix, iy + 1) + ax * grid(ix + 1, iy + 1)); }
    private static int grid(int x, int y) { int q = x * 73856093 ^ y * 19349663; q ^= q >>> 13; q *= 0x5bd1e995; q ^= q >>> 15; return 90 + (q & 0xffff) % 130; }
    static boolean ruled;                                                   // the room has things in it: frames of many sizes, dark lines
    private static boolean things(double X, double y) { int c = (int) Math.floor(X / 90), r = (int) Math.floor(y / 80); double u = X - 90 * c, v = y - 80 * r, m = 8 + Math.floorMod(c * 7 + r * 13, 24); return u > m && u < 90 - m && v > m && v < 80 - m && !(u > m + 5 && u < 85 - m && v > m + 5 && v < 75 - m); }
    static double dim = 1;                                                  // the light in the scene (0.57: the owner's room is dark)
    static int taken;
    /** Every picture taken has its points in the file, once against its key; at each full picture but the first also against the one before. */
    static boolean whole(FrvReader r) {
        List<Long> pts = new ArrayList<>(), ks = keys(r); for (FrvReader.Packet p : r.packets) if (p.type == FrvWriter.POINTS) pts.add(p.timeMs);
        boolean ok = pts.size() == taken + ks.size() - 1 && !ks.isEmpty() && ks.get(0) == 0; for (int i = 1; i < pts.size(); i++) ok &= pts.get(i) >= pts.get(i - 1) && pts.get(i) - pts.get(i - 1) < 170; return ok;
    }
    static List<Long> keys(FrvReader r) { List<Long> k = new ArrayList<>(); for (FrvReader.Packet p : r.packets) if (p.type == FrvWriter.KEY) k.add(p.timeMs); return k; }
    static double ramp(double t, double a, double b, double from, double to) { return t <= a ? from : t >= b ? to : from + (to - from) * (t - a) / (b - a); }
    static int moved(FrvReader r) { Points pd = new Points(PuppetDraw.SIZES_RICH, true); int n = 0; for (FrvReader.Packet p : r.packets) { if (p.type == FrvWriter.KEY) pd.reset(); if (p.type != FrvWriter.POINTS) continue; int[] pr = new int[4], u = new int[pd.points * 2]; if (!pd.decode(p.data, pr, u)) continue;
        int f = (pr[0] != 0 ? PuppetDraw.SIZES[0] : 0) + (pr[1] != 0 ? PuppetDraw.SIZES[1] : 0); float[] c = PuppetDraw.camFromUnits(u, f * 2, w); if (Math.abs(c[0]) + Math.abs(c[1]) > 4) n++; } pd.close(); return n; }

    public static void main(String[] a) throws Exception {
        System.loadLibrary("flat"); System.setProperty("teed", a[0]); String d = a[1]; View none = t -> 0;
        PuppetEncoder.holdPictures = 2;                                     // a full picture takes as long as two pictures, as on the phone (0.56)
        FrvReader still = run(d, 5, none, t -> true, none, 0); int base = keys(still).size();
        check(base == 1 && moved(still) == 0, "a still person: one full picture in 5 s, the room never moves (" + base + ", " + moved(still) + ")");
        FrvReader blink = run(d, 5, none, t -> t % 1.6 < 0.6, none, 0);
        check(keys(blink).size() == base, "a face the model misses for a second at a time, still there: no more full pictures (" + keys(blink) + ")");
        FrvReader light = run(d, 5, none, t -> true, t -> t > 1.4 ? 38 : 0, 0);
        check(moved(light) == 0 && keys(light).size() <= base + 1, "brighter light is not taken for a movement of the camera (moved in " + moved(light) + " pictures, full pictures at " + keys(light) + ")");
        for (int limit : new int[]{0, 10000}) {                               // away at 2 to 3.2 s, back at 6 to 7.2 s; the regular full picture only at 10 s
            View pan = t -> t < 5 ? ramp(t, 2, 3.2, 0, 900) : ramp(t, 6, 7.2, 900, 0); FrvReader r = run(d, 9, pan, t -> Math.abs(pan.at(t)) < 260, none, limit); List<Long> k = keys(r);
            boolean away = false, back = false; for (long q : k) { away |= q >= 2300 && q <= 4400; back |= q >= 6700 && q <= 8200; }
            check(away && back, (limit > 0 ? "limit 10 kbit/s: " : "no limit: ") + "a full picture soon after the camera has turned away (2 to 3.2 s) and after it is back (6 to 7.2 s): " + k);
            check(whole(r), "the pictures taken while a full one is made have their points too, no gap (" + taken + " pictures)");
            check(k.size() <= 9, "not more than 9 full pictures in 9 s with two turns (" + k.size() + ")");
            PuppetPlayback pb = new PuppetPlayback(r); int[] f = pb.frameAt(5500); int skin = 0;
            for (int i = 0; i < f.length; i++) { int c = f[i], lu = (c >> 16 & 255) + (c >> 8 & 255) + (c & 255); if (i > f.length * 3 / 4 && Math.abs(i % pb.outW - pb.outW / 2) < pb.outW / 6 && lu < 230) skin++; }
            check(f != null && skin < f.length / 60, "the person is gone from the drawn picture 2.3 s after the turn (" + skin + " dark shoulder pixels of " + f.length / 12 + ")");
            pb.close();
        }
        {   // the full pictures on their own thread in real time, and a recording stopped while one is made
            PuppetEncoder.holdPictures = -1; View pan = t -> ramp(t, 1, 2.2, 0, 900); FrvReader r = run(d, 3.5, pan, t -> t < 1.4, none, 0);
            check(whole(r) && keys(r).size() >= 2, "full pictures made in their own time: nothing lost (" + taken + " pictures, full ones at " + keys(r) + ")");
            PuppetEncoder.holdPictures = 50; r = run(d, 1, none, t -> true, none, 0); check(whole(r) && keys(r).size() == 1, "stopped while a full picture is made: it and the " + taken + " pictures are in the file"); PuppetEncoder.holdPictures = 2;
        }
        {   // the room keeps its pace when too little of the old room is left to measure (0.56), and movements add up
            View pan = t -> ramp(t, 1.05, 2.4, 0, 900); FrvReader r = run(d, 2.5, pan, t -> t < 1.4, none, 0); double back = 0, was = 0; Points pd = new Points(PuppetDraw.SIZES_RICH, true);
            for (FrvReader.Packet p : r.packets) { if (p.type == FrvWriter.KEY) { pd.reset(); was = 0; } if (p.type != FrvWriter.POINTS) continue; int[] pr = new int[4], u = new int[pd.points * 2]; if (!pd.decode(p.data, pr, u)) continue;
                float[] c = PuppetDraw.camFromUnits(u, ((pr[0] != 0 ? PuppetDraw.SIZES[0] : 0) + (pr[1] != 0 ? PuppetDraw.SIZES[1] : 0)) * 2, w); back = Math.max(back, c[0] - was); was = c[0]; }
            pd.close(); check(back < 12, "a pan one way: the room never jumps back (most " + Math.round(back) + " px)");
            float[] m = {20, -7, 0.1f, 1.05f}, n = {-6, 11, -0.04f, 0.97f}, q = {100, 50, 400, 300, 240, 10}, one = PuppetDraw.movePoints(PuppetDraw.movePoints(q, w, h, m), w, h, n), two = PuppetDraw.movePoints(q, w, h, PuppetDraw.then(m, n)); double e = 0; for (int i = 0; i < 6; i++) e = Math.max(e, Math.abs(one[i] - two[i]));
            check(e < 0.01, "two movements as one: the same places");
        }
        for (double li : new double[]{1, 0.25}) {   // a long pan through a room without a stop, 10 kbit/s (0.57): followed all the way, light full pictures on the way, a sharp one once the camera stands
            dim = li; ruled = true; View pan = t -> ramp(t, 1.5, 7.5, 0, 2600); FrvReader r = run(d, 11, pan, t -> t < 1.9, none, 10000); double worst = 0, gone = 0; long key = 0; Points pd = new Points(PuppetDraw.SIZES_RICH, true); int moving = 0, stood = 0;
            for (FrvReader.Packet p : r.packets) {
                if (p.type == FrvWriter.KEY) { pd.reset(); key = p.timeMs; } if (p.type == FrvWriter.INK) { if (p.timeMs > 2500 && p.timeMs < 7500) moving = Math.max(moving, p.data.length); if (p.timeMs > 7700) stood = Math.max(stood, p.data.length); }
                if (p.type != FrvWriter.POINTS) continue; int[] pr = new int[4], u = new int[pd.points * 2]; if (!pd.decode(p.data, pr, u)) continue;
                float[] c = PuppetDraw.camFromUnits(u, ((pr[0] != 0 ? PuppetDraw.SIZES[0] : 0) + (pr[1] != 0 ? PuppetDraw.SIZES[1] : 0)) * 2, w); double tr = (pan.at(key / 1000.0) - pan.at(p.timeMs / 1000.0)) * w / W;
                worst = Math.max(worst, Math.abs(c[0] - tr)); gone = Math.max(gone, Math.abs(tr));
            }
            pd.close(); String n = li < 1 ? "a dark room, a long pan: " : "a long pan: "; List<Long> k = keys(r);
            check(worst < 0.05 * w, n + "the room's place within 5% of the width all the way (worst " + Math.round(1000 * worst / w) / 10.0 + "%)");
            check(gone < 0.95 * w, n + "a new full picture before the old one has left the view (most " + Math.round(100 * gone / w) + "% of the width, full pictures at " + k + ")");
            check(moving < 800 && stood > 0, n + "light full pictures on the way (lines at most " + moving + " B, up to 0.56 about 1200), and one more once the camera stands (" + stood + " B)");
        }
        dim = 1; ruled = false;
        {   // the player: a lost face goes with the room, and none is drawn on a key made without one
            View pan = t -> ramp(t, 1.5, 2.5, 0, 300); FrvReader r = run(d, 2.4, pan, t -> t < 1.8, none, 0); PuppetPlayback pb = new PuppetPlayback(r); int[] f0 = pb.frameAt(1900), f1 = pb.frameAt(2300); double[] c = new double[2];
            for (int q = 0; q < 2; q++) { long s = 0, n = 0; int[] f = q == 0 ? f0 : f1; for (int y = pb.outH * 9 / 10; y < pb.outH; y++) for (int x = 0; x < pb.outW; x++) { int v = f[y * pb.outW + x]; if ((v >> 8 & 255) < 80) { s += x; n++; } } c[q] = n > 0 ? s / (double) n : -1; }
            check(c[0] - c[1] > 15, "a face lost in a turn: the person goes on with the room (shoulders from x " + Math.round(c[0]) + " to " + Math.round(c[1]) + " of " + pb.outW + ")"); pb.close();
        }
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED"); System.exit(fails == 0 ? 0 : 1);
    }
}
