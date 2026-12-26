package pl.flatraster;

/** Ink lines on the Puppet background (0.43): thin dark lines for the room's strong edges over the coarse colour room, so a door, a shelf or a window
 *  is recognisable for a few bytes. The edges, what is kept from the last key and the packet are in jni/ink.h; this class is the sender's state
 *  (the last line map, which the player holds too) and the player's side. The player darkens the lines into the key picture and its room, so the
 *  camera movement, the cross-fade and the smooth enlarging carry them with no drawing of their own. */
final class Ink {
    /** A fresh line map over this many bytes drops its shorter fragments until it fits (a busy room; the change from the last key is usually far less). */
    static final int MAX_BYTES = 800;          // 0.46.1: 400 before; lines are the room's only shapes in Sketch (PLAN.md "Room lines for Sketch")
    /** The byte cap and the map's long side in use (MAX_BYTES and 160 unless a measurement changes them). */
    static int maxBytes = MAX_BYTES, mapLong = 320;
    /** With the person's own lines (Sketch, 0.47): faces need about 1.2 to 2.2 KB fresh at 320 x 240 (PLAN.md "Edges of the person"). */
    static final int MAX_BYTES_PERSON = 2500;
    /** Line pixels keep this much of their colour, in 1/256. */
    static final int DARK = 115;

    /** The line map is the picture's size divided by the smallest whole number that brings its long side to 160 pixels or less (where it was
     *  measured; 0.43 halved, so 360 x 480 got 90 x 120 and lost most lines). */
    static int scale(int w, int h) { return scale(w, h, false); }
    /** rich (Sketch detail Rich): the map at the picture's own size up to RICH_LONG. */
    static int scale(int w, int h, boolean rich) { int l = rich ? RICH_LONG : mapLong; return Math.max(1, (Math.max(w, h) + l - 1) / l); }
    static final int RICH_LONG = 480;
    /** The byte cap of a fresh rich map (room and body; the face has its own packet). */
    static int richBytes = 3500;
    /** Of richBytes, for the next picture (PuppetEncoder.light, 0.57). */
    float part = 1;

    /** A line map found by a net for the next rich picture (mw x mh: 64 a line, 128 set in all when it replaces the edge finder), or null. */
    byte[] net;

    final int w, h, s, mw, mh;
    /** Sketch: the person's own lines too (faces, hair, glasses, clothes), traced with the person's own thresholds (jni/ink.h INK_P_K10). */
    boolean person;
    private final byte[] prev;
    private boolean have;

    final boolean rich;
    Ink(int w, int h) { this(w, h, false); }
    Ink(int w, int h, boolean rich) { this.w = w; this.h = h; this.rich = rich; s = scale(w, h, rich); mw = (w + s - 1) / s; mh = (h + s - 1) / s; prev = new byte[mw * mh]; }

    /** The INK packet for a key picture, or null (no person mask: lines would land on the person; the next key then starts afresh).
     *  rgba: the frame as the models saw it (ow x oh); mask: the picture's person mask (w x h, 1 = person); cam: the background's movement since the
     *  last key picture {dx, dy, turn, zoom} (ShiftEstimator, measured gw pixels wide), or null. */
    byte[] encode(byte[] rgba, int ow, int oh, byte[] mask, float[] cam, int gw) { return encode(rgba, ow, oh, mask, cam, gw, null); }

    /** As encode; keep (w x h, or null): what the key before already shows (a strip key, 0.49), where the lines stay as they were, moved. */
    byte[] encode(byte[] rgba, int ow, int oh, byte[] mask, float[] cam, int gw, boolean[] keep) {
        if (rgba == null || mask == null) { have = false; return null; }
        byte[] m = new byte[mw * mh];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (mask[y * w + x] != 0) m[(y / s) * mw + x / s] = (byte) (person ? mask[y * w + x] == 4 ? 4 : 2 : 1);
        if (keep != null && have) for (int y = 0; y < mh; y++) for (int x = 0; x < mw; x++) {     // a cell is kept if its middle is
            int px = Math.min(w - 1, x * s + s / 2), py = Math.min(h - 1, y * s + s / 2); if (keep[py * w + px] && m[y * mw + x] == 0) m[y * mw + x] = 3;
        }
        byte[] nt = net; if (rich && nt != null && nt.length == m.length) for (int i = 0; i < m.length; i++) m[i] |= (byte) (nt[i] & 0xc0);
        byte[] out = new byte[mw * mh * 2 + 64];   // more than any cap
        int r = Exact.encodeInk(rgba, ow, oh, m, mw, mh, prev, have, guess(cam, gw, mw, have), rich ? (int) (richBytes * part) : person ? Math.max(maxBytes, MAX_BYTES_PERSON) : maxBytes, out);
        if (r < 0) { have = false; return null; }
        have = true;
        return java.util.Arrays.copyOf(out, r);
    }

    /** The camera movement as the delta's movement (jni/flatmove.h: present to last, line-map pixels). ShiftEstimator gives last to present:
     *  key point p is seen at c + zoom R(turn) (p - c) + d, so present x came from c + R(-turn) (x - c - d) / zoom. */
    static byte[] guess(float[] cam, int gw, int mw, boolean have) {
        byte[] g = new byte[4];
        if (!have || cam == null || gw <= 0) return g;
        double k = mw / (double) gw, dx = cam[0] * k, dy = cam[1] * k, t = cam[2], s = 1 / Math.max(0.5, cam[3]), c = Math.cos(t), n = Math.sin(t);
        double[] v = {-s * (c * dx + n * dy), -s * (-n * dx + c * dy), -t * 256, (s - 1) * 512};
        for (int i = 0; i < 4; i++) g[i] = (byte) Math.max(-127, Math.min(127, Math.round(v[i])));
        return g;
    }

    /** The line map both sides hold after the last packet (mw x mh, 1 = line), or null. */
    byte[] map() { return have ? prev.clone() : null; }

    /** The player's side: decodes the INK packets of a file in order. A change needs the line map of the key before; a key whose INK packet is
     *  missing or damaged breaks the chain until the next fresh map, so lines are never drawn from a wrong base. */
    static final class Reader implements java.io.Closeable {
        final int s, mw, mh;
        private final Exact ex; private final int[] px;
        private boolean ok, got;
        Reader(int w, int h) { this(w, h, false); }
        Reader(int w, int h, boolean rich) { s = scale(w, h, rich); mw = (w + s - 1) / s; mh = (h + s - 1) / s; ex = new Exact(mw, mh); px = new int[mw * mh]; }
        /** At every key picture, before its INK packet. */
        void key() { if (!got) ok = false; got = false; }
        /** The line map (mw x mh, 1 = line) of one INK packet, or null. */
        byte[] decode(byte[] d) {
            if (d == null || d.length < 2 || (d[0] & 255) > 1) { ok = false; return null; }
            boolean change = d[0] == 1;
            if (change && !ok) return null;
            if (!ex.decode(change ? FrvWriter.DELTA : FrvWriter.KEY, java.util.Arrays.copyOfRange(d, 1, d.length), px)) { ok = false; return null; }
            ok = true; got = true;
            byte[] m = new byte[mw * mh];
            for (int i = 0; i < m.length; i++) m[i] = (byte) ((px[i] & 255) > 127 ? 1 : 0);
            return m;
        }
        @Override public void close() { ex.close(); }
    }

    /** Darkens the line pixels of map (mw wide, s picture pixels a map pixel) into px (w x h), outside the person (mask 1, or null for none). */
    static void draw(int[] px, int w, int h, byte[] map, int mw, int s, byte[] mask) {
        if (px == null || map == null) return;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            if (map[(y / s) * mw + x / s] == 0 || (mask != null && mask[i] != 0)) continue;
            int c = px[i];
            px[i] = (c & 0xff000000) | (((c >> 16 & 255) * DARK >> 8) << 16) | (((c >> 8 & 255) * DARK >> 8) << 8) | ((c & 255) * DARK >> 8);
        }
    }
}
