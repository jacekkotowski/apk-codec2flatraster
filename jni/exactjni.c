/* JNI for pl.flatraster.Exact: the exact picture coder (flatcode.c) fed straight from the filter's picture and palette. */
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "flat.h"
#include "flatcode.h"
#include "flatmove.h"
#include "ink.h"
#define X(n) Java_pl_flatraster_Exact_##n

typedef struct { int w, h, k, have; uint8_t *lab; uint8_t pal[3 * FLATCODE_MAX_COLORS]; } Ex;   /* the last picture sent / shown */

/* A delta packet starts with the movement it is coded against (jni/flatmove.h): when the camera pans, turns or comes closer, the picture is
   nearly the last one moved, and only what came into view is new (tools/pan). */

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
    int key = forceKey || !x->have || x->k != k, n = -1;
    size_t all = (size_t)x->w * (size_t)x->h;
    uint8_t *moved = key ? NULL : malloc(2 * all);
    if (key) n = flatcode_encode_key(lab, x->w, x->h, pal, k, buf, cap);
    else if (moved) {
        double m[6]; int8_t guess[4]; flat_motion_since(f, m); flatmove_from(m, x->w, x->h, guess);
        n = flatmove_encode(x->lab, lab, x->w, x->h, k, memcmp(pal, x->pal, (size_t)(3 * k)) ? pal : NULL, guess, buf, cap, moved);
    }
    if (n >= 0) {
        (*e)->SetByteArrayRegion(e, out, 0, n, (const jbyte *)buf);
        memcpy(x->lab, lab, all); memcpy(x->pal, pal, (size_t)(3 * k)); x->k = k; x->have = 1; flat_motion_mark(f);
    }
    free(buf); free(moved);
    return n < 0 ? -1 : (n | (key ? 1 << 30 : 0));
}

/* Like encode, always a key picture, but the background (mask 0) is replaced by a coarse colour map: every block x block square of the picture is given
   the most common colour of its background pixels, so the background costs next to nothing and still says what kind of place it is. Person pixels
   (mask 1) keep the filter's colours. Pixels the face picture will cover completely (mask 2, since 0.45) get a coarse map of their own: the
   face picture replaces them, so detail there would be sent twice. Pixels the key before already shows (mask 3, a strip key, 0.49) are one colour.
   mask: w*h bytes. Returns the length | 1 << 30, or -1. */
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
        for (int v = 0; v <= 2; v += 2)                                       /* the room (0), then what the face picture covers (2) */
        for (int by = 0; by < x->h; by += block) for (int bx = 0; bx < x->w; bx += block) {
            int cnt[FLATCODE_MAX_COLORS] = {0}, any = 0;
            for (int y = by; y < by + block && y < x->h; y++) for (int xx = bx; xx < bx + block && xx < x->w; xx++)
                if (m[y * x->w + xx] == v) { int l = lab[y * x->w + xx]; if (l < k) { cnt[l]++; any = 1; } }
            if (!any) continue;
            int best = 0; for (int i = 1; i < k; i++) if (cnt[i] > cnt[best]) best = i;
            for (int y = by; y < by + block && y < x->h; y++) for (int xx = bx; xx < bx + block && xx < x->w; xx++)
                if (m[y * x->w + xx] == v) lab[y * x->w + xx] = (uint8_t)best;
        }
        {                                                                     /* 0.49: what the key before already shows (3, a strip key): one colour, */
            int cnt[FLATCODE_MAX_COLORS] = {0}, any = 0;                        /* next to nothing to send; the player takes the key before there */
            for (size_t i = 0; i < n; i++) if (m[i] == 3) { int l = lab[i]; if (l < k) { cnt[l]++; any = 1; } }
            if (any) { int best = 0; for (int i = 1; i < k; i++) if (cnt[i] > cnt[best]) best = i; for (size_t i = 0; i < n; i++) if (m[i] == 3) lab[i] = (uint8_t)best; }
        }
        r = flatcode_encode_key(lab, x->w, x->h, pal, k, buf, cap);
        if (r >= 0) {
            (*e)->SetByteArrayRegion(e, out, 0, r, (const jbyte *)buf);
            memcpy(x->lab, lab, n); memcpy(x->pal, pal, (size_t)(3 * k)); x->k = k; x->have = 1; flat_motion_mark(f);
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
        } else if (x->have) {                                               /* a delta: the movement, then the picture against the last one moved */
            int8_t p[4]; int head = flatmove_get((const uint8_t *)d, len, p);
            uint8_t *moved = head < 0 ? NULL : malloc((size_t)x->w * (size_t)x->h);
            if (moved) {
                flatmove_apply(x->lab, moved, x->w, x->h, p);
                int p2 = flatcode_decode_delta((const uint8_t *)d + head, len - head, moved, x->w, x->h, x->k, lab, pal);
                if (p2 >= 0) { if (p2 == 1) memcpy(x->pal, pal, (size_t)(3 * x->k)); r = 0; }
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
    if (p && l && o && cap > 1) {                                          /* every Exact delta starts with its movement (0.34, 0.35): none here */
        o[0] = 0;
        r = flatcode_encode_delta((const uint8_t *)p, (const uint8_t *)l, w, h, k, NULL, (uint8_t *)o + 1, cap - 1);
        if (r >= 0) r += 1;
    }
    if (o) (*e)->ReleaseByteArrayElements(e, out, o, r < 0 ? JNI_ABORT : 0);
    if (l) (*e)->ReleaseByteArrayElements(e, lab, l, JNI_ABORT);
    if (p) (*e)->ReleaseByteArrayElements(e, prev, p, JNI_ABORT);
    return r;
}

/* One INK packet of the Puppet background lines (jni/ink.h, 0.43): rgba ow x oh the frame as the models saw it, mask w x h (1 = person), prev w x h
   the line map both sides hold (replaced by the one this packet gives), guess 4 bytes (the camera movement since the last key, flatmove units).
   Returns the packet's length, or -1. */
JNIEXPORT jint JNICALL X(encodeInk)(JNIEnv *e, jclass c, jbyteArray rgba, jint ow, jint oh, jbyteArray mask, jint w, jint h, jbyteArray prev, jboolean have,
                                    jbyteArray guess, jint maxBytes, jbyteArray out) {
    if (!rgba || !mask || !prev || !guess || !out || w < 4 || h < 4 || ow < 1 || oh < 1) return -1;
    if ((*e)->GetArrayLength(e, rgba) < 4 * ow * oh || (*e)->GetArrayLength(e, mask) < w * h || (*e)->GetArrayLength(e, prev) < w * h || (*e)->GetArrayLength(e, guess) < 4) return -1;
    uint8_t *g = malloc((size_t)w * h); if (!g) return -1;
    jbyte *px = (*e)->GetByteArrayElements(e, rgba, NULL), *m = (*e)->GetByteArrayElements(e, mask, NULL), *p = (*e)->GetByteArrayElements(e, prev, NULL);
    jbyte *q = (*e)->GetByteArrayElements(e, guess, NULL), *o = (*e)->GetByteArrayElements(e, out, NULL);
    int r = -1;
    if (px && m && p && q && o) {
        ink_grey((const uint8_t *)px, ow, oh, g, w, h);
        r = ink_encode(g, (const uint8_t *)m, w, h, (uint8_t *)p, have, (const int8_t *)q, maxBytes, (uint8_t *)o, (*e)->GetArrayLength(e, out));
    }
    if (o) (*e)->ReleaseByteArrayElements(e, out, o, r < 0 ? JNI_ABORT : 0);
    if (q) (*e)->ReleaseByteArrayElements(e, guess, q, JNI_ABORT);
    if (p) (*e)->ReleaseByteArrayElements(e, prev, p, r < 0 ? JNI_ABORT : 0);
    if (m) (*e)->ReleaseByteArrayElements(e, mask, m, JNI_ABORT);
    if (px) (*e)->ReleaseByteArrayElements(e, rgba, px, JNI_ABORT);
    free(g);
    return r;
}
