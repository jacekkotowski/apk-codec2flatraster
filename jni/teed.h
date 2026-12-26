/* TEED, a tiny edge finder (Soria et al. 2023, https://github.com/xavysp/TEED, MIT licence: LICENSE-TEED), 58 thousand weights, written out in
   plain C for the sender's full pictures (PLAN.md "Rich Sketch and light nets", test B). Weights: assets/teed.bin, 32-bit floats in the order they
   are used here (tools/cues/teed_export.py). Input RGB, w and h multiples of 8; output the edge strength 0 to 1 (about 0.44 where there is nothing).
   Planes of floats, one after another; the rows of each layer are shared among the threads. */
#ifndef TEED_H
#define TEED_H
#include <math.h>
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#define TEED_THREADS 3
typedef struct { int kind, ic, oc, w, h, stride, pad, ow, oh; const float *k, *b, *in; float *out; } teed_op;   /* one layer */
typedef struct { const teed_op *op; int y0, y1; } teed_part;

/* x tanh(ln(1 + sigmoid(x))) = x (u u - 1) / (u u + 1), u = 1 + sigmoid(x); the exponential to about 1e-4. */
static inline void teed_smish(float *p, int n) {
    for (int i = 0; i < n; i++) {
        float x = p[i], z = -x < -30 ? -30 : -x > 30 ? 30 : -x, t = z * 1.44269504f; int32_t e = (int32_t)(t + 127.0f); float f = t + 127.0f - (float)e;
        union { int32_t i; float f; } q; q.i = e << 23;
        float ex = q.f * (1.0f + f * (0.693147f + f * (0.240227f + f * (0.0558f + f * (0.0089893f + f * 0.0018776f)))));
        float u = 1.0f + 1.0f / (1.0f + ex), v = u * u; p[i] = x * (v - 1.0f) / (v + 1.0f);
    }
}

/* Rows y0 to y1 of a layer's output. kind 1: 1 x 1; 3: 3 x 3; 4: 3 x 3, each input plane on its own (oc / ic outputs each). */
static void teed_rows(const teed_op *o, int y0, int y1) {
    int w = o->w, h = o->h, ow = o->ow, s = o->stride, pad = o->pad; size_t pl = (size_t)w * h, opl = (size_t)ow * o->oh;
    float *zero = (float *)calloc((size_t)3 * (w + 8), sizeof(float)); if (!zero) return;
    float *buf[3] = {zero, zero + w + 8, zero + 2 * (w + 8)};
    if (o->kind == 1) {
        for (int c = 0; c < o->oc; c++) for (int y = y0; y < y1; y++) {
            float *d = o->out + c * opl + (size_t)y * ow; for (int x = 0; x < ow; x++) d[x] = o->b[c];
            for (int i = 0; i < o->ic; i++) { const float *p = o->in + i * pl + (size_t)y * s * w; float k = o->k[c * o->ic + i]; if (s == 1) for (int x = 0; x < ow; x++) d[x] += k * p[x]; else for (int x = 0; x < ow; x++) d[x] += k * p[x * s]; }
        }
    } else for (int y = y0; y < y1; y++) {
        int per = o->kind == 4 ? o->oc / o->ic : o->oc;
        for (int c = 0; c < o->oc; c++) { float *d = o->out + c * opl + (size_t)y * ow; for (int x = 0; x < ow; x++) d[x] = o->b[c]; }
        for (int i = 0; i < o->ic; i++) {
            for (int r = 0; r < 3; r++) {                                 /* the three input rows with their padding */
                int yy = y * s - pad + r; memset(buf[r], 0, (size_t)(w + 8) * sizeof(float));
                if (yy >= 0 && yy < h) memcpy(buf[r] + pad, o->in + i * pl + (size_t)yy * w, (size_t)w * sizeof(float));
            }
            const float *restrict a = buf[0], *restrict b = buf[1], *restrict e = buf[2];
            for (int j = 0; j < per; j++) {
                int c = o->kind == 4 ? i * per + j : j; const float *k = o->kind == 4 ? o->k + 9 * c : o->k + 9 * (c * o->ic + i);
                float *restrict d = o->out + c * opl + (size_t)y * ow; float k0 = k[0], k1 = k[1], k2 = k[2], k3 = k[3], k4 = k[4], k5 = k[5], k6 = k[6], k7 = k[7], k8 = k[8];
                if (s == 1) for (int x = 0; x < ow; x++) d[x] += k0 * a[x] + k1 * a[x + 1] + k2 * a[x + 2] + k3 * b[x] + k4 * b[x + 1] + k5 * b[x + 2] + k6 * e[x] + k7 * e[x + 1] + k8 * e[x + 2];
                else for (int x = 0; x < ow; x++) { int q = x * s; d[x] += k0 * a[q] + k1 * a[q + 1] + k2 * a[q + 2] + k3 * b[q] + k4 * b[q + 1] + k5 * b[q + 2] + k6 * e[q] + k7 * e[q + 1] + k8 * e[q + 2]; }
            }
        }
    }
    free(zero);
}
/* The layer, then smish where act. */
static void *teed_thread(void *v) { teed_part *p = (teed_part *)v; teed_rows(p->op, p->y0, p->y1); return NULL; }
static void teed_run_op(teed_op *o, int act) {
    pthread_t th[TEED_THREADS]; teed_part pt[TEED_THREADS]; int ok[TEED_THREADS] = {0};
    for (int i = 0; i < TEED_THREADS; i++) { pt[i].op = o; pt[i].y0 = o->oh * i / TEED_THREADS; pt[i].y1 = o->oh * (i + 1) / TEED_THREADS; if (i) ok[i] = !pthread_create(&th[i], NULL, teed_thread, &pt[i]); }
    teed_thread(&pt[0]);
    for (int i = 1; i < TEED_THREADS; i++) if (ok[i]) pthread_join(th[i], NULL); else teed_thread(&pt[i]);
    if (act) teed_smish(o->out, o->oc * o->ow * o->oh);
}
static void teed_conv(const float **k, int kind, const float *in, int ic, int w, int h, float *out, int oc, int stride, int pad, int act) {
    int ks = kind == 1 ? 1 : 3; teed_op o = {kind, ic, oc, w, h, stride, pad, (w + 2 * pad - ks) / stride + 1, (h + 2 * pad - ks) / stride + 1, *k, NULL, in, out};
    size_t n = kind == 1 ? (size_t)ic * oc : kind == 4 ? (size_t)9 * oc : (size_t)9 * ic * oc; o.b = *k + n; *k += n + oc; teed_run_op(&o, act);
}
/* Transposed convolution, stride 2: kernel ks (2 or 4), padding ks / 2 - 1; weights in x out x ks x ks. */
static void teed_up(const float **k, int ks, const float *in, int c, int w, int h, float *out) {
    int W = 2 * w, H = 2 * h, pad = ks / 2 - 1; size_t pl = (size_t)w * h, opl = 4 * pl; const float *b = *k + (size_t)c * c * ks * ks;
    for (int d = 0; d < c; d++) {
        float *o = out + d * opl; for (size_t i = 0; i < opl; i++) o[i] = b[d];
        for (int s = 0; s < c; s++) { const float *q = *k + (size_t)(s * c + d) * ks * ks;
            for (int y = 0; y < h; y++) for (int r = 0; r < ks; r++) { int Y = 2 * y - pad + r; if (Y < 0 || Y >= H) continue; const float *p = in + s * pl + (size_t)y * w; float *t = o + (size_t)Y * W;
                for (int u = 0; u < ks; u++) { float f = q[r * ks + u]; int x0 = 0, x1 = w; while (2 * x0 - pad + u < 0) x0++; while (2 * (x1 - 1) - pad + u >= W) x1--; for (int x = x0; x < x1; x++) t[2 * x - pad + u] += f * p[x]; } } }
    }
    *k = b + c;
}

#define TEED_WEIGHTS 58910
/* rgb: 3 bytes a pixel. Returns 0, or -1 (size, memory). */
static int teed_run(const float *k, const uint8_t *rgb, int w, int h, float *edge) {
    if (w < 16 || h < 16 || (w & 7) || (h & 7)) return -1;
    size_t n = (size_t)w * h, n2 = n / 4, n4 = n / 16; int w2 = w / 2, h2 = h / 2, w4 = w / 4, h4 = h / 4;
    size_t big = (size_t)(w4 + 2) * (h4 + 2);
    float *m = (float *)malloc((3 * n + 80 * n2 + 32 * n2 + 32 * n4 * 2 + 48 * n4 + 48 * big + 48 * n4 + 16 * n4 + 16 * n2 + n2 + 27 * n + 24 * n) * sizeof(float)); if (!m) return -1;
    float *in = m, *a1 = in + 3 * n, *b1 = a1 + 16 * n2, *a2 = b1 + 16 * n2, *b2 = a2 + 32 * n2, *t2 = b2 + 32 * n2, *side = t2 + 16 * n2, *dn = side + 32 * n4, *pre = dn + 32 * n4, *d1 = pre + 48 * n4, *d2 = d1 + 48 * big;
    float *u4 = d2 + 48 * n4, *u2 = u4 + 16 * n4, *u1 = u2 + 16 * n2, *cat = u1 + n2, *f1 = cat + 3 * n, *f2 = f1 + 24 * n;
    static const float mean[3] = {104.007f, 116.669f, 122.679f};      /* blue, green, red */
    for (size_t i = 0; i < n; i++) for (int c = 0; c < 3; c++) in[c * n + i] = rgb[3 * i + 2 - c] - mean[c];
    teed_conv(&k, 3, in, 3, w, h, a1, 16, 2, 1, 1); teed_conv(&k, 3, a1, 16, w2, h2, b1, 16, 1, 1, 1);
    teed_conv(&k, 3, b1, 16, w2, h2, a2, 32, 1, 1, 1); teed_conv(&k, 3, a2, 32, w2, h2, b2, 32, 1, 1, 0);
    teed_conv(&k, 1, b1, 16, w2, h2, side, 32, 2, 0, 0);
    for (int c = 0; c < 32; c++) for (int y = 0; y < h4; y++) for (int x = 0; x < w4; x++) {      /* the largest of 3 x 3, every second pixel */
        float v = -1e30f; for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) { int X = 2 * x + dx, Y = 2 * y + dy; if (X >= 0 && Y >= 0 && X < w2 && Y < h2) { float q = b2[c * n2 + (size_t)Y * w2 + X]; if (q > v) v = q; } }
        dn[c * n4 + (size_t)y * w4 + x] = v;
    }
    teed_conv(&k, 1, dn, 32, w4, h4, pre, 48, 1, 0, 0);
    for (size_t i = 0; i < 32 * n4; i++) side[i] += dn[i];
    teed_smish(side, (int)(32 * n4)); teed_conv(&k, 3, side, 32, w4, h4, d1, 48, 1, 2, 1); teed_conv(&k, 3, d1, 48, w4 + 2, h4 + 2, d2, 48, 1, 0, 0);
    for (size_t i = 0; i < 48 * n4; i++) d2[i] = 0.5f * (d2[i] + pre[i]);
    teed_conv(&k, 1, b1, 16, w2, h2, u1, 1, 1, 0, 1); teed_up(&k, 2, u1, 1, w2, h2, cat);
    teed_conv(&k, 1, b2, 32, w2, h2, u1, 1, 1, 0, 1); teed_up(&k, 2, u1, 1, w2, h2, cat + n);
    teed_conv(&k, 1, d2, 48, w4, h4, u4, 16, 1, 0, 1); teed_up(&k, 4, u4, 16, w4, h4, u2);
    teed_conv(&k, 1, u2, 16, w2, h2, u1, 1, 1, 0, 1); teed_up(&k, 4, u1, 1, w2, h2, cat + 2 * n);
    teed_smish(cat, (int)(3 * n)); teed_conv(&k, 4, cat, 3, w, h, f1, 24, 1, 1, 0);
    float *sum = in; memset(sum, 0, n * sizeof(float)); for (int c = 0; c < 24; c++) for (size_t i = 0; i < n; i++) sum[i] += f1[c * n + i];
    teed_smish(f1, (int)(24 * n)); teed_conv(&k, 4, f1, 24, w, h, f2, 24, 1, 1, 0);
    for (int c = 0; c < 24; c++) for (size_t i = 0; i < n; i++) sum[i] += f2[c * n + i];
    teed_smish(sum, (int)n); for (size_t i = 0; i < n; i++) edge[i] = 1.0f / (1.0f + expf(-sum[i]));
    free(m); return 0;
}
#endif
