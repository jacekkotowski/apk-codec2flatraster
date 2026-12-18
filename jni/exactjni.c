/* JNI for pl.flatraster.Exact: the exact picture coder (flatcode.c) fed straight from the filter's picture and palette. */
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "flat.h"
#include "flatcode.h"
#define X(n) Java_pl_flatraster_Exact_##n

typedef struct { int w, h, k, have; uint8_t *lab; uint8_t pal[3 * FLATCODE_MAX_COLORS]; int cumX, cumY; } Ex;   /* the last picture sent / shown,
                                                                                                    and the filter's total shift then */

/* Motion-compensated deltas (0.34, file version 5): a delta packet starts with the shift dx, dy (signed bytes) and codes the picture against the
   last one moved by it: moved[x, y] = last[x + dx, y + dy], the edges repeated. When the camera pans, the picture is nearly the last one moved,
   and only what came into view is new (tools/pan: a pan cost a quarter of the bytes). */
static void moveLabels(const uint8_t *src, uint8_t *dst, int w, int h, int dx, int dy) {
    for (int y = 0; y < h; y++) {
        int sy = y + dy; sy = sy < 0 ? 0 : sy >= h ? h - 1 : sy;
        for (int x = 0; x < w; x++) { int sx = x + dx; sx = sx < 0 ? 0 : sx >= w ? w - 1 : sx; dst[y * w + x] = src[sy * w + sx]; }
    }
}

/* The shift to code against: the filter's shift since the last picture sent (cx, cy), checked +-2 pixels around, and no shift; the one that
   leaves the fewest pixels to change. No shift wins ties, then the filter's own. */
static void bestShift(const uint8_t *last, const uint8_t *lab, int w, int h, int cx, int cy, int *bx, int *by) {
    long best = -1; *bx = 0; *by = 0;
    for (int c = 0; c < 26; c++) {
        int dx = c == 25 ? 0 : cx + c % 5 - 2, dy = c == 25 ? 0 : cy + c / 5 - 2;
        if (dx < -127 || dx > 127 || dy < -127 || dy > 127) continue;
        long n = 0;
        for (int y = 0; y < h; y++) {
            int sy = y + dy; sy = sy < 0 ? 0 : sy >= h ? h - 1 : sy;
            for (int x = 0; x < w; x++) { int sx = x + dx; sx = sx < 0 ? 0 : sx >= w ? w - 1 : sx; n += last[sy * w + sx] != lab[y * w + x]; }
        }
        int better = best < 0 || n < best || (n == best && ((dx == 0 && dy == 0) || (dx == cx && dy == cy && (*bx || *by))));
        if (better) { best = n; *bx = dx; *by = dy; }
    }
}

JNIEXPORT jlong JNICALL X(create)(JNIEnv *e, jclass c, jint w, jint h) {
    if (w < 2 || h < 2 || w > 4096 || h > 4096) return 0;
    Ex *x = calloc(1, sizeof *x);
    if (!x) return 0;
    x->w = w; x->h = h; x->lab = calloc((size_t)w * (size_t)h, 1);
    if (!x->lab) { free(x); return 0; }
    return (jlong)(intptr_t)x;
}
JNIEXPORT void JNICALL X(destroy)(JNIEnv *e, jclass c, jlong h) { Ex *x = (Ex *)(intptr_t)h; if (x) { free(x->lab); free(x); } }

/* Codes the filter's present picture. forceKey, or no picture yet, or another number of colours: a key picture. Returns the length of
   the coded picture | 1 << 30 for a key picture; -1 if it could not be coded (buffer too small, more colours than the coder takes). */
JNIEXPORT jint JNICALL X(encode)(JNIEnv *e, jclass c, jlong h, jlong flat, jboolean forceKey, jbyteArray out) {
    Ex *x = (Ex *)(intptr_t)h; Flat *f = (Flat *)(intptr_t)flat;
    if (!x || !f || !out) return -1;
    int k = flat_colors(f);
    if (k < 1 || k > FLATCODE_MAX_COLORS) return -1;
    uint8_t pal[3 * FLATCODE_MAX_COLORS]; flat_palette_rgb(f, pal);
    const uint8_t *lab = flat_labels(f);
    int cap = (*e)->GetArrayLength(e, out);
    uint8_t *buf = malloc((size_t)cap);
    if (!buf) return -1;
    int key = forceKey || !x->have || x->k != k, n = -1, cx, cy;
    flat_motion_total(f, &cx, &cy);
    uint8_t *moved = key ? NULL : malloc((size_t)x->w * (size_t)x->h);
    if (key) n = flatcode_encode_key(lab, x->w, x->h, pal, k, buf, cap);
    else if (moved && cap > 2) {
        int dx, dy; bestShift(x->lab, lab, x->w, x->h, cx - x->cumX, cy - x->cumY, &dx, &dy);
        moveLabels(x->lab, moved, x->w, x->h, dx, dy);
        buf[0] = (uint8_t)(int8_t)dx; buf[1] = (uint8_t)(int8_t)dy;
        n = flatcode_encode_delta(moved, lab, x->w, x->h, k, memcmp(pal, x->pal, (size_t)(3 * k)) ? pal : NULL, buf + 2, cap - 2);
        if (n >= 0) n += 2;
    }
    if (n >= 0) {
        (*e)->SetByteArrayRegion(e, out, 0, n, (const jbyte *)buf);
        memcpy(x->lab, lab, (size_t)x->w * (size_t)x->h); memcpy(x->pal, pal, (size_t)(3 * k)); x->k = k; x->have = 1; x->cumX = cx; x->cumY = cy;
    }
    free(buf); free(moved);
    return n < 0 ? -1 : (n | (key ? 1 << 30 : 0));
}

/* Like encode, always a key picture, but the background (mask 0) is replaced by a coarse colour map: every block x block square of the picture is given
   the most common colour of its background pixels, so the background costs next to nothing and still says what kind of place it is. Person pixels
   (mask 1) keep the filter's colours. mask: w*h bytes. Returns the length | 1 << 30, or -1. */
JNIEXPORT jint JNICALL X(encodeMasked)(JNIEnv *e, jclass c, jlong h, jlong flat, jbyteArray mask, jint block, jbyteArray out) {
    (void)c;
    Ex *x = (Ex *)(intptr_t)h; Flat *f = (Flat *)(intptr_t)flat;
    if (!x || !f || !out || !mask || block < 2 || (*e)->GetArrayLength(e, mask) < x->w * x->h) return -1;
    int k = flat_colors(f);
    if (k < 1 || k > FLATCODE_MAX_COLORS) return -1;
    uint8_t pal[3 * FLATCODE_MAX_COLORS]; flat_palette_rgb(f, pal);
    size_t n = (size_t)x->w * (size_t)x->h;
    uint8_t *lab = malloc(n), *m = malloc(n);
    int cap = (*e)->GetArrayLength(e, out);
    uint8_t *buf = malloc((size_t)cap);
    int r = -1;
    if (lab && m && buf) {
        memcpy(lab, flat_labels(f), n);
        (*e)->GetByteArrayRegion(e, mask, 0, (jsize)n, (jbyte *)m);
        for (int by = 0; by < x->h; by += block) for (int bx = 0; bx < x->w; bx += block) {
            int cnt[FLATCODE_MAX_COLORS] = {0}, any = 0;
            for (int y = by; y < by + block && y < x->h; y++) for (int xx = bx; xx < bx + block && xx < x->w; xx++)
                if (!m[y * x->w + xx]) { int l = lab[y * x->w + xx]; if (l < k) { cnt[l]++; any = 1; } }
            if (!any) continue;
            int best = 0; for (int i = 1; i < k; i++) if (cnt[i] > cnt[best]) best = i;
            for (int y = by; y < by + block && y < x->h; y++) for (int xx = bx; xx < bx + block && xx < x->w; xx++)
                if (!m[y * x->w + xx]) lab[y * x->w + xx] = (uint8_t)best;
        }
        r = flatcode_encode_key(lab, x->w, x->h, pal, k, buf, cap);
        if (r >= 0) {
            (*e)->SetByteArrayRegion(e, out, 0, r, (const jbyte *)buf);
            memcpy(x->lab, lab, n); memcpy(x->pal, pal, (size_t)(3 * k)); x->k = k; x->have = 1; flat_motion_total(f, &x->cumX, &x->cumY);
            r |= 1 << 30;
        }
    }
    free(lab); free(m); free(buf);
    return r;
}

/* Decodes one packet into argb (w*h ints). Returns 0, or -1 if the packet does not decode or a delta comes before any key picture. */
JNIEXPORT jint JNICALL X(decode)(JNIEnv *e, jclass c, jlong h, jboolean key, jbyteArray data, jintArray argb) {
    Ex *x = (Ex *)(intptr_t)h;
    if (!x || !data || !argb || (*e)->GetArrayLength(e, argb) < x->w * x->h) return -1;
    int len = (*e)->GetArrayLength(e, data);
    jbyte *d = (*e)->GetByteArrayElements(e, data, NULL);
    if (!d) return -1;
    uint8_t pal[3 * FLATCODE_MAX_COLORS]; uint8_t *lab = malloc((size_t)x->w * (size_t)x->h);
    int r = -1;
    if (lab) {
        if (key) {
            int k = flatcode_decode_key((const uint8_t *)d, len, x->w, x->h, lab, pal);
            if (k > 0) { memcpy(x->pal, pal, (size_t)(3 * k)); x->k = k; r = 0; }
        } else if (x->have && len >= 2) {                                   /* a delta: the shift, then the picture against the last one moved */
            uint8_t *moved = malloc((size_t)x->w * (size_t)x->h);
            if (moved) {
                moveLabels(x->lab, moved, x->w, x->h, (int8_t)d[0], (int8_t)d[1]);
                int p = flatcode_decode_delta((const uint8_t *)d + 2, len - 2, moved, x->w, x->h, x->k, lab, pal);
                if (p >= 0) { if (p == 1) memcpy(x->pal, pal, (size_t)(3 * x->k)); r = 0; }
                free(moved);
            }
        }
        if (r == 0) {
            memcpy(x->lab, lab, (size_t)x->w * (size_t)x->h); x->have = 1;
            jint *o = (*e)->GetIntArrayElements(e, argb, NULL);
            if (o) {
                for (int i = 0; i < x->w * x->h; i++) { int v = x->lab[i] < x->k ? x->lab[i] : 0; o[i] = (jint)(0xff000000u | (uint32_t)x->pal[3 * v] << 16 | (uint32_t)x->pal[3 * v + 1] << 8 | x->pal[3 * v + 2]); }
                (*e)->ReleaseIntArrayElements(e, argb, o, 0);
            } else r = -1;
        }
        free(lab);
    }
    (*e)->ReleaseByteArrayElements(e, data, d, JNI_ABORT);
    return r;
}

/* Codes any map of palette indexes as a key picture (the Puppet face picture, 0.31): lab w*h bytes < k, pal 3*k bytes. Returns the length, or -1. */
JNIEXPORT jint JNICALL X(encodeMap)(JNIEnv *e, jclass c, jbyteArray lab, jbyteArray pal, jint k, jint w, jint h, jbyteArray out) {
    if (!lab || !pal || !out || w < 1 || h < 1 || k < 1 || k > FLATCODE_MAX_COLORS) return -1;
    if ((*e)->GetArrayLength(e, lab) < w * h || (*e)->GetArrayLength(e, pal) < 3 * k) return -1;
    jbyte *l = (*e)->GetByteArrayElements(e, lab, NULL), *p = (*e)->GetByteArrayElements(e, pal, NULL), *o = (*e)->GetByteArrayElements(e, out, NULL);
    int r = -1;
    if (l && p && o) r = flatcode_encode_key((const uint8_t *)l, w, h, (const uint8_t *)p, k, (uint8_t *)o, (*e)->GetArrayLength(e, out));
    if (o) (*e)->ReleaseByteArrayElements(e, out, o, r < 0 ? JNI_ABORT : 0);
    if (p) (*e)->ReleaseByteArrayElements(e, pal, p, JNI_ABORT);
    if (l) (*e)->ReleaseByteArrayElements(e, lab, l, JNI_ABORT);
    return r;
}

/* Codes a map of palette indexes as a delta picture against prev (same size, same palette, no palette sent): the Puppet face album (0.32). */
JNIEXPORT jint JNICALL X(encodeMapDelta)(JNIEnv *e, jclass c, jbyteArray prev, jbyteArray lab, jint k, jint w, jint h, jbyteArray out) {
    if (!prev || !lab || !out || w < 1 || h < 1 || k < 1 || k > FLATCODE_MAX_COLORS) return -1;
    if ((*e)->GetArrayLength(e, lab) < w * h || (*e)->GetArrayLength(e, prev) < w * h) return -1;
    jbyte *p = (*e)->GetByteArrayElements(e, prev, NULL), *l = (*e)->GetByteArrayElements(e, lab, NULL), *o = (*e)->GetByteArrayElements(e, out, NULL);
    int r = -1;
    int cap = (*e)->GetArrayLength(e, out);
    if (p && l && o && cap > 2) {                                          /* every Exact delta starts with its shift (0.34): none here */
        o[0] = o[1] = 0;
        r = flatcode_encode_delta((const uint8_t *)p, (const uint8_t *)l, w, h, k, NULL, (uint8_t *)o + 2, cap - 2);
        if (r >= 0) r += 2;
    }
    if (o) (*e)->ReleaseByteArrayElements(e, out, o, r < 0 ? JNI_ABORT : 0);
    if (l) (*e)->ReleaseByteArrayElements(e, lab, l, JNI_ABORT);
    if (p) (*e)->ReleaseByteArrayElements(e, prev, p, JNI_ABORT);
    return r;
}
