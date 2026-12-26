package pl.flatraster;

import java.io.IOException;
import java.io.InputStream;

/** Recordings to and from other apps as plain files (0.59), above all Codec2 Recorder, which sends any file up to 100 kB by radio (SEND ANY FILE) and saves
 *  what it receives to Download/Codec2Recorder. FlatRaster's own recordings lie in a folder other apps can't see. Pure Java, tested on a computer. */
final class Exchange {
    /** A file larger than this is not one of ours (hours of recording). */
    static final int MAX = 50 << 20;
    /** The Recorder's limit for a file by radio. */
    static final int RADIO_MAX = 100 * 1024;

    /** The whole file, at most MAX bytes, checked to be a recording this version plays; else the reason in words. */
    static byte[] take(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(); byte[] t = new byte[16384];
        for (int r; (r = in.read(t)) > 0; ) { o.write(t, 0, r); if (o.size() > MAX) throw new IOException("the file is too large to be a FlatRaster recording"); }
        byte[] b = o.toByteArray(); if (b.length == 0) throw new IOException("the file is empty");
        if (new FrvReader(b).packets.isEmpty()) throw new IOException("there is nothing in this recording");
        return b;
    }

    /** The name it gets in the list: safe, ending in .frv, and not one that is there already. */
    static String name(String display, java.util.function.Predicate<String> taken) {
        String n = display == null ? "" : display.substring(display.lastIndexOf('/') + 1).replaceAll("[^\\p{L}\\p{N} _.-]", "_").trim();
        if (n.toLowerCase(java.util.Locale.ROOT).endsWith(".frv")) n = n.substring(0, n.length() - 4);
        n = n.replaceAll("^\\.+", ""); if (n.length() > 80) n = n.substring(0, 80).trim(); if (n.isEmpty()) n = "received";
        String s = n + ".frv"; for (int k = 2; taken.test(s); k++) s = n + "_" + k + ".frv"; return s;
    }

    /** Seconds on air with the Recorder's speed Fast and 50% repair: frames of 504 bytes, sent in bursts of four, 4.3 s each (measured with its own
     *  sender: 6762 bytes 104 s, 14124 bytes 190 s, 60902 bytes 790 s). */
    static int radioSeconds(long bytes) { long k = (bytes + 30 + 503) / 504, f = (k * 3 + 1) / 2; return (int) Math.round((f + 3) / 4 * 4 * 4.3 + 1); }
    static String radio(long bytes) {
        if (bytes > RADIO_MAX) return "Too large for Codec2 Recorder's radio link (100 kB at most).";
        int s = radioSeconds(bytes); return "By radio about " + (s < 100 ? s + " s" : Math.round(s / 60.0) + " min") + " (Codec2 Recorder, SEND ANY FILE, speed Fast, +50%).";
    }
}
