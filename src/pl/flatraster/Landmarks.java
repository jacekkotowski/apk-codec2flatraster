package pl.flatraster;

import android.content.Context;
import android.media.Image;
import com.google.mediapipe.framework.image.ByteBufferExtractor;
import com.google.mediapipe.framework.image.ByteBufferImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker;
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult;
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker;
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult;
import java.nio.ByteBuffer;
import java.util.List;

/** Face and body landmarks from the camera frame with MediaPipe's two models (face_landmarker.task, pose_landmarker_lite.task in assets).
 *  The frame is rotated and mirrored the way the filter makes its picture, so the points land in the picture's own coordinates.
 *  Models run on the phone's processor; nothing leaves the phone (MediaPipe's statistics are switched off, see TasksStatsLoggerFactory).
 *  NOT yet run on a phone. */
final class Landmarks implements java.io.Closeable {
    /** The 30 points of MediaPipe's 478-point face mesh that are kept (tools/edge/marks.py FACE_IDX; the order PuppetDraw expects). */
    static final int[] FACE_IDX = {33, 133, 362, 263, 159, 145, 386, 374, 70, 105, 300, 334, 61, 291, 13, 14, 0, 17, 1, 152, 234, 454, 37, 267, 84, 314, 82, 312, 87, 317};
    static final int SIZE = 320, GREY_W = 80;           // long side of the frame given to the models
    private final FaceLandmarker face;
    private final PoseLandmarker pose;
    private PoseLandmarker poseSeg;          // the same model with the person mask on, used only for a key picture, made when first needed
    private final Context ctx;
    private long lastTs = -1;
    private byte[] rgba = new byte[0];

    /** Points of one frame in picture fractions (x, y in 0..1): face = 60 floats, body = 16 floats; null when not found. */
    static final class Result { boolean pending, room; private java.util.concurrent.Future<?> seg; private MPImage mp; /* 0.56: finish() is still to come */ float[] face, body, gaze; byte[] full; int fw, fh; /* Rich: the pupils (FaceLines.gaze), and the camera frame at up to FULL pixels, for lines and colours */ byte[] mask; int mw, mh; /* person mask at the size given to the models: 1 = person */ String maskNote = "pose model gave no mask"; byte[] classes; int cw, ch; java.util.concurrent.Future<Nets.Edges> edges; long segMs; /* 0.52, full pictures with the light nets: hair 1, body skin 2, face skin 3, clothes 4, other 5; the edge net's answer */ byte[] grey; int gw, gh; /* 80 wide grey picture of the frame (the background shift) */ byte[] rgba; int ow, oh; /* the frame as the models saw it (face picture and album); valid until the next detect */ }

    Landmarks(Context ctx) {
        this.ctx = ctx;
        face = FaceLandmarker.createFromOptions(ctx, FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build())
                .setRunningMode(RunningMode.VIDEO).setNumFaces(1).build());
        pose = PoseLandmarker.createFromOptions(ctx, PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("pose_landmarker_lite.task").build())
                .setRunningMode(RunningMode.VIDEO).setNumPoses(1).build());
    }

    static final int FULL = 640; private byte[] full = new byte[0];
    /** False: nobody was there just now, so a key picture's frame is not searched for a person's outline unless its own face is found (0.53: 370 ms on
     *  the owner's phone for each key of a pan). */
    boolean wantPerson = true;
    /** True: a full picture's nets are started and not waited for (Result.pending, finish), so the pictures after it are not held up (0.56). */
    boolean later;
    /** wantFull: the full frame too (a key picture or a face refresh). */
    Result detect(Image img, int rotation, boolean mirror, long timeMs, boolean wantMask, boolean wantFull) {
        int sw = img.getWidth(), sh = img.getHeight();
        boolean turned = rotation % 180 != 0;
        int pw = turned ? sh : sw, ph = turned ? sw : sh;
        float s = (float) SIZE / Math.max(pw, ph);
        int ow = Math.max(2, Math.round(pw * s)), oh = Math.max(2, Math.round(ph * s));
        if (rgba.length != ow * oh * 4) rgba = new byte[ow * oh * 4];
        toRgba(img.getPlanes(), sw, sh, rotation, mirror, ow, oh, rgba);
        byte[] grey = ShiftEstimator.grey(rgba, ow, oh, GREY_W, Math.max(2, GREY_W * oh / ow));
        ByteBuffer bb = ByteBuffer.allocateDirect(rgba.length); bb.put(rgba); bb.rewind();
        MPImage mp = new ByteBufferImageBuilder(bb, ow, oh, MPImage.IMAGE_FORMAT_RGBA).build();
        long ts = Math.max(lastTs + 1, timeMs); lastTs = ts;            // MediaPipe wants strictly increasing times
        Result r = new Result();
        r.grey = grey; r.gw = GREY_W; r.gh = Math.max(2, GREY_W * oh / ow);
        if (wantFull) {
            float q = Math.min(1f, (float) FULL / Math.max(pw, ph)); r.fw = Math.round(pw * q); r.fh = Math.round(ph * q);
            if (full.length != r.fw * r.fh * 4) full = new byte[r.fw * r.fh * 4];
            toRgba(img.getPlanes(), sw, sh, rotation, mirror, r.fw, r.fh, full); r.full = full;
        }
        java.util.concurrent.Future<?> seg = null;
        if (wantMask && wantFull && Nets.on) {                            // beside the face and body models, on threads of their own
            try { Nets.load(ctx.getAssets().open("teed.bin")); r.edges = Nets.start(r.full, r.fw, r.fh); } catch (Throwable e) { r.edges = null; }
            if (wantPerson) seg = segThread.submit(() -> segment(r));
        }
        FaceLandmarkerResult fr = face.detectForVideo(mp, ts);
        if (!fr.faceLandmarks().isEmpty()) {
            List<NormalizedLandmark> l = fr.faceLandmarks().get(0);
            r.face = new float[FACE_IDX.length * 2];
            for (int i = 0; i < FACE_IDX.length; i++) { r.face[2 * i] = l.get(FACE_IDX[i]).x(); r.face[2 * i + 1] = l.get(FACE_IDX[i]).y(); }
        }
        if (r.face != null && fr.faceLandmarks().get(0).size() >= 478) {          // the irises' centres, 468 and 473 (each by the eye it lies in)
            List<NormalizedLandmark> l = fr.faceLandmarks().get(0); float[] c = new float[8]; float k = (float) oh / ow;
            for (int i = 0; i < 4; i++) { c[2 * i] = r.face[2 * i]; c[2 * i + 1] = r.face[2 * i + 1] * k; }
            r.gaze = FaceLines.gaze(c, new float[]{l.get(468).x(), l.get(468).y() * k, l.get(473).x(), l.get(473).y() * k});
        }
        PoseLandmarkerResult pr = pose.detectForVideo(mp, ts);
        if (!pr.landmarks().isEmpty()) {
            List<NormalizedLandmark> l = pr.landmarks().get(0);
            r.body = new float[PuppetDraw.BODY * 2];
            for (int i = 0; i < PuppetDraw.BODY; i++) { NormalizedLandmark q = l.get(PuppetDraw.BODY_IDX[i]); r.body[2 * i] = q.x(); r.body[2 * i + 1] = q.y(); }
        }
        if (wantMask && !wantPerson && r.face != null && wantFull && Nets.on) seg = segThread.submit(() -> segment(r));   // somebody after all
        r.room = wantMask && !wantPerson && r.face == null; r.rgba = rgba; r.ow = ow; r.oh = oh;   // not a copy: the encoder uses it before the next frame (MainActivity calls cameraFrame, then encode)
        r.seg = seg; r.mp = mp;
        if (later && wantMask && r.edges != null) { r.rgba = rgba.clone(); r.pending = true; } else if (wantMask) finish(r);
        return r;
    }

    /** The rest of a full picture's result: waits for the segmentation; without it the person mask of the pose model. On any one thread. */
    void finish(Result r) {
        java.util.concurrent.Future<?> seg = r.seg; MPImage mp = r.mp; r.seg = null; r.mp = null; r.pending = false;
        if (seg != null) try { seg.get(); } catch (Exception e) { r.maskNote = "segmentation failed: " + e; }
        if (r.room) r.maskNote = "room only";
        else if (r.classes == null) { String n = r.maskNote; addMask(r, mp); if (seg != null) r.maskNote += " (" + n + ")"; }
    }

    /** The mouth between pictures (0.42.1, MouthTrack): the frame as the model takes it, made on the camera thread (the Image is only valid there),
     *  then mouthPoints on the mouth's own thread with a face model of its own, so the pictures never wait for the mouth (in 0.42 they shared the
     *  camera thread and pictures went missing at 30 camera frames a second). */
    static final class Frame { byte[] rgba; int w, h; long timeMs; }
    Frame mouthFrame(Image img, int rotation, boolean mirror, long timeMs, Frame reuse) {
        int sw = img.getWidth(), sh = img.getHeight();
        boolean turned = rotation % 180 != 0;
        int pw = turned ? sh : sw, ph = turned ? sw : sh;
        float s = (float) SIZE / Math.max(pw, ph);
        Frame fr = reuse != null ? reuse : new Frame();
        fr.w = Math.max(2, Math.round(pw * s)); fr.h = Math.max(2, Math.round(ph * s)); fr.timeMs = timeMs;
        if (fr.rgba == null || fr.rgba.length != fr.w * fr.h * 4) fr.rgba = new byte[fr.w * fr.h * 4];
        toRgba(img.getPlanes(), sw, sh, rotation, mirror, fr.w, fr.h, fr.rgba);
        return fr;
    }
    private FaceLandmarker mouthFace; private long mouthTs = -1;
    /** The first failure of the mouth's own model, or null (0.43.1: on the owner's phone 0.42.1 and 0.43 sent no mouth samples at all, and the
     *  failure was swallowed). Once set, mouthPointsShared is the way (the status line says so). */
    volatile String mouthErr;
    /** The face points of a mouth frame, in its pixels, or null. Only on the mouth's thread. */
    float[] mouthPoints(Frame fr) {
        try {
            if (mouthFace == null) mouthFace = FaceLandmarker.createFromOptions(ctx, FaceLandmarker.FaceLandmarkerOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build())
                    .setRunningMode(RunningMode.VIDEO).setNumFaces(1).build());
            long ts = Math.max(mouthTs + 1, fr.timeMs); mouthTs = ts;
            return facePoints(mouthFace, fr, ts);
        } catch (Throwable e) { if (mouthErr == null) mouthErr = String.valueOf(e); return null; }
    }
    /** As mouthPoints with the pictures' own face model, on the camera thread (the 0.42 way, which worked on the owner's phone). */
    float[] mouthPointsShared(Frame fr) {
        long ts = Math.max(lastTs + 1, fr.timeMs); lastTs = ts;
        return facePoints(face, fr, ts);
    }
    private static float[] facePoints(FaceLandmarker m, Frame fr, long ts) {
        ByteBuffer bb = ByteBuffer.allocateDirect(fr.rgba.length); bb.put(fr.rgba); bb.rewind();
        MPImage mp = new ByteBufferImageBuilder(bb, fr.w, fr.h, MPImage.IMAGE_FORMAT_RGBA).build();
        FaceLandmarkerResult res = m.detectForVideo(mp, ts);
        if (res.faceLandmarks().isEmpty()) return null;
        List<NormalizedLandmark> l = res.faceLandmarks().get(0);
        float[] f = new float[FACE_IDX.length * 2];
        for (int i = 0; i < FACE_IDX.length; i++) { f[2 * i] = l.get(FACE_IDX[i]).x() * fr.w; f[2 * i + 1] = l.get(FACE_IDX[i]).y() * fr.h; }
        return f;
    }
    void closeMouth() { if (mouthFace != null) { mouthFace.close(); mouthFace = null; } }

    private final java.util.concurrent.ExecutorService segThread = java.util.concurrent.Executors.newSingleThreadExecutor(q -> new Thread(q, "segment"));
    private com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter segmenter; private boolean segBroken;
    /** Hair, skin and clothes (0.52): MediaPipe's multiclass selfie segmentation on the full frame, and the person mask from it at the models' size.
     *  Any failure leaves classes null: the pose model's mask and no class borders, as in 0.51. */
    private void segment(Result r) {
        if (segBroken) { r.maskNote = "segmentation off"; return; }
        try {
            long t0 = System.nanoTime();
            if (segmenter == null) segmenter = com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter.createFromOptions(ctx, com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter.ImageSegmenterOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("selfie_multiclass_256x256.tflite").build())
                    .setRunningMode(RunningMode.IMAGE).setOutputCategoryMask(true).setOutputConfidenceMasks(false).build());
            ByteBuffer b = ByteBuffer.allocateDirect(r.full.length); b.put(r.full); b.rewind();
            java.util.Optional<MPImage> cm = segmenter.segment(new ByteBufferImageBuilder(b, r.fw, r.fh, MPImage.IMAGE_FORMAT_RGBA).build()).categoryMask();
            if (!cm.isPresent()) { r.maskNote = "segmentation gave nothing"; return; }
            MPImage m = cm.get(); ByteBuffer o = ByteBufferExtractor.extract(m); o.rewind(); int w = m.getWidth(), h = m.getHeight();
            if (o.remaining() < w * h) { r.maskNote = "segmentation in an unknown format"; return; }
            byte[] c = new byte[w * h]; o.get(c); Nets.setClasses(r, c, w, h); r.segMs = (System.nanoTime() - t0) / 1_000_000;
        } catch (Throwable e) { r.classes = null; r.maskNote = "segmentation failed: " + e; if (segmenter == null) segBroken = true; }
    }

    /** The person mask for this frame, from a second pose model run in IMAGE mode (only for key pictures). Any failure only means "no cut-out". */
    private void addMask(Result r, MPImage mp) {
        try {
            if (poseSeg == null) poseSeg = PoseLandmarker.createFromOptions(ctx, PoseLandmarker.PoseLandmarkerOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("pose_landmarker_lite.task").build())
                    .setRunningMode(RunningMode.IMAGE).setNumPoses(1).setOutputSegmentationMasks(true).build());
            PoseLandmarkerResult pr = poseSeg.detect(mp);
            if (!pr.segmentationMasks().isPresent() || pr.segmentationMasks().get().isEmpty()) { r.maskNote = "pose model gave no mask"; return; }
            MPImage m = pr.segmentationMasks().get().get(0);
            ByteBuffer fb = ByteBufferExtractor.extract(m);
            int mw = m.getWidth(), mh = m.getHeight();
            byte[] mk = new byte[mw * mh];
            fb.rewind();
            if (fb.remaining() >= mw * mh * 4) { java.nio.FloatBuffer f = fb.asFloatBuffer(); for (int i = 0; i < mw * mh; i++) mk[i] = (byte) (f.get(i) > 0.5f ? 1 : 0); }
            else if (fb.remaining() >= mw * mh) for (int i = 0; i < mw * mh; i++) mk[i] = (byte) ((fb.get(i) & 255) > 127 ? 1 : 0);
            else { r.maskNote = "mask in an unknown format (" + fb.remaining() + " bytes for " + mw + "x" + mh + ")"; return; }
            r.mask = mk; r.mw = mw; r.mh = mh; r.maskNote = "person mask " + mw + "x" + mh;
        } catch (Throwable e) { r.mask = null; r.maskNote = "mask failed: " + e; }
    }

    /** Camera planes to RGBA in the picture's orientation: rotation clockwise (0, 90, 180, 270), then mirrored left to right (as flat.c does). */
    static void toRgba(Image.Plane[] pl, int sw, int sh, int rotation, boolean mirror, int ow, int oh, byte[] out) {
        boolean turned = rotation % 180 != 0;
        int pw = turned ? sh : sw, ph = turned ? sw : sh;
        ByteBuffer yb = pl[0].getBuffer(), ub = pl[1].getBuffer(), vb = pl[2].getBuffer();
        int ys = pl[0].getRowStride(), yp = pl[0].getPixelStride(), us = pl[1].getRowStride(), up = pl[1].getPixelStride(), vs = pl[2].getRowStride(), vp = pl[2].getPixelStride();
        for (int y = 0; y < oh; y++) for (int x = 0; x < ow; x++) {
            int X = Math.min(pw - 1, (int) ((mirror ? ow - 1 - x : x) * (long) pw / ow)), Y = Math.min(ph - 1, (int) (y * (long) ph / oh));
            int sx, sy;
            switch (rotation) {
                case 90: sx = Y; sy = sh - 1 - X; break;
                case 180: sx = sw - 1 - X; sy = sh - 1 - Y; break;
                case 270: sx = sw - 1 - Y; sy = X; break;
                default: sx = X; sy = Y;
            }
            int yy = 298 * ((yb.get(sy * ys + sx * yp) & 255) - 16);
            int u = (ub.get((sy / 2) * us + (sx / 2) * up) & 255) - 128, v = (vb.get((sy / 2) * vs + (sx / 2) * vp) & 255) - 128;
            int r = (yy + 409 * v + 128) >> 8, g = (yy - 100 * u - 208 * v + 128) >> 8, b = (yy + 516 * u + 128) >> 8;
            int o = (y * ow + x) * 4;
            out[o] = (byte) (r < 0 ? 0 : r > 255 ? 255 : r); out[o + 1] = (byte) (g < 0 ? 0 : g > 255 ? 255 : g); out[o + 2] = (byte) (b < 0 ? 0 : b > 255 ? 255 : b); out[o + 3] = (byte) 255;
        }
    }

    @Override public void close() { face.close(); pose.close(); if (poseSeg != null) poseSeg.close(); segThread.shutdown(); try { segThread.awaitTermination(3, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } if (segmenter != null) segmenter.close(); }
}
