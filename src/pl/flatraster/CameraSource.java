package pl.flatraster;

import android.content.Context;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.Face;
import android.graphics.Rect;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Range;
import android.util.Size;
import java.util.Collections;

/** Opens a camera and hands YUV frames, at most `fps` per second, to a listener on its own thread. */
final class CameraSource {
    interface Listener {
        /** The image is closed after this returns. rotation: degrees clockwise to make the picture upright. */
        /** faces: boxes of x0,y0,x1,y1 in the image's own pixels, already widened to head and shoulders; empty if none. */
        void frame(Image img, int rotation, boolean mirror, long timeNs, int[] faces, int[] faceRect);
        /** A camera frame between two pictures (only while setGather is on). The image is closed after this returns. */
        void extra(Image img, int rotation, boolean mirror, long timeNs, int[] faceRect);
        void cameraError(String message);
    }

    private final HandlerThread thread = new HandlerThread("camera");
    private final Handler handler;
    private final Listener listener;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader;
    private volatile double fps = 2;
    private volatile int deviceDegrees;
    private final FramePacer pacer = new FramePacer();
    /** Camera frames a second wanted at least, besides twice the picture rate (0.42: 25 for the mouth between pictures); frames between pictures are
     *  passed on (listener.extra) when this is set, not only when frames are joined. Set before open. */
    private volatile int minRate;
    void setMinRate(int r) { minRate = r; }
    /** Exposure time and rolling-shutter skew of the latest frame (0.41), for the middle of the picture's exposure. */
    private volatile long exposureNs, skewNs;
    /** The sensor's clock: 1 for elapsedRealtimeNanos (SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME), 0 unknown (in practice the same clock as System.nanoTime). */
    private int tsSource;
    private int sensorDegrees;
    private boolean front;
    private volatile boolean closed;
    private CaptureRequest.Builder request;
    private CameraCaptureSession.CaptureCallback callback;
    private volatile boolean lock;
    private volatile boolean gather;
    /** True if this camera reports faces itself (most do). */
    volatile boolean faceSupported;
    private volatile int[] faces = new int[0];
    /** The first face's rectangle as the camera reported it: centre x, y, width, height in the image's pixels, or null. Not widened or snapped. */
    private volatile int[] faceRect;
    private long facesNs;
    private int activeW, activeH, imgW, imgH;

    CameraSource(Listener l) { listener = l; thread.start(); handler = new Handler(thread.getLooper()); }

    void setFps(double f) { fps = Math.max(0.2, Math.min(15, f)); }
    /** Also hand over the frames between two pictures (Listener.extra), so the filter can join them into the next picture. */
    void setGather(boolean on) { gather = on; }
    /** How far the phone is turned from its natural position: 0, 90, 180 or 270. */
    void setDeviceDegrees(int d) { deviceDegrees = d; }

    /** Needs the CAMERA permission. */
    void open(Context ctx, boolean wantFront) {
        handler.post(() -> {
            try {
                CameraManager cm = ctx.getSystemService(CameraManager.class);
                String pick = null;
                for (String id : cm.getCameraIdList()) {
                    Integer facing = cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
                    boolean isFront = facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT;
                    if (pick == null || isFront == wantFront) { pick = id; front = isFront; if (isFront == wantFront) break; }
                }
                if (pick == null) { listener.cameraError("This phone reports no camera"); return; }
                CameraCharacteristics ch = cm.getCameraCharacteristics(pick);
                Integer so = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
                sensorDegrees = so == null ? 90 : so;
                StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                Size best = null;
                if (map != null) for (Size s : map.getOutputSizes(ImageFormat.YUV_420_888)) {
                    // The smallest size that still covers 640x480: less work, same result after downscaling.
                    if (s.getWidth() < 640 || s.getHeight() < 480) continue;
                    if (best == null || (long) s.getWidth() * s.getHeight() < (long) best.getWidth() * best.getHeight()) best = s;
                }
                if (best == null) best = new Size(640, 480);
                reader = ImageReader.newInstance(best.getWidth(), best.getHeight(), ImageFormat.YUV_420_888, 4);   // one held by the picture thread, the others for the frames between pictures
                imgW = best.getWidth(); imgH = best.getHeight();
                // Face boxes come from the camera's own chip with each frame: no work for the app.
                Rect active = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                int[] modes = ch.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES);
                boolean canFace = false;
                if (modes != null) for (int m : modes) canFace |= m == CameraCharacteristics.STATISTICS_FACE_DETECT_MODE_SIMPLE;
                if (active != null) { activeW = active.width(); activeH = active.height(); }
                final boolean useFace = faceSupported = canFace && active != null;
                reader.setOnImageAvailableListener(this::onImage, handler);
                // Lowest frame rate range the camera offers: longer exposures, less noise, less power.
                // 0.40: but never slower than twice the picture rate, so each picture is taken within half a picture of when it is due. At the lowest range
                // (often 10 or 15 a second, less in dim light) 6 pictures a second came every 200 ms on a frame grid, up to 100 ms old.
                Range<Integer>[] ranges = ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
                Range<Integer> low = null;
                if (ranges != null) for (Range<Integer> r : ranges) if (low == null || r.getUpper() < low.getUpper() || (r.getUpper().equals(low.getUpper()) && r.getLower() < low.getLower())) low = r;
                for (double need : new double[]{Math.max(2 * fps, minRate), 2 * fps}) {   // the mouth's rate if the camera offers it, else twice the picture rate
                    if (ranges == null || low == null || low.getLower() >= need) break;
                    Range<Integer> fast = null;
                    for (Range<Integer> r : ranges) if (r.getLower() >= need && (fast == null || r.getUpper() < fast.getUpper() || (r.getUpper().equals(fast.getUpper()) && r.getLower() < fast.getLower()))) fast = r;
                    if (fast != null) { low = fast; break; }
                }
                Integer tss = ch.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
                tsSource = tss == null ? 0 : tss;
                final Range<Integer> fpsRange = low;
                cm.openCamera(pick, new CameraDevice.StateCallback() {
                    @Override public void onOpened(CameraDevice d) {
                        if (closed) { d.close(); return; }
                        device = d;
                        try {
                            final CaptureRequest.Builder rb = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                            rb.addTarget(reader.getSurface());
                            if (fpsRange != null) rb.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange);
                            if (useFace) rb.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, CaptureRequest.STATISTICS_FACE_DETECT_MODE_SIMPLE);
                            d.createCaptureSession(Collections.singletonList(reader.getSurface()), new CameraCaptureSession.StateCallback() {
                                @Override public void onConfigured(CameraCaptureSession s) {
                                    if (closed) return;
                                    session = s;
                                    request = rb;
                                    callback = !useFace ? null : new CameraCaptureSession.CaptureCallback() {
                                        @Override public void onCaptureCompleted(CameraCaptureSession cs, CaptureRequest rq, TotalCaptureResult res) { onTimes(res); onFaces(res); }
                                    };
                                    try { applyLock(); }
                                    catch (CameraAccessException | IllegalStateException e) { listener.cameraError("The camera did not start: " + e.getMessage()); }
                                }
                                @Override public void onConfigureFailed(CameraCaptureSession s) { listener.cameraError("The camera refused the picture settings"); }
                            }, handler);
                        } catch (CameraAccessException | IllegalStateException e) { listener.cameraError("The camera did not start: " + e.getMessage()); }
                    }
                    @Override public void onDisconnected(CameraDevice d) { d.close(); if (!closed) listener.cameraError("Another app took the camera"); }
                    @Override public void onError(CameraDevice d, int error) { d.close(); if (!closed) listener.cameraError("Camera error " + error); }
                }, handler);
            } catch (SecurityException e) { listener.cameraError("Camera permission is needed");
            } catch (Exception e) { listener.cameraError("The camera did not open: " + e.getMessage()); }
        });
    }

    /** The pictures are made on their own thread (0.48.2): at 360 x 480 a picture takes about 200 ms, and while the camera thread made it no frame
     *  between pictures reached listener.extra, so the mouth between pictures got nothing. A frame due while a picture is still being made is
     *  passed on as a frame between pictures; the next free frame is the picture. */
    private final java.util.concurrent.ExecutorService picThread = java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "picture"));
    private final java.util.concurrent.atomic.AtomicBoolean picBusy = new java.util.concurrent.atomic.AtomicBoolean();
    /** True while a picture is being made (camera thread: exact; the frame passed to extra was taken while it is made). */
    boolean pictureBusy() { return picBusy.get(); }

    private void onImage(ImageReader r) {
        Image img = null;
        try {
            img = r.acquireLatestImage();
            if (img == null || closed) return;
            long now = System.nanoTime();
            int rot = front ? (sensorDegrees + deviceDegrees) % 360 : (sensorDegrees - deviceDegrees + 360) % 360;
            long taken = takenNs(img, now);
            if (picBusy.get() || !pacer.take(taken, fps)) { // not due yet, or the picture before is still being made: joined into the next picture, or dropped
                if (gather || minRate > 0) listener.extra(img, rot, false, taken, faceRect);
                return;
            }
            final Image im = img; final int[] fa = faces, fr = faceRect; final int ro = rot;
            picBusy.set(true); img = null;                                 // the picture thread closes it
            try {
                picThread.execute(() -> {
                    try { if (!closed) listener.frame(im, ro, false, taken, fa, fr); }   // front camera is not mirrored: the recording shows the scene as it is
                    catch (IllegalStateException ignored) {}
                    finally { im.close(); picBusy.set(false); }
                });
            } catch (java.util.concurrent.RejectedExecutionException e) { im.close(); picBusy.set(false); }
        } catch (IllegalStateException ignored) {
        } finally { if (img != null) img.close(); }
    }

    /** When the picture was taken, on the System.nanoTime clock (0.40): the sensor's own time stamp (start of exposure), not the time the app
     *  receives the picture, which on the owner's phone was about 120 ms later than the sound. A time that can't be right (in the future, or more than
     *  half a second old) falls back to the time received. */
    private void onTimes(TotalCaptureResult res) {
        Long e = res.get(CaptureResult.SENSOR_EXPOSURE_TIME), k = res.get(CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW);
        exposureNs = e == null || e < 0 || e > 500_000_000L ? 0 : e; skewNs = k == null || k < 0 || k > 200_000_000L ? 0 : k;
    }
    private long takenNs(Image img, long now) {
        long t = img.getTimestamp() + exposureNs / 2 + skewNs / 2;   // 0.41: the middle of the exposure in the middle row, not the start of the first row (0.40 measured the picture 0 to 40 ms early)
        if (tsSource == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME) t -= android.os.SystemClock.elapsedRealtimeNanos() - System.nanoTime();
        boolean ok = t <= now && now - t < 500_000_000L;
        lastLagMs = ok ? (now - t) / 1_000_000 : -1;
        return ok ? t : now;
    }
    static volatile long lastLagMs;   // received minus taken, for the status line

    /** Freezes exposure and white balance as they are now, or lets them follow the light again. With them frozen the
     *  colours of a still scene stop wandering, so the palette keeps fitting and borders stay put. */
    void setLock(boolean on) {
        lock = on;
        handler.post(() -> {
            if (session == null || closed) return;
            try { applyLock(); } catch (CameraAccessException | IllegalStateException e) { listener.cameraError("The camera refused the exposure lock: " + e.getMessage()); }
        });
    }

    private void applyLock() throws CameraAccessException {
        request.set(CaptureRequest.CONTROL_AE_LOCK, lock);
        request.set(CaptureRequest.CONTROL_AWB_LOCK, lock);
        session.setRepeatingRequest(request.build(), callback, handler);
    }

    /** Turns the camera's face boxes (sensor coordinates) into boxes in the image the app receives. */
    private void onFaces(TotalCaptureResult res) {
        Face[] fs = res.get(CaptureResult.STATISTICS_FACES);
        long now = System.nanoTime();
        if (fs == null || fs.length == 0) {
            if (now - facesNs > 2_000_000_000L) { faces = new int[0]; faceRect = null; } // keep the last boxes for 2 s: detection drops out briefly when a head turns
            return;
        }
        // The image is the middle part of the sensor's crop region with the image's shape, scaled down.
        Rect crop = res.get(CaptureResult.SCALER_CROP_REGION);
        if (crop == null) crop = new Rect(0, 0, activeW, activeH);
        double cw = crop.width(), ch = crop.height(), shape = (double) imgW / imgH, vw = cw, vh = ch;
        if (cw / ch > shape) vw = ch * shape; else vh = cw / shape;
        double ox = crop.left + (cw - vw) / 2, oy = crop.top + (ch - vh) / 2;
        int n = Math.min(4, fs.length);
        int[] out = new int[4 * n];
        { Rect b = fs[0].getBounds(); // the first face as it is, for holding the face still
            faceRect = new int[]{(int) ((((b.left + b.right) / 2.0) - ox) * imgW / vw), (int) ((((b.top + b.bottom) / 2.0) - oy) * imgH / vh),
                    (int) (b.width() * imgW / vw), (int) (b.height() * imgH / vh)}; }
        for (int i = 0; i < n; i++) {
            Rect b = fs[i].getBounds();
            double x0 = (b.left - ox) * imgW / vw, x1 = (b.right - ox) * imgW / vw, y0 = (b.top - oy) * imgH / vh, y1 = (b.bottom - oy) * imgH / vh;
            // Widen to head and shoulders. The same on all sides, because the sensor may be turned any way against the picture.
            double gx = 0.75 * (x1 - x0), gy = 0.75 * (y1 - y0);
            // Snap outwards to a 32-pixel grid, so a box that trembles by a few pixels stays the same box.
            out[4 * i] = Math.max(0, (int) Math.floor((x0 - gx) / 32) * 32);
            out[4 * i + 1] = Math.max(0, (int) Math.floor((y0 - gy) / 32) * 32);
            out[4 * i + 2] = Math.min(imgW, (int) Math.ceil((x1 + gx) / 32) * 32);
            out[4 * i + 3] = Math.min(imgH, (int) Math.ceil((y1 + gy) / 32) * 32);
        }
        faces = out; facesNs = now;
    }

    /** Frees the camera. Safe to call twice. */
    void close() {
        closed = true;
        handler.post(() -> {
            picThread.shutdown();                                              // the picture being made finishes before its frame's buffers go
            try { picThread.awaitTermination(3, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            try { if (session != null) session.close(); } catch (Exception ignored) {}
            try { if (device != null) device.close(); } catch (Exception ignored) {}
            try { if (reader != null) reader.close(); } catch (Exception ignored) {}
            thread.quitSafely();
        });
    }
}
