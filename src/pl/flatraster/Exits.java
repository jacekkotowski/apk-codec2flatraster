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
                    String at = when(x.getTimestamp()), d = x.getDescription(), tr, brief = "";
                    if (x.getReason() == ApplicationExitInfo.REASON_CRASH_NATIVE) { String[] q = nativeCrash(x); tr = q[1]; brief = q[0]; } else tr = trace(x);
                    b.append(at).append("  ").append(n).append(", status ").append(x.getStatus()).append(", importance ").append(x.getImportance()).append(", memory ").append(x.getPss() / 1024).append(" MB").append(d == null ? "" : "\n" + d).append('\n').append(tr).append('\n');
                    if (first.isEmpty()) first = "stopped by itself " + at.substring(5, 16) + ": " + n + (!brief.isEmpty() ? ", " + brief : d == null ? "" : " (" + d.substring(0, Math.min(60, d.length())).replace('\n', ' ') + ")");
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
        if (x.getReason() != ApplicationExitInfo.REASON_ANR) return "";
        try (InputStream in = x.getTraceInputStream()) {
            if (in == null) return "(no trace)\n";
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(); byte[] t = new byte[16384]; for (int r; o.size() < 4_000_000 && (r = in.read(t)) > 0; ) o.write(t, 0, r);
            return main(new String(o.toByteArray(), StandardCharsets.UTF_8));
        } catch (Throwable e) { return "(trace not readable: " + e + ")\n"; }
    }
    private static String[] nativeCrash(ApplicationExitInfo x) {
        try (InputStream in = x.getTraceInputStream()) {
            if (in == null) return new String[]{"", "(no trace)\n"};
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(); byte[] t = new byte[16384]; for (int r; o.size() < 16_000_000 && (r = in.read(t)) > 0; ) o.write(t, 0, r);
            try { return tomb(o.toByteArray()); } catch (RuntimeException e) { return new String[]{"", "(read as plain words: " + e + ")\n" + words(o.toByteArray(), 150)}; }
        } catch (Throwable e) { return new String[]{"", "(trace not readable: " + e + ")\n"}; }
    }

    // ---- Android's record of a native crash (12 and later): a protobuf message, system/core/debuggerd/proto/tombstone.proto (0.58). 0.57 printed its
    // first readable words, among which the thread that crashed need not be. Neither memory contents nor the phone's log are taken from it.
    /** One field of a message: its number, and a number or the bytes from..to. */
    private static final class Field { int no, from, to; long v; }
    private static java.util.List<Field> fields(byte[] b, int from, int to) {
        java.util.ArrayList<Field> l = new java.util.ArrayList<>(); int[] p = {from};
        while (p[0] < to) {
            long k = varint(b, p, to); Field f = new Field(); f.no = (int) (k >>> 3);
            switch ((int) (k & 7)) {
                case 0: f.v = varint(b, p, to); break;
                case 1: p[0] += 8; break;
                case 5: p[0] += 4; break;
                case 2: long n = varint(b, p, to); if (n < 0 || n > to - p[0]) throw new IllegalStateException("cut short"); f.from = p[0]; f.to = p[0] += (int) n; break;
                default: throw new IllegalStateException("not a crash record");
            }
            if (p[0] > to) throw new IllegalStateException("cut short");
            l.add(f);
        }
        return l;
    }
    private static long varint(byte[] b, int[] p, int to) {
        long v = 0; for (int s = 0; s < 64; s += 7) { if (p[0] >= to) throw new IllegalStateException("cut short"); byte c = b[p[0]++]; v |= (long) (c & 127) << s; if (c >= 0) return v; }
        throw new IllegalStateException("not a crash record");
    }
    private static String text(byte[] b, Field f) { return new String(b, f.from, f.to - f.from, StandardCharsets.UTF_8); }

    /** {in a few words for the status line, the report}: the signal, what the system says of the cause, the calls of the thread that crashed, and
     *  where the app's other threads were. */
    static String[] tomb(byte[] b) {
        long tid = -1; String sig = "", brief = "", crashed = ""; StringBuilder head = new StringBuilder(), rest = new StringBuilder(); java.util.List<Field> all = fields(b, 0, b.length);
        for (Field f : all) {
            if (f.no == 6) tid = f.v;
            else if (f.no == 20) head.append("the app had run for ").append(f.v).append(" s\n");
            else if (f.no == 14) head.append("message: ").append(text(b, f)).append('\n');
            else if (f.no == 15) { for (Field g : fields(b, f.from, f.to)) if (g.no == 1) head.append("cause: ").append(text(b, g)).append('\n'); }
            else if (f.no == 10) {
                String code = ""; boolean at = false; long a = 0;
                for (Field g : fields(b, f.from, f.to)) { if (g.no == 2) sig = text(b, g); else if (g.no == 4) code = text(b, g); else if (g.no == 8) at = g.v != 0; else if (g.no == 9) a = g.v; }
                head.append(sig).append(' ').append(code).append(at ? " at 0x" + Long.toHexString(a) : "").append('\n');
            }
        }
        for (Field f : all) {
            if (f.no != 16) continue;
            for (Field m : fields(b, f.from, f.to)) {
                if (m.no != 2) continue;                                           // the map's value: the thread
                long id = 0; String name = ""; java.util.ArrayList<String> calls = new java.util.ArrayList<>(); String ours = null;
                for (Field g : fields(b, m.from, m.to)) {
                    if (g.no == 1) id = g.v; else if (g.no == 2) name = text(b, g);
                    else if (g.no == 4) {
                        long pc = 0, off = 0; String fn = "", file = "", bid = "";
                        for (Field q : fields(b, g.from, g.to)) { if (q.no == 1) pc = q.v; else if (q.no == 4) fn = text(b, q); else if (q.no == 5) off = q.v; else if (q.no == 6) file = text(b, q); else if (q.no == 8) bid = text(b, q); }
                        file = file.substring(file.lastIndexOf('/') + 1); String at = file + " " + (fn.isEmpty() ? "0x" + Long.toHexString(pc) : fn + "+" + off);
                        calls.add("pc " + Long.toHexString(pc) + " " + at + (bid.isEmpty() ? "" : " " + bid.substring(0, Math.min(8, bid.length()))));
                        if (ours == null && (file.contains("libflat") || file.contains("libdred") || file.contains("mediapipe"))) ours = at;
                    }
                }
                if (id == tid) {
                    StringBuilder c = new StringBuilder("thread \"" + name + "\":\n"); for (int i = 0; i < Math.min(40, calls.size()); i++) c.append("  #").append(i).append(' ').append(calls.get(i)).append('\n');
                    crashed = c.toString(); String in = ours != null ? ours : calls.isEmpty() ? "an unknown place" : calls.get(0).substring(calls.get(0).indexOf(' ', 3) + 1); brief = sig + " in " + in.substring(0, Math.min(70, in.length())) + ", thread " + name;
                } else if (ours != null) rest.append("  ").append(name).append(": ").append(ours).append('\n');
            }
        }
        if (sig.isEmpty() && crashed.isEmpty()) throw new IllegalStateException("not a crash record");
        return new String[]{brief, head + crashed + (rest.length() > 0 ? "other threads in the app's libraries:\n" + rest : "")};
    }
    /** The main thread's part of a "did not answer" trace. */
    static String main(String s) { int i = Math.max(0, s.indexOf("\"main\"")); return s.substring(i, Math.min(s.length(), i + 5000)) + "\n"; }
    /** The readable words of a record tomb() can't read. */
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
