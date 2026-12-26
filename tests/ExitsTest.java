package pl.flatraster;
/** The crash report's own text parts (0.57, Exits), without Android. */
public class ExitsTest {
    // a small crash record as Android writes it (tombstone.proto)
    static byte[] cat(byte[]... p) { java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(); for (byte[] q : p) o.write(q, 0, q.length); return o.toByteArray(); }
    static byte[] vi(long v) { java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(); while ((v & ~127L) != 0) { o.write((int) (v & 127 | 128)); v >>>= 7; } o.write((int) v); return o.toByteArray(); }
    static byte[] num(int f, long v) { return cat(vi(f << 3), vi(v)); }
    static byte[] msg(int f, byte[]... p) { byte[] b = cat(p); return cat(vi(f << 3 | 2), vi(b.length), b); }
    static byte[] str(int f, String s) { return msg(f, s.getBytes()); }
    static byte[] call(long pc, String fn, String file) { return msg(4, num(1, pc), num(2, 0x7fffffff1234L), str(4, fn), num(5, 88), str(6, file), str(8, "0123456789abcdef")); }
    static byte[] thread(int id, String name, byte[]... calls) { return msg(16, num(1, id), msg(2, num(1, id), str(2, name), msg(3, str(1, "x0"), num(2, -1)), cat(calls), msg(5, str(1, "x1"), str(4, "secret memory")))); }
    static boolean record() {
        byte[] t = cat(num(1, 1), str(2, "maker/phone"), num(5, 900), num(6, 905), msg(10, num(1, 11), str(2, "SIGSEGV"), num(3, 1), str(4, "SEGV_MAPERR"), num(8, 1), num(9, 0xfffffffffffffff0L)), str(14, "went wrong"),
            thread(901, "picture", call(0x10, "Java_pl_flatraster_Flat_process", "/data/app/x/base.apk!libflat.so")), thread(905, "segment", call(0x4d2, "abort", "/apex/lib64/bionic/libc.so"), call(0x99, "", "/data/app/x/lib/arm64/libmediapipe_tasks_jni.so")), msg(18, str(1, "main log")), num(20, 7));
        String[] q = Exits.tomb(t); boolean cut = false, other = false; try { Exits.tomb(java.util.Arrays.copyOf(t, t.length - 9)); } catch (IllegalStateException e) { cut = true; } try { Exits.tomb("just text, no record".getBytes()); } catch (IllegalStateException e) { other = true; }
        boolean ok = q[0].equals("SIGSEGV in libmediapipe_tasks_jni.so 0x99, thread segment") && q[1].contains("SEGV_MAPERR at 0xfffffffffffffff0") && q[1].contains("#0 pc 4d2 libc.so abort+88 01234567") && q[1].contains("picture: base.apk!libflat.so Java_pl_flatraster_Flat_process+88") && !q[1].contains("secret") && !q[1].contains("log") && cut && other;
        System.out.println((ok ? "ok   " : "FAIL ") + "crash report: Android's record of a native crash: the thread that crashed and its calls (" + q[0] + "), no memory and no log" + (ok ? "" : "\n" + q[1] + cut + other)); return ok;
    }
    public static void main(String[] a) {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream(); String[] in = {"SIGSEGV", "ab", "Abort message", "Java_pl_flatraster_Flat_process", "Java_pl_flatraster_Flat_process"};
        for (String s : in) { b.write(10); b.write(s.length()); b.write(s.getBytes(), 0, s.length()); b.write(0); }
        String w = Exits.words(b.toByteArray(), 150), m = Exits.main("x\n\"other\" thread\n\"main\" prio=5\n  at Foo\n");
        boolean ok = w.equals("SIGSEGV\nAbort message\nJava_pl_flatraster_Flat_process\n") && m.startsWith("\"main\" prio=5") && Exits.words(new byte[0], 5).isEmpty() && Exits.name(5, 100) != null && Exits.name(3, 400) == null && Exits.name(3, 100) != null && Exits.name(10, 100) == null;
        System.out.println(ok ? "ok   crash report: the words of a native record, the main thread of an ANR, ordinary ends left out" : "FAIL crash report: " + w + "|" + m); System.exit(record() && ok ? 0 : 1);
    }
}
