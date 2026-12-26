package pl.radiofile;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;

/** RadioFile on a phone: sends through the loudspeaker (or a cable) and receives through the microphone (or a cable). One thing at a time. The app asks for
 *  RECORD_AUDIO itself and keeps its screen on, or runs this in a foreground service: Android silences the microphone of an app that is not in view. */
public final class RadioPort {
    /** Called on the port's own thread. */
    public interface Listener {
        /** A whole file, checked. The name comes from the other side: clean it before using it as a file name. */
        void received(String name, byte[] file);
        /** Sending is over (done), or anything ended by stop() or a fault; error is null when nothing went wrong. */
        void ended(String op, boolean done, String error);
    }
    private final Context ctx; private final Listener to;
    private volatile Thread worker; private volatile boolean run;
    private volatile RadioFile.Sender tx; private volatile RadioFile.Receiver rx; private volatile long startedMs;
    /** What runs: "" nothing, "send", "receive", "tone". */
    public volatile String op = ""; public volatile String name = "", route = "";
    public volatile float level; public volatile double total;

    public RadioPort(Context c, Listener l) { ctx = c.getApplicationContext(); to = l; }

    public boolean busy() { return !op.isEmpty(); }
    public double seconds() { return busy() ? (System.currentTimeMillis() - startedMs) / 1000.0 : 0; }
    public int sent() { RadioFile.Sender s = tx; return s == null ? 0 : s.sent; }
    public int frames() { RadioFile.Sender s = tx; return s == null ? 0 : s.frames; }
    /** What is being received, or null. */
    public RadioFile.Receiver receiver() { return rx; }
    /** Media volume in percent: about 75 suits a phone's loudspeaker. */
    public int volume() { AudioManager a = ctx.getSystemService(AudioManager.class); return 100 * a.getStreamVolume(AudioManager.STREAM_MUSIC) / Math.max(1, a.getStreamMaxVolume(AudioManager.STREAM_MUSIC)); }

    public boolean send(String name, byte[] file, int mode, int extraPct, boolean repeat) {
        return start("send", name, () -> {
            try (RadioFile.Sender s = new RadioFile.Sender(mode, name, file, extraPct)) {
                tx = s; total = repeat ? 0 : s.seconds; AudioTrack t = speaker(); startedMs = System.currentTimeMillis(); long[] n = {0};
                try { s.run((b, k) -> { play(t, b, k); n[0] += k; }, () -> !run, repeat); drain(t, n[0]); } finally { drop(t); }
            } finally { tx = null; }
        });
    }
    /** A steady tone until stopped, to set the level at the radio. */
    public boolean tone() {
        return start("tone", "", () -> { AudioTrack t = speaker(); try { while (run) RadioFile.tone((b, k) -> play(t, b, k), 1.0, 8000); } finally { drop(t); } });
    }
    /** Listens until stopped; every whole file goes to the listener. */
    public boolean receive() {
        return start("receive", "", () -> {
            AudioRecord r = null;
            try (RadioFile.Receiver x = new RadioFile.Receiver()) {
                rx = x; r = microphone(); short[] b = new short[RadioFile.FS / 10];
                while (run) {
                    int g = 0; while (g < b.length && run) { int k = r.read(b, g, b.length - g); if (k < 0) throw new IllegalStateException("the microphone stopped (" + k + ")"); g += k; }
                    if (!run) break;
                    int p = 1; for (short v : b) p = Math.max(p, Math.abs((int) v)); level = (float) Math.max(0, 1 + Math.log10(p / 32767.0) / 3); // 60 dB on the bar
                    if (x.feed(b, b.length)) to.received(x.name, x.file);
                }
            } finally { rx = null; if (r != null) { try { r.stop(); } catch (Exception ignored) {} r.release(); } }
        });
    }
    /** Ends what runs and waits for it, at most two seconds. */
    public void stop() { run = false; Thread w = worker; if (w != null && w != Thread.currentThread()) try { w.join(2000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }

    private interface Job { void go() throws Exception; }
    private synchronized boolean start(String what, String of, Job j) {
        if (busy()) return false;
        op = what; name = of; route = ""; level = 0; total = 0; run = true; startedMs = System.currentTimeMillis();
        worker = RadioFile.thread(() -> {
            String err = null; try { j.go(); } catch (Throwable e) { err = e.getMessage() == null ? e.toString() : e.getMessage(); }
            boolean done = run && err == null; run = false; worker = null; op = ""; level = 0; to.ended(what, done, err);
        }, "radio " + what);
        worker.start(); return true;
    }

    /** A cable to the radio if one is there, else the phone's own part; never Bluetooth, whose coders spoil the tones. */
    private AudioDeviceInfo device(boolean out) {
        AudioDeviceInfo own = null;
        for (AudioDeviceInfo d : ctx.getSystemService(AudioManager.class).getDevices(out ? AudioManager.GET_DEVICES_OUTPUTS : AudioManager.GET_DEVICES_INPUTS)) switch (d.getType()) {
            case AudioDeviceInfo.TYPE_USB_DEVICE: case AudioDeviceInfo.TYPE_USB_HEADSET: case AudioDeviceInfo.TYPE_WIRED_HEADSET: case AudioDeviceInfo.TYPE_WIRED_HEADPHONES: case AudioDeviceInfo.TYPE_LINE_ANALOG: route = "cable"; return d;
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: if (out) own = d; break;
            case AudioDeviceInfo.TYPE_BUILTIN_MIC: if (!out && own == null) own = d; break;
        }
        route = out ? "loudspeaker" : "microphone"; return own;
    }
    /** Plain media output with no speech processing, so the tones reach the loudspeaker unchanged. */
    private AudioTrack speaker() {
        int min = AudioTrack.getMinBufferSize(RadioFile.FS, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack t = new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(RadioFile.FS).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(Math.max(min, RadioFile.FS)).setTransferMode(AudioTrack.MODE_STREAM).build();
        AudioDeviceInfo d = device(true); if (d != null) t.setPreferredDevice(d);
        t.play(); return t;
    }
    private void play(AudioTrack t, short[] b, int n) { for (int o = 0; o < n && run; ) { int k = t.write(b, o, Math.min(n - o, 1600)); if (k < 0) throw new IllegalStateException("the sound output stopped (" + k + ")"); o += k; } }
    /** Lets the last sound out before the track is closed. */
    private void drain(AudioTrack t, long samples) throws InterruptedException {
        t.stop(); long end = System.currentTimeMillis() + 3000; while (run && (t.getPlaybackHeadPosition() & 0xffffffffL) < samples && System.currentTimeMillis() < end) Thread.sleep(30);
    }
    private static void drop(AudioTrack t) { try { t.pause(); t.flush(); } catch (Exception ignored) {} t.release(); }
    /** The microphone with the least processing the phone offers: noise suppression and automatic gain spoil the tones. */
    private AudioRecord microphone() {
        boolean raw = "true".equals(ctx.getSystemService(AudioManager.class).getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
        int min = AudioRecord.getMinBufferSize(RadioFile.FS, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord r = new AudioRecord(raw ? MediaRecorder.AudioSource.UNPROCESSED : MediaRecorder.AudioSource.VOICE_RECOGNITION, RadioFile.FS, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 8 * RadioFile.FS));
        if (r.getState() != AudioRecord.STATE_INITIALIZED) { r.release(); throw new IllegalStateException("the microphone did not start"); }
        AudioDeviceInfo d = device(false); if (d != null) r.setPreferredDevice(d);
        r.startRecording(); return r;
    }
}
