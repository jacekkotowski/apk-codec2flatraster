package pl.flatraster;

/** A ceiling on a Puppet recording's rate (0.52, for a radio link): a credit of bytes grows with time and shrinks with each packet. In debt, what
 *  can wait waits: the face's regular refreshes first, then those after a turn of the head and full pictures between the regular ones. The regular full pictures and the points always go, so
 *  the average meets the limit as long as those fit in it (about 5 kbit/s with the voice). Pure Java. */
final class RateLimit {
    /** The voice's share (measured on the owner's recording: 1.10 kbit/s) and a packet's header in the file, bytes. */
    static final int VOICE_BPS = 1100, HEADER = 7;
    /** Seconds of the rate that may be saved up, and the debt in seconds under which a full picture out of turn still goes. */
    static final double SAVE = 4, EXTRA = 1.5;
    private double credit; private long at = Long.MIN_VALUE; private double perSec;

    /** The time now; bps the limit with the voice, 0 for none. */
    void at(long ms, int bps) {
        double p = bps <= 0 ? 0 : Math.max(200, (bps - VOICE_BPS) / 8.0);
        if (at == Long.MIN_VALUE || p != perSec) credit = SAVE * p; else credit = Math.min(SAVE * p, credit + (ms - at) / 1000.0 * p);
        at = ms; perSec = p;
    }
    void sent(int bytes) { credit -= bytes + HEADER; }
    /** Seconds of the rate owed (negative: saved up); 0 without a limit. */
    double debt() { return perSec == 0 ? 0 : -credit / perSec; }
    boolean fine() { return perSec == 0 || credit > 0; }
    boolean extra() { return perSec == 0 || credit > -EXTRA * perSec; }
}
