package pl.flatraster;

import android.content.Context;
import android.media.Image;

/** Records the "puppet" stream: a posterized key picture (the Exact coder) at the start and every keySeconds, and between them only the
 *  landmark points of the face and the upper body, found by MediaPipe's neural models on the camera frame, coded with the point coder.
 *  See FrvWriter for the packet layout. The receiver draws the key picture faded with the puppet over it. */
final class PuppetEncoder implements PictureEncoder, CameraAware {
    /** Coordinates are integer units of width / UNITS across the picture, in both directions. */
    static final int UNITS = PuppetDraw.UNITS;
    private final Exact ex;
    /** Sketch detail (the setting): Rich sends lines and colours from the camera's full frame, the face's own lines (FaceLines) and the pupils;
     *  off is "Fewest bytes", the stream of 0.50. Read when a recording starts (rich). */
    static volatile boolean richDetail = true;
    /** The person mask's edge set by colour (0.48.8); not needed with a finer mask (multiclass segmentation, tools/cues). */
    private String netNote;                                       // 0.52: how long the light nets took for the last full picture
    final boolean rich = richDetail && sketch;
    private final Points points = new Points(rich ? PuppetDraw.SIZES_RICH : PuppetDraw.SIZES);
    private final FaceLines.Writer fine = new FaceLines.Writer();
    private int[] keyPx; private float[] keyRef; private long lastFineMs = -1; private int fineCount, fineBytes;   // the key as the player has it, and its face points
    private final Landmarks marks;
    private final PictureEncoder.Sink sink;
    private final long flat, keyMs;
    private final int w, h;
    private long lastKeyMs = -1;
    private boolean forceKey = true;
    /** The Full picture when the head turns setting (0.37, on by default): a key picture also when the head has turned or bent away from the key's
     *  (PuppetDraw.stretch above PuppetDraw.STRETCH_KEY), at least max(TURN_GAP_MS, a quarter of the key interval) after the last one. */
    static volatile boolean turnKeys = true;
    static final long TURN_GAP_MS = 2000;
    /** 0.48.5: a key picture also when the camera has panned so far that PuppetDraw.PAN_SHARE of the view lies outside the key picture, at least
     *  PAN_GAP_MS after the last key. Before, a pan waited for the key interval and the player smeared the key's edge across the new view. */
    static final long PAN_GAP_MS = 1000;
    /** 0.49.1: a strip key may come this soon after the last key (a strip is cheap; a fast pan leaves less of the picture new each time). */
    static final long STRIP_GAP_MS = 500;
    static final int SHIFT_RANGE = 10;                           // grey pixels searched each way for the background's movement, around where it should be (0.49.1)
    private float[] lastMove;                                    // the background movement sent with the last picture
    private boolean panDue;
    private int panKeyCount;
    /** 0.48.7: a key picture also when the key had no face and a face is seen again (at least FACE_GAP_MS after it): since 0.48.6 a key with
     *  no face has no person, and nothing else asked for a new key before the key interval. A face seen within FACE_KEEP_MS still joins the
     *  person mask in a frame where the face model missed it. */
    static final long FACE_GAP_MS = 1000, FACE_KEEP_MS = 1500;
    private boolean faceBack;
    /** Rich (0.55): a full picture also when the face has been gone this long (once until a face is seen again), and sooner for one come back. The
     *  key kept the person on the screen for up to 8 s after the camera had turned away from them (the owner's 0.54 recordings). */
    static int GONE_MS = 600, BACK_MS = 400;
    /** Gone: what stood where the face was last seen differs by more than GONE_CHANGE grey levels (faceChange), or no face for GONE_LONG_MS. On test
     *  clips a pan away gives 33 to 60, a face the model only missed 2 to 26. */
    static float GONE_CHANGE = 29; static int GONE_LONG_MS = 2000;
    /** The room's movement is believed with a person in the key when it leaves at most FIT_MAX grey levels and FIT_SHARE of the difference without
     *  it (real pans 2 to 21 and 0.03 to 0.6; a change of brightness 35 to 63); a room more than FIT_LOST off in two pictures needs a new key. */
    static float FIT_MAX = 22, FIT_SHARE = 0.7f, FIT_LOST = 30;
    /** A face come back stands still when it moved less than this part of the picture since the picture before; waited for this long at most. */
    static float STEADY = 0.04f; static int BACK_WAIT_MS = 700;
    private long backMs = -1; private float[] backWas;
    private float roomFit; private int lostRow; private float[] goodMove;   // goodMove: the last movement believed since the key
    /** The part of the view a key with a person may leave uncovered before a pan key (Rich, 0.55). */
    static float personPan = 0.2f; static int PERSON_PAN_MS = 2500;   // that long after the key; then PAN_SHARE as without a person
    private boolean faceGone, goneDone; private int goneKeyCount;
    private byte[] recentGrey;                                    // the grey picture the face was last seen in
    /** How much the place of the face last seen has changed since (mean difference in grey levels, the mean brightness taken out): small when the
     *  model only missed a face that is still there. */
    private double faceChange() {
        if (recentGrey == null || last.grey == null || recentGrey.length != last.grey.length) return 255;
        int gw = last.gw, gh = last.gh; float x0 = 9, y0 = 9, x1 = -9, y1 = -9;
        for (int i = 0; i < recentFace.length; i += 2) { x0 = Math.min(x0, recentFace[i]); x1 = Math.max(x1, recentFace[i]); y0 = Math.min(y0, recentFace[i + 1]); y1 = Math.max(y1, recentFace[i + 1]); }
        int a = Math.max(0, (int) (x0 * gw)), b = Math.min(gw, (int) Math.ceil(x1 * gw)), c = Math.max(0, (int) (y0 * gh)), d = Math.min(gh, (int) Math.ceil(y1 * gh)); double m = 0, s = 0; int n = 0;
        for (int y = c; y < d; y++) for (int x = a; x < b; x++) { m += (last.grey[y * gw + x] & 255) - (recentGrey[y * gw + x] & 255); n++; }
        if (n == 0) return 255; m /= n;
        for (int y = c; y < d; y++) for (int x = a; x < b; x++) s += Math.abs((last.grey[y * gw + x] & 255) - (recentGrey[y * gw + x] & 255) - m);
        return s / n;
    }
    private byte[] keyOut; private float[] outAt = {0, 0, 1};     // the key's person on the grey picture, widened (non-zero), and how the face has moved it since: shift, scale
    private int faceKeyCount;
    private float[] recentFace; private long recentFaceMs = Long.MIN_VALUE / 2;
    private float[] keyFace;                                     // the face points (picture fractions) sent with the key picture
    private boolean turnDue;                                     // the last frame's face is stretched too far from the key's: the next picture is a key
    private int turnKeyCount;
    private Landmarks.Result last = new Landmarks.Result();
    private int pointsBytes, keyBytes, faceBytes, pictures;
    /** Sketch (0.46): keys as coarse colour squares only and no face picture; the player draws ink and watercolour (Sketch). */
    static volatile boolean sketch = true;
    private byte[] facePacket; private int coarseHead;           // the key's face picture, made before the key so the key leaves out what it covers (0.45)
    private boolean faceDue;                                     // a key picture was just sent: its face picture follows the points
    private byte[] keyGrey; private int keyGw, keyGh; private int[] keyBox;      // the key frame's grey picture and the person's box in it (grey pixels), for the background movement
    private volatile String keyNote = "no key picture yet", pointsNote = "no frame yet", faceNote = "no face picture yet";

    PuppetEncoder(Context ctx, long flat, int w, int h, int keySeconds, PictureEncoder.Sink sink) {
        this.flat = flat; this.w = w; this.h = h; this.sink = (type, t, d) -> { rate.sent(d.length); sink.video(type, t, d); }; this.keyMs = Math.max(1, keySeconds) * 1000L; ink = new Ink(w, h, rich);
        ex = new Exact(w, h);
        try { marks = new Landmarks(ctx); } catch (RuntimeException | UnsatisfiedLinkError | NoClassDefFoundError e) {
            ex.close(); points.close();
            throw new IllegalStateException("The puppet models can't start on this phone (" + e.getMessage() + "). They need a 64-bit ARM phone.");
        }
    }

    @Override public int codec() { return FrvWriter.PUPPET; }
    @Override public String describe() { return "Puppet " + w + "x" + h + ", " + keyNote + ", " + (inkKeys > 0 ? "lines with " + inkKeys + " keys (" + inkChanges + " as changes), " + inkBytes + " B, " : "") + (edgeBytes > 0 ? "colours beside the lines " + edgeBytes + " B, " : "") + faceNote + (fineCount > 0 ? ", face lines " + fineCount + " times, " + fineBytes + " B (lines " + fine.inkBytes + ", colours " + fine.colourBytes + ")" : "") + ", " + (netNote != null ? netNote + ", " : "") + pointsNote + ", " + pictures + " pictures" + (beside > 0 ? " (" + besidePics + " taken while " + beside + " full ones were made)" : "") + ", " + turnKeyCount + " key pictures for a turned head, " + panKeyCount + " for a pan (" + stripKeyCount + " as strips" + (stripRefused > 0 ? ", " + stripRefused + " whole: the room did not fit" : "") + (lightCount > 0 ? ", " + lightCount + " light, " + sharpCount + " made sharp after" : "") + "), " + faceKeyCount + " for a face seen again, " + goneKeyCount + " for a face gone, face " + (last.face != null ? "found" : "not found") + ", body " + (last.body != null ? "found" : "not found")
            + (detectN > 0 ? ", points take " + detectSum / detectN + " ms (longest " + detectMax + "), longest gap " + maxGapMs + " ms" : "")
            + (mouthTrack ? ", mouth: " + mouthGiven + " frames, " + mouthFaces + " with a face" + (mouthCount > 0 ? " (" + mouthSum / mouthCount + " ms each, " + mouthSkipped + " left out while busy)" : "") + ", " + mouthSent + " sent, " + mouthBytes + " B"
               + (useShared ? ", using the pictures' face model" + (marks.mouthErr != null ? " (its own failed: " + marks.mouthErr + ")" : " (its own found no face)") : "") + (mouthNote != null ? ", " + mouthNote : "") : "")
            + ", camera delay " + CameraSource.lastLagMs + " ms" + (AudioCapture.micShiftMs != Long.MIN_VALUE ? ", microphone stamp " + AudioCapture.micShiftMs + " ms" : ", no microphone stamp"); }

    /** A full picture made beside the pictures that follow it (Rich with the light nets, 0.56): its nets, cut-out and lines take 0.3 to 0.5 s on
     *  the owner's phone, and each one stopped the movement for that long. job: the full picture's coding, on a thread of its own from a copy of
     *  the filter's picture (snap); while it runs this encoder's state is the job's alone, and the pictures taken meanwhile only have their points
     *  found (waiting) and are coded after it, each with its own time. */
    private java.util.concurrent.Future<?> job; private long snap; private Shot shot; private java.io.IOException failed;
    private static final class Shot { Landmarks.Result r; long t; }
    private final java.util.ArrayList<Shot> waiting = new java.util.ArrayList<>();
    private java.util.concurrent.ExecutorService coder;
    private int beside, besidePics; private boolean pointsOnly;
    /** On a computer: a full picture takes as long as this many pictures, whatever its real time (-1: as long as it takes). */
    static int holdPictures = -1;

    private void finishJob() throws java.io.IOException {
        java.util.concurrent.Future<?> j = job; job = null;
        java.util.ArrayList<Shot> w = new java.util.ArrayList<>(waiting); waiting.clear();
        try { j.get(); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new java.io.IOException("interrupted"); }
        catch (java.util.concurrent.ExecutionException e) { Throwable c = e.getCause(); throw c instanceof java.io.IOException ? (java.io.IOException) c : new java.io.IOException("the full picture failed: " + c, c); }
        turnDue = panDue = faceBack = faceGone = sharpDue = fineTurned = false; besidePics += w.size();
        pointsOnly = true;                                                     // no full picture from these: they have no cut-out, and the filter may be at work on its next picture (0.57)
        try { for (Shot q : w) { last = q.r; seen(q.t); picture(flat, q.t); } } finally { pointsOnly = false; }
    }
    /** The present result's face into what is remembered of the face last seen. */
    private void seen(long timeMs) { if (last.face != null) { recentFace = last.face; recentFaceMs = timeMs; recentGrey = last.grey; faceGone = false; } }
    private void timed(long d0, long timeMs) {
        long ms = (System.nanoTime() - d0) / 1_000_000; detectSum += ms; detectN++; detectMax = Math.max(detectMax, ms);
        if (lastFrameMs >= 0 && timeMs - lastFrameMs > maxGapMs) maxGapMs = timeMs - lastFrameMs;
        lastFrameMs = timeMs;
    }

    @Override public void cameraFrame(Image img, int rotation, boolean mirror, long timeMs) {
        shot = null;
        if (job != null && (holdPictures < 0 ? job.isDone() : waiting.size() >= holdPictures)) try { finishJob(); } catch (java.io.IOException e) { failed = e; }
        if (job != null) {                                                     // the full picture is still being made: only this picture's points
            long d0 = System.nanoTime(); Shot q = new Shot(); q.t = timeMs;
            try { q.r = marks.detect(img, rotation, mirror, timeMs, false, false); } catch (Throwable e) { q.r = new Landmarks.Result(); }
            q.r.rgba = null; timed(d0, timeMs); shot = q; return;
        }
        turnDue = turnKeys && lastKeyMs >= 0 && timeMs - lastKeyMs >= Math.max(sketch ? 2 * TURN_GAP_MS : TURN_GAP_MS, keyMs / 4)
                && (sketch ? PuppetDraw.keyNeeded(inPixels(keyFace), inPixels(last.face), PuppetDraw.STRETCH_KEY_SKETCH, PuppetDraw.SCALE_KEY_SKETCH)
                           : PuppetDraw.keyNeeded(inPixels(keyFace), inPixels(last.face)));
        boolean stripMay = sketch && stripRun < PuppetDraw.STRIP_MAX && !keyPerson && last.face == null && timeMs - recentFaceMs > FACE_KEEP_MS;
        panDue = lastKeyMs >= 0 && timeMs - lastKeyMs >= (stripMay ? STRIP_GAP_MS : PAN_GAP_MS) && lastMove != null
                && PuppetDraw.uncovered(lastMove, keyGw, keyGh) > (rich && keyOut != null && timeMs - lastKeyMs < PERSON_PAN_MS ? personPan : PuppetDraw.PAN_SHARE);
        if (rich && lostRow >= 2 && timeMs - lastKeyMs >= PAN_GAP_MS) panDue = true;
        faceBack = lastKeyMs >= 0 && keyFace == null && last.face != null && timeMs - lastKeyMs >= (rich ? BACK_MS : FACE_GAP_MS);   // last: the frame before this one
        if (last.face != null) goneDone = false;
        if (rich) {                                                            // a face come back with the camera still turning: wait for it to stand, a key from the middle of the turn is wrong at once
            if (last.face == null) backMs = -1; else if (backMs < 0) backMs = lastFrameMs;
            boolean steady = last.face != null && backWas != null && Math.hypot((last.face[0] + last.face[6] - backWas[0] - backWas[6]) / 2, (last.face[1] + last.face[7] - backWas[1] - backWas[7]) / 2) < STEADY;
            backWas = last.face; if (faceBack && !steady && timeMs - backMs < BACK_WAIT_MS) faceBack = false;
        }
        faceGone = rich && !goneDone && (keyFace != null || keyOut != null) && last.face == null && timeMs - lastKeyMs >= FACE_GAP_MS
                && (timeMs - recentFaceMs >= GONE_LONG_MS || timeMs - recentFaceMs >= GONE_MS && faceChange() > GONE_CHANGE);
        rate.at(timeMs, rich ? limitBps : 0);
        fineTurned = rich && lastFineMs >= 0 && timeMs - lastFineMs >= FINE_GAP_MS && rate.extra() && PuppetDraw.stretch(fineFace, last.face) > fineTurn;
        // 0.57: sharp again once the camera stands
        if (!light || Math.hypot(goodVx, goodVy) >= STAND_SPEED) standMs = timeMs;
        sharpDue = light && timeMs - standMs >= STAND_MS && rate.debt() < SHARP_DEBT;
        boolean turning = rich && limitBps > 0 && last.face == null && Math.hypot(goodVx, goodVy) >= LIGHT_SPEED && rate.debt() < LIGHT_DEBT;   // light ones may go deeper into debt: with what they cost it gets no deeper than after a whole one
        deep = !rate.extra();
        if (deep) { turnDue = false; if (!turning) { panDue = false; faceGone = false; } }      // the rate limit (0.52): full pictures between the regular ones wait, but not that for a face come back (0.53: it stood in the wrong room for 3 s)
        marks.wantPerson = !rich || lastKeyMs < 0 || last.face != null || (recentFace != null && timeMs - recentFaceMs <= FACE_KEEP_MS);   // 0.53: no cut-out net for a room alone
        boolean keyDue = forceKey || lastKeyMs < 0 || timeMs - lastKeyMs >= keyMs || turnDue || panDue || faceBack || faceGone || sharpDue;      // the person mask is only needed for a key picture
        long d0 = System.nanoTime(); marks.later = rich;
        try { last = marks.detect(img, rotation, mirror, timeMs, keyDue, rich && (keyDue || lastFineMs < 0 && keyFace != null || fineTurned || (timeMs - lastFineMs >= FaceLines.everyMs && rate.fine()))); pointsNote = "points ok"; }
        catch (Throwable e) { last = new Landmarks.Result(); pointsNote = "POINTS FAILED: " + e; }   // a frame the models fail on counts as "nobody found", and the status line says why
        if (last.face != null) seen(timeMs);
        else if (rich) faceBack = false;                                       // 0.55: gone again in this very frame: a key without the face would need another at once
        timed(d0, timeMs);
    }
    // Timing for the status line (0.40): how long the face and body models take per picture, the longest gap between pictures, and how much later
    // the app received the picture than the camera took it. Pictures went missing on the owner's phone (gaps of 400 ms at 6 a second).
    private long detectSum, detectN, detectMax, lastFrameMs = -1, maxGapMs;

    // ---- the mouth between pictures (0.42, MouthTrack) ----
    static volatile boolean mouthTrack = true;
    /** The Background lines setting (0.43, on by default): ink lines for the room's shapes with each key picture (Ink). */
    static volatile boolean inkLines = true;
    private Ink ink;
    private int inkBytes, inkKeys, inkChanges, edgeBytes;
    private Exact keyDec;                                         // the key as the player decodes it: the colours beside the lines are sent against it (0.48)
    private final long[] mouthT = new long[64]; private final float[] mouthR = new float[64];
    private int mouthN; private volatile long prevPicMs = -1; private long lastMouthMs = -1, mouthSum, mouthCount, mouthBytes, mouthSent; private float prevPicR = Float.NaN;
    /** A camera frame between two pictures: the mouth opening from the face model alone, on the mouth's own thread (0.42.1). The camera thread
     *  only copies the frame; if the mouth's thread is still busy with the one before, this frame is left out, so the pictures never wait. */
    private final java.util.concurrent.ExecutorService mouthThread = java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "mouth"));
    private final java.util.concurrent.atomic.AtomicBoolean mouthBusy = new java.util.concurrent.atomic.AtomicBoolean();
    private Landmarks.Frame mouthBuf; private long mouthSkipped;
    private long mouthGiven, mouthFaces; private volatile boolean useShared;
    /** pictureBusy: a picture is being made on the picture thread (0.48.2), so the pictures' face model is in use and the 0.42 way waits. */
    void mouthFrame(Image img, int rotation, boolean mirror, long timeMs, boolean pictureBusy) {
        synchronized (mouthGate) { if (!closing) mouthFrameIn(img, rotation, mirror, timeMs, pictureBusy); }
    }
    private final Object mouthGate = new Object(); private volatile boolean closing;
    private void mouthFrameIn(Image img, int rotation, boolean mirror, long timeMs, boolean pictureBusy) {
        if (!mouthTrack || prevPicMs < 0 || timeMs <= prevPicMs || timeMs - lastMouthMs < 30) return;
        if (!useShared && (marks.mouthErr != null || (mouthGiven >= 20 && mouthFaces == 0 && last.face != null))) useShared = true;
        boolean shared = useShared;                                       // the mouth's own model failed or finds no face on this phone: the 0.42 way, at most every 100 ms
        if (shared && (pictureBusy || timeMs - lastMouthMs < 100)) return;
        if (!mouthBusy.compareAndSet(false, true)) { mouthSkipped++; return; }
        lastMouthMs = timeMs;
        final Landmarks.Frame fr;
        try { fr = mouthBuf = marks.mouthFrame(img, rotation, mirror, timeMs, mouthBuf); } catch (Throwable e) { mouthBusy.set(false); if (mouthNote == null) mouthNote = "mouth frame failed: " + e; return; }
        mouthGiven++;
        Runnable job = () -> {
            try {
                long d0 = System.nanoTime();
                float[] f;
                try { f = shared ? marks.mouthPointsShared(fr) : marks.mouthPoints(fr); } catch (Throwable e) { f = null; if (mouthNote == null) mouthNote = "mouth failed: " + e; }
                float r = MouthTrack.ratio(f);
                synchronized (mouthT) {
                    mouthSum += (System.nanoTime() - d0) / 1_000_000; mouthCount++; if (f != null) mouthFaces++;
                    if (!Float.isNaN(r) && fr.timeMs > prevPicMs && mouthN < mouthT.length) { mouthT[mouthN] = fr.timeMs; mouthR[mouthN++] = r; }   // a sample older than the last picture is too late
                }
            } finally { mouthBusy.set(false); }
        };
        if (shared) { job.run(); return; }
        try { mouthThread.execute(job); } catch (java.util.concurrent.RejectedExecutionException e) { mouthBusy.set(false); }
    }
    private volatile String mouthNote;

    @Override public void encode(byte[] i420, long timeMs) throws java.io.IOException {
        if (failed != null) { java.io.IOException e = failed; failed = null; throw e; }
        if (job != null) { if (shot != null) waiting.add(shot); shot = null; return; }
        if (last.pending) {
            long c = Flat.snapshot(snap, flat, w, h); snap = c;
            if (c != 0) {
                if (coder == null) coder = java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "full picture"));
                beside++; job = coder.submit(() -> { marks.finish(last); picture(c, timeMs); return null; }); return;
            }
            marks.finish(last);                                                // no memory for the copy: at once, as before
        }
        picture(flat, timeMs);
    }

    /** Codes the picture of `last`: a full picture if one is due, from the filter's picture in `flat`, and its points. */
    private void picture(long flat, long timeMs) throws java.io.IOException {
        picMs = timeMs;
        boolean stripDue = !pointsOnly && sketch && panDue && !turnDue && !faceBack && !faceGone && !forceKey && lastKeyMs >= 0 && timeMs - lastKeyMs < keyMs && stripRun < PuppetDraw.STRIP_MAX && inkLines
                && !keyPerson && last.face == null && timeMs - recentFaceMs > FACE_KEEP_MS;   // 0.49.1: no person now or in the key before (a strip is painted as room)
        if (stripDue && stripKey(flat, timeMs)) { panKeyCount++; stripKeyCount++; panDue = false; lastMove = null; }
        else if (panDue && timeMs - lastKeyMs < PAN_GAP_MS && !forceKey && !turnDue && !faceBack && !faceGone && timeMs - lastKeyMs < keyMs) panDue = false;   // early for a strip only: wait
        else if (!pointsOnly && (forceKey || lastKeyMs < 0 || timeMs - lastKeyMs >= keyMs || turnDue || panDue || faceBack || faceGone || sharpDue)) {
            if (!forceKey && lastKeyMs >= 0 && timeMs - lastKeyMs < keyMs) { if (turnDue) turnKeyCount++; else if (panDue) panKeyCount++; else if (faceBack) faceKeyCount++; else if (faceGone) goneKeyCount++; }
            if (last.face == null) goneDone = true;
            boolean pan = !forceKey && lastKeyMs >= 0 && timeMs - lastKeyMs < keyMs && !turnDue && !faceBack && !sharpDue && (panDue || faceGone);
            if (sharpDue) sharpCount++;
            turnDue = false; panDue = false; faceBack = false; faceGone = false; sharpDue = false; lastMove = null; stripRun = 0;
            Exact.Coded c = null; byte[] pm = null;
            if (rich && keyGrey != null) points(timeMs);                       // 0.56: where the picture before has got to at this moment, so the two lie on each other while they fade
            facePacket = null; coarseHead = 0;
            keyPerson = last.face != null || timeMs - recentFaceMs <= FACE_KEEP_MS;   // 0.49.1: the key may have a person (no strip keys on it)
            if (last.mask != null) {                                       // 0.48.5: only the part of the mask joined to the face is the person
                float[] fz = last.face != null ? last.face : timeMs - recentFaceMs <= FACE_KEEP_MS ? recentFace : null;
                byte[] kept = PuppetDraw.personOnly(last.mask, last.mw, last.mh, fz);
                if (kept != null && last.rgba != null) {                       // 0.48.8: the edge set by colour, then again only what is joined to the face
                    byte[] cut = PuppetDraw.personOnly(last.classes == null ? PuppetDraw.refineMask(kept, last.mw, last.mh, last.rgba, last.ow, last.oh, Math.max(2, last.mw / PuppetDraw.REFINE_PART)) : kept, last.mw, last.mh, fz);
                    if (cut != null) kept = cut;
                }
                int was = 0, now = 0; for (int i = 0; i < last.mask.length; i++) { was += last.mask[i]; if (kept != null) now += kept[i]; }
                if (kept == null) last.maskNote += was > 0 ? ", no face: no person" : "";
                else if (now < was) last.maskNote += ", kept the part with the face (" + 100 * now / was + "%)";
                last.mask = kept;
            }
            if (sketch) {                                                  // Sketch (0.46): the player paints washes from coarse squares; nothing finer is sent
                if (last.mask != null) pm = pictureMask(last);
                byte[] lev = new byte[w * h]; if (pm != null) for (int i = 0; i < lev.length; i++) lev[i] = (byte) (pm[i] != 0 ? 2 : 0);   // the person's squares apart from the room's
                c = ex.encodeMasked(flat, lev, PuppetDraw.keyBlock(w));
            } else if (last.mask != null) {
                pm = pictureMask(last); byte[] lev = pm;
                if (last.face != null) {                                   // the face picture first (0.45): what it covers is not sent twice
                    int[] fu = new int[PuppetDraw.SIZES[0] * 2]; put(fu, 0, last.face); points.round(rich ? new int[]{1, 0, 0, 0} : new int[]{1, 0, 0}, fu);
                    FacePicture.Built fb = FacePicture.build(last.rgba, last.ow, last.oh, PuppetDraw.unitsToPixels(fu, 0, PuppetDraw.FACE, true, w), w, h, FacePicture.SHAPE, pm);
                    if (fb != null) {
                        facePacket = fb.packet; lev = pm.clone(); boolean[] cv = FacePicture.covers(fb, w, h);
                        for (int i = 0; i < lev.length; i++) if (cv[i] && lev[i] != 0) { lev[i] = 2; coarseHead++; }
                    }
                }
                c = ex.encodeMasked(flat, lev, PuppetDraw.keyBlock(w));       // the person as seen, the room and what the face picture covers as coarse colour maps
            }
            if (c == null) pm = null;
            keyNote = sketch ? (c != null ? "sketch key" + (pm != null ? "" : " without outline") + " (" + last.maskNote + ")" : "sketch key failed") : c != null ? "key with cut-out (" + last.maskNote + (coarseHead > 0 ? ", face area " + 100 * coarseHead / (w * h) + "% coarse" : "") + ")" : "key WITHOUT cut-out: " + last.maskNote;
            if (c == null) c = ex.encode(flat, true);
            if (c == null) throw new java.io.IOException("the key picture could not be coded");
            sink.video(FrvWriter.KEY, timeMs, c.data);
            keyBytes += c.data.length;
            byte[] mk = pm != null ? PuppetDraw.encodeMask(pm, w, h) : null;          // the person mask, so the player moves the person and not the room (0.37)
            if (mk != null) { sink.video(FrvWriter.MASK, timeMs, mk); keyBytes += mk.length; } lastKeyMs = timeMs; forceKey = false; faceDue = true;
            light = rich && limitBps > 0 && last.face == null && pan && (Math.hypot(goodVx, goodVy) >= LIGHT_SPEED || deep); ink.part = light ? LIGHT : 1; if (light) lightCount++;
            ink.person = sketch;
            byte[] im = pm != null ? pm : sketch ? new byte[w * h] : null;     // Sketch with no person found: the room's lines alone (0.48.4: a room-only picture had none)
            if (rich && im != null) im = withoutFace(im);
            netLines(im != null);
            byte[] ik = inkLines && im != null ? ink.encode(lineRgba(), lineW(), lineH(), im, backgroundMove(), last.gw) : ink.encode(null, 0, 0, null, null, 0);
            if (ik != null) { sink.video(FrvWriter.INK, timeMs, ik); inkBytes += ik.length; inkKeys++; if (ik[0] == 1) inkChanges++; }
            byte[] eb = sketch && ik != null ? edgePacket(c.data, null, rich ? pm : null) : null;
            if (eb != null) { sink.video(FrvWriter.EDGE, timeMs, eb); edgeBytes += eb.length; }
            keyNote += inkLines ? (ik != null ? ", lines " + ik.length + " B (" + (ik[0] == 1 ? "change" : "fresh") + ")" : ", no lines") : "";
            if (eb != null) keyNote += ", colours " + eb.length + " B";
            keyPx = null; keyRef = null; lastFineMs = -1;
            if (rich) { if (keyDec == null) keyDec = new Exact(w, h); int[] kp = new int[w * h]; if (keyDec.decode(FrvWriter.KEY, c.data, kp)) keyPx = kp; }
            points.reset();
            keyGrey = last.grey; keyGw = last.gw; keyGh = last.gh; keyBox = personBox(last, last.gw, last.gh); keyFace = last.face;
            if (rich) { keyPerson = pm != null; keyOut = pm != null ? outMask(pm) : null; outAt = new float[]{0, 0, 1}; } goodMove = null;
        }
        float[] fp = points(timeMs); pictures++;
        if (rich && fp != null && keyPx != null && keyFace != null) {                              // the face's own lines and colours: with the key, then every everyMs, not in a blink
            if (keyRef == null) keyRef = fp;
            float open = Sketch.eyeOpen(fp); eyeUsual = Math.max(open, eyeUsual * 0.99f);
            boolean due = lastFineMs < 0 || fineTurned || timeMs - lastFineMs >= FaceLines.everyMs && rate.fine(), blink = lastFineMs >= 0 && open < 0.75f * eyeUsual && timeMs - lastFineMs < FaceLines.everyMs + 1000;
            if (due && !blink && last.full != null) {
                byte[] f = fine.encode(last.full, last.fw, last.fh, fp, keyRef, keyPx, w, h);
                if (f != null) { sink.video(FrvWriter.FINE, timeMs, f); fineBytes += f.length; fineCount++; lastFineMs = timeMs; fineFace = last.face.clone(); }
            }
        }
        if (faceDue) {
            faceDue = false;
            byte[] f = sketch ? null : facePacket != null ? facePacket : fp != null ? FacePicture.make(last.rgba, last.ow, last.oh, fp, w, h) : null;
            facePacket = null;
            if (f != null) { sink.video(FrvWriter.FACE, timeMs, f); faceBytes += f.length; faceNote = "face picture " + f.length + " B"; }
            else faceNote = sketch ? "no face picture (sketch)" : fp == null ? "no face picture (no face)" : "no face picture";
        }
    }

    /** The POINTS packet of `last` against the present key and the mouth since the picture before; returns the face as the player will have it. */
    private float[] points(long timeMs) throws java.io.IOException {
        int[] present = rich ? new int[]{last.face != null ? 1 : 0, last.body != null ? 1 : 0, 1, last.gaze != null ? 1 : 0} : new int[]{last.face != null ? 1 : 0, last.body != null ? 1 : 0, 1};
        int[] units = new int[PuppetDraw.SIZES[0] * 2 + PuppetDraw.SIZES[1] * 2 + PuppetDraw.SIZES[2] * 2 + 2];
        int u = 0;
        u = put(units, u, last.face);
        u = put(units, u, last.body);
        float[] mv = backgroundMove(); lastMove = mv; lostRow = roomFit > FIT_LOST ? lostRow + 1 : 0;
        PuppetDraw.camToUnits(mv, Math.max(1, last.gw), units, u); u += 4;
        if (rich && last.gaze != null) for (int i = 0; i < 2; i++) units[u++] = 512 + Math.max(-FaceLines.GAZE_STEPS, Math.min(FaceLines.GAZE_STEPS, Math.round(last.gaze[i] * FaceLines.GAZE_STEPS)));
         // how the background moved (shift, turn, zoom) since the key picture
        int[] cu = units.length == 0 ? new int[2] : java.util.Arrays.copyOf(units, Math.max(2, u));
        byte[] b = points.encode(present, cu);                                // cu comes back as the player will decode it (coarse steps, 0.48.3)
        System.arraycopy(cu, 0, units, 0, Math.min(u, cu.length));
        if (b == null) throw new java.io.IOException("the points could not be coded");
        sink.video(FrvWriter.POINTS, timeMs, b);
        pointsBytes += b.length;
        float[] fp = last.face != null ? PuppetDraw.unitsToPixels(units, 0, PuppetDraw.FACE, true, w) : null;   // placed by the points just sent, as the player will decode them
        float picR = MouthTrack.ratio(fp);
        if (timeMs != lastKeyMs) {                                            // the mouth since the picture before (a key starts afresh: the player does not look across it)
            byte[] mt;
            synchronized (mouthT) { mt = MouthTrack.encode(prevPicMs, prevPicR, timeMs, picR, mouthT, mouthR, mouthN); }
            if (mt != null) { sink.video(FrvWriter.MOUTH, timeMs, mt); mouthBytes += mt.length; mouthSent += mt.length / 2; }
        }
        synchronized (mouthT) {                                               // samples taken after this picture (while it was made) wait for the next
            int k = 0; for (int i = 0; i < mouthN; i++) if (mouthT[i] > timeMs) { mouthT[k] = mouthT[i]; mouthR[k++] = mouthR[i]; }
            prevPicMs = timeMs; prevPicR = picR; mouthN = k;
        }
        return fp;
    }

    /** The face's lines and colours also when the head has turned this far (PuppetDraw.stretch) from where they were drawn (0.52), FINE_GAP_MS or
     *  more after the last: a cheek hidden then was drawn out into dark stripes when it came round. */
    static float fineTurn = 0.18f; static int FINE_GAP_MS = 800;
    private float[] fineFace; private boolean fineTurned;
    /** The rate limit with the voice, bit/s, 0 for none (Rich only; the setting "Limit"). */
    static volatile int limitBps = 0;
    private final RateLimit rate = new RateLimit();

    /** 0.52: the line map from the light nets for the ink coder's next picture (the edge net's lines, the borders between hair, skin and clothes). */
    private void netLines(boolean want) {
        ink.net = null;
        if (rich && want && inkLines && last.edges != null) try {
            Nets.Edges ed = last.edges.get(); long t0 = System.nanoTime(); ink.net = Nets.map(ed, last.full, last.fw, last.fh, last.classes, last.cw, last.ch, ink.mw, ink.mh, ink.part);
            netNote = ink.net == null ? "nets: no lines" : "nets: segmentation " + last.segMs + " ms, edges " + ed.ms + " ms, lines " + (System.nanoTime() - t0) / 1_000_000 + " ms";
        } catch (Exception e) { netNote = "nets failed: " + e; }
    }

    /** The EDGE packet (0.48): the camera's colours beside the lines both sides now hold, against the key as the player decodes it. */
    private byte[] edgePacket(byte[] keyData, boolean[] keep, byte[] rim) {           // keep: a strip key's covered pixels (0.49), no sites there, no face sites
        byte[] map = ink.map(); if (map == null || last.rgba == null) return null;
        if (keyDec == null) keyDec = new Exact(w, h);
        int[] kp = new int[w * h]; if (!keyDec.decode(FrvWriter.KEY, keyData, kp)) return null;
        final byte[] rgba = lineRgba(); final int ow = lineW(), oh = lineH(), r = Math.max(1, ow / w);
        float[] face = null;                                                  // the key's face points as the player will decode them
        if (last.face != null) { int[] fu = new int[PuppetDraw.SIZES[0] * 2]; put(fu, 0, last.face); points.round(rich ? new int[]{1, 0, 0, 0} : new int[]{1, 0, 0}, fu); face = PuppetDraw.unitsToPixels(fu, 0, PuppetDraw.FACE, true, w); }
        int[] fs = keep != null || rich ? new int[0] : EdgeColours.faceSites(face, w, h);
        int[] st = EdgeColours.sites(map, ink.mw, ink.mh, ink.s, EdgeColours.stepFor(rich), EdgeColours.offFor(rich)); if (keep != null) st = EdgeColours.only(st, keep, w); if (rim != null) st = EdgeColours.join(st, EdgeColours.rimSites(rim, w, h));
        return EdgeColours.encode(EdgeColours.join(st, fs), fs.length / 2, (x, y) -> {
            int cx = (int) ((x + 0.5) * ow / w), cy = (int) ((y + 0.5) * oh / h); long sr = 0, sg = 0, sb = 0; int n = 0;
            for (int yy = Math.max(0, cy - r); yy <= Math.min(oh - 1, cy + r); yy++) for (int xx = Math.max(0, cx - r); xx <= Math.min(ow - 1, cx + r); xx++) { int o = 4 * (yy * ow + xx); sr += rgba[o] & 255; sg += rgba[o + 1] & 255; sb += rgba[o + 2] & 255; n++; }
            return 0xff000000 | (int) (sr / n) << 16 | (int) (sg / n) << 8 | (int) (sb / n);
        }, kp, w);
    }

    private float eyeUsual;
    /** What lines and colours are traced from: the full frame (Rich), or the models' small one. */
    private boolean hasFull() { return rich && last.full != null; }
    private byte[] lineRgba() { return hasFull() ? last.full : last.rgba; }
    private int lineW() { return hasFull() ? last.fw : last.ow; }
    private int lineH() { return hasFull() ? last.fh : last.oh; }

    /** The person mask with the face's own part marked 4: its lines come in the FINE packet. */
    private byte[] withoutFace(byte[] m) {
        if (last.face == null) return m;
        int[] fu = new int[PuppetDraw.SIZES[0] * 2]; put(fu, 0, last.face); points.round(new int[]{1, 0, 0, 0}, fu);
        float[] f = PuppetDraw.unitsToPixels(fu, 0, PuppetDraw.FACE, true, w); int sh = 64 + FaceLines.ED_MAX; double[] t = FacePicture.toCanvas(f, sh); if (t == null) return m;
        int cw = FacePicture.cw(sh), ch = FacePicture.ch(sh); boolean[] in = FaceLines.head(FacePicture.mapPoints(f, t), cw, ch, FaceLines.ED_MAX); byte[] o = m.clone();
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int u = (int) Math.round(t[0] * x + t[1] * y + t[2]), v = (int) Math.round(t[3] * x + t[4] * y + t[5]);
            if (u >= 0 && v >= 0 && u < cw && v < ch && in[v * cw + u] && o[y * w + x] != 0) o[y * w + x] = 4;
        }
        return o;
    }

    /** A strip key (0.49, Sketch, PuppetDraw "strip keys"): only what the key before does not show. The person stays the key before's (keyFace
     *  too). Returns false, sending nothing, if the key could not be coded (a whole key follows). */
    private boolean stripKey(long flat, long timeMs) throws java.io.IOException {
        if (ink.map() == null || keyGrey == null) return false;
        float[] mv = backgroundMove();
        if (!PuppetDraw.stripFits(keyGrey, last.grey, last.gw, last.gh, rich ? null : moveBox(), mv, rich ? keyOut : null, rich ? presentOut() : null)) { stripRefused++; return false; }   // 0.49.1: the moved room must fit
        byte[] sp = PuppetDraw.stripPacket(mv, last.gw);
        boolean[] cov = PuppetDraw.covered(PuppetDraw.stripMove(sp, w), w, h);
        byte[] lev = new byte[w * h]; int nc = 0; for (int i = 0; i < lev.length; i++) if (cov[i]) { lev[i] = 3; nc++; }
        Exact.Coded c = ex.encodeMasked(flat, lev, PuppetDraw.keyBlock(w));
        if (c == null) return false;
        if (rich) points(timeMs);                                              // 0.56: as before a whole key
        sink.video(FrvWriter.STRIP, timeMs, sp); sink.video(FrvWriter.KEY, timeMs, c.data); keyBytes += c.data.length + sp.length;
        ink.part = 1; ink.person = true; netLines(true);
        byte[] ik = ink.encode(lineRgba(), lineW(), lineH(), new byte[w * h], mv, last.gw, cov);
        if (ik != null) { sink.video(FrvWriter.INK, timeMs, ik); inkBytes += ik.length; inkKeys++; if (ik[0] == 1) inkChanges++; }
        byte[] eb = ik != null ? edgePacket(c.data, cov, null) : null;
        if (eb != null) { sink.video(FrvWriter.EDGE, timeMs, eb); edgeBytes += eb.length; }
        keyNote = "strip key " + c.data.length + " B (" + 100 * (lev.length - nc) / lev.length + "% new)" + (ik != null ? ", lines " + ik.length + " B" : ", no lines") + (eb != null ? ", colours " + eb.length + " B" : "");
        lastKeyMs = timeMs; stripRun++; points.reset();
        keyGrey = last.grey; keyGw = last.gw; keyGh = last.gh; keyBox = personBox(last, last.gw, last.gh); keyOut = null; goodMove = null;
        return true;
    }
    private int stripRun, stripKeyCount, stripRefused;
    /** Light full pictures (0.57, only with a rate limit): while the camera turns through a room (LIGHT_SPEED grey pixels a second, 80 the width) a
     *  full picture takes only this part of the lines, the strongest first, so the next can come sooner: at 10 kbit/s the view stood still for up
     *  to 2.5 s in the owner's 0.56 recording. A sharp one follows once the camera has stood (below STAND_SPEED) for STAND_MS. */
    static float LIGHT = 0.35f, LIGHT_SPEED = 12, STAND_SPEED = 5, SHARP_DEBT = 1.5f, LIGHT_DEBT = 3; static int STAND_MS = 400;
    private boolean light, deep, sharpDue; private long standMs; private int lightCount, sharpCount;
    private boolean keyPerson;

    /** The person's box (grey pixels, widened by 20%) from the face and body points, or null if there are none. */
    private static int[] personBox(Landmarks.Result r, int gw, int gh) {
        float x0 = 9, y0 = 9, x1 = -9, y1 = -9;
        for (float[] a : new float[][]{r.face, r.body}) if (a != null) for (int i = 0; i < a.length; i += 2) { x0 = Math.min(x0, a[i]); x1 = Math.max(x1, a[i]); y0 = Math.min(y0, a[i + 1]); y1 = Math.max(y1, a[i + 1]); }
        if (x1 < x0) return null;
        float mx = 0.2f * (x1 - x0), my = 0.2f * (y1 - y0);
        return new int[]{Math.max(0, (int) ((x0 - mx) * gw)), Math.max(0, (int) ((y0 - my) * gh)), Math.min(gw, (int) Math.ceil((x1 + mx) * gw)), Math.min(gh, (int) Math.ceil((y1 + my) * gh))};
    }

    /** The room goes on by itself (0.56) from this speed, grey pixels a second, for at most so many pictures running. */
    static float GO_ON = 8; static int GO_ON_MAX = 4;
    private float goodVx, goodVy; private int guessed; private long picMs, moveMs; private byte[] moveKey, moveCur; private float[] lastGood;
    private double fit(float[] m, byte[] po) { return ShiftEstimator.residual(keyGrey, last.grey, last.gw, last.gh, null, m, keyOut, po); }
    private float[] moved(float[] m) { moveKey = keyGrey; moveCur = last.grey; moveOut = moveCur == keyGrey ? keyOut : presentOut(); moveMs = picMs; lastGood = m.clone(); return m.clone(); }
    /** 0.57: the movement since the picture before, measured on that picture (null: not to be told, or no picture before). Two pictures running show
     *  most of the same room, so this goes on when nothing of the key's room is left; the key's own measure is the exact one while it lasts. */
    static float STEP_FAR = 4, STEP_SURE = 0.8f, STEP_SHARE = 0.8f;
    private byte[] moveOut; private final ShiftEstimator.Tracker stepper = new ShiftEstimator.Tracker();
    private float[] step(byte[] po) {
        byte[] a = moveCur, b = last.grey; if (a == null || a.length != b.length) return null;
        int gw = last.gw, gh = last.gh; float[] m = stepper.estimate(a, b, gw, gh, null, SHIFT_RANGE, moveOut, po), none = {0, 0, 0, 1};
        double s = ShiftEstimator.residual(a, b, gw, gh, null, none, moveOut, po);
        if (PuppetDraw.isStill(m)) return s <= FIT_MAX / 2 ? none : null;
        double f = ShiftEstimator.residual(a, b, gw, gh, null, m, moveOut, po);
        return f <= FIT_MAX && f <= STEP_SHARE * s ? m : null;
    }
    /** How the background has moved since the key picture's frame: {dx, dy, turn, zoom}, the shift in grey pixels (ShiftEstimator). */
    private float[] backgroundMove() {
        if (keyGrey == null || last.grey == null || last.gw != keyGw || last.gh != keyGh) return new float[]{0, 0, 0, 1};
        if (rich) {
            if (keyGrey == moveKey && last.grey == moveCur) return lastGood.clone();                       // asked again for the same picture
            float[] none = {0, 0, 0, 1};
            if (keyGrey == last.grey) { goodMove = none.clone(); roomFit = 0; return moved(none); }          // the full picture itself: the speed goes on
            byte[] po = presentOut(); float[] m = tracker.estimate(keyGrey, last.grey, last.gw, last.gh, null, SHIFT_RANGE, keyOut, po), was = goodMove != null ? goodMove : none;
            float dt = Math.max(1, picMs - moveMs) / 1000f;
            float[] step = step(po), on = step == null ? null : PuppetDraw.then(was, step);                 // 0.57: from the picture before, which always shows most of the same room
            double still = fit(none, po), fit = PuppetDraw.isStill(m) ? still : fit(m, po);
            boolean ok = PuppetDraw.isStill(m) ? still <= FIT_MAX || PuppetDraw.isStill(was) && Math.hypot(goodVx, goodVy) < GO_ON : fit <= FIT_MAX && (keyOut == null || fit <= FIT_SHARE * still);
            if (ok && on != null && Math.hypot(m[0] - on[0], m[1] - on[1]) > STEP_FAR) { double f = fit(on, po); if (f == Double.MAX_VALUE || f <= fit * STEP_SURE + 0.5) ok = false; }   // the two disagree: the key's word only where it clearly fits better (a dark room fits anywhere)
            if (ok) { goodVx = (m[0] - was[0]) / dt; goodVy = (m[1] - was[1]) / dt; guessed = 0; }
            else if (on != null) { m = on; fit = fit(m, po); goodVx = step[0] / dt; goodVy = step[1] / dt; guessed = 0; tracker.set(m); }
            else {                                                             // not believed (0.55), or nothing found: the room stays where it was last, or goes on at its last speed if it no longer fits there (0.56: too little of the old room left in a pan; the view stopped or snapped back)
                m = was.clone(); fit = fit(m, po);
                if (Math.hypot(goodVx, goodVy) >= GO_ON && fit > FIT_MAX && guessed < GO_ON_MAX) {
                    float[] go = {was[0] + goodVx * dt, was[1] + goodVy * dt, was[2], was[3]}; double f = fit(go, po);
                    if (f <= fit || f == Double.MAX_VALUE) { m = go; fit = f; guessed++; }
                }
                tracker.set(m);
            }
            goodMove = m.clone(); roomFit = fit == Double.MAX_VALUE ? 0 : (float) fit;              // too little of the room left to tell
            return moved(m);
        }
        return tracker.estimate(keyGrey, last.grey, last.gw, last.gh, moveBox(), SHIFT_RANGE);   // 0.49.1: the search follows a pan
    }
    /** A key's person mask (w x h) on the grey picture, widened by 2 pixels (hair, a hand, a small error of the cut-out). */
    private byte[] outMask(byte[] pm) {
        int gw = last.gw, gh = last.gh; byte[] a = new byte[gw * gh], o = new byte[gw * gh];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (pm[y * w + x] != 0) a[y * gh / h * gw + x * gw / w] = 1;
        for (int y = 0; y < gh; y++) for (int x = 0; x < gw; x++) if (a[y * gw + x] != 0) for (int j = Math.max(0, y - 2); j <= Math.min(gh - 1, y + 2); j++) for (int i = Math.max(0, x - 2); i <= Math.min(gw - 1, x + 2); i++) o[j * gw + i] = 1;
        return o;
    }
    /** The person in the present frame for the movement search (Rich, 0.55): the key's person moved and scaled with the face (as last seen, when it
     *  is lost); for a key without a person the box round the face and body, if there is a face (a body alone is often a cushion). Null: nobody. */
    private byte[] presentOut() {
        int gw = last.gw, gh = last.gh;
        if (keyOut == null || keyFace == null) {
            if (keyOut != null || last.face == null) return keyOut;
            int[] b = personBox(last, gw, gh); byte[] o = new byte[gw * gh];
            for (int y = b[1]; y < b[3]; y++) java.util.Arrays.fill(o, y * gw + b[0], y * gw + b[2], (byte) 1);
            return o;
        }
        if (last.face != null) {
            float[] k = keyFace, f = last.face; float kd = (float) Math.hypot((k[6] - k[0]) * gw, (k[7] - k[1]) * gh), fd = (float) Math.hypot((f[6] - f[0]) * gw, (f[7] - f[1]) * gh);
            float sc = Math.max(0.7f, Math.min(1.4f, fd / Math.max(1, kd))), kx = (k[0] + k[6]) / 2 * gw, ky = (k[1] + k[7]) / 2 * gh;
            outAt = new float[]{(f[0] + f[6]) / 2 * gw - sc * kx, (f[1] + f[7]) / 2 * gh - sc * ky, sc};
        }
        byte[] o = new byte[gw * gh];
        for (int y = 0; y < gh; y++) for (int x = 0; x < gw; x++) {
            int kx = Math.max(0, Math.min(gw - 1, Math.round((x - outAt[0]) / outAt[2]))), ky = Math.max(0, Math.min(gh - 1, Math.round((y - outAt[1]) / outAt[2])));
            o[y * gw + x] = keyOut[ky * gw + kx];
        }
        return o;
    }
    private final ShiftEstimator.Tracker tracker = new ShiftEstimator.Tracker();
    /** The part left out of the movement search: the person's box in the key and now, joined. */
    private int[] moveBox() {
        int[] a = keyBox, b = personBox(last, last.gw, last.gh);
        if (a != null && b != null) return new int[]{Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[2], b[2]), Math.max(a[3], b[3])};
        return b != null ? b : a;
    }

    /** Face points from picture fractions to pixels (x and y then have the same scale, as a turn of the head in the picture needs), or null. */
    private float[] inPixels(float[] f) {
        if (f == null) return null;
        float[] o = new float[f.length];
        for (int i = 0; i < f.length; i += 2) { o[i] = f[i] * w; o[i + 1] = f[i + 1] * h; }
        return o;
    }

    /** The models' mask (mw x mh) at the picture's size, nearest pixel. */
    private byte[] pictureMask(Landmarks.Result r) {
        byte[] m = new byte[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) m[y * w + x] = r.mask[Math.min(r.mh - 1, y * r.mh / h) * r.mw + Math.min(r.mw - 1, x * r.mw / w)];
        return m;
    }

    private int put(int[] units, int u, float[] p) {
        if (p == null) return u;
        for (int i = 0; i < p.length; i += 2) {                      // picture fractions to units: x * UNITS, y * UNITS * h / w
            units[u++] = Math.max(0, Math.min(1023, (int) Math.rint(p[i] * UNITS)));
            units[u++] = Math.max(0, Math.min(1023, (int) Math.rint(p[i + 1] * UNITS * h / w)));
        }
        return u;
    }

    /** Ignored: the filter asks for a key picture whenever it rebuilds its palette (so a video encoder can start afresh), but every Puppet key picture
     *  carries its own palette and the points do not depend on it, so only the "Full picture every" interval makes key pictures (0.19 and 0.20 sent one
     *  about every 5 s because of this: 4 of the 5 keys in the owner's recordings). */
    @Override public void requestKeyFrame() { }
    @Override public void close() {
        if (job != null) try { finishJob(); } catch (Exception e) { pointsNote = "the last full picture failed: " + e.getMessage(); }
        if (coder != null) coder.shutdown();
        synchronized (mouthGate) { closing = true; }                          // no mouth frame is being copied from here on
        mouthThread.shutdown();
        try { mouthThread.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        marks.closeMouth(); marks.close(); points.close(); ex.close(); if (keyDec != null) keyDec.close(); if (snap != 0) { Flat.destroy(snap); snap = 0; }
    }
}
