package pl.flatraster;
import android.media.Image;
import java.nio.*; import java.nio.file.*;
/** The computer's stand-in for Landmarks: points, person masks and camera frames of a clip made by tools/cues/prep.py, replayed to the app's own
 *  PuppetEncoder. Clip: 640 x 480 I420, 30 frames a second; the models saw 320 x 240 (nearest pixel, as on the phone). */
final class Landmarks implements java.io.Closeable {
    static final class Result { boolean pending; float[] face, body, gaze; byte[] full; int fw, fh; byte[] mask; int mw, mh; String maskNote = "no mask"; byte[] grey; int gw, gh; byte[] rgba; int ow, oh; byte[] classes; int cw, ch; java.util.concurrent.Future<Nets.Edges> edges; long segMs; }
    static final class Frame { int frame; long timeMs; }
    static String dir, clip; static final int W = 640, H = 480;
    volatile String mouthErr; boolean wantPerson = true, later; void finish(Result r) { r.pending = false; }
    private final FloatBuffer face, body, gaze; private final MappedByteBuffer mask, yuv;
    Landmarks(android.content.Context c) {
        try { face = fl("face.f32"); body = fl("body.f32"); gaze = fl("gaze.f32"); mask = map(Paths.get(dir, System.getProperty("mask", "mask.u8"))); yuv = map(Paths.get(clip)); } catch (java.io.IOException e) { throw new RuntimeException(e); }
    }
    private static MappedByteBuffer map(Path p) throws java.io.IOException { try (java.nio.channels.FileChannel f = java.nio.channels.FileChannel.open(p)) { return f.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, Math.min(f.size(), Integer.MAX_VALUE)); } }
    private static FloatBuffer fl(String n) throws java.io.IOException { return map(Paths.get(dir, n)).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer(); }
    private static float[] get(FloatBuffer b, int i, int n) { float[] o = new float[n]; for (int k = 0; k < n; k++) o[k] = b.get(i * n + k); return Float.isNaN(o[0]) ? null : o; }
    Result detect(Image img, int rotation, boolean mirror, long timeMs, boolean wantMask) { return detect(img, rotation, mirror, timeMs, wantMask, false); }
    Result detect(Image img, int rotation, boolean mirror, long timeMs, boolean wantMask, boolean wantFull) {
        Result r = new Result(); int f = img.frame; r.ow = 320; r.oh = 240; r.rgba = rgba(f, 2);
        r.gw = 80; r.gh = 60; r.grey = ShiftEstimator.grey(r.rgba, 320, 240, 80, 60);
        r.face = get(face, f, 60); r.body = get(body, f, 16); if (r.face != null) r.gaze = get(gaze, f, 2);
        if (wantFull) { r.fw = W; r.fh = H; r.full = rgba(f, 1); }
        if (wantMask && (wantPerson || r.face != null)) { r.mw = 320; r.mh = 240; r.mask = new byte[320 * 240]; for (int i = 0; i < r.mask.length; i++) r.mask[i] = mask.get(f / 5 * r.mask.length + i); r.maskNote = "person mask"; }
        if (wantMask && wantFull && Nets.on) try (java.io.RandomAccessFile a = new java.io.RandomAccessFile(dir + "/cat.u8", "r")) {     // seg.py's category mask, as the phone gets it
            byte[] b = new byte[W * H]; a.seek((long) (f / 5) * b.length); a.readFully(b); if (wantPerson || r.face != null) Nets.setClasses(r, b, W, H);
            Nets.load(new java.io.FileInputStream(System.getProperty("teed"))); r.edges = Nets.start(r.full, W, H); r.pending = later;
        } catch (java.io.IOException e) { throw new RuntimeException(e); }
        return r;
    }
    private byte[] rgba(int f, int st) {
        int w = W / st, h = H / st, b = f * (W * H * 3 / 2); byte[] o = new byte[4 * w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int X = x * st, Y = y * st, yy = 298 * ((yuv.get(b + Y * W + X) & 255) - 16), u = (yuv.get(b + W * H + Y / 2 * (W / 2) + X / 2) & 255) - 128, v = (yuv.get(b + W * H * 5 / 4 + Y / 2 * (W / 2) + X / 2) & 255) - 128, q = 4 * (y * w + x);
            o[q] = c((yy + 409 * v + 128) >> 8); o[q + 1] = c((yy - 100 * u - 208 * v + 128) >> 8); o[q + 2] = c((yy + 516 * u + 128) >> 8); o[q + 3] = (byte) 255;
        }
        return o;
    }
    private static byte c(int v) { return (byte) (v < 0 ? 0 : v > 255 ? 255 : v); }
    Frame mouthFrame(Image img, int rotation, boolean mirror, long timeMs, Frame reuse) { Frame f = new Frame(); f.frame = img.frame; f.timeMs = timeMs; return f; }
    float[] mouthPoints(Frame fr) { float[] f = get(face, fr.frame, 60); if (f != null) for (int i = 0; i < 60; i += 2) { f[i] *= 320; f[i + 1] *= 240; } return f; }
    float[] mouthPointsShared(Frame fr) { return mouthPoints(fr); }
    void closeMouth() { }
    @Override public void close() { }
}
