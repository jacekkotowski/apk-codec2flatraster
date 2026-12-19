package pl.flatraster;

import java.util.ArrayList;
import java.util.List;

/** Plays a Puppet recording as a function of time: frameAt(ms) is the picture to show at that moment. The whole file is decoded first (it is small), so a frame
 *  between two recorded pictures can use both: the points are interpolated (smooth movement at any frame rate, no extra bytes), a new key picture is
 *  cross-faded in over FADE_MS instead of jumping, and the background follows the camera by the movement (shift, turn, zoom) sent with each picture. Pure Java (the natives
 *  of Exact and Points), so it is tested on a computer. */
final class PuppetPlayback implements java.io.Closeable {
    static final int FADE_MS = 600, FPS = 25;   // 25 (0.42, was 12): the mouth track has samples 40 ms apart
    /** false: the lips between pictures by straight lines only (tests, measurements). */
    static volatile boolean useMouth = true;

    /** One recorded picture of a segment (the pictures after one key picture): time, face (30 points) and body (8), in picture pixels, or null; cam: the background's movement {dx, dy, turn, zoom}, the shift in pixels. */
    private static final class Pic { long t; float[] face, body; float[] cam = {0, 0, 0, 1}; MouthTrack.Samples mouth; /* the mouth between the picture before and this one (0.42) */ }
    /** A key picture and the pictures that follow it. ref*: the first face and body points after the key (what the key picture shows). */
    private static final class Seg { long t; int[] px, keyPx, room; byte[] mask; final List<Pic> pics = new ArrayList<>(); float[] refFace, refBody; int idx, baseEntry = -1; byte[] faceData; }
    /** The face album (0.32): every face picture and album entry of the file; a frame shows the one nearest to its points. useAlbum false: key faces only (tests, measurements). */
    private final List<FaceAlbum.Entry> album = new ArrayList<>();
    static volatile boolean useAlbum = true;
    private final java.util.LinkedHashMap<Long, int[]> pasted = new java.util.LinkedHashMap<Long, int[]>(32, 0.75f, true) {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<Long, int[]> e) { return size() > 24; }
    };

    final int w, h;
    private final List<Seg> segs = new ArrayList<>();

    PuppetPlayback(FrvReader r) {
        w = r.width; h = r.height;
        List<FrvReader.Packet> list = new ArrayList<>(r.packets);
        list.sort((a, b) -> Long.compare(a.timeMs, b.timeMs));              // stable: a key picture stays before the points that share its time
        Exact ex = new Exact(w, h); Points pd = new Points(PuppetDraw.SIZES); Ink.Reader ink = new Ink.Reader(w, h);
        try {
            int[] px = new int[w * h]; Seg cur = null;
            for (FrvReader.Packet p : list) {
                if (p.type == FrvWriter.KEY) {
                    if (!ex.decode(FrvWriter.KEY, p.data, px)) continue;
                    cur = new Seg(); cur.t = p.timeMs; cur.px = px.clone(); cur.keyPx = px.clone(); cur.idx = segs.size(); segs.add(cur); pd.reset(); ink.key();
                } else if (p.type == FrvWriter.MASK && cur != null && cur.mask == null && cur.pics.isEmpty()) {   // the key's person mask: two layers (0.37)
                    byte[] m = PuppetDraw.decodeMask(p.data, w, h);
                    if (m != null) { cur.mask = m; cur.room = PuppetDraw.fillBackground(cur.keyPx, m, w, h, PuppetDraw.keyBlock(w)); }
                } else if (p.type == FrvWriter.INK) {                              // the background's lines (0.43): decoded in order, drawn into the key and its room
                    byte[] m = ink.decode(p.data);
                    if (m != null && cur != null && cur.t == p.timeMs && cur.mask != null && cur.pics.isEmpty()) {
                        Ink.draw(cur.px, w, h, m, ink.mw, ink.s, cur.mask); Ink.draw(cur.keyPx, w, h, m, ink.mw, ink.s, cur.mask); Ink.draw(cur.room, w, h, m, ink.mw, ink.s, null);
                    }
                } else if (p.type == FrvWriter.FACE && cur != null && cur.refFace != null && p.data.length > 1) {
                    boolean entry = (p.data[0] & 128) != 0; int ed = p.data[0] & 127;
                    float[] at = entry ? (cur.pics.isEmpty() ? null : cur.pics.get(cur.pics.size() - 1).face) : cur.refFace;   // an entry follows the points of its own picture
                    int[] can = FacePicture.decode(p.data, entry ? cur.faceData : null);
                    if (can == null || at == null) continue;
                    FaceAlbum.Entry e = new FaceAlbum.Entry(); e.key = cur.idx; e.shape = ed; e.canvas = can; e.cw = FacePicture.cw(ed); e.ch = FacePicture.ch(ed);
                    e.pc = FacePicture.ed(ed) == FacePicture.ED ? FaceAlbum.canvasPoints(at, ed) : null;   // the album compares faces at one eye distance
                    if (e.pc != null) { e.d = FaceAlbum.describe(e.pc); album.add(e); }
                    if (!entry) {                                                 // the key's face picture: into the key picture once; the warp, camera movement and cross-fade carry it
                        cur.faceData = p.data; cur.baseEntry = e.pc != null ? album.size() - 1 : -1;
                        double[] m = FacePicture.toCanvas(cur.refFace, ed);
                        if (m != null) FacePicture.pasteCanvas(cur.px, w, h, m, can, e.cw, e.ch);
                    }
                } else if (p.type == FrvWriter.MOUTH && cur != null && !cur.pics.isEmpty() && cur.pics.get(cur.pics.size() - 1).t == p.timeMs) {
                    cur.pics.get(cur.pics.size() - 1).mouth = MouthTrack.decode(p.data, p.timeMs);   // follows the POINTS packet of its picture
                } else if (p.type == FrvWriter.POINTS && cur != null) {
                    int[] present = new int[PuppetDraw.SIZES.length], units = new int[pd.points * 2];
                    if (!pd.decode(p.data, present, units)) continue;
                    Pic c = new Pic(); c.t = p.timeMs;
                    int from = 0;
                    c.face = PuppetDraw.unitsToPixels(units, from, PuppetDraw.SIZES[0], present[0] != 0, w); if (present[0] != 0) from += PuppetDraw.SIZES[0];
                    c.body = PuppetDraw.unitsToPixels(units, from, PuppetDraw.SIZES[1], present[1] != 0, w); if (present[1] != 0) from += PuppetDraw.SIZES[1];
                    if (present[2] != 0) c.cam = PuppetDraw.camFromUnits(units, from * 2, w);
                    if (cur.refFace == null && c.face != null) cur.refFace = c.face;
                    if (cur.refBody == null && c.body != null) cur.refBody = c.body;
                    cur.pics.add(c);
                }
            }
        } finally { ex.close(); pd.close(); ink.close(); }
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
        int[] now = render(segs.get(k), ms);
        long into = ms - segs.get(k).t;
        if (k > 0 && into < FADE_MS) {                                        // the previous key picture goes on moving while the new one fades in
            int[] old = render(segs.get(k - 1), ms);
            int a = (int) (256 * into / FADE_MS);
            for (int i = 0; i < now.length; i++) now[i] = mix(old[i], now[i], a);
        }
        return now;
    }

    private int[] render(Seg s, long ms) {
        Pic a = null, b = null;
        for (Pic p : s.pics) { if (p.t <= ms) a = p; else { b = p; break; } }
        if (a == null) a = b;
        if (a == null) return PuppetDraw.draw(s.px, w, h, null, null);
        float[] face = a.face, body = a.body, cam = a.cam;
        if (b != null && b != a && b.t > a.t) {                               // between two recorded pictures: halfway by time
            float f = (float) (ms - a.t) / (b.t - a.t);
            face = lerp(a.face, b.face, f); body = lerp(a.body, b.body, f);
            cam = lerp(a.cam, b.cam, f);
            if (useMouth && b.mouth != null && face != null && a.face != null && b.face != null)   // the lips between the pictures, as measured (0.42)
                face = MouthTrack.apply(face, MouthTrack.at(ms, a.t, MouthTrack.ratio(a.face), b.t, MouthTrack.ratio(b.face), b.mouth));
        }
        int[] px = s.px; float[] ref = s.refFace;
        int pick = useAlbum && s.refFace != null && face != null ? FaceAlbum.choose(album, face, s.idx) : -1;
        if (pick >= 0 && pick != s.baseEntry) {                                // a face from the album is nearer: paste it into the key picture and warp from its points
            FaceAlbum.Entry e = album.get(pick);
            double[] m = FacePicture.toCanvas(s.refFace, e.shape);
            if (m != null) {
                long id = ((long) s.idx << 20) | pick;
                int[] pb = pasted.get(id);
                if (pb == null) { pb = s.keyPx.clone(); FacePicture.pasteCanvas(pb, w, h, m, e.canvas, e.cw, e.ch); pasted.put(id, pb); }
                px = pb; ref = FacePicture.mapPoints(e.pc, FacePicture.toPicture(m));
            }
        }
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
