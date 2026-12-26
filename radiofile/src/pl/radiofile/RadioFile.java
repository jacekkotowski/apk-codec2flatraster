package pl.radiofile;

/** Any file up to 100 kB as sound for a voice radio, and back. One way, with spare frames, so no answer is needed: the receiver has the file as soon as
 *  enough frames came through, whichever they are. No Android code here (that is RadioPort), so it runs in computer tests. README.md has the figures. */
public final class RadioFile {
    /** The speeds. MEDIUM, ROBUST and WEAK are FreeDV's DATAC1, DATAC3 and DATAC4 with the frames of Codec2 Recorder's Files tab (its Fast, Robust and
     *  Very robust), so the two understand each other. FAST is this library's own. */
    public static final int FAST = 0, MEDIUM = 1, ROBUST = 2, WEAK = 3, MODES = 4;
    public static final int FS = 8000, MAX_FILE = 100 * 1024;
    private static final int[] BURST = {2, 4, 4, 4}; // frames in a burst: sender and receiver must agree

    public interface Out { void write(short[] s, int n) throws Exception; }
    public interface Stop { boolean now(); }

    /** The modems keep much on the stack: run senders and receivers on a thread made here. */
    public static Thread thread(Runnable r, String name) { return new Thread(null, r, name, 8 << 20); }

    /** A steady tone: opens the transmitter's VOX before the data, and serves for setting the level. */
    public static void tone(Out out, double seconds, double amp) throws Exception {
        short[] b = new short[800]; int total = (int) (seconds * FS);
        for (int done = 0; done < total; done += b.length) {
            int n = Math.min(b.length, total - done);
            for (int i = 0; i < n; i++) { double fade = Math.min(1, Math.min(done + i, total - done - i) / 80.0); b[i] = (short) (amp * fade * Math.sin(2 * Math.PI * 1500 * (done + i) / FS)); }
            out.write(b, n);
        }
    }

    private static final double[] LONG = new double[MODES]; private static final int[] BYTES = new int[MODES];
    /** Seconds on air for a file of this size; extraPct is the share of spare frames. */
    public static synchronized double seconds(int mode, int nameBytes, long bytes, int extraPct) {
        if (BYTES[mode] == 0) {
            long h = Modem.open(mode, BURST[mode]); if (h == 0) throw new IllegalStateException("the modem did not start");
            LONG[mode] = (BURST[mode] * Modem.frameN(h) + 4.0 * Modem.stepN(h)) / FS; BYTES[mode] = Modem.payload(h) - Fountain.HEAD; Modem.close(h);
        }
        long k = (9 + Math.min(nameBytes, Fountain.MAX_NAME) + bytes + BYTES[mode] - 1) / BYTES[mode];
        return 1 + bursts(mode, k, extraPct) * LONG[mode];
    }
    private static long bursts(int mode, long k, int extraPct) { return (k + (k * extraPct + 99) / 100 + BURST[mode] - 1) / BURST[mode]; } // whole bursts: the places left carry more spare frames

    public static final class Sender implements AutoCloseable {
        private final long h; private final int mode; private final Fountain.Tx tx; private final short[] buf;
        /** Frames the file itself needs, frames that will be sent, frames sent so far. */
        public final int needed, frames; public volatile int sent;
        public final double seconds;

        public Sender(int mode, String name, byte[] file, int extraPct) {
            if (file.length > MAX_FILE) throw new IllegalArgumentException("the file is larger than 100 kB");
            h = Modem.open(mode, BURST[mode]); if (h == 0) throw new IllegalStateException("the modem did not start");
            this.mode = mode; tx = new Fountain.Tx(name, file, Modem.payload(h), (int) (System.nanoTime() ^ file.length * 31L));
            buf = new short[Math.max(Modem.frameN(h), 2 * Modem.stepN(h))]; needed = tx.k; frames = (int) bursts(mode, needed, extraPct) * BURST[mode];
            seconds = seconds(mode, name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length, file.length, extraPct);
        }
        /** Plays the whole transmission into out. With repeat it goes on with new spare frames until stopped. */
        public void run(Out out, Stop stop, boolean repeat) throws Exception {
            tone(out, 1.0, 8000); int index = 0, burst = BURST[mode];
            while (!stop.now() && (repeat || index < frames) && index + burst <= 65536) {
                out.write(buf, Modem.edge(h, false, buf));
                for (int i = 0; i < burst && !stop.now(); i++) { out.write(buf, Modem.frame(h, tx.frame(index++), buf)); sent = index; }
                int end = Modem.edge(h, true, buf); out.write(buf, end);
                java.util.Arrays.fill(buf, (short) 0); out.write(buf, 3 * Modem.stepN(h) - end); // the closing may run a little into the silence
            }
        }
        @Override public void close() { Modem.close(h); }
    }

    /** Listens for all speeds at once, so the two sides need not agree on one. */
    public static final class Receiver implements AutoCloseable {
        private final long[] h = new long[MODES]; private final byte[][] out = new byte[MODES][]; private final Fountain.Rx[] rx = new Fountain.Rx[MODES]; private final int[] payload = new int[MODES];
        /** What is being heard: the speed (-1: nothing yet), its frames so far and those needed, whether the modem holds a signal, and how strong it is. */
        public volatile int mode = -1, got, needed, framesOk; public volatile boolean sync; public volatile float snr;
        /** The last whole file. */
        public volatile String name; public volatile byte[] file;

        public Receiver() {
            for (int m = 0; m < MODES; m++) {
                h[m] = Modem.open(m, BURST[m]); if (h[m] == 0) { close(); throw new IllegalStateException("the modem did not start"); }
                payload[m] = Modem.payload(h[m]); out[m] = new byte[payload[m] * 8]; rx[m] = new Fountain.Rx(payload[m]);
            }
        }
        /** Give it the microphone's samples as they come. True when a new file has just been completed: name and file hold it. */
        public boolean feed(short[] s, int n) {
            boolean fresh = false;
            for (int m = 0; m < MODES; m++) {
                int f = Modem.receive(h[m], s, n, out[m]);
                for (int i = 0; i < f; i++) {
                    framesOk++; byte[] before = rx[m].file;
                    if (rx[m].add(java.util.Arrays.copyOfRange(out[m], i * payload[m], (i + 1) * payload[m])) && rx[m].file != before) { name = rx[m].name; file = rx[m].file; fresh = true; }
                }
                if (f > 0) { mode = m; snr = Modem.snr(h[m]); }
            }
            if (mode >= 0) { got = rx[mode].got(); needed = rx[mode].needed(); if (rx[mode].done) got = needed; sync = Modem.sync(h[mode]); }
            else { boolean any = false; for (long x : h) any |= Modem.sync(x); sync = any; }
            return fresh;
        }
        @Override public void close() { for (int m = 0; m < MODES; m++) if (h[m] != 0) { Modem.close(h[m]); h[m] = 0; } }
    }
    private RadioFile() {}
}
