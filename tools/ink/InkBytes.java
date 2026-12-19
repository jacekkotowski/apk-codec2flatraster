package pl.flatraster;
import java.io.*; import java.nio.file.*;
/** Sizes of two-colour maps coded by the app's Exact coder (jni/flatcode.c), as the ink lines of a key picture would be sent.
 *  Input file (argument 1): repeated records of w (2 bytes, little end), h (2 bytes), mode (1 byte: 0 a key, 1 a delta against the map that
 *  follows), [for a delta: the previous map, w*h bytes], then the map, w*h bytes 0 or 1. Prints one size in bytes a line. */
public class InkBytes {
    public static void main(String[] a) throws Exception {
        byte[] d = Files.readAllBytes(Paths.get(a[0])); int p = 0;
        byte[] pal = {0, 0, 0, (byte) 255, (byte) 255, (byte) 255};
        StringBuilder sb = new StringBuilder();
        while (p + 4 <= d.length) {
            int w = (d[p] & 255) | (d[p + 1] & 255) << 8, h = (d[p + 2] & 255) | (d[p + 3] & 255) << 8; p += 4;
            int mode = d[p++];
            byte[] prev = null; if (mode == 1) { prev = java.util.Arrays.copyOfRange(d, p, p + w * h); p += w * h; }
            byte[] m = java.util.Arrays.copyOfRange(d, p, p + w * h); p += w * h;
            byte[] c = mode == 1 ? Exact.encodeMapDelta(prev, m, 2, w, h) : Exact.encodeMap(m, pal, 2, w, h);
            sb.append(c == null ? -1 : c.length).append('\n');
        }
        System.out.print(sb);
    }
}
