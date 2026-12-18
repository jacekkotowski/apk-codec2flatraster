/* The app's filter (jni/flat.c) on a YUV 4:2:0 clip as the phone runs it: a picture every `step` camera frames, the frames in between
   gathered (Join frames on), then the picture's labels and palette written out. For tools/pan/measure.py.
   Usage: pan clip.yuv W H frames step outW outH colors hold clean ignore smooth rot out.bin [motion 0/1, default 1]
   Environment: PAN_VERBOSE prints each picture's movement, PAN_BYTES the Exact coder's bytes, PAN_FRAMES=file writes which camera frame
   each picture was made from (tools/pan/follow.py).
   out.bin: for each picture, outW*outH labels then colors*3 bytes of palette (RGB). */
#include <stdio.h>
#include <stdlib.h>
#include <stdint.h>
#include <string.h>
#include "../../jni/flat.h"
#include "../../jni/flatcode.h"
#include "../../jni/flatmove.h"

int main(int argc, char **argv) {
    if (argc < 15) { fprintf(stderr, "usage: pan clip.yuv W H frames step outW outH colors hold clean ignore smooth rot out.bin\n"); return 2; }
    const char *clip = argv[1]; int W = atoi(argv[2]), H = atoi(argv[3]), frames = atoi(argv[4]), step = atoi(argv[5]);
    int w = atoi(argv[6]), h = atoi(argv[7]), k = atoi(argv[8]), hold = atoi(argv[9]), clean = atoi(argv[10]), ignore = atoi(argv[11]);
    int smooth = atoi(argv[12]), rot = atoi(argv[13]);
    FILE *in = fopen(clip, "rb"), *out = fopen(argv[14], "wb");
    if (!in || !out) { perror("open"); return 1; }
    size_t fs = (size_t)W * H * 3 / 2; uint8_t *fr = malloc(fs), pal[3 * 32];
    Flat *f = flat_create(w, h, k);
    /* PAN_BYTES: the Exact coder's bytes for the pictures (a key picture every 20, deltas between), and the same with each delta coded against
       the previous picture moved as the Exact coder of the app moves it (jni/flatmove.h, 4 bytes for the movement); "moved" is the second */
    int bytes = getenv("PAN_BYTES") != NULL; long total = 0, totalMc = 0; int pic = 0;
    FILE *frames_out = getenv("PAN_FRAMES") ? fopen(getenv("PAN_FRAMES"), "w") : NULL;   /* the camera frame each picture was made from */
    uint8_t *prev = malloc((size_t)w * h), *moved = malloc((size_t)w * h * 2), *code = malloc((size_t)w * h * 4 + 1024), prevPal[96];
    flat_set_round(f, (w < h ? w : h) < 150 ? 0 : 1);           /* as MainActivity.roundFor at level 1 */
    flat_set_motion(f, argc > 15 ? atoi(argv[15]) : 1);
    for (int t = 0; t < frames; t++) {
        if (fread(fr, 1, fs, in) != fs) break;
        const uint8_t *y = fr, *u = fr + (size_t)W * H, *v = u + (size_t)W * H / 4;
        if (t % step != 0) { flat_gather(f, y, W, u, v, W / 2, 1, W, H, rot, 0); continue; }
        flat_load_yuv420(f, y, W, u, v, W / 2, 1, W, H, rot, 0);
        int rebuilt = flat_run(f, smooth, hold, clean, ignore);
        if (frames_out) { int g, b, th, av; flat_gather_info(f, &g, &b, &th, &av); fprintf(frames_out, "%d\n", b > 0 ? t - g + b - 1 : t); }
        int dx, dy, fr_, nb; double deg, zoom; flat_motion(f, &dx, &dy, &fr_, &nb); flat_motion_turn(f, &deg, &zoom);
        if (getenv("PAN_VERBOSE")) fprintf(stderr, "picture %d: shift %d %d, turn %.2f, zoom %.3f, %d of %d blocks afresh, %d on the second movement%s\n", t / step, dx, dy, deg, zoom, fr_, nb, flat_motion_second(f), rebuilt ? ", new palette" : "");
        if (bytes) {
            const uint8_t *lab = flat_labels(f); uint8_t pp[96]; int kk = flat_colors(f); flat_palette_rgb(f, pp);
            int cap = w * h * 4 + 1024, n1, n2;
            if (pic % 20 == 0) { n1 = n2 = flatcode_encode_key(lab, w, h, pp, kk, code, cap); }
            else {
                const uint8_t *pal = memcmp(pp, prevPal, (size_t)kk * 3) ? pp : NULL;
                n1 = flatcode_encode_delta(prev, lab, w, h, kk, pal, code, cap);
                double m[6]; int8_t guess[4]; flat_motion_since(f, m); flatmove_from(m, w, h, guess);
                n2 = flatmove_encode(prev, lab, w, h, kk, pal, guess, code, cap, moved);
            }
            total += n1; totalMc += n2; pic++; flat_motion_mark(f);
            memcpy(prev, lab, (size_t)w * h); memcpy(prevPal, pp, (size_t)kk * 3);
        }
        fwrite(flat_labels(f), 1, (size_t)w * h, out);
        flat_palette_rgb(f, pal); fwrite(pal, 1, (size_t)flat_colors(f) * 3, out);
    }
    if (bytes) fprintf(stderr, "bytes %ld moved %ld pictures %d\n", total, totalMc, pic);
    if (frames_out) fclose(frames_out);
    flat_destroy(f); fclose(in); fclose(out); free(fr); free(prev); free(moved); free(code);
    return 0;
}
