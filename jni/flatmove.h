/* Motion-compensated Exact deltas (0.34 shift; 0.35 turn and zoom, file version 6): a delta packet starts with the movement
     flags   1 byte: bit 0, a shift follows; bit 1, a turn and zoom follow (a still camera costs one byte, a pan three)
     tx, ty  the shift of the picture's centre, in pixels (signed bytes)
     turn    in 1/256 radian, up to about 28 degrees (signed byte)
     zoom    (zoom - 1) in 1/512 (signed byte)
   and codes the picture against the last one moved by it: the present pixel (x, y) takes the last picture's colour at
     x' = x + tx + ((a - 1)(x - cx) - b (y - cy)),   y' = y + ty + (b (x - cx) + (a - 1)(y - cy)),   a = zoom cos(turn), b = zoom sin(turn),
   rounded down after adding a half, the edges repeated; (cx, cy) the picture's centre. All in whole numbers, so the coder and every player
   move the picture alike to the last pixel: the sine and cosine are short series in 1/65536, not the C library's. With no turn and no zoom
   this is the plain shift of 0.34. Shared by jni/exactjni.c and tools/pan/pan.c. */
#ifndef FLATMOVE_H
#define FLATMOVE_H
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "flatcode.h"

static inline int64_t fm_floordiv(int64_t v, int64_t d) { return v >= 0 ? v / d : -((-v + d - 1) / d); }

/* a - 1 and b in 1/65536 for the turn q (1/256 radian) and zoom z ((zoom - 1) in 1/512). */
static inline void fm_coefs(int q, int z, int64_t *a1, int64_t *b) {
    int64_t t = (int64_t)(q < 0 ? -q : q) * 256;                      /* the angle in 1/65536 radian */
    int64_t t2 = t * t >> 16, t3 = t2 * t >> 16, t4 = t2 * t2 >> 16, t5 = t4 * t >> 16, t6 = t4 * t2 >> 16;
    int64_t c = 65536 - t2 / 2 + t4 / 24 - t6 / 720, s = t - t3 / 6 + t5 / 120;
    int64_t zz = 65536 + (int64_t)z * 128;                            /* z >= -128, so zz > 0 */
    *a1 = (c * zz >> 16) - 65536; *b = s * zz >> 16;
    if (q < 0) *b = -*b;
}

/* dst = src moved by p (tx, ty, turn, zoom). */
static inline void flatmove_apply(const uint8_t *src, uint8_t *dst, int w, int h, const int8_t p[4]) {
    int64_t a1, b; fm_coefs(p[2], p[3], &a1, &b);
    if (a1 == 0 && b == 0) {                                          /* a plain shift (the same result, faster) */
        for (int y = 0; y < h; y++) {
            int sy = y + p[1]; sy = sy < 0 ? 0 : sy >= h ? h - 1 : sy;
            for (int x = 0; x < w; x++) { int sx = x + p[0]; sx = sx < 0 ? 0 : sx >= w ? w - 1 : sx; dst[(size_t)y * w + x] = src[(size_t)sy * w + sx]; }
        }
        return;
    }
    for (int y = 0; y < h; y++) {
        int64_t dy2 = 2 * (int64_t)y - (h - 1);                       /* twice the distance from the centre */
        for (int x = 0; x < w; x++) {
            int64_t dx2 = 2 * (int64_t)x - (w - 1);
            int sx = x + p[0] + (int)fm_floordiv(a1 * dx2 - b * dy2 + 65536, 131072);
            int sy = y + p[1] + (int)fm_floordiv(b * dx2 + a1 * dy2 + 65536, 131072);
            sx = sx < 0 ? 0 : sx >= w ? w - 1 : sx; sy = sy < 0 ? 0 : sy >= h ? h - 1 : sy;
            dst[(size_t)y * w + x] = src[(size_t)sy * w + sx];
        }
    }
}

/* The four bytes nearest to a movement x' = m0 x + m1 y + m2, y' = m3 x + m4 y + m5 (present to last, from flat_motion_since). */
static inline void flatmove_from(const double m[6], int w, int h, int8_t p[4]) {
    double cx = (w - 1) * 0.5, cy = (h - 1) * 0.5;
    double v[4] = {m[0] * cx + m[1] * cy + m[2] - cx, m[3] * cx + m[4] * cy + m[5] - cy, atan2(m[3], m[0]) * 256, (hypot(m[0], m[3]) - 1) * 512};
    for (int i = 0; i < 4; i++) { double r = round(v[i]); p[i] = (int8_t)(r < -127 ? -127 : r > 127 ? 127 : r); }
}

/* The movement to code against: the filter's (guess), its shift +-2 pixels, its turn and zoom one step either way, and none; the one that
   leaves the fewest pixels to change. None wins ties, then the guess. scratch: w*h bytes. */
static inline void flatmove_best(const uint8_t *last, const uint8_t *lab, int w, int h, const int8_t guess[4], int8_t best[4], uint8_t *scratch) {
    int8_t cand[30][4]; int nc = 0;
    cand[nc][0] = cand[nc][1] = cand[nc][2] = cand[nc][3] = 0; nc++;                    /* in order of preference: ties keep the earlier */
    for (int i = 0; i < 4; i++) cand[nc][i] = guess[i];
    nc++;
    for (int c = 0; c < 28; c++) {
        int v[4] = {guess[0], guess[1], guess[2], guess[3]};
        if (c < 24) { int o = c < 12 ? c : c + 1; v[0] += o % 5 - 2; v[1] += o / 5 - 2; }     /* the shift +-2, the guess itself left out */
        else v[c < 26 ? 2 : 3] += c & 1 ? 1 : -1;
        int ok = 1; for (int i = 0; i < 4; i++) ok &= v[i] >= -127 && v[i] <= 127;
        if (!ok) continue;
        for (int i = 0; i < 4; i++) cand[nc][i] = (int8_t)v[i];
        nc++;
    }
    long bn = -1; size_t all = (size_t)w * h;
    for (int c = 0; c < nc; c++) {
        flatmove_apply(last, scratch, w, h, cand[c]);
        long n = 0;
        for (size_t i = 0; i < all; i++) n += scratch[i] != lab[i];
        if (bn < 0 || n < bn) { bn = n; for (int i = 0; i < 4; i++) best[i] = cand[c][i]; }
    }
}

/* The movement p written as the packet's start (flags and what they say); returns its length. */
static inline int flatmove_put(const int8_t p[4], uint8_t *out) {
    int n = 1, sh = p[0] || p[1], tz = p[2] || p[3];
    out[0] = (uint8_t)(sh | tz << 1);
    if (sh) { out[n++] = (uint8_t)p[0]; out[n++] = (uint8_t)p[1]; }
    if (tz) { out[n++] = (uint8_t)p[2]; out[n++] = (uint8_t)p[3]; }
    return n;
}

/* Reads the movement at the packet's start into p; returns its length, or -1 if the packet is too short or the flags are unknown. */
static inline int flatmove_get(const uint8_t *d, int len, int8_t p[4]) {
    if (len < 1 || d[0] > 3) return -1;
    int n = 1; p[0] = p[1] = p[2] = p[3] = 0;
    if (d[0] & 1) { if (len < n + 2) return -1; p[0] = (int8_t)d[n]; p[1] = (int8_t)d[n + 1]; n += 2; }
    if (d[0] & 2) { if (len < n + 2) return -1; p[2] = (int8_t)d[n]; p[3] = (int8_t)d[n + 1]; n += 2; }
    return n;
}

/* A whole delta packet: the movement (flatmove_put) and the picture coded against the last one moved by it. Of the movement flatmove_best finds,
   the filter's guess and none, the one that codes smallest is sent (the fewest changed pixels is not always the fewest bytes: on a still
   camera a tiny turn left fewer but scattered changes and cost 8% more, tools/pan). scratch: 2*w*h bytes. Returns the length, or -1. */
static inline int flatmove_encode(const uint8_t *last, const uint8_t *lab, int w, int h, int k, const uint8_t *pal_or_null, const int8_t guess[4],
                           uint8_t *out, int cap, uint8_t *scratch) {
    if (cap <= 5) return -1;
    int8_t c[3][4], best[4]; flatmove_best(last, lab, w, h, guess, best, scratch);
    memset(c[0], 0, 4); memcpy(c[1], best, 4); memcpy(c[2], guess, 4);
    uint8_t *tmp = malloc((size_t)cap); if (!tmp) return -1;
    int n = -1;
    for (int i = 0; i < 3; i++) {
        if ((i == 1 && !memcmp(c[1], c[0], 4)) || (i == 2 && (!memcmp(c[2], c[0], 4) || !memcmp(c[2], c[1], 4)))) continue;
        flatmove_apply(last, scratch, w, h, c[i]);
        int head = flatmove_put(c[i], tmp), m = flatcode_encode_delta(scratch, lab, w, h, k, pal_or_null, tmp + head, cap - head);
        if (m < 0 || (n >= 0 && m + head >= n)) continue;
        n = m + head; memcpy(out, tmp, (size_t)n);
    }
    free(tmp);
    return n;
}
#endif
