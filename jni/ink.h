/* Ink lines on the Puppet background (0.43; measured in tools/ink, PLAN.md "Ink lines"): thin dark lines for the room's strong edges, over the
   coarse colour room of the key picture. Sent with each key picture as an INK packet:
     flag   1 byte: 0, a fresh line map follows as an Exact key picture (two colours, index 1 = line); 1, the change follows as an Exact delta
            picture (jni/flatmove.h: the camera movement, then the map coded against the last line map moved by it)
   The sender and the player both keep the last line map, so a room that stays costs almost nothing after the first key (the measurement:
   2 to 136 bytes a key against 60 to 556 for fresh lines). The sender keeps an old line pixel while the new frame still has an edge within 2
   pixels, adds new edge fragments of at least LEN pixels lying more than 2 pixels from the kept lines, and sends whichever is smaller, the
   change or a fresh map (a hand-held camera breaks moved lines up). Edges: grey picture at the map size, bilateral filter (radius 2, colour
   sigma 40, space sigma 5), Canny (Sobel 3 x 3, |gx| + |gy|) with the high threshold twice the room's 90th percentile edge strength, held
   between 40 and 160, the low one half of it (0.43.1: a dim room kept almost no lines at a fixed 80/160; on the measured clips as they are the
   thresholds stay 80/160 or near, tools/ink/dim.py), nothing within 2 pixels of the person, thinned (Zhang and Suen),
   fragments shorter than LEN pixels dropped. A fresh map over max_bytes drops shorter fragments (LEN doubled) until it fits. */
#ifndef INK_H
#define INK_H
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "flatcode.h"
#include "flatmove.h"

#ifndef INK_LEN
#define INK_LEN 5
#endif
#define INK_HI 160      /* the high threshold's ceiling (as measured) and its floor; the low threshold is half the high one */
#ifndef INK_HI_MIN
#define INK_HI_MIN 40
#endif
#ifndef INK_HI_K10
#define INK_HI_K10 14     /* the high threshold is INK_HI_K10 / 10 times the room's 90th percentile edge strength */
#endif
#ifndef INK_P_K10
#define INK_P_K10 5       /* the person's own lines (mask value 2, Sketch): their high threshold from the person's own 90th percentile (faces are */
#endif                    /* low in contrast: the room's threshold left faces empty, PLAN.md "Edges of the person") */
#ifndef INK_P_MIN
#define INK_P_MIN 8
#endif
#ifndef INK_P_D
#define INK_P_D 10        /* a person's edge needs this much contrast across it (smoothed grey, range over 5 map pixels to each side) */
#endif
#ifndef INK_P_S10
#define INK_P_S10 4       /* ... with at least this part of it (tenths) within 1 pixel to each side: a border, not shading (the owner on 0.48: */
#endif                    /* folds of skin, shading and freckles are not edges) */
#ifndef INK_P_LEN
#define INK_P_LEN 10      /* a fragment on the person shorter than this is dropped (hairs, freckles) */
#endif
#ifndef INK_R_BLUR
#define INK_R_BLUR 300    /* 0.48.2: the room's grey blurred (box, twice) before its edges are found, so texture goes and outlines stay (the owner: */
#endif                    /* "the background is messy", clothes on hangers drew as hatching). Radius 2 on a line map whose long side is at least this, */
                          /* else 1 (0.48.4: the owner's 360 x 480 gives a 240-pixel map, already coarser, and radius 2 lost the room's ink: "the */
                          /* surrounding is missing the ink"; on the clips at that size radius 1 keeps window frames and ceilings, 2 lost them). 0: off */

#define INK_FINE 320       /* a line map longer than this is Rich's (2026-12-25, tools/cues) */
#ifndef INK_F_K10
#define INK_F_K10 10
#define INK_F_MIN 24
#define INK_F_HI 90
#endif
#ifndef INK_C_K10
#define INK_C_K10 7        /* the face in its canvas (region 3, mask 5) */
#define INK_C_D 16
#endif

static const uint8_t INK_PAL[6] = {0, 0, 0, 255, 255, 255};

/* Grey (BT.601) of the RGBA frame (ow x oh) averaged into w x h. */
static inline void ink_grey(const uint8_t *rgba, int ow, int oh, uint8_t *g, int w, int h) {
    for (int y = 0; y < h; y++) {
        int y0 = y * oh / h, y1 = (y + 1) * oh / h; if (y1 <= y0) y1 = y0 + 1;
        for (int x = 0; x < w; x++) {
            int x0 = x * ow / w, x1 = (x + 1) * ow / w; if (x1 <= x0) x1 = x0 + 1;
            uint32_t s = 0, n = 0;
            for (int yy = y0; yy < y1 && yy < oh; yy++) for (int xx = x0; xx < x1 && xx < ow; xx++) {
                const uint8_t *p = rgba + 4 * ((size_t)yy * ow + xx); s += 77u * p[0] + 150u * p[1] + 29u * p[2]; n++;
            }
            g[(size_t)y * w + x] = (uint8_t)(n ? (s / n) >> 8 : 0);
        }
    }
}

static inline int ink_at(const uint8_t *g, int w, int h, int x, int y) { x = x < 0 ? 0 : x >= w ? w - 1 : x; y = y < 0 ? 0 : y >= h ? h - 1 : y; return g[(size_t)y * w + x]; }

/* Bilateral filter, radius 2 (the 21 pixels within 2), colour sigma 40, space sigma 5. */
static inline void ink_bilateral(const uint8_t *g, uint8_t *o, int w, int h) {
    float cw[256], sw[9];
    for (int i = 0; i < 256; i++) cw[i] = expf(-(float)(i * i) / (2 * 40.0f * 40.0f));
    for (int i = 0; i < 9; i++) sw[i] = expf(-(float)i / (2 * 5.0f * 5.0f));
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
        int c = g[(size_t)y * w + x]; float s = 0, n = 0;
        for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++) {
            int r = dx * dx + dy * dy; if (r > 4) continue;
            int v = ink_at(g, w, h, x + dx, y + dy); float wt = sw[r] * cw[abs(v - c)];
            s += wt * v; n += wt;
        }
        o[(size_t)y * w + x] = (uint8_t)(s / n + 0.5f);
    }
}

/* Canny: 1 = edge. room: w*h, 1 where the thresholds are measured (or NULL for all). scratch: 6*w*h bytes. */
static inline int ink_hi(const uint16_t *mag, size_t n, const uint8_t *region, int want, int k10, int lo_, int hi_) {
    int hist[1021] = {0}, cnt = 0;                                    /* a region's 90th percentile edge strength sets its thresholds */
    for (size_t i = 0; i < n; i++) if (region ? region[i] == want : want == 1) { hist[mag[i] > 1020 ? 1020 : mag[i]]++; cnt++; }
    int p90 = 0; for (int acc = 0; p90 < 1020 && acc + hist[p90] < cnt * 9 / 10; p90++) acc += hist[p90];
    int hi = k10 * p90 / 10; return hi < lo_ ? lo_ : hi > hi_ ? hi_ : hi;
}

/* region: 0 no lines, 1 the room, 2 the person (own thresholds), 3 the face in its canvas; NULL: all room. */
static inline void ink_canny(const uint8_t *g, uint8_t *e, int w, int h, const uint8_t *region, uint8_t *scratch) {
    size_t n = (size_t)w * h; int fine = (w > h ? w : h) > INK_FINE;   /* Rich's full-size map: a slope is spread over more pixels, so it is less steep */
    int16_t *gx = (int16_t *)scratch, *gy = gx + n; uint16_t *mag = (uint16_t *)(gy + n);
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
        int a = ink_at(g, w, h, x - 1, y - 1), b = ink_at(g, w, h, x, y - 1), c = ink_at(g, w, h, x + 1, y - 1);
        int d = ink_at(g, w, h, x - 1, y), f = ink_at(g, w, h, x + 1, y);
        int p = ink_at(g, w, h, x - 1, y + 1), q = ink_at(g, w, h, x, y + 1), r = ink_at(g, w, h, x + 1, y + 1);
        int sx = (c + 2 * f + r) - (a + 2 * d + p), sy = (p + 2 * q + r) - (a + 2 * b + c);
        size_t i = (size_t)y * w + x; gx[i] = (int16_t)sx; gy[i] = (int16_t)sy; mag[i] = (uint16_t)(abs(sx) + abs(sy));
    }
    int his[4] = {0, ink_hi(mag, n, region, 1, fine ? INK_F_K10 : INK_HI_K10, fine ? INK_F_MIN : INK_HI_MIN, fine ? INK_F_HI : INK_HI), ink_hi(mag, n, region, 2, fine ? 8 : INK_P_K10, INK_P_MIN, INK_HI), region ? ink_hi(mag, n, region, 3, INK_C_K10, INK_P_MIN, INK_HI) : 0};
    memset(e, 0, n);                                                  /* 0 none, 1 weak, 2 strong, after thinning to the ridge */
    const float T1 = 0.41421356f, T2 = 2.41421356f;                   /* tan 22.5 and 67.5 degrees */
    for (int y = 1; y < h - 1; y++) for (int x = 1; x < w - 1; x++) {
        size_t i = (size_t)y * w + x; int rg = region ? region[i] : 1; if (!rg) continue;
        int hi = his[rg], m = mag[i]; if (m <= hi / 2) continue;
        int ax = abs(gx[i]), ay = abs(gy[i]); int keep;
        if (ay < ax * T1) keep = m > mag[i - 1] && m >= mag[i + 1];
        else if (ay > ax * T2) keep = m > mag[i - w] && m >= mag[i + w];
        else { int s = (gx[i] ^ gy[i]) < 0 ? -1 : 1; keep = m > mag[i - w - s] && m > mag[i + w + s]; }
        if (keep && rg >= 2) {                                        /* the person: a border, not shading (contrast and sharpness across it) */
            float gl = sqrtf((float)gx[i] * gx[i] + (float)gy[i] * gy[i]), nx = gx[i] / gl, ny = gy[i] / gl;
            int near = rg == 3 || fine ? 2 : 1, lo1 = 255, hi1 = 0, lo5 = 255, hi5 = 0;                /* brightness range across the edge over 3 and over 11 pixels: a border or a */
            for (int t = -5; t <= 5; t++) {                            /* thin line (a glasses frame) has most of it within 3, shading spreads it out */
                int v = ink_at(g, w, h, (int)lrintf(x + t * nx), (int)lrintf(y + t * ny));
                if (v < lo5) lo5 = v; if (v > hi5) hi5 = v; if (t >= -near && t <= near) { if (v < lo1) lo1 = v; if (v > hi1) hi1 = v; }
            }
            keep = hi5 - lo5 >= (rg == 3 ? INK_C_D : fine ? 16 : INK_P_D) && 10 * (hi1 - lo1) >= INK_P_S10 * (hi5 - lo5);
        }
        if (keep) e[i] = m > hi ? 2 : 1;
    }
    int *stack = (int *)malloc(n * sizeof(int)); if (!stack) { memset(e, 0, n); return; }
    int sp = 0;
    for (size_t i = 0; i < n; i++) if (e[i] == 2) stack[sp++] = (int)i;
    while (sp > 0) {
        int i = stack[--sp], x = i % w, y = i / w;
        for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
            int xx = x + dx, yy = y + dy; if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
            int j = yy * w + xx; if (e[j] == 1) { e[j] = 2; stack[sp++] = j; }
        }
    }
    free(stack);
    for (size_t i = 0; i < n; i++) e[i] = e[i] == 2;
}

/* d = 1 where m has a 1 within 2 pixels (5 x 5 square). */
static inline void ink_dilate(const uint8_t *m, uint8_t *d, int w, int h) {
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
        int v = 0;
        for (int dy = -2; dy <= 2 && !v; dy++) { int yy = y + dy; if (yy < 0 || yy >= h) continue; for (int dx = -2; dx <= 2; dx++) { int xx = x + dx; if (xx >= 0 && xx < w && m[(size_t)yy * w + xx]) { v = 1; break; } } }
        d[(size_t)y * w + x] = (uint8_t)v;
    }
}

/* Zhang and Suen thinning, at most 10 rounds. scratch: w*h bytes. */
static inline void ink_thin(uint8_t *e, int w, int h, uint8_t *kill) {
    for (int round = 0; round < 10; round++) {
        int changed = 0;
        for (int step = 0; step < 2; step++) {
            memset(kill, 0, (size_t)w * h);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                if (!e[(size_t)y * w + x]) continue;
                #define P(dx, dy) ((x + (dx) >= 0 && x + (dx) < w && y + (dy) >= 0 && y + (dy) < h) ? e[(size_t)(y + (dy)) * w + x + (dx)] : 0)
                int p2 = P(0, -1), p3 = P(1, -1), p4 = P(1, 0), p5 = P(1, 1), p6 = P(0, 1), p7 = P(-1, 1), p8 = P(-1, 0), p9 = P(-1, -1);
                #undef P
                int b = p2 + p3 + p4 + p5 + p6 + p7 + p8 + p9;
                int s[9] = {p2, p3, p4, p5, p6, p7, p8, p9, p2}, a = 0;
                for (int i = 0; i < 8; i++) a += !s[i] && s[i + 1];
                int c = step == 0 ? (!(p2 && p4 && p6) && !(p4 && p6 && p8)) : (!(p2 && p4 && p8) && !(p2 && p6 && p8));
                if (b >= 2 && b <= 6 && a == 1 && c) kill[(size_t)y * w + x] = 1;
            }
            for (size_t i = 0; i < (size_t)w * h; i++) if (kill[i]) { e[i] = 0; changed = 1; }
        }
        if (!changed) break;
    }
}

/* Drops 8-connected fragments of e smaller than len pixels (in place). */
static inline void ink_drop_short(uint8_t *e, int w, int h, int len) {
    size_t n = (size_t)w * h;
    int *stack = (int *)malloc(n * sizeof(int) * 2); if (!stack) return;
    int *comp = stack + n; uint8_t *seen = (uint8_t *)calloc(n, 1); if (!seen) { free(stack); return; }
    for (size_t s = 0; s < n; s++) {
        if (!e[s] || seen[s]) continue;
        int sp = 0, nc = 0; stack[sp++] = (int)s; seen[s] = 1;
        while (sp > 0) {
            int i = stack[--sp], x = i % w, y = i / w; comp[nc++] = i;
            for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                int xx = x + dx, yy = y + dy; if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
                int j = yy * w + xx; if (e[j] && !seen[j]) { seen[j] = 1; stack[sp++] = j; }
            }
        }
        if (nc < len) for (int i = 0; i < nc; i++) e[comp[i]] = 0;
    }
    free(seen); free(stack);
}

/* Drops fragments shorter than len that touch region value want (the person's own short fragments). */
static inline void ink_drop_short_in(uint8_t *e, int w, int h, int len, const uint8_t *region, int want) {
    size_t n = (size_t)w * h;
    int *stack = (int *)malloc(n * sizeof(int) * 2); if (!stack) return;
    int *comp = stack + n; uint8_t *seen = (uint8_t *)calloc(n, 1); if (!seen) { free(stack); return; }
    for (size_t s = 0; s < n; s++) {
        if (!e[s] || seen[s]) continue;
        int sp = 0, nc = 0, in = 0; stack[sp++] = (int)s; seen[s] = 1;
        while (sp > 0) {
            int i = stack[--sp], x = i % w, y = i / w; comp[nc++] = i; if (region[i] == want) in = 1;
            for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                int xx = x + dx, yy = y + dy; if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
                int j = yy * w + xx; if (e[j] && !seen[j]) { seen[j] = 1; stack[sp++] = j; }
            }
        }
        if (in && nc < len) for (int i = 0; i < nc; i++) e[comp[i]] = 0;
    }
    free(seen); free(stack);
}

/* g blurred where region == 1 (box of radius r, twice, over room pixels only so the person does not bleed in). */
static inline void ink_room_blur(uint8_t *g, const uint8_t *region, int w, int h, int r) {
    size_t n = (size_t)w * h; int *t = (int *)malloc(2 * n * sizeof(int)); if (!t) return; int *c = t + n;
    for (int pass = 0; pass < 2; pass++) for (int dir = 0; dir < 2; dir++) {
        int len = dir ? h : w, lines = dir ? w : h;
        for (int L = 0; L < lines; L++) {
            int sv = 0, sc = 0;
            for (int k = -r; k < len + r; k++) {
                int a = k + r, b = k - r - 1;
                if (a < len) { size_t i = dir ? (size_t)a * w + L : (size_t)L * w + a; if (region[i] == 1) { sv += g[i]; sc++; } }
                if (b >= 0) { size_t i = dir ? (size_t)b * w + L : (size_t)L * w + b; if (region[i] == 1) { sv -= g[i]; sc--; } }
                if (k >= 0 && k < len) { size_t i = dir ? (size_t)k * w + L : (size_t)L * w + k; t[i] = sv; c[i] = sc; }
            }
        }
        for (size_t i = 0; i < n; i++) if (region[i] == 1 && c[i] > 0) g[i] = (uint8_t)(t[i] / c[i]);
    }
    free(t);
}

/* The room's edges, thinned, before the length rule: grey w x h, mask w x h (1 = person). scratch: 8*w*h bytes. */
static inline void ink_edges(const uint8_t *grey, const uint8_t *mask, const uint8_t *net, int w, int h, uint8_t *e, uint8_t *scratch) {
    size_t n = (size_t)w * h; uint8_t *sm = scratch, *pm = scratch + n, *cs = scratch + 2 * n;
    ink_bilateral(grey, sm, w, h);
    int whole = 0; if (mask) for (size_t i = 0; i < n && !whole; i++) whole = mask[i] == 2 || mask[i] == 5;
    if (whole) {                                                      /* Sketch: the person's lines too, with its own thresholds, but none within */
        uint8_t *in = cs, *out = cs + n;                              /* 2 pixels of its outline (the player draws the outline) */
        for (size_t i = 0; i < n; i++) in[i] = !mask[i];
        ink_dilate(mask, out, w, h); ink_dilate(in, pm, w, h);
        for (size_t i = 0; i < n; i++) pm[i] = mask[i] == 4 || (out[i] && pm[i]) ? 0 : mask[i] == 5 ? 3 : mask[i] ? 2 : 1;   /* 4: no lines here (the face, sent on its own: FaceLines) */
    } else if (mask) { ink_dilate(mask, pm, w, h); for (size_t i = 0; i < n; i++) pm[i] = !pm[i]; }      /* pm: the room */
    if (mask && INK_R_BLUR > 0) ink_room_blur(sm, pm, w, h, (w > h ? w : h) >= INK_R_BLUR ? 2 : 1);
    ink_canny(sm, e, w, h, mask ? pm : NULL, cs);
    if (net) for (size_t i = 0; i < n; i++) e[i] = (net[i] & 64) || (e[i] && !(net[i] & 128));   /* a net's lines (Ink.net): with ours, or in their place */
    if (mask) for (size_t i = 0; i < n; i++) if (!pm[i]) e[i] = 0;
    if (whole) memcpy(cs, pm, n);                                     /* the regions, kept past the thinning (which uses pm) */
    ink_thin(e, w, h, pm);
    if (whole) { ink_drop_short_in(e, w, h, (w > h ? w : h) > INK_FINE ? 2 * INK_P_LEN : INK_P_LEN, cs, 2); ink_drop_short_in(e, w, h, 6 * INK_P_LEN / 5, cs, 3); }
}

/* The kept map: old lines (moved) the frame still supports, plus new fragments of at least len pixels away from them. scratch: 2*w*h. */
static inline void ink_keep(const uint8_t *moved, const uint8_t *fresh, int w, int h, int len, uint8_t *out, uint8_t *scratch) {
    size_t n = (size_t)w * h; uint8_t *df = scratch, *dm = scratch + n;
    ink_dilate(fresh, df, w, h); ink_dilate(moved, dm, w, h);
    for (size_t i = 0; i < n; i++) out[i] = fresh[i] && !dm[i];
    ink_drop_short(out, w, h, len);
    for (size_t i = 0; i < n; i++) out[i] = out[i] || (moved[i] && df[i]);
}

/* One INK packet. grey, mask (1 = person): w x h. prev: the line map both sides hold (in: the last one, if have; out: the one this packet
   gives). guess: the camera movement since the last key (flatmove units, present to last). Returns the packet's length, or -1. */
static inline int ink_encode(const uint8_t *grey, const uint8_t *mask, int w, int h, uint8_t *prev, int have, const int8_t guess[4], int max_bytes,
                             uint8_t *out, int cap) {
    size_t n = (size_t)w * h; int r = -1;
    uint8_t *mem = (uint8_t *)malloc(14 * n + 2 * (size_t)cap); if (!mem) return -1;
    uint8_t *thin = mem, *fresh = mem + n, *moved = mem + 2 * n, *kept = mem + 3 * n, *scratch = mem + 4 * n, *a = mem + 14 * n, *b = a + cap;
    uint8_t *em = NULL, *net = NULL, *plain = NULL; int strip = 0, soft = 0, nets = 0;
    if (mask) for (size_t i = 0; i < n && !nets; i++) nets = mask[i] & 0xc0;
    if (nets) {                                                       /* the net's lines ride in the mask's two top bits */
        net = (uint8_t *)malloc(2 * n); if (!net) { free(mem); return -1; } plain = net + n;
        for (size_t i = 0; i < n; i++) { net[i] = mask[i] & 0xc0; plain[i] = mask[i] & 0x3f; } mask = plain;
    }
    if (mask) for (size_t i = 0; i < n && !soft; i++) soft = mask[i] == 5;     /* 5 (FaceLines): the person, but a line found again stays where it was: */
    if (soft) { em = (uint8_t *)malloc(n); if (!em) { free(net); free(mem); return -1; } for (size_t i = 0; i < n; i++) em[i] = mask[i]; }   /* the face lies still in its canvas */
                                    /* 0.49: mask 3, what the key before already shows (a strip key): lines found */
    if (mask) for (size_t i = 0; i < n && !strip; i++) strip = mask[i] == 3;   /* there as in the room (they place the movement), kept as moved */
    if (strip) { em = (uint8_t *)malloc(n); if (!em) { free(net); free(mem); return -1; } for (size_t i = 0; i < n; i++) em[i] = mask[i] == 3 ? 0 : mask[i]; }
    ink_edges(grey, em ? em : mask, net, w, h, thin, scratch);
    free(em);
    int len = (w > h ? w : h) > INK_FINE ? 2 * INK_LEN : INK_LEN, na = -1;
    for (int tries = 0; tries < 5; tries++, len *= 2) {                 /* the length rule; a busy room drops its shorter fragments to fit */
        memcpy(fresh, thin, n); ink_drop_short(fresh, w, h, len);
        a[0] = 0; na = flatcode_encode_key(fresh, w, h, INK_PAL, 2, a + 1, cap - 1);
        if (na >= 0) na += 1;
        if (na >= 0 && na <= max_bytes) break;
    }
    int nb = -1;
    if (have) {
        int8_t p[4]; flatmove_best(prev, fresh, w, h, guess, p, scratch);
        flatmove_apply(prev, moved, w, h, p);
        ink_keep(moved, fresh, w, h, len, kept, scratch);
        if (mask) for (size_t i = 0; i < n; i++) if (mask[i] == 2) kept[i] = fresh[i]; else if (mask[i] == 3) kept[i] = moved[i];   /* the person moves on its own: its lines always as seen now
                                                                      (0.48.1: kept lines broke up the glasses after the first key) */
        b[0] = 1; int head = flatmove_put(p, b + 1);
        int m = flatcode_encode_delta(moved, kept, w, h, 2, NULL, b + 1 + head, cap - 1 - head);
        if (m >= 0) nb = 1 + head + m;
    }
    if (nb >= 0 && (na < 0 || nb <= na || strip)) {                     /* a strip key always as a change: a fresh map would drop the kept lines */ memcpy(out, b, (size_t)nb); memcpy(prev, kept, n); r = nb; }
    else if (na >= 0) { memcpy(out, a, (size_t)na); memcpy(prev, fresh, n); r = na; }
    free(net); free(mem);
    return r;
}
#endif
