package pl.flatraster;

import java.util.ArrayList;
import java.util.List;

/** Plays a Puppet recording as a function of time: frameAt(ms) is the picture to show at that moment. The whole file is decoded first (it is small), so a frame
 *  between two recorded pictures can use both: the points are interpolated (smooth movement at any frame rate, no extra bytes), a new key picture is
 *  cross-faded in over FADE_MS instead of jumping, and the background follows the camera by the movement (shift, turn, zoom) sent with each picture. Pure Java (the natives
 *  of Exact and Points), so it is tested on a computer. */
final class PuppetPlayback implements java.io.Closeable {
    /** Drawn as ink and watercolour (Sketch, 0.46) or as the moved picture. Read once per frame. */
    static volatile boolean sketch = true;
    /** The size of the last frame frameAt gave: the picture's, or Sketch's larger one. */
    volatile int outW, outH;
    static final int FADE_MS = 600, FPS = 25;   // 25 (0.42, was 12): the mouth track has samples 40 ms apart
    /** false: the lips between pictures by straight lines only (tests, measurements). */
    static volatile boolean useMouth = true;

    /** One recorded picture of a segment (the pictures after one key picture): time, face (30 points) and body (8), in picture pixels, or null; cam: the background's movement {dx, dy, turn, zoom}, the shift in pixels. */
    private static final class Pic { long t; float[] face, body, gaze; float[] cam = {0, 0, 0, 1}; MouthTrack.Samples mouth; /* the mouth between the picture before and this one (0.42) */ }
    /** A key picture and the pictures that follow it. ref*: the first face and body points after the key (what the key picture shows). */
    private static final class Seg { long t; int[] px, room; byte[] mask; final List<Pic> pics = new ArrayList<>(); float[] refFace, refBody; int idx; byte[] faceData; byte[] ink; int inkMw, inkS; Sketch.Key sketch; int[] keyPx; byte[] edge; float[] strip; Seg prev; int[] basePx; final List<FaceLines.Pic> fine = new ArrayList<>(); }   // strip: a strip key's movement since the key before, prev (0.49); basePx: the room's pixels, the person filled   // keyPx: the key as decoded (before lines are drawn in); edge: its EDGE packet (0.48)
    final int w, h;
    final boolean rich;
    private final List<Seg> segs = new ArrayList<>();

    PuppetPlayback(FrvReader r) {
        w = r.width; h = r.height;
        List<FrvReader.Packet> list = new ArrayList<>(r.packets);
        list.sort((a, b) -> Long.compare(a.timeMs, b.timeMs));              // stable: a key picture stays before the points that share its time
        Exact ex = new Exact(w, h); rich = r.version >= FrvWriter.VERSION_RICH; int[] sizes = rich ? PuppetDraw.SIZES_RICH : PuppetDraw.SIZES;
        Points pd = new Points(sizes, r.version >= FrvWriter.VERSION_COARSE); Ink.Reader ink = new Ink.Reader(w, h, rich); FaceLines.Reader fine = new FaceLines.Reader();
        try {
            int[] px = new int[w * h]; Seg cur = null; float[] strip = null; long stripT = -1;
            for (FrvReader.Packet p : list) {
                if (p.type == FrvWriter.STRIP) { strip = PuppetDraw.stripMove(p.data, w); stripT = p.timeMs; }   // the next KEY is a strip key (0.49)
                else if (p.type == FrvWriter.KEY) {
                    if (!ex.decode(FrvWriter.KEY, p.data, px)) continue;
                    Seg was = cur;
                    cur = new Seg(); cur.t = p.timeMs; cur.px = px.clone(); cur.keyPx = px.clone(); cur.idx = segs.size(); segs.add(cur); pd.reset(); ink.key();
                    if (strip != null && stripT == p.timeMs && was != null) { cur.strip = strip; cur.prev = was; }
                    strip = null;
                } else if (p.type == FrvWriter.MASK && cur != null && cur.mask == null && cur.pics.isEmpty()) {   // the key's person mask: two layers (0.37)
                    byte[] m = PuppetDraw.decodeMask(p.data, w, h);
                    if (m != null) { cur.mask = m; cur.room = PuppetDraw.fillBackground(cur.px, m, w, h, PuppetDraw.keyBlock(w)); }
                } else if (p.type == FrvWriter.INK) {                              // the background's lines (0.43): decoded in order, drawn into the key and its room
                    byte[] m = ink.decode(p.data);
                    if (m != null && cur != null && cur.t == p.timeMs && cur.pics.isEmpty()) {     // no mask: a Sketch picture with no person (0.48.4)
                        Ink.draw(cur.px, w, h, m, ink.mw, ink.s, cur.mask); if (cur.room != null) Ink.draw(cur.room, w, h, m, ink.mw, ink.s, null);
                        cur.ink = m.clone(); cur.inkMw = ink.mw; cur.inkS = ink.s;
                    }
                } else if (p.type == FrvWriter.EDGE && cur != null && cur.t == p.timeMs && cur.ink != null && cur.pics.isEmpty()) {
                    cur.edge = p.data;                                               // the colours beside the key's lines (0.48), decoded with the Sketch key
                } else if (p.type == FrvWriter.FACE && cur != null && cur.refFace != null && cur.faceData == null && p.data.length > 1 && (p.data[0] & 128) == 0) {
                    int ed = p.data[0] & 127; int[] can = FacePicture.decode(p.data);     // the key's face picture: into the key picture once; the warp, camera movement and cross-fade carry it
                    double[] m = can == null ? null : FacePicture.toCanvas(cur.refFace, ed);
                    if (m != null) { cur.faceData = p.data; FacePicture.pasteCanvas(cur.px, w, h, m, can, FacePicture.cw(ed), FacePicture.ch(ed)); }
                } else if (p.type == FrvWriter.FINE && cur != null && !cur.pics.isEmpty() && cur.pics.get(cur.pics.size() - 1).t == p.timeMs) {   // the face's own lines and colours, at the points just before
                    FaceLines.Pic f = fine.decode(p.data, cur.pics.get(cur.pics.size() - 1).face, cur.refFace, cur.keyPx, w, h);
                    if (f != null) { f.t = p.timeMs; cur.fine.add(f); }
                } else if (p.type == FrvWriter.MOUTH && cur != null && !cur.pics.isEmpty() && cur.pics.get(cur.pics.size() - 1).t == p.timeMs) {
                    cur.pics.get(cur.pics.size() - 1).mouth = MouthTrack.decode(p.data, p.timeMs);   // follows the POINTS packet of its picture
                } else if (p.type == FrvWriter.POINTS && cur != null) {
                    int[] present = new int[sizes.length], units = new int[pd.points * 2];
                    if (!pd.decode(p.data, present, units)) continue;
                    Pic c = new Pic(); c.t = p.timeMs;
                    int from = 0;
                    c.face = PuppetDraw.unitsToPixels(units, from, PuppetDraw.SIZES[0], present[0] != 0, w); if (present[0] != 0) from += PuppetDraw.SIZES[0];
                    c.body = PuppetDraw.unitsToPixels(units, from, PuppetDraw.SIZES[1], present[1] != 0, w); if (present[1] != 0) from += PuppetDraw.SIZES[1];
                    if (present[2] != 0) { c.cam = PuppetDraw.camFromUnits(units, from * 2, w); from += PuppetDraw.SIZES[2]; }
                    if (rich && present[3] != 0) c.gaze = new float[]{(units[from * 2] - 512) / (float) FaceLines.GAZE_STEPS, (units[from * 2 + 1] - 512) / (float) FaceLines.GAZE_STEPS};
                    if (cur.refFace == null && c.face != null) cur.refFace = c.face;
                    if (cur.refBody == null && c.body != null) cur.refBody = c.body;
                    cur.pics.add(c);
                }
            }
        } finally { ex.close(); pd.close(); ink.close(); fine.close(); }
        if (calmPoints) for (Seg s : segs) calm(s);
    }

    /** Takes the detector's tremble out of the points (PuppetDraw.calm, 0.38): each recorded picture against the one before and after it, within
     *  CALM_GAP_MS; the first picture after a key (the key's own points) is left as it is. calmPoints false: as recorded (tests, measurements). */
    static volatile boolean calmPoints = true;
    static final long CALM_GAP_MS = 400;
    private void calm(Seg s) {
        int n = s.pics.size(); float[][] f = new float[n][], b = new float[n][];
        for (int i = 0; i < n; i++) {
            Pic p = s.pics.get(i); f[i] = p.face; b[i] = p.body;
            if (i == 0 || i + 1 >= n) continue;
            Pic a = s.pics.get(i - 1), c = s.pics.get(i + 1);
            if (p.t - a.t > CALM_GAP_MS || c.t - p.t > CALM_GAP_MS) continue;
            f[i] = PuppetDraw.calm(a.face, p.face, c.face, w, PuppetDraw.CALM_FACE); b[i] = PuppetDraw.calm(a.body, p.body, c.body, w, null);
        }
        for (int i = 0; i < n; i++) { s.pics.get(i).face = f[i]; s.pics.get(i).body = b[i]; }
    }

    boolean empty() { return segs.isEmpty(); }

    /** The picture at this time, or null before the first key picture. A new array each call. */
    int[] frameAt(long ms) {
        int k = -1;
        for (int i = 0; i < segs.size(); i++) if (segs.get(i).t <= ms) k = i;
        if (k < 0) return null;
        boolean sk = sketch;
        if (sk) {                                                             // Sketch: the washes cross-fade, the lines are drawn once (0.46.1)
            Seg cur = segs.get(k), was = k > 0 && ms - cur.t < FADE_MS ? segs.get(k - 1) : null; int fade = FADE_MS;
            if (rich && was != null && (sketchKey(cur).person == null || sketchKey(was).person == null)) { fade = ROOM_FADE_MS; if (ms - cur.t >= fade) was = null; }
            float[][] p = pose(cur, ms), q = was != null ? pose(was, ms) : null;
            if (rich) {
                lost(cur, p, ms);
                if (q != null) {                                               // 0.56: the picture before goes on with the present one: its room by the same movement, its person by the same points
                    if (p[0] == null && fade > ROOM_FADE_MS) { fade = ROOM_FADE_MS; if (ms - cur.t >= fade) { was = null; q = null; } }
                    if (q != null) { q[2] = PuppetDraw.then(q[2], p[2]); lost(was, q, ms); if (p[0] != null) { q[0] = p[0]; q[1] = p[1]; q[3] = p[3]; } }
                }
            }
            outW = Sketch.outW(w, h); outH = Sketch.outH(w, h);
            return Sketch.frame(sketchKey(cur), p[0], p[2], was != null ? sketchKey(was) : null, q != null ? q[2] : null, (int) (256 * (ms - cur.t) / fade),
                    rich ? morph(cur, p, ms) : null, rich && was != null ? morph(was, q, ms) : null, w, h);
        }
        int[] now = render(segs.get(k), ms);
        long into = ms - segs.get(k).t;
        if (k > 0 && into < FADE_MS) {                                        // the previous key picture goes on moving while the new one fades in
            int[] old = render(segs.get(k - 1), ms);
            int a = (int) (256 * into / FADE_MS);
            for (int i = 0; i < now.length; i++) now[i] = mix(old[i], now[i], a);
        }
        outW = w; outH = h;
        return now;
    }

    /** The cross-fade when a key shows the room only (0.53, a pan): over FADE_MS the room before and the present one, apart by the pan, showed as
     *  double images most of the time (the owner's first 0.52 recording). */
    static final int ROOM_FADE_MS = 160;

    /** A person whose face the model has lost (0.53, 0.55) stays as last seen under this key, face and body, and goes with the room when the camera
     *  turns away (0.53 left the face where it was and the body to points found on cushions). A key made without a face shows none: one come back
     *  stood on the old room, or beside the head of a key that had missed it, until its own key came. */
    private void lost(Seg s, float[][] p, long ms) {
        Sketch.Key k = sketchKey(s);
        if (s.pics.isEmpty() || s.pics.get(0).face == null) { p[0] = null; return; }
        if (k.person == null || p[0] != null || k.ref == null) return;
        Pic l = null; for (Pic q : s.pics) { if (q.t > ms) break; if (q.face != null) l = q; }
        if (l == null) { p[0] = k.ref; return; }
        double[] back = Sketch.roomBack(l.cam, w, h);
        p[0] = PuppetDraw.movePoints(through(back, l.face), w, h, p[2]); p[1] = l.body == null ? null : PuppetDraw.movePoints(through(back, l.body), w, h, p[2]);
    }
    private static float[] through(double[] m, float[] f) {
        float[] o = new float[f.length];
        for (int i = 0; i < f.length; i += 2) { o[i] = (float) (m[0] * f[i] + m[1] * f[i + 1] + m[2]); o[i + 1] = (float) (m[3] * f[i] + m[4] * f[i + 1] + m[5]); }
        return o;
    }

    static final int FINE_FADE_MS = 240;                                       // a new face comes in over this long

    /** What the morph needs of a key at this time (Sketch detail Rich). */
    private static Sketch.Morph morph(Seg s, float[][] p, long ms) {
        Sketch.Morph m = new Sketch.Morph(); m.refBody = s.refBody; m.body = p[1]; m.gaze = p.length > 3 ? p[3] : null; m.face = p[0];
        for (FaceLines.Pic f : s.fine) if (f.t <= ms) { m.fineWas = m.fine; m.fine = f; }
        if (m.fine != null && m.fineWas != null) m.fineFade = (int) Math.min(256, 256 * (ms - m.fine.t) / FINE_FADE_MS);
        return m;
    }

    private Sketch.Key sketchKey(Seg s) {                                      // once per key, when first shown
        if (s.sketch == null && s.strip != null) {                             // a strip key (0.49): the key before's room, moved, and the strip
            Sketch.Key pk = sketchKey(s.prev); int[] pb = basePx(s.prev);
            boolean[] cov = PuppetDraw.covered(s.strip, w, h); double[] map = PuppetDraw.roomMap(s.strip, w, h);
            int[] sites = null, sc = null;
            if (s.edge != null && s.ink != null) { sites = EdgeColours.only(EdgeColours.sites(s.ink, s.inkMw, s.ink.length / s.inkMw, s.inkS, EdgeColours.stepFor(rich), EdgeColours.offFor(rich)), cov, w); sc = EdgeColours.decode(s.edge, sites, s.keyPx, w); if (sc == null) sites = null; }
            int[] base = s.keyPx.clone(); int lim = (w - 1) << 16, limY = (h - 1) << 16;
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (cov[y * w + x]) {
                long rx = Math.round((map[0] * x + map[1] * y + map[2]) * 65536), ry = Math.round((map[3] * x + map[4] * y + map[5]) * 65536);
                base[y * w + x] = Sketch.pixel(pb, w, (int) Math.max(0, Math.min(lim, rx)), (int) Math.max(0, Math.min(limY, ry)));
            }
            s.basePx = base;
            s.sketch = Sketch.strip(pk, Sketch.key(base, null, w, h, null, s.ink, s.inkMw, s.inkS, sites, sc, rich), map, cov, w, h);
        }
        if (s.sketch == null) {
            int[] sites = null, sc = null;
            float[] kf = !s.pics.isEmpty() && s.pics.get(0).t == s.t ? s.pics.get(0).face : null;   // the key picture's own face points (the sender's)
            if (s.edge != null) {
                int[] fs = rich ? new int[0] : EdgeColours.faceSites(kf, w, h); if (EdgeColours.faces(s.edge) != fs.length / 2) fs = new int[0];
                sites = EdgeColours.join(EdgeColours.sites(s.ink, s.inkMw, s.ink.length / s.inkMw, s.inkS, EdgeColours.stepFor(rich), EdgeColours.offFor(rich)), rich ? EdgeColours.rimSites(s.mask, w, h) : fs); sc = EdgeColours.decode(s.edge, sites, s.keyPx, w); if (sc == null) sites = null; }
            s.sketch = Sketch.key(s.keyPx, s.mask, w, h, s.refFace, s.ink, s.inkMw, s.inkS, sites, sc, rich);
        }
        return s.sketch;
    }

    /** The room's pixels of a key as the next strip key reads them: the key as decoded with the person filled from the room around it. */
    private int[] basePx(Seg s) {
        if (s.basePx == null) s.basePx = s.mask != null ? PuppetDraw.fillBackground(s.keyPx, s.mask, w, h, PuppetDraw.keyBlock(w)) : s.keyPx;
        return s.basePx;
    }

    /** Face, body and camera movement of this key's pictures at this time: between two pictures halfway by time, the lips from the mouth
     *  track; all null before the key's first picture. */
    private float[][] pose(Seg s, long ms) {
        Pic a = null, b = null;
        for (Pic p : s.pics) { if (p.t <= ms) a = p; else { b = p; break; } }
        if (a == null) a = b;
        if (a == null) return new float[4][];
        float[] face = a.face, body = a.body, cam = a.cam, gaze = a.gaze;
        if (b != null && b != a && b.t > a.t) {                               // between two recorded pictures: halfway by time
            float f = (float) (ms - a.t) / (b.t - a.t);
            face = lerp(a.face, b.face, f); body = lerp(a.body, b.body, f);
            cam = lerp(a.cam, b.cam, f); gaze = a.gaze == null ? b.gaze : b.gaze == null ? a.gaze : lerp(a.gaze, b.gaze, f);
            if (useMouth && b.mouth != null && face != null && a.face != null && b.face != null)   // the lips between the pictures, as measured (0.42)
                face = MouthTrack.apply(face, MouthTrack.at(ms, a.t, MouthTrack.ratio(a.face), b.t, MouthTrack.ratio(b.face), b.mouth));
        }
        return new float[][]{face, body, cam, gaze};
    }

    private int[] render(Seg s, long ms) {
        float[][] p = pose(s, ms);
        if (p[0] == null && p[1] == null && p[2] == null) return PuppetDraw.draw(s.px, w, h, null, null);
        float[] face = p[0], body = p[1], cam = p[2];
        int[] px = s.px; float[] ref = s.refFace;
        int[] base = PuppetDraw.move(px, w, h, cam);                          // the background follows the camera (shift, turn, zoom); the person is moved by the points
        float[] rf = PuppetDraw.movePoints(ref, w, h, cam), rb = PuppetDraw.movePoints(s.refBody, w, h, cam);
        float[] fs = PuppetDraw.lipsStrongerSafe(ref, face, PuppetDraw.lipGain);
        int[] moved = s.mask != null ? PuppetDraw.warpLayered(base, PuppetDraw.moveMask(s.mask, w, h, cam), PuppetDraw.move(s.room, w, h, cam), w, h, rf, rb, fs, body)
                : PuppetDraw.warp(base, w, h, rf, rb, fs, body);               // without a mask (a key without cut-out): one layer, as in 0.36
        return PuppetDraw.draw(moved, w, h, fs, body);
    }

    private static float[] lerp(float[] a, float[] b, float f) {
        if (a == null) return b;
        if (b == null || a.length != b.length) return a;
        float[] o = new float[a.length];
        for (int i = 0; i < o.length; i++) o[i] = a[i] + (b[i] - a[i]) * f;
        return o;
    }

    static int mix(int p, int q, int a) {          // a/256 of q
        int r = ((p >> 16 & 255) * (256 - a) + (q >> 16 & 255) * a) >> 8, g = ((p >> 8 & 255) * (256 - a) + (q >> 8 & 255) * a) >> 8, b = ((p & 255) * (256 - a) + (q & 255) * a) >> 8;
        return 0xff000000 | r << 16 | g << 8 | b;
    }

    @Override public void close() { }
}
