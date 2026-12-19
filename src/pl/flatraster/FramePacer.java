package pl.flatraster;

/** Which camera frames become pictures (0.41). Pictures are due at a steady rate (next due = last due + interval) and each is the frame nearest its due
 *  time: a frame is taken once it is less than half a camera frame before the due time. Until 0.40 a picture waited for the first frame at least one
 *  interval after the last picture, so on a 15-a-second camera 6 pictures a second came every 200 ms (5 a second). Pure Java, tested on a computer. */
final class FramePacer {
    private long dueNs = Long.MIN_VALUE, lastFrameNs = Long.MIN_VALUE, periodNs;

    /** A camera frame taken at takenNs (sensor time); true if it is to be a picture at `fps` pictures a second. */
    boolean take(long takenNs, double fps) {
        long iv = (long) (1e9 / fps);
        if (lastFrameNs != Long.MIN_VALUE) {
            long d = takenNs - lastFrameNs;
            if (d > 0 && d < 500_000_000L) periodNs = periodNs == 0 ? d : (3 * periodNs + d) / 4;   // the camera's frame spacing, smoothed
        }
        lastFrameNs = takenNs;
        if (dueNs == Long.MIN_VALUE) dueNs = takenNs;
        if (takenNs < dueNs - Math.min(periodNs, iv) / 2) return false;
        dueNs += iv;
        if (dueNs < takenNs) dueNs = takenNs + iv / 2;     // fell behind (a stall): start again from now, no burst of pictures
        return true;
    }
}
