/* The sender's line map from the two nets (PLAN.md "Rich Sketch and light nets", test B; tools/cues/lines.py is the same in Python): TEED's edges
   thinned to their ridges, cut at the junctions and picked by strength, colour step and length up to a budget of line pixels, and the borders
   between the segmentation's classes on a person (hair, skin, clothes). Output for ink.h: 64 a line, 128 everywhere (in place of its own edges). */
#ifndef NETLINES_H
#define NETLINES_H
#include "teed.h"

static inline int nl_mir(int i, int n) { if (n == 1) return 0; while (i < 0 || i >= n) i = i < 0 ? -i : 2 * n - 2 - i; return i; }
/* Gaussian blur, reach 4 sigma, mirrored at the borders. t: w * h floats. */
static void nl_blur(const float *s, float *d, int w, int h, float sg, float *t) {
    float k[48]; int r = (int)(sg * 4 + 0.5f); if (r > 40) r = 40; float sum = 0;
    for (int i = -r; i <= r; i++) sum += expf(-(float)(i * i) / (2 * sg * sg));
    for (int i = 0; i <= r; i++) k[i] = expf(-(float)(i * i) / (2 * sg * sg)) / sum;
    for (int y = 0; y < h; y++) { const float *p = s + (size_t)y * w; float *o = t + (size_t)y * w;
        for (int x = 0; x < w; x++) o[x] = k[0] * p[x];
        for (int i = 1; i <= r; i++) { for (int x = 0; x < w; x++) if (x < i || x >= w - i) o[x] += k[i] * (p[nl_mir(x - i, w)] + p[nl_mir(x + i, w)]); for (int x = i; x < w - i; x++) o[x] += k[i] * (p[x - i] + p[x + i]); } }
    for (int y = 0; y < h; y++) { float *o = d + (size_t)y * w; const float *p = t + (size_t)y * w; for (int x = 0; x < w; x++) o[x] = k[0] * p[x];
        for (int i = 1; i <= r; i++) { const float *a = t + (size_t)nl_mir(y - i, h) * w, *b = t + (size_t)nl_mir(y + i, h) * w; for (int x = 0; x < w; x++) o[x] += k[i] * (a[x] + b[x]); } }
}
static void nl_sobel(const float *g, float *o, int w, int h, int dy) {
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
        const float *a = g + (size_t)nl_mir(y - 1, h) * w, *b = g + (size_t)y * w, *c = g + (size_t)nl_mir(y + 1, h) * w; int l = nl_mir(x - 1, w), r = nl_mir(x + 1, w);
        o[(size_t)y * w + x] = (dy ? c[l] + 2 * c[x] + c[r] - a[l] - 2 * a[x] - a[r] : a[r] + 2 * b[r] + c[r] - a[l] - 2 * b[l] - c[l]) / 8;
    }
}
static inline float nl_at(const float *g, int w, int h, float x, float y) {      /* between pixels; 0 outside */
    if (x < 0 || y < 0 || x > w - 1 || y > h - 1) return 0;
    int X = (int)x, Y = (int)y, X1 = X < w - 1 ? X + 1 : X, Y1 = Y < h - 1 ? Y + 1 : Y; float a = x - X, b = y - Y; const float *p = g + (size_t)Y * w, *q = g + (size_t)Y1 * w;
    return (1 - b) * ((1 - a) * p[X] + a * p[X1]) + b * ((1 - a) * q[X] + a * q[X1]);
}
static void nl_grow(const uint8_t *s, uint8_t *d, int w, int h, int v) {         /* d = v where a neighbour (or the pixel) is v, else the other; outside does not count */
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { int f = 0; for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) { int X = x + i, Y = y + j; if (X >= 0 && Y >= 0 && X < w && Y < h && s[(size_t)Y * w + X] == v) f = 1; } d[(size_t)y * w + x] = (uint8_t)(f ? v : !v); }
}
static int nl_arms(const uint8_t *e, int w, int h, int x, int y) {
    static const int8_t D[9][2] = {{0, -1}, {1, -1}, {1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}}; int a = 0, was = -1;
    for (int i = 0; i < 9; i++) { int X = x + D[i][0], Y = y + D[i][1], v = X >= 0 && Y >= 0 && X < w && Y < h && e[(size_t)Y * w + X]; if (was == 0 && v) a++; was = v; }
    return a;
}
typedef struct { float q; int first, len; } nl_piece;
static int nl_better(const void *a, const void *b) { float x = ((const nl_piece *)a)->q, y = ((const nl_piece *)b)->q; return x > y ? -1 : x < y; }

/* rgb, edge (TEED, 0 to 1), cls (0 room, 1 hair, 2 body skin, 3 face skin, 4 clothes, 5 other of a person; or NULL): all w x h. pixels: the budget. */
static int nl_lines(const uint8_t *rgb, const float *edge, const uint8_t *cls, int w, int h, int pixels, uint8_t *out) {
    size_t n = (size_t)w * h; float *m = (float *)malloc(16 * n * sizeof(float)); uint8_t *c = (uint8_t *)malloc(4 * n); int *st = (int *)malloc(2 * n * sizeof(int)); nl_piece *pc = (nl_piece *)malloc((n / 8 + 1) * sizeof(nl_piece));
    if (!m || !c || !st || !pc) { free(m); free(c); free(st); free(pc); return -1; }
    float *t = m, *e = m + n, *g = m + 2 * n, *gx = m + 3 * n, *gy = m + 4 * n, *xx = m + 5 * n, *yy = m + 6 * n, *xy = m + 7 * n, *best = m + 8 * n, *a = m + 9 * n, *b = m + 10 * n, *con = m + 11 * n; uint8_t *c2 = c + n, *cut = c + 2 * n, *s = c + 3 * n;
    memset(out, 128, n);
    if (cls) {                                                        /* the borders between hair, skin and clothes, smoothed */
        for (size_t i = 0; i < n; i++) best[i] = -1;
        for (int k = 0; k < 5; k++) { for (size_t i = 0; i < n; i++) a[i] = (cls[i] == 5 ? 4 : cls[i]) == k; nl_blur(a, b, w, h, 2, t); for (size_t i = 0; i < n; i++) if (b[i] > best[i]) { best[i] = b[i]; s[i] = (uint8_t)k; } }
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { size_t i = (size_t)y * w + x; if (s[i] && ((x && s[i - 1] && s[i - 1] != s[i]) || (y && s[i - w] && s[i - w] != s[i]))) out[i] |= 64; }
    }
    for (size_t i = 0; i < n; i++) { float v = (edge[i] - 0.46f) / 0.5f; e[i] = v < 0 ? 0 : v > 1 ? 1 : v; a[i] = e[i] > 0.3f; }   /* TEED says 0.44 where there is nothing */
    nl_blur(a, b, w, h, 9, t);                                        /* blinds and other fine patterns give way to lines that stand alone */
    for (size_t i = 0; i < n; i++) { float f = 1.5f - 1.6f * b[i]; e[i] *= f < 0.3f ? 0.3f : f > 1 ? 1 : f; }
    nl_blur(e, g, w, h, 1.2f, t); nl_sobel(g, gx, w, h, 0); nl_sobel(g, gy, w, h, 1); nl_sobel(gx, xx, w, h, 0); nl_sobel(gy, yy, w, h, 1); nl_sobel(gx, xy, w, h, 1);
    for (size_t i = 0; i < n; i++) { float an = 0.5f * atan2f(2 * xy[i], xx[i] - yy[i]) + 1.57079633f; gx[i] = cosf(an); gy[i] = sinf(an); con[i] = 0; }   /* the direction across the line */
    for (int k = 0; k < 3; k++) {                                     /* the colour step across it, 4 pixels each way */
        for (size_t i = 0; i < n; i++) a[i] = rgb[3 * i + k];
        nl_blur(a, b, w, h, 1.5f, t);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { size_t i = (size_t)y * w + x; if (e[i] >= 0.2f) con[i] += fabsf(nl_at(b, w, h, x + 4 * gx[i], y + 4 * gy[i]) - nl_at(b, w, h, x - 4 * gx[i], y - 4 * gy[i])) / 3; }
    }
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
        size_t i = (size_t)y * w + x; float d = xx[i] - yy[i], lam = (xx[i] + yy[i]) / 2 - sqrtf(d * d / 4 + xy[i] * xy[i]);           /* flat areas have no ridge */
        c[i] = e[i] >= 0.35f && lam < -0.02f && g[i] > nl_at(g, w, h, x + gx[i], y + gy[i]) && g[i] >= nl_at(g, w, h, x - gx[i], y - gy[i]);
    }
    nl_grow(c, c2, w, h, 1); nl_grow(c2, c, w, h, 0); ink_thin(c, w, h, c2);
    memcpy(cut, c, n);                                                /* a net of lines falls into its pieces */
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (c[(size_t)y * w + x] && nl_arms(c, w, h, x, y) >= 3)
        for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) if (x + i >= 0 && y + j >= 0 && x + i < w && y + j < h) cut[(size_t)(y + j) * w + x + i] = 0;
    int *list = st + n, used = 0, np = 0;
    for (size_t i0 = 0; i0 < n; i0++) if (cut[i0] == 1) {
        int sp = 0, first = used; double q = 0; st[sp++] = (int)i0; cut[i0] = 2;
        while (sp) { int i = st[--sp], x = i % w, y = i / w; list[used++] = i; float k = con[i] / 40; q += e[i] * (0.35f + (k > 1 ? 1 : k));
            for (int v = -1; v <= 1; v++) for (int u = -1; u <= 1; u++) if (x + u >= 0 && y + v >= 0 && x + u < w && y + v < h && cut[(size_t)(y + v) * w + x + u] == 1) { cut[(size_t)(y + v) * w + x + u] = 2; st[sp++] = (y + v) * w + x + u; } }
        int len = used - first; if (len < 8) { used = first; continue; }
        pc[np].q = (float)(q / len) * sqrtf(len > 50 ? 1 : len / 50.0f); pc[np].first = first; pc[np++].len = len;
    }
    qsort(pc, (size_t)np, sizeof *pc, nl_better); memset(c2, 0, n);
    for (int k = 0, left = pixels; k < np && left > 0; k++) if (pc[k].len <= left) { left -= pc[k].len; for (int i = 0; i < pc[k].len; i++) c2[list[pc[k].first + i]] = 1; }
    nl_grow(c2, cut, w, h, 1);                                        /* and the junctions between the kept ones */
    for (size_t i = 0; i < n; i++) if (c2[i] || (cut[i] && c[i])) out[i] |= 64;
    free(m); free(c); free(st); free(pc); return 0;
}

/* The area mean of an RGBA frame as RGB at w x h. */
static void nl_scale(const uint8_t *p, int fw, int fh, uint8_t *o, int w, int h) {
    for (int y = 0; y < h; y++) { int y0 = y * fh / h, y1 = (y + 1) * fh / h; if (y1 <= y0) y1 = y0 + 1;
        for (int x = 0; x < w; x++) { int x0 = x * fw / w, x1 = (x + 1) * fw / w; if (x1 <= x0) x1 = x0 + 1; int s[3] = {0}, n = (x1 - x0) * (y1 - y0);
            for (int v = y0; v < y1; v++) for (int u = x0; u < x1; u++) for (int c = 0; c < 3; c++) s[c] += p[4 * ((size_t)v * fw + u) + c];
            for (int c = 0; c < 3; c++) o[3 * ((size_t)y * w + x) + c] = (uint8_t)((s[c] + n / 2) / n); } }
}
#endif
