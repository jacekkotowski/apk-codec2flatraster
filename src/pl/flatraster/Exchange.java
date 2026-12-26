package pl.flatraster;

import java.io.IOException;
import java.io.InputStream;

/** Recordings to and from other apps as plain files (0.59), and those that came by radio (0.60, RadioPort).
 *  FlatRaster's own recordings lie in a folder other apps can't see. Pure Java, tested on a computer. */
final class Exchange {
    /** A file larger than this is not one of ours (hours of recording). */
    static final int MAX = 50 << 20;

    /** The whole file, at most MAX bytes, checked to be a recording this version plays; else the reason in words. */
    static byte[] take(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(); byte[] t = new byte[16384];
        for (int r; (r = in.read(t)) > 0; ) { o.write(t, 0, r); if (o.size() > MAX) throw new IOException("the file is too large to be a FlatRaster recording"); }
        byte[] b = o.toByteArray(); if (b.length == 0) throw new IOException("the file is empty");
        if (new FrvReader(b).packets.isEmpty()) throw new IOException("there is nothing in this recording");
        return b;
    }

    /** A name from outside made safe: no folders, nothing but letters, digits and a few signs. */
    static String clean(String display) { return display == null ? "" : display.substring(display.lastIndexOf('/') + 1).replaceAll("[^\\p{L}\\p{N} _.-]", "_").trim(); }

    /** The name it gets in the list: safe, ending in .frv, and not one that is there already. */
    static String name(String display, java.util.function.Predicate<String> taken) {
        String n = clean(display);
        if (n.toLowerCase(java.util.Locale.ROOT).endsWith(".frv")) n = n.substring(0, n.length() - 4);
        n = n.replaceAll("^\\.+", ""); if (n.length() > 80) n = n.substring(0, 80).trim(); if (n.isEmpty()) n = "received";
        String s = n + ".frv"; for (int k = 2; taken.test(s); k++) s = n + "_" + k + ".frv"; return s;
    }
}
