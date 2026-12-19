/* The palette going stale (0.42): a scene of smooth shaded areas (wall, shirt, face, hair) with camera noise while the light drifts slowly, as with
 * "Follow the light" over minutes, filtered with the palette locked ("New colours: only when needed"). Prints per picture: patches (4-connected),
 * small patches (under 12 pixels), pixels that changed colour since the picture before, and whether the palette was rebuilt.
 * Usage: drift frames drift(0..100: how much darker at the end, %) tint(0..30: yellow shift at the end) [motion(0/1) [noise]]
 * With motion the scene sways (hand-held camera) and the face moves, and the filter's motion compensation is on (as in the app). */
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "../../jni/flat.h"

static unsigned rs = 12345;
static double gauss(void) { double a = 0, b; for (int i = 0; i < 12; i++) { rs = rs * 1103515245u + 12345u; a += (rs >> 8) / 16777216.0; } b = a - 6; return b; }

static int patches(const uint8_t *l, int w, int h, int *small) {
    int n = w * h, cnt = 0; int *st = malloc(sizeof(int) * n); uint8_t *seen = calloc(n, 1); *small = 0;
    for (int i = 0; i < n; i++) if (!seen[i]) {
        int sp = 0, sz = 0; st[sp++] = i; seen[i] = 1;
        while (sp) { int p = st[--sp], x = p % w, y = p / w; sz++;
            int nb[4] = {x > 0 ? p - 1 : -1, x < w - 1 ? p + 1 : -1, y > 0 ? p - w : -1, y < h - 1 ? p + w : -1};
            for (int k = 0; k < 4; k++) if (nb[k] >= 0 && !seen[nb[k]] && l[nb[k]] == l[p]) { seen[nb[k]] = 1; st[sp++] = nb[k]; } }
        cnt++; if (sz < 12) (*small)++;
    }
    free(st); free(seen); return cnt;
}

int main(int argc, char **argv) {
    int w = 160, h = 120, n = w * h, frames = atoi(argv[1]); double drift = atof(argv[2]) / 100, tint = atof(argv[3]);
    Flat *f = flat_create(w, h, 8); flat_set_round(f, 1);
    int motion = argc > 4 && atoi(argv[4]); double noise = argc > 5 ? atof(argv[5]) : 3; flat_set_motion(f, motion);
    uint8_t *rgb = malloc(n * 3), *prev = calloc(n, 1); double *base = malloc(sizeof(double) * n * 3);
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {                 /* the scene: smooth shading everywhere */
        double r, g, b, dx = (x - 80) / 26.0, dy = (y - 52) / 34.0;
        r = 200 - 0.5 * x - 0.3 * y; g = 185 - 0.45 * x - 0.3 * y; b = 160 - 0.4 * x - 0.2 * y;   /* wall, lit from the left */
        if (y > 88) { double s = 1 - 0.004 * abs(x - 80); r = 60 * s + 0.2 * y; g = 80 * s + 0.2 * y; b = 140 * s; }   /* shirt */
        if (dx * dx + dy * dy < 1) { double l = 1 - 0.35 * (dx + 1) / 2 - 0.15 * dy; r = 225 * l; g = 175 * l; b = 145 * l; }  /* face, shaded */
        if (dx * dx + (dy + 0.55) * (dy + 0.55) < 0.55 && dy < -0.35) { r = 70 - 10 * dx; g = 50 - 8 * dx; b = 35; }     /* hair */
        base[3 * (y * w + x)] = r; base[3 * (y * w + x) + 1] = g; base[3 * (y * w + x) + 2] = b;
    }
    int rebuilds = 0;
    for (int t = 0; t < frames; t++) {
        double a = (double)t / (frames - 1), m = 1 - drift * a, ty = tint * a;
        double sx = motion ? 4 * sin(t * 0.21) + 2 * sin(t * 0.53) : 0, sy = motion ? 3 * sin(t * 0.17 + 1) : 0, fx = motion ? 6 * sin(t * 0.11) : 0;
        for (int i = 0; i < n; i++) for (int c = 0; c < 3; c++) {
            int x = i % w, y = i / w; double ex = x - sx, ey = y - sy;                 /* the camera sways: the whole scene moves (bilinear) */
            int inFace = ((ex - 80 - fx) / 26.0) * ((ex - 80 - fx) / 26.0) + ((ey - 52) / 34.0) * ((ey - 52) / 34.0) < 1.25;
            if (inFace) ex -= fx;                                                     /* the face moves on its own */
            int x0 = (int)floor(ex), y0 = (int)floor(ey); double ax = ex - x0, ay = ey - y0;
            if (x0 < 0) { x0 = 0; ax = 0; } if (x0 > w - 2) { x0 = w - 2; ax = 1; } if (y0 < 0) { y0 = 0; ay = 0; } if (y0 > h - 2) { y0 = h - 2; ay = 1; }
            double b00 = base[3 * (y0 * w + x0) + c], b10 = base[3 * (y0 * w + x0 + 1) + c], b01 = base[3 * ((y0 + 1) * w + x0) + c], b11 = base[3 * ((y0 + 1) * w + x0 + 1) + c];
            double bv = (b00 * (1 - ax) + b10 * ax) * (1 - ay) + (b01 * (1 - ax) + b11 * ax) * ay;
            double v = bv * m + (c == 0 ? ty : c == 1 ? ty * 0.7 : -ty) + noise * gauss();
            rgb[3 * i + c] = (uint8_t)(v < 0 ? 0 : v > 255 ? 255 : v + 0.5);
        }
        flat_load_rgb(f, rgb);
        int rebuilt = flat_run(f, 2, 12, 1, 0); rebuilds += rebuilt;
        const uint8_t *l = flat_labels(f); int small, p = patches(l, w, h, &small), ch = 0;
        for (int i = 0; i < n; i++) ch += t > 0 && l[i] != prev[i];
        memcpy(prev, l, n);
        printf("%d %d %d %d %d\n", t, p, small, ch, rebuilt);
    }
    fprintf(stderr, "rebuilds %d\n", rebuilds);
    flat_destroy(f); free(rgb); free(prev); free(base);
    return 0;
}
