package pl.flatraster;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.hardware.display.DisplayManager;
import android.media.AudioManager;
import android.media.Image;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;
import pl.dyktafon.MicRoute;
import pl.dyktafon.NoiseStore;
import pl.dyktafon.SoundSettings;
import pl.dyktafon.VoiceBridge;

/** One screen: the posterized camera picture on top (or at the side), the controls in a WebView. */
public class MainActivity extends Activity implements CameraSource.Listener {
    private static final int BG = 0xff1b2430, REQ_PERM = 1, REQ_OPEN = 2;
    /** Landscape picture sizes; portrait swaps them. All even, as the filter and encoders need. */
    static final int[][] SIZES = {{160, 120}, {240, 176}, {320, 240}, {480, 360}};
    /** Clean-up levels 1..3: how far a pixel may drift before it is relabelled, and majority-filter passes. */
    private static final int[] HOLD = {12, 18, 26};
    /** Skip still pictures, levels 1..3: a picture is stored only if at least this many pixels per thousand changed since the last stored one. */
    private static final int[] STILL = {3, 10, 30};

    private WebView web;
    private ImageView preview;
    private LinearLayout split;
    private Bitmap bmp;
    private boolean bmpSmooth;
    private CameraSource camera;
    private DisplayManager.DisplayListener displayListener;

    // Settings, set from the controls.
    private volatile int sizeIdx = 2, colors = 8, smooth = 2, kbps = 5, wantCodec = -1, voiceQ = VoiceBridge.DEFAULT_Q, palSec = 0, keySec = 10, cleanLvl = 1, ignoreLvl = 0, stillLvl = 0, focusLvl = 0, faceCount = 0, roundLvl = 1, trackThr = 16;
    private volatile double fps = 2;
    private volatile boolean front, portrait = true, skipSilence, lockLight;
    /** Join the camera's frames between two pictures into the picture (less noise, the sharpest frame); show the picture enlarged smoothly. */
    private volatile boolean joinFrames = true, smoothView = true;
    /** Hold the face still (0.17): the picture follows the face and the rest is one flat colour. holdBox: how far beyond the face the box reaches, in thousandths of its size. */
    private volatile boolean holdFace;
    private volatile int holdBox = 400;
    private boolean holdSeen; // a face has been seen since holding was switched on; guarded by lock
    private volatile int joinInfo;
    private long lastCamNs; // when the camera last gave any frame; guarded by lock
    private final java.util.concurrent.ConcurrentLinkedQueue<int[]> bigPool = new java.util.concurrent.ConcurrentLinkedQueue<>();
    /** Codec2 Recorder's sound settings, set from the page. */
    private final SoundSettings sound = new SoundSettings();
    private static volatile boolean idleSampling;

    // Filter and recording state, guarded by lock.
    private final Object lock = new Object();
    private long flat;
    private int fw, fh, fk;
    private byte[] i420;
    private int[] argb;
    private volatile PictureEncoder enc;
    private FrvWriter writer;
    private long recStartNs;
    private long lastPalNs; // when the palette was last built; guarded by lock
    private volatile boolean recording;
    private volatile long frames, skipped;
    private AudioCapture audio;
    private boolean pendingStart, askedPermission;

    private volatile Player player;
    private volatile String playName, notice, encoderInfo = "", avail = "";
    private volatile boolean exporting, cameraOn;
    private int availW, availH;
    private final HashMap<String, long[]> infoCache = new HashMap<>();

    static File dir(Context c) { File d = new File(c.getExternalFilesDir(null), "recordings"); d.mkdirs(); return d; }
    private File named(String name) { return new File(dir(this), new File(name).getName()); }
    private boolean has(String perm) { return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED; }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        radio = new pl.radiofile.RadioPort(this, radioEvents);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        preview = new ImageView(this);
        preview.setBackgroundColor(0xff000000);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        web = new WebView(this);
        web.setBackgroundColor(BG);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setBlockNetworkLoads(true);
        SelfTestRun.restore(this);
        Exits.watch(this);
        VoiceBridge.thread(() -> { Exits.look(this); if (!Exits.line.isEmpty() && notice == null && !Exits.line.equals(getPreferences(MODE_PRIVATE).getString("exitSeen", ""))) { notice = "FlatRaster " + Exits.line + ". Settings, Copy crash report."; getPreferences(MODE_PRIVATE).edit().putString("exitSeen", Exits.line).apply(); } }, "exits").start();
        web.addJavascriptInterface(new Bridge(), "Android");
        split = new LinearLayout(this);
        split.addView(preview, new LinearLayout.LayoutParams(0, 0, 1f));
        split.addView(web, new LinearLayout.LayoutParams(0, 0, 1.25f));
        // A WebView ignores its own padding, so the system-bar insets go on a parent layout.
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.addView(split, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((View v, WindowInsets i) -> {
                android.graphics.Insets p = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
                v.setPadding(p.left, p.top, p.right, p.bottom);
                return WindowInsets.CONSUMED;
            });
        } else root.setFitsSystemWindows(true);
        setContentView(root);
        applyRotation();
        // Turning the phone upside down or from one side to the other changes no layout, so listen to the display too.
        displayListener = new DisplayManager.DisplayListener() {
            @Override public void onDisplayAdded(int id) {}
            @Override public void onDisplayRemoved(int id) {}
            @Override public void onDisplayChanged(int id) { applyRotation(); }
        };
        getSystemService(DisplayManager.class).registerDisplayListener(displayListener, null);
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override protected void onDestroy() {
        getSystemService(DisplayManager.class).unregisterDisplayListener(displayListener);
        synchronized (lock) { if (flat != 0) { Flat.destroy(flat); flat = 0; } }
        pointThread.shutdown(); screenThread.shutdown();
        super.onDestroy();
    }

    @Override public void onConfigurationChanged(Configuration c) { super.onConfigurationChanged(c); applyRotation(); }

    /** Lays the picture above the controls in portrait and beside them in landscape, and tells the camera how the phone is held. */
    @SuppressWarnings("deprecation")
    private void applyRotation() {
        boolean p = getResources().getConfiguration().orientation != Configuration.ORIENTATION_LANDSCAPE;
        portrait = p;
        split.setOrientation(p ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        for (int i = 0; i < split.getChildCount(); i++) {
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) split.getChildAt(i).getLayoutParams();
            lp.width = p ? LinearLayout.LayoutParams.MATCH_PARENT : 0; lp.height = p ? 0 : LinearLayout.LayoutParams.MATCH_PARENT;
            split.getChildAt(i).setLayoutParams(lp);
        }
        if (camera != null) camera.setDeviceDegrees(getWindowManager().getDefaultDisplay().getRotation() * 90);
    }

    @Override protected void onResume() {
        super.onResume(); inView = true;
        if (has(Manifest.permission.CAMERA)) startCamera();
        else if (!askedPermission) { askedPermission = true; requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, REQ_PERM); }
    }

    @Override protected void onPause() {
        if (radio.busy()) { radio.stop(); notice = "Radio stopped: keep FlatRaster on the screen while it sends or receives."; }
        SelfTestRun.cancel(); // the microphone and the screen-on flag are only good while this screen shows
        stopRecording();
        stopPlayback();
        if (camera != null) { camera.close(); camera = null; cameraOn = false; }
        inView = false;
        super.onPause();
    }

    /** A file chosen with Open (0.59): checked, then copied into the recordings, where it is the newest. */
    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (req != REQ_OPEN) { super.onActivityResult(req, res, data); return; }
        final Uri u = res == RESULT_OK && data != null ? data.getData() : null; if (u == null) return;
        new Thread(() -> {
            File t = named("open.part"); // beside the recordings but not in the list, renamed once whole
            try (java.io.InputStream in = getContentResolver().openInputStream(u)) {
                if (in == null) throw new java.io.IOException("Android gave no file");
                byte[] b = Exchange.take(in); try (java.io.FileOutputStream o = new java.io.FileOutputStream(t)) { o.write(b); }
                File f = named(Exchange.name(displayName(u), n -> named(n).exists()));
                if (!t.renameTo(f)) throw new java.io.IOException("the file could not be written");
                notice = "Opened: " + f.getName().replaceAll("\\.frv$", "") + ". It is in the list.";
            } catch (Exception e) { notice = "Not opened: " + (e.getMessage() == null ? e.toString() : e.getMessage()); }
            finally { t.delete(); }
        }, "open").start();
    }
    private String displayName(Uri u) {
        try (android.database.Cursor c = getContentResolver().query(u, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {}
        return null;
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code != REQ_PERM) return;
        boolean start = pendingStart; pendingStart = false;
        if (!has(Manifest.permission.CAMERA)) { notice = "FlatRaster needs the camera. Allow it in Android Settings > Apps > FlatRaster > Permissions."; return; }
        if (camera == null) startCamera();
        if (start) {
            if (has(Manifest.permission.RECORD_AUDIO)) startRecording();
            else notice = "Recording needs the microphone. Allow it in Android Settings > Apps > FlatRaster > Permissions.";
        }
    }

    @SuppressWarnings("deprecation")
    private void startCamera() {
        if (radio.busy()) return;              // off while the radio works; back when it ends
        if (camera != null) camera.close();
        camera = new CameraSource(this);
        camera.setFps(fps);
        camera.setMinRate(cameraMin());
        camera.setGather(joinFrames);
        camera.setDeviceDegrees(getWindowManager().getDefaultDisplay().getRotation() * 90);
        camera.open(this, front);
    }

    /** 25 camera frames a second for the mouth between pictures (0.42), when recording Puppet with it on; 0 otherwise. */
    private int cameraMin() { return wantCodec == FrvWriter.PUPPET && PuppetEncoder.mouthTrack ? 25 : 0; }

    @Override public void cameraError(String message) { cameraOn = false; notice = message; }

    /** Border rounding looks at 5 x 5 pixels. In the smallest picture that is wider than an eye, and it wipes eyes and mouth out
     *  (measured, tests/smooth_test.py and PLAN.md: the face is 5.3% off the truth with it, 3.3% without), so it is left out there. */
    static int roundFor(int w, int h, int level) { return Math.min(w, h) < 150 ? 0 : level; }

    /** The window that follows the face, for this camera frame (flat_set_hold, flat_track). Holding waits for the first face: until then
     *  the picture is the whole frame, as before. Called with the lock held, before the frame is loaded or gathered. */
    /** Hold face still is off while the Puppet format records: its landmarks are in the whole camera frame, so the picture must be the whole frame. */
    private boolean holdOn() { return holdFace && wantCodec != FrvWriter.PUPPET; }

    private void holdStep(Image.Plane yPlane, int w, int h, int[] rect) {
        if (!holdOn()) { Flat.setHold(flat, -1, 0, 0, 0, 100, 1000, 0, -1); holdSeen = false; return; }
        if (rect != null) holdSeen = true;
        if (!holdSeen) { Flat.setHold(flat, -1, 0, 0, 0, 100, 1000, 0, -1); return; }
        if (rect != null) Flat.setHold(flat, rect[0], rect[1], rect[2], rect[3], 125, 500, 0, holdBox);
        else Flat.setHold(flat, -1, 0, 0, 0, 125, 500, 0, holdBox);
        Flat.track(flat, yPlane.getBuffer(), yPlane.getRowStride(), w, h);
    }

    /** The status line's encoder text, live (the Puppet encoder reports whether it found the person mask). */
    private String describeEncoder() { PictureEncoder en = enc; String s = en != null ? en.describe() : encoderInfo; return s == null || s.isEmpty() ? s : version() + lastPlay() + (Exits.line.isEmpty() ? "" : ", " + Exits.line) + ", picture " + Math.round(pictureMs) + " ms (" + (fps == Math.rint(fps) ? String.valueOf(Math.round(fps)) : String.valueOf(fps)) + " a second set), filter " + Math.round(filterMs) + " ms, screen " + Math.round(screenMs) + " ms, " + s; }
    /** The last playback's speed, kept when the app is closed (0.56). */
    private String lastPlay() {
        android.content.SharedPreferences sp = getPreferences(MODE_PRIVATE); String l = Player.lastPlay;
        if (l.isEmpty()) return Player.lastPlay = sp.getString("lastPlay", ""); if (!l.equals(savedPlay)) { savedPlay = l; sp.edit().putString("lastPlay", l).apply(); } return l;
    }
    private String savedPlay;
    private String versionText;
    private String version() {
        if (versionText == null) try { versionText = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { versionText = "?"; }
        return versionText;
    }

    /** Camera thread: a frame between two pictures. The filter keeps the last six and joins them into the next picture. */
    @Override public void extra(Image img, int rotation, boolean mirror, long timeNs, int[] faceRect) {
        if (player != null && !recording) return;
        CameraSource cam = camera; boolean busy = cam != null && cam.pictureBusy();
        PictureEncoder en = enc;
        if (recording && en instanceof PuppetEncoder) {                        // the mouth between pictures (0.42); not under the lock, which the picture holds (0.48.2)
            try { ((PuppetEncoder) en).mouthFrame(img, rotation, mirror, Math.max(0, (timeNs - recStartNs) / 1_000_000), busy); } catch (Exception ignored) {}
        }
        if (busy) return;                                                      // the filter is making a picture: this frame is not joined
        synchronized (lock) {
            if (flat == 0 || !joinFrames) return;
            int[] s = SIZES[sizeIdx];
            if (!recording && (fw != (portrait ? s[1] : s[0]) || fh != (portrait ? s[0] : s[1]) || fk != colors)) return; // the filter is about to be rebuilt
            if (timeNs - lastCamNs > 1_000_000_000L) Flat.clearGathered(flat); // the camera paused: what was gathered is stale
            lastCamNs = timeNs;
            Image.Plane[] p = img.getPlanes();
            holdStep(p[0], img.getWidth(), img.getHeight(), faceRect);
            Flat.gather(flat, p[0].getBuffer(), p[0].getRowStride(), p[1].getBuffer(), p[2].getBuffer(), p[1].getRowStride(), p[1].getPixelStride(),
                    img.getWidth(), img.getHeight(), rotation, mirror);
        }
    }

    /** Camera thread: posterize the frame, show it, and encode it while recording. */
    @Override public void frame(Image img, int rotation, boolean mirror, long timeNs, int[] faces, int[] faceRect) {
        if (player != null && !recording) return; // the picture area is showing a recording
        final int[] copy; final int w, h; String fail = null; long whole0 = System.nanoTime();
        synchronized (lock) {
            int[] s = SIZES[sizeIdx];
            int dw = portrait ? s[1] : s[0], dh = portrait ? s[0] : s[1];
            if (!recording && (flat == 0 || fw != dw || fh != dh || fk != colors)) {
                if (flat != 0) Flat.destroy(flat);
                fw = dw; fh = dh; fk = colors;
                flat = Flat.create(fw, fh, fk);
                i420 = new byte[fw * fh * 3 / 2]; argb = new int[fw * fh];
            }
            if (flat == 0) return;
            // New colours every palSec seconds. The first frame of the new palette is a full key picture, since every colour changes.
            if (palSec > 0 && lastPalNs != 0 && timeNs - lastPalNs >= palSec * 1_000_000_000L) Flat.reset(flat);
            // Faces: full colours inside the boxes, fewer colours everywhere else. Off in Puppet (0.45): its setting is hidden there, and the box showed as a big rectangle.
            int focus = wantCodec == FrvWriter.PUPPET ? 0 : focusLvl, nFaces = focus > 0 && faces != null ? faces.length / 4 : 0;
            Image.Plane[] p = img.getPlanes();
            if (holdOn()) { // the box is made in the filter and follows the window; everything outside it is one flat colour
                Flat.setFocus(flat, faces, 0, holdSeen || faceRect != null ? 3 : 0);
                holdStep(p[0], img.getWidth(), img.getHeight(), faceRect);
                nFaces = faceRect != null ? 1 : 0;
            } else { Flat.setFocus(flat, faces, nFaces, focus); holdStep(p[0], img.getWidth(), img.getHeight(), faceRect); }
            Flat.setRound(flat, roundFor(fw, fh, roundLvl));
            if (!joinFrames || timeNs - lastCamNs > 1_000_000_000L) Flat.clearGathered(flat);
            lastCamNs = timeNs;
            Flat.setTrack(flat, palSec < 0 ? trackThr : 0, 2); // palSec -1: a new palette every picture, matched to the previous colours
            faceCount = nFaces;
            // 0.57: the points are found beside the filter, both from the same camera frame (on the owner's phone 114 ms and 36 ms: one after the other, with
            // the enlarging for the screen, made 4.3 pictures a second of the 6 asked for).
            final long tMs = Math.max(0, (timeNs - recStartNs) / 1_000_000); java.util.concurrent.Future<?> points = null;
            if (recording && enc instanceof CameraAware) { final CameraAware ca = (CameraAware) enc; points = pointThread.submit(() -> ca.cameraFrame(img, rotation, mirror, tMs)); }
            long f0 = System.nanoTime();
            int r = Flat.process(flat, p[0].getBuffer(), p[0].getRowStride(), p[1].getBuffer(), p[2].getBuffer(), p[1].getRowStride(), p[1].getPixelStride(),
                    img.getWidth(), img.getHeight(), rotation, mirror, smooth, HOLD[cleanLvl - 1], cleanLvl, ignoreLvl, i420, argb);
            if (points != null) try { points.get(); } catch (Exception e) { fail = "Recording stopped: " + (e.getCause() != null ? e.getCause() : e); }   // the frame is theirs until here
            if (r < 0) return;
            joinInfo = Flat.gatherInfo(flat); long f1 = System.nanoTime(); filterMs += ((f1 - f0) / 1e6f - filterMs) / 8;
            cameraOn = true;
            if (r == 1) { // the palette was just rebuilt, by the timer or because the scene stopped fitting it
                lastPalNs = timeNs;
                if (recording && enc != null) enc.requestKeyFrame();
            }
            if (recording && enc != null && fail == null) {
                // Still pictures: compare with the last stored picture, not the last frame, so slow changes add up and get stored.
                int still = wantCodec == FrvWriter.PUPPET ? 0 : stillLvl;   // Puppet: every picture carries the points (a skipped picture froze the lips)
                if (still > 0 && frames > 0 && r != 1 && Flat.changed(flat) * 1000L < (long) STILL[still - 1] * fw * fh) skipped++;
                else {
                    try {
                        enc.encode(i420, tMs); frames++; Flat.markSent(flat);
                    }
                    catch (Exception e) { fail = "Recording stopped: " + e.getMessage(); }
                }
            }
            copy = argb.clone(); w = fw; h = fh;
        }
        if (fail != null) { final String f = fail; runOnUiThread(() -> { stopRecording(); notice = f; }); }
        pictureMs += ((System.nanoTime() - whole0) / 1e6f - pictureMs) / 8;
        if (!showing.compareAndSet(false, true)) return;                       // 0.57: enlarged for the screen on a thread of its own; one still at it: this picture is not shown
        try {
            screenThread.execute(() -> {
                long s0 = System.nanoTime();
                try { if (player == null || recording) show(copy, w, h, 0); } finally { showing.set(false); }
                screenMs += ((System.nanoTime() - s0) / 1e6f - screenMs) / 8;
            });
        } catch (java.util.concurrent.RejectedExecutionException e) { showing.set(false); }
    }
    private final java.util.concurrent.atomic.AtomicBoolean showing = new java.util.concurrent.atomic.AtomicBoolean();
    private final java.util.concurrent.ExecutorService pointThread = java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "points")),
            screenThread = java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "screen"));
    /** How long the filter and the enlarging for the screen take for a picture, for the status line (0.56): about the last eight. */
    private volatile float filterMs, screenMs, pictureMs;

    /** Draws a picture on the screen. Smooth: enlarged here so that borders between colours run as smooth lines (jni/smooth.c);
     *  otherwise as it is, with hard pixel edges. tol: 0 for the filter's own picture, about 40 for one decoded from video,
     *  where a flat colour comes back as slightly different values. Called on the camera or the player thread. */
    private void show(final int[] px, final int w, final int h, int tol) {
        final boolean smooth = smoothView && tol >= 0, soft = smooth || tol < 0;   // tol < 0: drawn at its own size already (Sketch): scaled softly, not enlarged here
        final int f = smooth ? Flat.viewFactor(w, h) : 1, bw = w * f, bh = h * f;
        final int[] out;
        if (smooth) {
            int[] big = bigPool.poll();
            if (big == null || big.length != bw * bh) big = new int[bw * bh];
            Flat.upscale(px, w, h, f, tol, big);
            out = big;
        } else out = px;
        runOnUiThread(() -> {
            if (bmp == null || bmp.getWidth() != bw || bmp.getHeight() != bh || bmpSmooth != soft) {
                bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
                bmpSmooth = soft;
                BitmapDrawable d = new BitmapDrawable(getResources(), bmp);
                d.setFilterBitmap(soft); // blocks stay hard-edged when the screen scales them; the smooth picture is scaled softly
                preview.setImageDrawable(d);
            }
            bmp.setPixels(out, 0, bw, 0, 0, bw, bh);
            preview.invalidate();
            if (smooth && bigPool.size() < 2) bigPool.offer(out); // the array can be used again
        });
    }

    private void startRecording() {
        if (radio.busy()) { notice = "The radio is working: stop it first."; return; }
        if (SelfTestRun.running()) { notice = "The self-test is running."; return; }
        if (recording) return;
        if (!has(Manifest.permission.CAMERA) || !has(Manifest.permission.RECORD_AUDIO)) {
            pendingStart = true;
            requestPermissions(Build.VERSION.SDK_INT >= 31 ? new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.BLUETOOTH_CONNECT} : new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, REQ_PERM);
            return;
        }
        stopPlayback();
        final FrvWriter w; final long start;
        synchronized (lock) {
            if (flat == 0 || !cameraOn) { notice = "The camera has not started yet"; return; }
            File f = new File(dir(this), new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(new Date()) + ".frv");
            PictureEncoder e = null;
            try {
                // The sink reads `writer` when a packet comes out, which is always after it is set below.
                PictureEncoder.Sink sink = (type, t, d) -> { FrvWriter fw2 = writer; if (fw2 != null) fw2.write(type, t, d, 0, d.length); };
                e = wantCodec == FrvWriter.PUPPET ? new PuppetEncoder(this, flat, fw, fh, keySec, sink)
                        : wantCodec == FrvWriter.EXACT ? new ExactEncoder(flat, fw, fh, keySec, sink) : new VideoEncoder(wantCodec, fw, fh, fps, kbps * 1000, keySec, sink);
                FrvWriter.puppetVersion = e instanceof PuppetEncoder && ((PuppetEncoder) e).rich ? FrvWriter.VERSION_RICH : FrvWriter.VERSION_COARSE;   // what this encoder really sends
                writer = new FrvWriter(f, e.codec(), fw, fh, VoiceBridge.bitstream(), voiceQ);
            } catch (Exception ex) {
                if (e != null) e.close();
                writer = null; f.delete();
                notice = ex.getMessage() == null ? "Recording did not start" : ex.getMessage();
                return;
            }
            Flat.reset(flat);                    // every recording starts with new colours picked from the scene (the same as the New colours now button)
            enc = e; frames = 0; skipped = 0;
            encoderInfo = e.describe();
            recStartNs = start = System.nanoTime();
            lastPalNs = start;
            recording = true;
            w = writer;
        }
        if (lockLight && camera != null) camera.setLock(true);
        audio = new AudioCapture(this, voiceQ, sound.copyLive(), start, skipSilence, (t, d, len) -> w.write(FrvWriter.AUDIO, t, d, 0, len));
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LOCKED);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /** Starts the self-test or the 30 s test clip. Not while recording or exporting (they use the microphone, the encoder and the processor). The screen stays on meanwhile. */
    private void startTest(boolean clip) {
        if (SelfTestRun.running() || radio.busy()) return;
        if (recording || exporting) { notice = "Stop the recording or export first."; return; }
        if (clip && !has(Manifest.permission.RECORD_AUDIO)) { notice = "Allow the microphone, then press again."; requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERM); return; }
        stopPlayback();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Runnable off = () -> runOnUiThread(() -> getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
        if (clip) SelfTestRun.clip(this, sound.source, off); else SelfTestRun.runAll(this, off);
    }

    private void stopRecording() {
        if (!recording) return;
        AudioCapture a = audio; audio = null;
        if (a != null) { a.stop(); if (a.error != null) notice = a.error; }
        synchronized (lock) {
            recording = false;
            if (enc != null) { enc.close(); enc = null; } // flushes the last pictures into the file
            if (writer != null) { try { writer.close(); } catch (Exception e) { notice = "The recording may be incomplete: " + e.getMessage(); } writer = null; }
        }
        if (camera != null) camera.setLock(false);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void play(String name) {
        if (recording || radio.busy()) return;
        stopPlayback();
        final File f = named(name);
        if (!f.exists()) return;
        playName = f.getName();
        final Player[] self = new Player[1];
        self[0] = player = new Player(f, new Player.View() {
            @Override public void picture(int[] px, int w, int h) { if (player == self[0]) show(px, w, h, 40); }
            @Override public void picture(int[] px, int w, int h, int tol) { if (player == self[0]) show(px, w, h, tol); }
            @Override public void finished(String error) {
                if (error != null) notice = error;
                if (player == self[0]) { player = null; playName = null; }
            }
        });
    }

    private void stopPlayback() {
        Player p = player; player = null; playName = null;
        if (p != null) p.stop();
    }

    /** Files by radio (0.60, radiofile/README.md): sound through the loudspeaker or a cable to any voice radio, and back. */
    private pl.radiofile.RadioPort radio;      // made in onCreate: it needs the finished activity
    private final pl.radiofile.RadioPort.Listener radioEvents = new pl.radiofile.RadioPort.Listener() {
        @Override public void received(String name, byte[] file) {
            try {
                if (file.length > 3 && file[0] == 'F' && file[1] == 'R' && file[2] == 'V') {
                    byte[] b = Exchange.take(new java.io.ByteArrayInputStream(file)); File t = named("radio.part"), f = named(Exchange.name("rx_" + name, n -> named(n).exists()));
                    try (java.io.FileOutputStream o = new java.io.FileOutputStream(t)) { o.write(b); }
                    if (!t.renameTo(f)) throw new java.io.IOException("the file could not be written");
                    notice = "Received by radio: " + f.getName().replaceAll("\\.frv$", "") + ". It is in the list.";
                } else {
                    String n = "rx_" + Exchange.clean(name);
                    SelfTestRun.toDownloads(MainActivity.this, n, "application/octet-stream", o -> o.write(file)); notice = "Received by radio: " + n + ", saved to Download/FlatRaster.";
                }
            } catch (Exception e) { notice = "Received a file by radio, but not kept: " + e.getMessage(); }
        }
        @Override public void ended(String op, boolean done, String error) {
            if (error != null) notice = "Radio stopped: " + error; else if (done && op.equals("send")) notice = "Sent. The other side says when it has the whole file.";
            runOnUiThread(() -> { getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); if (inView && has(Manifest.permission.CAMERA) && camera == null) startCamera(); });
        }
    };
    private boolean inView;
    /** Makes room for the radio: no playing, no camera (its work would only heat the phone), and the screen stays on. Null when it may start, else why not. */
    private String radioReady() {
        if (radio.busy()) return "The radio is working already.";
        if (recording || exporting || SelfTestRun.running()) return "Stop the recording, export or self-test first.";
        stopPlayback(); if (camera != null) { camera.close(); camera = null; cameraOn = false; }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); return null;
    }

    /** Saves an ordinary .mp4 copy to Movies/FlatRaster, where the gallery and other apps can see it. */
    private void exportMp4(String name) {
        final File src = named(name);
        if (exporting || !src.exists()) return;
        exporting = true;
        new Thread(() -> {
            String out = src.getName().replaceAll("\\.frv$", "") + ".mp4";
            File tmp = new File(getCacheDir(), out);
            Uri uri = null;
            try {
                Mp4Export.export(src, tmp);
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Video.Media.DISPLAY_NAME, out);
                cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                cv.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/FlatRaster");
                uri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) throw new java.io.IOException("Android refused to create the file");
                try (InputStream in = new FileInputStream(tmp); OutputStream o = getContentResolver().openOutputStream(uri)) {
                    if (o == null) throw new java.io.IOException("Android refused to open the file");
                    byte[] buf = new byte[65536];
                    for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
                }
                notice = "Saved to Movies/FlatRaster/" + out;
            } catch (Exception e) {
                if (uri != null) try { getContentResolver().delete(uri, null, null); } catch (Exception ignored) {}
                notice = "MP4 not saved: " + e.getMessage();
            } finally { tmp.delete(); exporting = false; }
        }, "export").start();
    }

    /** Duration in ms and video format of a recording; cached, because it means reading the whole file. */
    private long[] info(File f) {
        String key = f.getName() + ":" + f.length() + ":" + f.lastModified();
        synchronized (infoCache) {
            long[] v = infoCache.get(key);
            if (v == null) {
                try { FrvReader r = new FrvReader(f); v = new long[]{r.durationMs(), r.codec}; } catch (Exception e) { v = new long[]{-1, -1}; }
                if (infoCache.size() > 500) infoCache.clear();
                infoCache.put(key, v);
            }
            return v;
        }
    }

    private final class Bridge {
        @JavascriptInterface public String status() {
            try {
                JSONObject o = new JSONObject();
                boolean rec = recording;
                o.put("rec", rec).put("camera", cameraOn).put("exporting", exporting).put("encoder", describeEncoder());
                int[] s = SIZES[sizeIdx];
                int w = portrait ? s[1] : s[0], h = portrait ? s[0] : s[1];
                if (w != availW || h != availH) { avail = VideoEncoder.available(w, h); availW = w; availH = h; }
                o.put("avail", avail).put("w", w).put("h", h);
                CameraSource cam = camera;
                o.put("fhold", holdFace).put("holdSeen", holdSeen);
                o.put("focus", focusLvl > 0).put("faces", faceCount).put("faceOk", cam != null && cam.faceSupported);
                int ji = joinInfo;
                o.put("joined", joinFrames ? ji & 255 : 0).put("joinBase", (ji >> 8) & 255).put("joinLimit", ji >> 16).put("roundOff", roundLvl > 0 && roundFor(w, h, roundLvl) == 0);
                FrvWriter wr = writer; AudioCapture a = audio;
                if (rec && wr != null) {
                    double sec = Math.max(0.001, (System.nanoTime() - recStartNs) / 1e9);
                    o.put("ms", (long) (sec * 1000)).put("bytes", wr.bytes).put("frames", frames).put("skipped", skipped)
                            .put("vbps", wr.videoBytes * 8 / sec).put("abps", wr.audioBytes * 8 / sec)
                            .put("level", a == null ? 0 : a.level).put("overload", a != null && a.overload).put("quiet", a != null && a.quiet)
                            .put("gain", a == null ? 0 : a.gain).put("vad", a == null ? 0 : a.vad).put("routed", a == null ? "" : a.routed);
                    if (a != null) a.overload = false;
                }
                Player p = player;
                if (p != null) o.put("play", playName).put("pos", p.positionMs).put("dur", p.durationMs).put("drawMs", p.drawn > 0 ? p.drawNs / p.drawn / 1_000_000 : 0).put("slowMs", p.slowNs / 1_000_000).put("drawFps", p.drawn > 0 && p.positionMs > 500 ? p.drawn * 1000.0 / p.positionMs : 0);
                if (radio.busy()) {
                    JSONObject r = new JSONObject().put("op", radio.op).put("name", radio.name).put("secs", radio.seconds()).put("total", radio.total).put("route", radio.route).put("vol", radio.volume()).put("level", radio.level).put("sent", radio.sent()).put("frames", radio.frames());
                    pl.radiofile.RadioFile.Receiver x = radio.receiver();
                    if (x != null) r.put("mode", x.mode).put("got", x.got).put("needed", x.needed).put("ok", x.framesOk).put("sync", x.sync).put("snr", Float.isFinite(x.snr) ? Math.round(x.snr) : 0);
                    o.put("radio", r);
                }
                o.put("sampling", idleSampling || (a != null && (a.sampling || a.sampleReq))).put("hasNoise", NoiseStore.has(MainActivity.this));
                String n = notice; notice = null;
                if (n == null && a != null && a.notice != null) { n = a.notice; a.notice = null; }
                if (n != null) o.put("notice", n);
                return o.toString();
            } catch (Exception e) { return "{}"; }
        }

        @JavascriptInterface public String list() {
            JSONArray arr = new JSONArray();
            File[] fs = dir(MainActivity.this).listFiles((d, n) -> n.endsWith(".frv"));
            if (fs == null) return "[]";
            Arrays.sort(fs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            FrvWriter wr = writer;
            try {
                for (File f : fs) {
                    JSONObject o = new JSONObject().put("name", f.getName()).put("size", f.length()).put("time", f.lastModified());
                    if (!(recording && wr != null && f.equals(fs[0]))) { // the file being written is not complete yet
                        long[] i = info(f);
                        o.put("ms", i[0]).put("codec", i[1] >= 0 ? FrvWriter.CODEC_NAME[(int) i[1]] : "");
                    }
                    arr.put(o);
                }
            } catch (Exception ignored) {}
            return arr.toString();
        }

        @JavascriptInterface public String microphones() { return MicRoute.list(MainActivity.this); }
        @JavascriptInterface public void sampleNoise() {
            if (!has(Manifest.permission.RECORD_AUDIO)) { runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERM)); return; }
            AudioCapture a = audio;
            if (a != null) { a.sampleReq = true; return; }
            if (idleSampling) return;
            idleSampling = true;
            final SoundSettings s = sound.copyLive();
            VoiceBridge.thread(() -> { String e = NoiseStore.sample(MainActivity.this, s); notice = e == null ? "Noise sample saved" : "Noise sample failed: " + e; idleSampling = false; }, "sample").start();
        }
        @JavascriptInterface public void clearNoise() { NoiseStore.clear(MainActivity.this); notice = "Noise sample cleared"; }
        @JavascriptInterface public String voiceModes() { return new JSONArray(Arrays.asList(VoiceBridge.levelNames())).toString(); }

        /** Settings from the controls. Size, colours, format and voice mode wait until a recording has ended. */
        @JavascriptInterface public void config(String json) {
            try {
                JSONObject o = new JSONObject(json);
                final int oldMin = cameraMin();                              // the camera's speed before these settings (0.42)
                PuppetEncoder.mouthTrack = o.optBoolean("pmouth", true);
                PuppetEncoder.inkLines = o.optBoolean("pink", true);
                PuppetEncoder.sketch = PuppetPlayback.sketch = o.optBoolean("plook", true);   // Sketch (0.46): sends the light stream and draws Puppet files as ink and watercolour
                Nets.on = o.optBoolean("pnet", true);                       // light nets for Rich's full pictures (0.52)
                PuppetEncoder.limitBps = Math.max(0, Math.min(50000, o.optInt("plimit", 10000)));   // rate limit with the voice, Rich only (0.52)
                PuppetEncoder.richDetail = o.optBoolean("pdet", true);        // Sketch detail: Rich (about 8 kbit/s with voice) or Fewest bytes (as 0.50)
                smooth = Math.max(0, Math.min(6, o.optInt("smooth", smooth)));
                palSec = Math.max(-1, Math.min(600, o.optInt("pal", palSec)));
                cleanLvl = Math.max(1, Math.min(3, o.optInt("clean", cleanLvl)));
                ignoreLvl = Math.max(0, Math.min(3, o.optInt("ignore", ignoreLvl)));
                stillLvl = Math.max(0, Math.min(3, o.optInt("still", stillLvl)));
                focusLvl = Math.max(0, Math.min(2, o.optInt("focus", focusLvl)));
                roundLvl = Math.max(0, Math.min(2, o.optInt("round", roundLvl)));
                trackThr = Math.max(1, Math.min(60, o.optInt("thr", trackThr)));
                smoothView = o.optBoolean("view", smoothView);
                holdBox = Math.max(0, Math.min(1000, o.optInt("fbox", holdBox)));
                final boolean hold = o.optBoolean("fhold", holdFace);
                if (hold != holdFace) { synchronized (lock) { holdFace = hold; holdSeen = false; } }
                final boolean join = o.optBoolean("join", joinFrames);
                if (join != joinFrames) { joinFrames = join; runOnUiThread(() -> { if (camera != null) camera.setGather(join); }); }
                if (recording) return;
                sizeIdx = Math.max(0, Math.min(SIZES.length - 1, o.optInt("size", sizeIdx)));
                colors = Math.max(2, Math.min(32, o.optInt("colors", colors)));
                kbps = Math.max(1, Math.min(1000, o.optInt("kbps", kbps)));
                keySec = Math.max(1, Math.min(600, o.optInt("key", keySec)));
                skipSilence = o.optBoolean("skip", skipSilence);
                lockLight = o.optBoolean("lock", lockLight);
                PuppetDraw.lines = Math.max(0, Math.min(3, o.optInt("plines", 3)));
                PuppetDraw.lipGain = Math.max(10, Math.min(40, o.optInt("plips", 13))) / 10f;
                PuppetEncoder.turnKeys = o.optBoolean("pturn", true);
                wantCodec = Math.max(-1, Math.min(FrvWriter.PUPPET, o.optInt("codec", wantCodec)));
                if (wantCodec == FrvWriter.OLD_PUPPET || wantCodec == FrvWriter.OLD_PUPPET2) wantCodec = FrvWriter.PUPPET;   // a setting stored by 0.19 to 0.28
                // Sound, as in Codec2 Recorder. Rec level, sensitivity and hold apply at once, also while recording; the rest from the next recording.
                sound.gainDb = o.optBoolean("auto", true) ? -100 : Math.max(-12, Math.min(36, o.optInt("rl", 12)));
                sound.sensitivity = Math.max(1, Math.min(10, o.optInt("sens", sound.sensitivity)));
                sound.hold = Math.max(0.5, Math.min(3, o.optDouble("hold", sound.hold)));
                if (!recording) {
                    sound.source = o.optInt("src", sound.source); sound.device = o.optInt("mic", sound.device); sound.denoise = o.optBoolean("dn", sound.denoise);
                    sound.treble = Math.max(0, Math.min(2, o.optInt("tb", sound.treble))); sound.floor = Math.max(0.05, Math.min(0.5, o.optDouble("st", sound.floor)));
                    sound.rumble = Math.max(40, Math.min(400, o.optInt("rm", sound.rumble))); sound.lift = Math.max(0, Math.min(12, o.optDouble("cl", sound.lift)));
                    sound.gate = Math.max(0, Math.min(30, o.optDouble("ng", sound.gate))); sound.comp = Math.max(1, Math.min(8, o.optDouble("cp", sound.comp)));
                }
                int m = VoiceBridge.levelOf(o.optString("voice", ""));
                if (m >= 0) voiceQ = m;
                double oldFps = fps;
                fps = Math.max(0.2, Math.min(15, o.optDouble("fps", fps)));
                final boolean f = o.optBoolean("front", front), rate = (fps != oldFps || cameraMin() != oldMin) && !recording;   // the camera's speed is chosen from the picture rate when it opens (0.40)
                runOnUiThread(() -> {
                    if (camera != null) camera.setFps(fps);
                    boolean turn = f != front; front = f;
                    if (camera != null && (turn || rate)) startCamera();
                });
            } catch (Exception ignored) {}
        }

        // ---- self-test (stage 0 of ROADMAP.md): see SelfTestRun ----
        @JavascriptInterface public String testState() { try { return SelfTestRun.state().toString(); } catch (Exception e) { return "{}"; } }
        @JavascriptInterface public void testRun() { runOnUiThread(() -> startTest(false)); }
        @JavascriptInterface public void testClip() { runOnUiThread(() -> startTest(true)); }
        @JavascriptInterface public void testCopy() {
            runOnUiThread(() -> {
                getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("Self-test report", SelfTestRun.report()));
                notice = "Report copied. Paste it where you want it.";
            });
        }
        /** Why the app last stopped by itself (0.57, Exits): on the clipboard. */
        @JavascriptInterface public boolean hasCrash() { return !Exits.report.isEmpty(); }
        @JavascriptInterface public void copyCrash() {
            runOnUiThread(() -> {
                getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("Crash report", Exits.report));
                notice = "Crash report copied. Paste it in your chat.";
            });
        }
        @JavascriptInterface public void testStop() { SelfTestRun.cancel(); }
        @JavascriptInterface public void testShare() {
            runOnUiThread(() -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, SelfTestRun.report())
                    .putExtra(Intent.EXTRA_SUBJECT, "FlatRaster self-test"), "Share report")));
        }
        @JavascriptInterface public void newPalette() { synchronized (lock) { if (flat != 0) Flat.reset(flat); } } // the next frame rebuilds it and asks for a key picture
        @JavascriptInterface public void startRec() { runOnUiThread(MainActivity.this::startRecording); }
        @JavascriptInterface public void stopRec() { runOnUiThread(MainActivity.this::stopRecording); }
        @JavascriptInterface public void play(String name) { runOnUiThread(() -> MainActivity.this.play(name)); }
        @JavascriptInterface public void stopPlay() { runOnUiThread(MainActivity.this::stopPlayback); }
        @JavascriptInterface public void mp4(String name) { exportMp4(name); }
        @JavascriptInterface public void remove(String name) { if (new File(name).getName().equals(playName)) runOnUiThread(MainActivity.this::stopPlayback); named(name).delete(); }
        @JavascriptInterface public boolean rename(String name, String to) {
            String clean = to.trim().replaceAll("[^\\p{L}\\p{N} _.-]", "_");
            if (clean.isEmpty()) return false;
            if (!clean.endsWith(".frv")) clean += ".frv";
            File dst = named(clean);
            return !dst.exists() && named(name).renameTo(dst);
        }
        /** Any file from the phone into the recordings (0.59), e.g. one Codec2 Recorder received by radio. */
        @JavascriptInterface public void openFile() {
            if (recording || radio.busy()) { notice = "Stop the recording or the radio first."; return; }
            runOnUiThread(() -> {
                try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_OPEN); }
                catch (android.content.ActivityNotFoundException e) { notice = "This phone has no app to choose files with."; }
            });
        }
        /** Seconds on air for a recording at a speed of RadioFile with so many percent spare frames; -1: too large. */
        @JavascriptInterface public double radioSecs(String name, int mode, int extra) {
            File f = named(name); if (f.length() > pl.radiofile.RadioFile.MAX_FILE) return -1;
            double[] s = {0}; Thread t = pl.radiofile.RadioFile.thread(() -> s[0] = pl.radiofile.RadioFile.seconds(mode, f.getName().length(), f.length(), Math.max(0, extra)), "radio length");
            t.start(); try { t.join(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } return s[0];
        }
        /** extra: spare frames in percent; -1 repeats until stopped. */
        @JavascriptInterface public void radioSend(String name, int mode, int extra) {
            runOnUiThread(() -> {
                byte[] b; try { b = java.nio.file.Files.readAllBytes(named(name).toPath()); } catch (Exception e) { notice = "Not sent: " + e.getMessage(); return; }
                if (b.length > pl.radiofile.RadioFile.MAX_FILE) { notice = "Too large to send by radio: 100 kB at most."; return; }
                String no = radioReady(); if (no != null) { notice = no; return; }
                radio.send(named(name).getName(), b, mode, Math.max(0, extra), extra < 0);
            });
        }
        @JavascriptInterface public void radioReceive() {
            runOnUiThread(() -> {
                if (!has(Manifest.permission.RECORD_AUDIO)) { notice = "Allow the microphone, then press again."; requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERM); return; }
                String no = radioReady(); if (no != null) { notice = no; return; } radio.receive();
            });
        }
        @JavascriptInterface public void radioTone() { runOnUiThread(() -> { String no = radioReady(); if (no != null) { notice = no; return; } radio.tone(); }); }
        @JavascriptInterface public void radioStop() { radio.stop(); }
        /** A copy of the recording in Download/FlatRaster, where other apps can pick it. */
        @JavascriptInterface public void saveFile(String name) {
            final File f = named(name);
            new Thread(() -> {
                try { SelfTestRun.toDownloads(MainActivity.this, f.getName(), "application/octet-stream", o -> java.nio.file.Files.copy(f.toPath(), o)); notice = "Saved to Download/FlatRaster: " + f.getName(); }
                catch (Exception e) { notice = "Not saved: " + e.getMessage(); }
            }, "save").start();
        }
        @JavascriptInterface public void share(String name) {
            runOnUiThread(() -> {
                Uri u = new Uri.Builder().scheme("content").authority("pl.flatraster.files").appendPath(new File(name).getName()).build();
                Intent i = new Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(i, "Share recording"));
            });
        }
    }
}
