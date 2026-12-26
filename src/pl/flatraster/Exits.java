package pl.flatraster;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Why the app last stopped by itself (0.57). The owner's first 0.56 recording was a file of 0 bytes: the app had died within a second and nothing
 *  said why. Android (11 and later) remembers the reason of each end, also through an update of the app; a fault in the app's own Java code is
 *  written down here as well. Nothing leaves the phone unless the owner copies the report. */
final class Exits {
    private static final String KEEP = "crash.txt";
    /** The whole report, and one line of it for the status line; empty when nothing went wrong in the last week. */
    static volatile String report = "", line = "";

    /** From now on an unexpected fault leaves its trace in the app's folder; then Android does as always. */
    static void watch(Context c) {
        final File f = new File(c.getApplicationContext().getFilesDir(), KEEP); final Thread.UncaughtExceptionHandler was = Thread.getDefaultUncaughtExceptionHandler();
        if (was instanceof Writer) return;
        Thread.setDefaultUncaughtExceptionHandler(new Writer(f, was));
    }
    private static final class Writer implements Thread.UncaughtExceptionHandler {
        private final File f; private final Thread.UncaughtExceptionHandler was;
        Writer(File f, Thread.UncaughtExceptionHandler was) { this.f = f; this.was = was; }
        @Override public void uncaughtException(Thread t, Throwable e) {
            try (java.io.PrintWriter w = new java.io.PrintWriter(f, "UTF-8")) { w.println(when(System.currentTimeMillis()) + ", thread " + t.getName()); e.printStackTrace(w); } catch (Throwable ignored) {}
            if (was != null) was.uncaughtException(t, e);
        }
    }

    /** Reads Android's list; not on the main thread (a trace can be large). */
    static void look(Context c) {
        StringBuilder b = new StringBuilder(); String first = "";
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                List<ApplicationExitInfo> l = c.getSystemService(ActivityManager.class).getHistoricalProcessExitReasons(null, 0, 16);
                for (ApplicationExitInfo x : l) {
                    if (System.currentTimeMillis() - x.getTimestamp() > 7 * 86_400_000L) continue;
                    String n = name(x.getReason(), x.getImportance()); if (n == null) continue;
                    String at = when(x.getTimestamp()), d = x.getDescription(), tr = trace(x);
                    b.append(at).append("  ").append(n).append(", status ").append(x.getStatus()).append(", importance ").append(x.getImportance()).append(", memory ").append(x.getPss() / 1024).append(" MB").append(d == null ? "" : "\n" + d).append('\n').append(tr).append('\n');
                    if (first.isEmpty()) first = "stopped by itself " + at.substring(5, 16) + ": " + n + (d == null ? "" : " (" + d.substring(0, Math.min(60, d.length())).replace('\n', ' ') + ")");
                }
            }
            File f = new File(c.getFilesDir(), KEEP);
            if (f.exists() && System.currentTimeMillis() - f.lastModified() < 7 * 86_400_000L) {
                String s = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); b.append("The app's own note:\n").append(s, 0, Math.min(6000, s.length()));
                if (first.isEmpty()) first = "stopped by itself " + when(f.lastModified()).substring(5, 16);
            }
        } catch (Throwable e) { b.append("The reasons could not be read: ").append(e).append('\n'); }
        if (b.length() > 0) b.insert(0, "FlatRaster, Android " + Build.VERSION.RELEASE + ", " + Build.MODEL + "\n\n");
        report = b.toString(); line = first;
    }

    /** The reasons that are faults, in words; null for an ordinary end (closed by the user, updated, put away in the background). */
    static String name(int reason, int importance) {
        boolean seen = importance <= 200;                                      // it was on the screen
        switch (reason) {
            case ApplicationExitInfo.REASON_CRASH: return "crash (Java)";
            case ApplicationExitInfo.REASON_CRASH_NATIVE: return "crash (native code)";
            case ApplicationExitInfo.REASON_ANR: return "did not answer";
            case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE: return "did not start";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "used too much";
            case ApplicationExitInfo.REASON_LOW_MEMORY: return seen ? "out of memory" : null;
            case ApplicationExitInfo.REASON_SIGNALED: return seen ? "killed" : null;
            default: return null;
        }
    }

    private static String trace(ApplicationExitInfo x) {
        if (x.getReason() != ApplicationExitInfo.REASON_CRASH_NATIVE && x.getReason() != ApplicationExitInfo.REASON_ANR) return "";
        try (InputStream in = x.getTraceInputStream()) {
            if (in == null) return "(no trace)\n";
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(); byte[] t = new byte[16384]; for (int r; o.size() < 4_000_000 && (r = in.read(t)) > 0; ) o.write(t, 0, r);
            return x.getReason() == ApplicationExitInfo.REASON_ANR ? main(new String(o.toByteArray(), StandardCharsets.UTF_8)) : words(o.toByteArray(), 150);
        } catch (Throwable e) { return "(trace not readable: " + e + ")\n"; }
    }
    /** The main thread's part of a "did not answer" trace. */
    static String main(String s) { int i = Math.max(0, s.indexOf("\"main\"")); return s.substring(i, Math.min(s.length(), i + 5000)) + "\n"; }
    /** The readable words in a native crash's record (a packed format): the signal, the abort message, functions and libraries, the crashed thread's first. */
    static String words(byte[] b, int most) {
        StringBuilder out = new StringBuilder(), w = new StringBuilder(); int n = 0; String was = "";
        for (int i = 0; i <= b.length && n < most; i++) {
            int c = i < b.length ? b[i] : 0;
            if (c >= 32 && c < 127) { w.append((char) c); continue; }
            String s = w.toString().trim(); w.setLength(0);
            if (s.length() < 5 || s.equals(was)) continue;
            was = s; out.append(s, 0, Math.min(200, s.length())).append('\n'); n++;
        }
        return out.toString();
    }
    private static String when(long ms) { return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date(ms)); }
}
