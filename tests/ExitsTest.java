package pl.flatraster;
/** The crash report's own text parts (0.57, Exits), without Android. */
public class ExitsTest {
    public static void main(String[] a) {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream(); String[] in = {"SIGSEGV", "ab", "Abort message", "Java_pl_flatraster_Flat_process", "Java_pl_flatraster_Flat_process"};
        for (String s : in) { b.write(10); b.write(s.length()); b.write(s.getBytes(), 0, s.length()); b.write(0); }
        String w = Exits.words(b.toByteArray(), 150), m = Exits.main("x\n\"other\" thread\n\"main\" prio=5\n  at Foo\n");
        boolean ok = w.equals("SIGSEGV\nAbort message\nJava_pl_flatraster_Flat_process\n") && m.startsWith("\"main\" prio=5") && Exits.words(new byte[0], 5).isEmpty() && Exits.name(5, 100) != null && Exits.name(3, 400) == null && Exits.name(3, 100) != null && Exits.name(10, 100) == null;
        System.out.println(ok ? "ok   crash report: the words of a native record, the main thread of an ANR, ordinary ends left out" : "FAIL crash report: " + w + "|" + m); System.exit(ok ? 0 : 1);
    }
}
