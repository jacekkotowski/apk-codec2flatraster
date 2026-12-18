#include "flat.h"
#include <math.h>
#include <stdlib.h>
#include <string.h>

#define TRK_W 56  /* the tracked patch: 56 x 76 at half size, so 112 x 152 camera pixels, the inside of a face rectangle */
#define TRK_H 76
#define TRK_R 5   /* search +-5 at half size: +-10 camera pixels between two frames */

struct Flat {
    int w, h, k, have, bad;
    uint8_t *y, *u, *v;      /* current frame, smoothed in place */
    uint8_t *ty, *tu, *tv;   /* scratch for smoothing */
    uint8_t *ry, *ru, *rv;   /* ry: the previous picture's smoothed brightness, for the motion search (0.34); ru: ry matched to the present
                                picture's light, then scratch; rv unused since 0.7 */
    int motion, haveRy;      /* motion compensation on; ry holds a picture */
    int gdx, gdy, mFresh, mBlocks; /* the last picture's shift, blocks decided afresh, blocks (flat_motion) */
    int cumX, cumY;          /* the shifts added up (flat_motion_total) */
    short *mv;               /* per block: dx, dy (previous = present + d), and 1 if it matched well; NULL until first used */
    uint8_t *raw, *out, *tmp;/* labels: before cleanup, after cleanup, scratch */
    uint8_t *disp, *sent;    /* labels after the repeating-movement filter; labels of the last picture that was sent */
    uint8_t *praw, *run, *act; /* repeating-movement filter: previous label, frames it has lasted, recent restlessness */
    uint8_t *cnt;            /* per pixel, how often each colour was seen lately: w*h*k counters */
    unsigned frameNo;
    int ignoring;
    uint8_t *focus;          /* 1 where the pixel lies inside a focus box (a face) */
    int box[4 * FLAT_MAX_FOCUS], boxes, coarse;
    uint8_t merge[3][FLAT_MAX_COLORS];
    double hx, hy, wx, wy, bw, bh; /* the face's centre and size, smoothed, and the window's middle, in camera-frame pixels; hx < 0 before the first face */
    int zoom;                /* hundredths */
    int boxw;                /* flat_set_hold's box1000 */
    int tracking, trackAge;  /* an image-based anchor is in use; calls to flat_set_hold since the last flat_track */
    double ax, ay;           /* the anchor: where the face is, from the image, in camera-frame pixels */
    uint8_t ref[TRK_W * TRK_H]; int refX, refY, haveRef; /* the face rectangle's brightness in the previous frame, half size, and its top left */
    int winL, winT, winW, winH; /* the last window, thousandths of the upright picture */
    int sep[FLAT_MAX_COLORS][FLAT_MAX_COLORS];
    int round;
    uint8_t py[FLAT_MAX_COLORS], pu[FLAT_MAX_COLORS], pv[FLAT_MAX_COLORS]; /* colours shown */
    uint8_t qy[FLAT_MAX_COLORS], qu[FLAT_MAX_COLORS], qv[FLAT_MAX_COLORS]; /* colours as fitted to the present picture: they decide the borders */
    double ty_[FLAT_MAX_COLORS], tu_[FLAT_MAX_COLORS], tv_[FLAT_MAX_COLORS]; /* the fit, unrounded */
    uint8_t *ring;           /* camera frames gathered for the next picture: FLAT_GATHER slots of y, u, v; NULL until first used */
    int gathered, slot;      /* slots filled, and where the next frame goes */
    int gFrames, gBase, gThr, gAvg; /* what the last merge did, for flat_gather_info */
    int trackFull;           /* 2: brand-new palette every picture, matched to the previous colours; 1: refit from the previous palette; 0: glide */
    int track;               /* 0: palette locked. Else: refit every picture; a shown colour follows once the fit is this far from it */
    double baseErr;
    int lut[256];
};

/* Chroma counts double: in YUV a clear change of hue is a small number. */
static inline int dist2(int dy, int du, int dv) { return dy * dy + 2 * (du * du + dv * dv); }
static inline int clamp8(int v) { return v < 0 ? 0 : v > 255 ? 255 : v; }

Flat *flat_create(int w, int h, int colors) {
    if (w < 2 || h < 2 || (w & 1) || (h & 1)) return NULL;
    Flat *f = calloc(1, sizeof(Flat));
    if (!f) return NULL;
    f->hx = f->hy = -1; f->zoom = 100; f->motion = 1;
    f->w = w; f->h = h; f->k = colors < 2 ? 2 : colors > FLAT_MAX_COLORS ? FLAT_MAX_COLORS : colors;
    size_t n = (size_t)w * h;
    uint8_t *block = calloc(18, n);
    f->cnt = calloc(n, (size_t)f->k);
    if (!block || !f->cnt) { free(block); free(f->cnt); free(f); return NULL; }
    uint8_t **p[] = {&f->y, &f->u, &f->v, &f->ty, &f->tu, &f->tv, &f->ry, &f->ru, &f->rv, &f->raw, &f->out, &f->tmp, &f->disp, &f->sent, &f->praw, &f->run, &f->act, &f->focus};
    for (int i = 0; i < 18; i++) *p[i] = block + i * n;
    for (int d = 0; d < 256; d++) f->lut[d] = (int)(256 * exp(-(double)d * d / (2 * 14.0 * 14.0)));
    return f;
}

void flat_destroy(Flat *f) { if (f) { free(f->y); free(f->cnt); free(f->ring); free(f->mv); free(f); } }
void flat_reset(Flat *f) { f->have = 0; f->haveRy = 0; }
void flat_set_motion(Flat *f, int on) { f->motion = on ? 1 : 0; if (!on) f->haveRy = 0; }
void flat_motion(const Flat *f, int *dx, int *dy, int *fresh, int *blocks) { *dx = f->gdx; *dy = f->gdy; *fresh = f->mFresh; *blocks = f->mBlocks; }
void flat_motion_total(const Flat *f, int *x, int *y) { *x = f->cumX; *y = f->cumY; }
void flat_set_track(Flat *f, int threshold, int full) { f->track = threshold < 0 ? 0 : threshold; f->trackFull = full < 0 ? 0 : full > 2 ? 2 : full; }
void flat_set_round(Flat *f, int passes) { f->round = passes < 0 ? 0 : passes > 2 ? 2 : passes; }

void flat_set_focus(Flat *f, const int *rects, int count, int coarse) {
    f->boxes = count < 0 ? 0 : count > FLAT_MAX_FOCUS ? FLAT_MAX_FOCUS : count;
    if (f->boxes) memcpy(f->box, rects, sizeof(int) * 4 * f->boxes);
    f->coarse = coarse < 0 ? 0 : coarse > 3 ? 3 : coarse;
}

/* The focus box that moves with the window (see flat_set_hold). */
static void holdBox(Flat *f) {
    if (f->boxw < 0 || f->hx < 0) return;
    double gx = f->bw * (0.5 + f->boxw / 1000.0), gy = f->bh * (0.5 + f->boxw / 1000.0);
    f->box[0] = (int)(f->wx - gx); f->box[1] = (int)(f->wy - gy); f->box[2] = (int)(f->wx + gx + 0.5); f->box[3] = (int)(f->wy + gy + 0.5);
    f->boxes = 1;
}

void flat_set_hold(Flat *f, int cx, int cy, int fw, int fh, int zoom100, int alpha1000, int deadzone, int box1000) {
    f->zoom = zoom100 < 100 ? 100 : zoom100 > 300 ? 300 : zoom100;
    f->boxw = box1000;
    if (cx < 0) { f->trackAge++; holdBox(f); return; } /* no face this time: the window and the box stay where they were */
    double a = alpha1000 < 1 ? 0.001 : alpha1000 > 1000 ? 1 : alpha1000 / 1000.0;
    if (f->hx < 0) { f->hx = f->wx = f->ax = cx; f->hy = f->wy = f->ay = cy; f->bw = fw; f->bh = fh; }
    else { f->hx += a * (cx - f->hx); f->hy += a * (cy - f->hy); f->bw += a / 4 * (fw - f->bw); f->bh += a / 4 * (fh - f->bh); }
    if (f->trackAge++ > 3) f->tracking = 0; /* flat_track is not being called: follow the detector */
    if (!f->tracking) {
        double dx = f->hx - f->wx, dy = f->hy - f->wy;
        if (deadzone <= 0 || dx * dx + dy * dy > (double)deadzone * deadzone) { f->wx = f->hx; f->wy = f->hy; }
        f->ax = f->wx; f->ay = f->wy;
    }
    holdBox(f);
}

/* Half-size copy of a region of the brightness plane: out[j * w + i] = the mean of the 2 x 2 camera pixels at (x0 + 2i, y0 + 2j). */
static void halve(const uint8_t *y, int stride, int x0, int y0, int w, int h, uint8_t *out) {
    for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) {
        const uint8_t *p = y + (size_t)(y0 + 2 * j) * stride + x0 + 2 * i;
        out[j * w + i] = (uint8_t)((p[0] + p[1] + p[stride] + p[stride + 1] + 2) >> 2);
    }
}

void flat_track(Flat *f, const uint8_t *y, int yStride, int sw, int sh) {
    f->trackAge = 0;
    if (f->hx < 0 || f->zoom <= 100) return;
    /* the patch around the anchor, moved inside the frame, with room for the search */
    const int mw = TRK_W + 2 * TRK_R, mh = TRK_H + 2 * TRK_R;
    int px = ((int)(f->ax + 0.5) - TRK_W - 2 * TRK_R) & ~1, py = ((int)(f->ay + 0.5) - TRK_H - 2 * TRK_R) & ~1; /* top left of the patch plus its margin, even */
    if (px < 0) px = 0;
    if (py < 0) py = 0;
    if (px + 2 * mw > sw) px = (sw - 2 * mw) & ~1;
    if (py + 2 * mh > sh) py = (sh - 2 * mh) & ~1;
    if (px < 0 || py < 0) return;
    uint8_t cur[(TRK_W + 2 * TRK_R) * (TRK_H + 2 * TRK_R)];
    halve(y, yStride, px, py, mw, mh, cur);
    f->tracking = 1;
    if (f->haveRef) {
        /* where the reference patch (taken in the previous frame at refX, refY) best matches in this frame: SAD over +-TRK_R */
        int ox = (f->refX - px) / 2 + 0, oy = (f->refY - py) / 2 + 0; /* the reference's top left inside `cur`, at half size */
        int best = 1 << 30, bdx = 0, bdy = 0; int sad[2 * TRK_R + 1][2 * TRK_R + 1];
        for (int dy = -TRK_R; dy <= TRK_R; dy++) for (int dx = -TRK_R; dx <= TRK_R; dx++) {
            int sx0 = ox + dx, sy0 = oy + dy, s = 0;
            if (sx0 < 0 || sy0 < 0 || sx0 + TRK_W > mw || sy0 + TRK_H > mh) { s = 1 << 29; }
            else for (int j = 0; j < TRK_H; j++) { const uint8_t *a = f->ref + j * TRK_W, *b = cur + (sy0 + j) * mw + sx0; for (int i = 0; i < TRK_W; i++) s += abs(a[i] - b[i]); }
            sad[dy + TRK_R][dx + TRK_R] = s;
            if (s < best) { best = s; bdx = dx; bdy = dy; }
        }
        if (best < (1 << 29)) {
            /* a parabola through the best match and its two neighbours gives the movement to a fraction of a step */
            double sx = 0, sy = 0;
            if (bdx > -TRK_R && bdx < TRK_R) {
                double l = sad[bdy + TRK_R][bdx + TRK_R - 1], c = best, r = sad[bdy + TRK_R][bdx + TRK_R + 1], d = l - 2 * c + r;
                if (d > 0 && l < (1 << 29) && r < (1 << 29)) sx = 0.5 * (l - r) / d;
            }
            if (bdy > -TRK_R && bdy < TRK_R) {
                double l = sad[bdy + TRK_R - 1][bdx + TRK_R], c = best, r = sad[bdy + TRK_R + 1][bdx + TRK_R], d = l - 2 * c + r;
                if (d > 0 && l < (1 << 29) && r < (1 << 29)) sy = 0.5 * (l - r) / d;
            }
            f->ax += 2 * (bdx + sx); f->ay += 2 * (bdy + sy);
        }
    }
    /* The detector's smoothed position pulls the anchor back a little at every frame (errors cannot add up), and a face that
       appears far from the anchor starts it afresh. */
    double ex = f->hx - f->ax, ey = f->hy - f->ay;
    if (ex * ex + ey * ey > 80.0 * 80.0) { f->ax = f->hx; f->ay = f->hy; f->haveRef = 0; }
    else { f->ax += 0.02 * ex; f->ay += 0.02 * ey; }
    f->wx = f->ax; f->wy = f->ay;
    holdBox(f);
    /* the reference for the next frame: the patch around the new anchor */
    int rx = ((int)(f->ax + 0.5) - TRK_W) & ~1, ry = ((int)(f->ay + 0.5) - TRK_H) & ~1;
    if (rx >= px && ry >= py && rx + 2 * TRK_W <= px + 2 * mw && ry + 2 * TRK_H <= py + 2 * mh) {
        for (int j = 0; j < TRK_H; j++) memcpy(f->ref + j * TRK_W, cur + ((ry - py) / 2 + j) * mw + (rx - px) / 2, TRK_W);
        f->refX = rx; f->refY = ry; f->haveRef = 1;
    } else f->haveRef = 0;
}

void flat_window(const Flat *f, int *left, int *top, int *width, int *height) { *left = f->winL; *top = f->winT; *width = f->winW; *height = f->winH; }

static inline uint8_t inFocus(const Flat *f, int sx, int sy) {
    for (int b = 0; b < f->boxes; b++) { const int *r = f->box + 4 * b; if (sx >= r[0] && sx < r[2] && sy >= r[1] && sy < r[3]) return 1; }
    return 0;
}
const uint8_t *flat_labels(const Flat *f) { return f->out; }
int flat_colors(const Flat *f) { return f->k; }

void flat_load_rgb(Flat *f, const uint8_t *rgb) {
    int n = f->w * f->h;
    for (int i = 0; i < n; i++) {
        int r = rgb[3 * i], g = rgb[3 * i + 1], b = rgb[3 * i + 2];
        f->y[i] = clamp8((77 * r + 150 * g + 29 * b + 128) >> 8);
        f->u[i] = clamp8(((-43 * r - 85 * g + 128 * b + 128) >> 8) + 128);
        f->v[i] = clamp8(((128 * r - 107 * g - 21 * b + 128) >> 8) + 128);
        f->focus[i] = inFocus(f, i % f->w, i / f->w);
    }
}

static int sampleStep(const Flat *f);

/* Rotates, crops and averages a camera frame down into three planes of the output size; focus (may be NULL) gets the box mask. */
static void loadYuv(Flat *f, uint8_t *dy, uint8_t *du, uint8_t *dv, uint8_t *focus, const uint8_t *y, int yStride,
                    const uint8_t *u, const uint8_t *v, int uvStride, int uvPixStride, int sw, int sh, int rot, int mirror) {
    int w = f->w, h = f->h;
    int rw = (rot == 90 || rot == 270) ? sh : sw, rh = (rot == 90 || rot == 270) ? sw : sh;
    /* Crop of the upright picture with the output's shape: the middle, or when the face is held still a smaller window that
       follows the face (flat_set_hold) and never leaves the frame. */
    int cw = rw, ch = (int)((long long)rw * h / w);
    if (ch > rh) { ch = rh; cw = (int)((long long)rh * w / h); }
    cw = (int)((long long)cw * 100 / f->zoom); ch = (int)((long long)ch * 100 / f->zoom);
    if (cw < w) cw = w; /* never magnify the camera's own pixels: fewer than one per output pixel */
    if (ch < h) ch = h;
    int x0 = (rw - cw) / 2, y0 = (rh - ch) / 2;
    if (f->zoom > 100 && f->hx >= 0) {
        /* the face centre, from camera-frame pixels to the upright picture's (the inverse of the rotation and mirror below) */
        double sx = f->wx, sy = f->wy, ux, uy;
        switch (rot) {
            case 90: ux = sh - 1 - sy; uy = sx; break;
            case 180: ux = sw - 1 - sx; uy = sh - 1 - sy; break;
            case 270: ux = sy; uy = sw - 1 - sx; break;
            default: ux = sx; uy = sy;
        }
        if (mirror) ux = rw - 1 - ux;
        x0 = (int)(ux - cw / 2.0 + 0.5); y0 = (int)(uy - ch / 2.0 + 0.5);
        x0 = x0 < 0 ? 0 : x0 > rw - cw ? rw - cw : x0; y0 = y0 < 0 ? 0 : y0 > rh - ch ? rh - ch : y0;
    }
    f->winL = (int)((long long)x0 * 1000 / rw); f->winT = (int)((long long)y0 * 1000 / rh);
    f->winW = (int)((long long)cw * 1000 / rw); f->winH = (int)((long long)ch * 1000 / rh);
    int taps = cw / w; if (taps < 1) taps = 1; if (taps > 4) taps = 4;
    for (int oy = 0; oy < h; oy++) for (int ox = 0; ox < w; ox++) {
        int sy_ = 0, su = 0, sv = 0, fx = 0, fy = 0;
        for (int j = 0; j < taps; j++) for (int i = 0; i < taps; i++) {
            int x = x0 + (int)(((long long)(ox * taps + i) * cw) / (w * taps));
            int yy = y0 + (int)(((long long)(oy * taps + j) * ch) / (h * taps));
            if (mirror) x = rw - 1 - x;
            int sx, sy;
            switch (rot) {
                case 90: sx = yy; sy = sh - 1 - x; break;
                case 180: sx = sw - 1 - x; sy = sh - 1 - yy; break;
                case 270: sx = sw - 1 - yy; sy = x; break;
                default: sx = x; sy = yy;
            }
            sx = sx < 0 ? 0 : sx >= sw ? sw - 1 : sx;
            sy = sy < 0 ? 0 : sy >= sh ? sh - 1 : sy;
            sy_ += y[sy * yStride + sx];
            if (i == taps / 2 && j == taps / 2) { fx = sx; fy = sy; }
            int c = (sy / 2) * uvStride + (sx / 2) * uvPixStride;
            su += u[c]; sv += v[c];
        }
        int n = taps * taps, o = oy * w + ox;
        dy[o] = (uint8_t)((sy_ + n / 2) / n); du[o] = (uint8_t)((su + n / 2) / n); dv[o] = (uint8_t)((sv + n / 2) / n);
        if (focus) focus[o] = inFocus(f, fx, fy); /* boxes are in source pixels, so rotation and cropping need no extra maths */
    }
}

void flat_load_yuv420(Flat *f, const uint8_t *y, int yStride, const uint8_t *u, const uint8_t *v,
                      int uvStride, int uvPixStride, int sw, int sh, int rot, int mirror) {
    loadYuv(f, f->y, f->u, f->v, f->focus, y, yStride, u, v, uvStride, uvPixStride, sw, sh, rot, mirror);
}

/* How sharp a brightness plane is: the sum of squared differences between neighbours, counting only differences above `floor`.
   Blur (a shaken hand, a moving subject, focus hunting) lowers it. The floor is the camera's noise limit, so noise, which is the
   same in every frame of a scene, adds next to nothing and cannot hide the difference between a sharp and a blurred frame. */
static double sharpness(const Flat *f, const uint8_t *y, int floor) {
    int w = f->w, h = f->h; double sum = 0;
    for (int yy = 0; yy < h - 1; yy++) {
        const uint8_t *p = y + yy * w; long row = 0;
        for (int x = 0; x < w - 1; x++) {
            int a = abs(p[x + 1] - p[x]), b = abs(p[x + w] - p[x]);
            if (a > floor) row += a * a;
            if (b > floor) row += b * b;
        }
        sum += row;
    }
    return sum;
}

void flat_gather(Flat *f, const uint8_t *y, int yStride, const uint8_t *u, const uint8_t *v,
                 int uvStride, int uvPixStride, int sw, int sh, int rot, int mirror) {
    size_t n = (size_t)f->w * f->h;
    if (!f->ring) { f->ring = malloc(FLAT_GATHER * 3 * n); if (!f->ring) return; }
    uint8_t *d = f->ring + (size_t)f->slot * 3 * n;
    loadYuv(f, d, d + n, d + 2 * n, NULL, y, yStride, u, v, uvStride, uvPixStride, sw, sh, rot, mirror);
    f->slot = (f->slot + 1) % FLAT_GATHER;
    if (f->gathered < FLAT_GATHER) f->gathered++;
}

void flat_gather_clear(Flat *f) { f->gathered = 0; f->slot = 0; }
void flat_gather_info(const Flat *f, int *frames, int *base, int *threshold, int *averaged) {
    *frames = f->gFrames; *base = f->gBase; *threshold = f->gThr; *averaged = f->gAvg;
}

/* Joins the gathered frames into the loaded one (see flat.h).
   1. The camera's noise is measured as the middle value of the brightness differences between the frames: more than half of a
      picture is normally still, so the middle difference is noise, not movement. Three times that is the limit below which two
      frames "agree". It is kept between 6 and 24, so a wrong estimate can neither switch the averaging off nor blend things
      that really differ.
   2. The picture starts from the loaded frame, the newest, unless a gathered one is sharper by more than a quarter: a small
      gain is not worth showing an older moment (and a sharp edge that moves by half a pixel changes the figure by itself).
      Then the newest frame within a tenth of the sharpest is taken, so the picture is as little behind as it can be.
   3. Each pixel becomes the average of the frames that agree with the chosen one at that pixel. Where something moved they do
      not agree, and only the chosen frame counts, so nothing is smeared: no pixel can end up further than the limit from the
      chosen frame. (Tried and dropped: also leaving out the neighbours of every pixel where a frame disagrees. It kept a moving
      outline a quarter of a pixel nearer its true place under very strong noise, and gave up nearly all of the gain there.) */
static void mergeGathered(Flat *f) {
    int n = f->w * f->h, G = f->gathered, order[FLAT_GATHER];
    f->gFrames = G; f->gBase = 0; f->gThr = 0; f->gAvg = 0;
    if (!G || !f->ring) return;
    for (int i = 0; i < G; i++) order[i] = (f->slot - G + i + 2 * FLAT_GATHER) % FLAT_GATHER; /* oldest first */
    int hist[256] = {0}, cnt = 0, s = sampleStep(f);
    for (int i = 0; i < G; i++) {
        const uint8_t *g = f->ring + (size_t)order[i] * 3 * n;
        for (int yy = s / 2; yy < f->h; yy += s) for (int x = s / 2; x < f->w; x += s) { int o = yy * f->w + x; hist[abs(g[o] - f->y[o])]++; cnt++; }
    }
    int med = 0, acc = 0;
    while (med < 255 && (acc + hist[med]) * 2 < cnt) acc += hist[med++];
    /* the middle value inside its whole-number step: a difference shown as k was between k - 0.5 and k + 0.5 */
    double frac = hist[med] ? (cnt / 2.0 - acc) / hist[med] : 0.5, mid = med ? med - 0.5 + frac : 0.5 * frac;
    int T = (int)(3 * 1.4826 * mid + 0.5);
    T = T < 6 ? 6 : T > 24 ? 24 : T;
    f->gThr = T;
    double sh[FLAT_GATHER], top = 0; int base = -1;
    for (int i = 0; i < G; i++) { sh[i] = sharpness(f, f->ring + (size_t)order[i] * 3 * n, T); if (sh[i] > top) top = sh[i]; }
    if (top > 1.25 * sharpness(f, f->y, T)) for (int i = G - 1; i >= 0; i--) if (sh[i] >= 0.9 * top) { base = i; break; } /* the newest of the sharp ones */
    if (base >= 0) { /* the sharper frame becomes the picture; the loaded one takes its place among the others */
        uint8_t *g = f->ring + (size_t)order[base] * 3 * n, *p[3] = {f->y, f->u, f->v};
        for (int c = 0; c < 3; c++) { memcpy(f->ty, p[c], n); memcpy(p[c], g + (size_t)c * n, n); memcpy(g + (size_t)c * n, f->ty, n); }
        f->gBase = base + 1;
    }
    long averaged = 0;
    for (int o = 0; o < n; o++) {
        int by = f->y[o], bu = f->u[o], bv = f->v[o], sy = by, su = bu, sv = bv, k = 1;
        for (int i = 0; i < G; i++) {
            const uint8_t *g = f->ring + (size_t)order[i] * 3 * n;
            int gy = g[o], gu = g[n + o], gv = g[2 * n + o];
            if (abs(gy - by) <= T && abs(gu - bu) <= T && abs(gv - bv) <= T) { sy += gy; su += gu; sv += gv; k++; }
        }
        if (k > 1) { f->y[o] = (uint8_t)((sy + k / 2) / k); f->u[o] = (uint8_t)((su + k / 2) / k); f->v[o] = (uint8_t)((sv + k / 2) / k); averaged++; }
    }
    f->gAvg = (int)(averaged * 1000 / n);
    f->gathered = 0; f->slot = 0;
}

/* One bilateral pass, 5x5: neighbours count only if their colour is close, so edges stay sharp. */
static void bilateral(Flat *f) {
    int w = f->w, h = f->h;
    for (int yy = 0; yy < h; yy++) for (int x = 0; x < w; x++) {
        int o = yy * w + x, cy = f->y[o], cu = f->u[o], cv = f->v[o];
        int sw_ = 0, sy = 0, su = 0, sv = 0;
        for (int j = -2; j <= 2; j++) {
            int y2 = yy + j; if (y2 < 0 || y2 >= h) continue;
            for (int i = -2; i <= 2; i++) {
                int x2 = x + i; if (x2 < 0 || x2 >= w) continue;
                int p = y2 * w + x2, ny = f->y[p], nu = f->u[p], nv = f->v[p];
                int d = abs(ny - cy) + abs(nu - cu) + abs(nv - cv); if (d > 255) d = 255;
                int wt = f->lut[d];
                sw_ += wt; sy += wt * ny; su += wt * nu; sv += wt * nv;
            }
        }
        f->ty[o] = (uint8_t)((sy + sw_ / 2) / sw_); f->tu[o] = (uint8_t)((su + sw_ / 2) / sw_); f->tv[o] = (uint8_t)((sv + sw_ / 2) / sw_);
    }
    size_t n = (size_t)w * h;
    memcpy(f->y, f->ty, n); memcpy(f->u, f->tu, n); memcpy(f->v, f->tv, n);
}

static inline int nearest(const Flat *f, int y, int u, int v, int *dOut) {
    int best = 0, bd = 1 << 30;
    for (int c = 0; c < f->k; c++) {
        int d = dist2(y - f->qy[c], u - f->qu[c], v - f->qv[c]);
        if (d < bd) { bd = d; best = c; }
    }
    if (dOut) *dOut = bd;
    return best;
}

static int sampleStep(const Flat *f) { int s = (int)sqrt((double)f->w * f->h / 5000.0); return s < 1 ? 1 : s; }

/* Mean distance from the picture to the palette, on a subsample. */
static double paletteError(const Flat *f) {
    int s = sampleStep(f), n = 0; double sum = 0;
    for (int yy = s / 2; yy < f->h; yy += s) for (int x = s / 2; x < f->w; x += s) {
        int o = yy * f->w + x, d; nearest(f, f->y[o], f->u[o], f->v[o], &d); sum += sqrt((double)d); n++;
    }
    return n ? sum / n : 0;
}

static void buildMerge(Flat *f);

/* k-means on a subsample. seeded=1 starts from the current palette, so colour indexes keep their meaning. */
static void buildPalette(Flat *f, int seeded) {
    int s = sampleStep(f), w = f->w, h = f->h, k = f->k, n = 0;
    int cap = (w / s + 1) * (h / s + 1);
    uint8_t *sm = malloc((size_t)cap * 3); int *dmin = malloc(sizeof(int) * cap);
    if (!sm || !dmin) { free(sm); free(dmin); return; }
    for (int yy = s / 2; yy < h; yy += s) for (int x = s / 2; x < w; x += s) {
        int o = yy * w + x; sm[3 * n] = f->y[o]; sm[3 * n + 1] = f->u[o]; sm[3 * n + 2] = f->v[o]; n++;
    }
    double cy[FLAT_MAX_COLORS], cu[FLAT_MAX_COLORS], cv[FLAT_MAX_COLORS];
    if (seeded) for (int c = 0; c < k; c++) { cy[c] = f->ty_[c]; cu[c] = f->tu_[c]; cv[c] = f->tv_[c]; }
    else {
        /* Farthest-point start: fixed, so the same picture always gives the same palette. */
        cy[0] = sm[3 * (n / 2)]; cu[0] = sm[3 * (n / 2) + 1]; cv[0] = sm[3 * (n / 2) + 2];
        for (int i = 0; i < n; i++) dmin[i] = 1 << 30;
        for (int c = 1; c < k; c++) {
            int far = 0, fd = -1;
            for (int i = 0; i < n; i++) {
                int d = dist2(sm[3 * i] - (int)cy[c - 1], sm[3 * i + 1] - (int)cu[c - 1], sm[3 * i + 2] - (int)cv[c - 1]);
                if (d < dmin[i]) dmin[i] = d;
                if (dmin[i] > fd) { fd = dmin[i]; far = i; }
            }
            cy[c] = sm[3 * far]; cu[c] = sm[3 * far + 1]; cv[c] = sm[3 * far + 2];
        }
    }
    for (int it = 0; it < (seeded ? 8 : 16); it++) {
        double ay[FLAT_MAX_COLORS] = {0}, au[FLAT_MAX_COLORS] = {0}, av[FLAT_MAX_COLORS] = {0}; int cnt[FLAT_MAX_COLORS] = {0};
        int far = 0; double fd = -1;
        for (int i = 0; i < n; i++) {
            int best = 0; double bd = 1e30;
            for (int c = 0; c < k; c++) {
                double dy = sm[3 * i] - cy[c], du = sm[3 * i + 1] - cu[c], dv = sm[3 * i + 2] - cv[c];
                double d = dy * dy + 2 * (du * du + dv * dv);
                if (d < bd) { bd = d; best = c; }
            }
            ay[best] += sm[3 * i]; au[best] += sm[3 * i + 1]; av[best] += sm[3 * i + 2]; cnt[best]++;
            if (bd > fd) { fd = bd; far = i; }
        }
        for (int c = 0; c < k; c++) {
            if (cnt[c]) { cy[c] = ay[c] / cnt[c]; cu[c] = au[c] / cnt[c]; cv[c] = av[c] / cnt[c]; }
            else { cy[c] = sm[3 * far]; cu[c] = sm[3 * far + 1]; cv[c] = sm[3 * far + 2]; } /* unused colour moves to the worst-served pixel */
        }
    }
    if (!seeded) { /* order by brightness: a stable, meaningful index order */
        for (int a = 1; a < k; a++) for (int b = a; b > 0 && cy[b] < cy[b - 1]; b--) {
            double t;
            t = cy[b]; cy[b] = cy[b - 1]; cy[b - 1] = t; t = cu[b]; cu[b] = cu[b - 1]; cu[b - 1] = t; t = cv[b]; cv[b] = cv[b - 1]; cv[b - 1] = t;
        }
    }
    for (int c = 0; c < k; c++) { f->py[c] = clamp8((int)(cy[c] + 0.5)); f->pu[c] = clamp8((int)(cu[c] + 0.5)); f->pv[c] = clamp8((int)(cv[c] + 0.5)); }
    for (int c = 0; c < k; c++) { f->ty_[c] = cy[c]; f->tu_[c] = cu[c]; f->tv_[c] = cv[c]; f->qy[c] = f->py[c]; f->qu[c] = f->pu[c]; f->qv[c] = f->pv[c]; }
    free(sm); free(dmin);
    buildMerge(f);
}

/* A pixel whose label is rare among its 8 neighbours takes the most common one. */
static void majority(Flat *f, const uint8_t *src, uint8_t *dst) {
    int w = f->w, h = f->h;
    for (int yy = 0; yy < h; yy++) for (int x = 0; x < w; x++) {
        uint8_t cnt[FLAT_MAX_COLORS] = {0}; int o = yy * w + x, self = src[o], best = self, bc = 0;
        for (int j = -1; j <= 1; j++) {
            int y2 = yy + j; if (y2 < 0 || y2 >= h) continue;
            for (int i = -1; i <= 1; i++) {
                int x2 = x + i; if (x2 < 0 || x2 >= w) continue;
                int l = src[y2 * w + x2]; if (++cnt[l] > bc) { bc = cnt[l]; best = l; }
            }
        }
        dst[o] = cnt[self] <= 2 ? (uint8_t)best : (uint8_t)self;
    }
}

/* Fills merge[level]: each colour's stand-in when only a half (level 0), a quarter (level 1) or one (level 2) of the colours may be
   used. The two closest colours are merged, again and again, until few enough are left. */
static void buildMerge(Flat *f) {
    int k = f->k, rep[FLAT_MAX_COLORS], left = k;
    for (int c = 0; c < k; c++) rep[c] = c;
    for (int level = 0; level < 3; level++) {
        int target = level == 2 ? 1 : k >> (level + 1); if (target < 2 && level < 2) target = 2;
        while (left > target) {
            int ba = 0, bb = 1, bd = 1 << 30;
            for (int a = 0; a < k; a++) if (rep[a] == a) for (int b = a + 1; b < k; b++) if (rep[b] == b) {
                int d = dist2(f->py[a] - f->py[b], f->pu[a] - f->pu[b], f->pv[a] - f->pv[b]);
                if (d < bd) { bd = d; ba = a; bb = b; }
            }
            for (int c = 0; c < k; c++) if (rep[c] == bb) rep[c] = ba;
            left--;
        }
        /* One colour: the middle of the palette by brightness (the palette is sorted by it when built), which is the grey of a wall, not
           the darkest colour a chain of merges would leave. Where it matches the wall inside the focus box, the box's edge disappears. */
        if (level == 2) for (int c = 0; c < k; c++) rep[c] = k / 2;
        for (int c = 0; c < k; c++) f->merge[level][c] = (uint8_t)rep[c];
    }
}

/* Outside the focus boxes only half or a quarter of the colours are used, and small regions are cleaned away once
   more: fewer edges there, so the bits go to the boxes. (Drawing the rest in blocks was tried and made the stream
   bigger: staircase edges cost more than smooth ones.) */
static void coarsen(Flat *f) {
    int n = f->w * f->h; const uint8_t *m = f->merge[f->coarse - 1];
    for (int i = 0; i < n; i++) f->tmp[i] = f->focus[i] ? f->out[i] : m[f->out[i]];
    majority(f, f->tmp, f->ty);
    for (int i = 0; i < n; i++) f->out[i] = f->focus[i] ? f->out[i] : f->ty[i];
}

/* Refits the colours to the present picture: a few k-means steps from where they were. The borders between colours
   then always fall where a brand-new palette would put them (between the picture's real colour groups, where edges
   are steep and therefore smooth), instead of drifting into flat areas where noise makes them ragged.
   The colours that are shown stay as they were until the fit has moved more than `track` away, so a region does not
   change its colour value, and cost bits, for every small shift. Returns 1 if any deciding colour moved. */
static int trackPalette(Flat *f) {
    int s = sampleStep(f), w = f->w, h = f->h, k = f->k, moved = 0, shown = 0;
    double cy[FLAT_MAX_COLORS], cu[FLAT_MAX_COLORS], cv[FLAT_MAX_COLORS];
    for (int c = 0; c < k; c++) { cy[c] = f->ty_[c]; cu[c] = f->tu_[c]; cv[c] = f->tv_[c]; }
    for (int it = 0; it < (f->trackFull ? 10 : 3); it++) { /* full: run until the fit has settled, as a new palette does */
        double ay[FLAT_MAX_COLORS] = {0}, au[FLAT_MAX_COLORS] = {0}, av[FLAT_MAX_COLORS] = {0}; int cnt[FLAT_MAX_COLORS] = {0};
        for (int yy = s / 2; yy < h; yy += s) for (int x = s / 2; x < w; x += s) {
            int o = yy * w + x, best = 0; double bd = 1e30;
            for (int c = 0; c < k; c++) {
                double dy = f->y[o] - cy[c], du = f->u[o] - cu[c], dv = f->v[o] - cv[c], d = dy * dy + 2 * (du * du + dv * dv);
                if (d < bd) { bd = d; best = c; }
            }
            ay[best] += f->y[o]; au[best] += f->u[o]; av[best] += f->v[o]; cnt[best]++;
        }
        for (int c = 0; c < k; c++) if (cnt[c]) { cy[c] = ay[c] / cnt[c]; cu[c] = au[c] / cnt[c]; cv[c] = av[c] / cnt[c]; } /* a colour nobody uses now waits where it is */
    }
    for (int c = 0; c < k; c++) {
        /* half-way steps: the fit glides instead of jumping with each picture's noise */
        double g = f->trackFull ? 1.0 : 0.5;
        f->ty_[c] += g * (cy[c] - f->ty_[c]); f->tu_[c] += g * (cu[c] - f->tu_[c]); f->tv_[c] += g * (cv[c] - f->tv_[c]);
        int y = clamp8((int)(f->ty_[c] + 0.5)), u = clamp8((int)(f->tu_[c] + 0.5)), v = clamp8((int)(f->tv_[c] + 0.5));
        if (y != f->qy[c] || u != f->qu[c] || v != f->qv[c]) { f->qy[c] = (uint8_t)y; f->qu[c] = (uint8_t)u; f->qv[c] = (uint8_t)v; moved = 1; }
        if (abs(y - f->py[c]) + abs(u - f->pu[c]) + abs(v - f->pv[c]) > f->track) { f->py[c] = (uint8_t)y; f->pu[c] = (uint8_t)u; f->pv[c] = (uint8_t)v; shown = 1; }
    }
    if (shown) buildMerge(f);
    return moved;
}

/* A brand-new palette for this picture, then each new colour is attributed to the nearest colour shown in the
   previous picture: if it is within `track` of it, that previous colour is shown in its place. So the borders are
   those of a fresh palette every time, while colour values only change when a colour is really new.
   Each previous colour is given to one new colour at most (closest pairs first), so two new colours never collapse
   into one. Pixels keep their identity through the change: each old colour index is translated to the new colour
   nearest to it, so the hold rule still works. */
static void freshPalette(Flat *f) {
    int k = f->k, n = f->w * f->h;
    uint8_t oq[3][FLAT_MAX_COLORS], op[3][FLAT_MAX_COLORS], map[FLAT_MAX_COLORS];
    for (int c = 0; c < k; c++) { oq[0][c] = f->qy[c]; oq[1][c] = f->qu[c]; oq[2][c] = f->qv[c]; op[0][c] = f->py[c]; op[1][c] = f->pu[c]; op[2][c] = f->pv[c]; }
    buildPalette(f, 0);
    for (int j = 0; j < k; j++) { /* old index -> new index */
        int best = 0, bd = 1 << 30;
        for (int c = 0; c < k; c++) { int d = dist2(oq[0][j] - f->qy[c], oq[1][j] - f->qu[c], oq[2][j] - f->qv[c]); if (d < bd) { bd = d; best = c; } }
        map[j] = (uint8_t)best;
    }
    for (int i = 0; i < n; i++) { f->raw[i] = map[f->raw[i]]; f->disp[i] = map[f->disp[i]]; f->sent[i] = map[f->sent[i]]; }
    int usedOld[FLAT_MAX_COLORS] = {0}, doneNew[FLAT_MAX_COLORS] = {0};
    for (;;) { /* closest remaining pair of (new colour, previous shown colour) within the threshold */
        int bn = -1, bo = -1, bd = f->track + 1;
        for (int c = 0; c < k; c++) if (!doneNew[c]) for (int j = 0; j < k; j++) if (!usedOld[j]) {
            int d = abs(f->qy[c] - op[0][j]) + abs(f->qu[c] - op[1][j]) + abs(f->qv[c] - op[2][j]);
            if (d < bd) { bd = d; bn = c; bo = j; }
        }
        if (bn < 0) break;
        f->py[bn] = op[0][bo]; f->pu[bn] = op[1][bo]; f->pv[bn] = op[2][bo];
        doneNew[bn] = 1; usedOld[bo] = 1;
    }
    buildMerge(f);
}

int flat_changed(const Flat *f) {
    int n = f->w * f->h, c = 0;
    for (int i = 0; i < n; i++) c += f->out[i] != f->sent[i];
    return c;
}

void flat_mark_sent(Flat *f) { memcpy(f->sent, f->out, (size_t)f->w * f->h); }

/* Repeating movement (leaves, water, flicker): a pixel that keeps swapping between the same few colours shows
   only one of them. A colour the pixel has rarely shown is real movement and is shown at once. */
static void repeatFilter(Flat *f, int level, int fresh) {
    static const int ratio[4] = {0, 3, 6, 12}; /* a colour seen at least 1/ratio as often as the shown one counts as usual */
    int n = f->w * f->h, k = f->k, R = ratio[level > 3 ? 3 : level];
    if (fresh) { memset(f->cnt, 0, (size_t)n * k); memset(f->run, 0, n); memset(f->act, 0, n); memcpy(f->disp, f->raw, n); memcpy(f->praw, f->raw, n); }
    int decay = (++f->frameNo & 255) == 0; /* old history fades, so a changed scene is relearned */
    for (int i = 0; i < n; i++) {
        uint8_t *c = f->cnt + (size_t)i * k; int r = f->raw[i], d = f->disp[i];
        if (c[r] == 255 || decay) for (int j = 0; j < k; j++) c[j] >>= 1;
        c[r]++;
        /* run: frames the pixel has held its present colour. act: how restless it has been lately. */
        if (r == f->praw[i]) { if (f->run[i] < 255) f->run[i]++; }
        else { f->run[i] = 1; f->act[i] = (uint8_t)(f->act[i] > 235 ? 255 : f->act[i] + 20); f->praw[i] = (uint8_t)r; }
        if (f->act[i]) f->act[i]--;
        if (r == d) continue;
        int rare = c[d] < 8 || c[r] * R < c[d];           /* little history, or a colour seldom seen here: real movement */
        int dominant = c[r] > 2 * c[d];                    /* clearly the usual colour: the background coming back */
        int settled = f->run[i] >= 2 + f->act[i] / 2;      /* held steadily; a restless pixel must hold much longer */
        if (rare || dominant || settled) f->disp[i] = (uint8_t)r;
    }
}

/* The most common colour in the 5x5 around each pixel: rounds ragged borders, at the price of details thinner than
   about 3 pixels. Measured on a soft-edged moving scene: border length 1.22x of the ideal without it, 1.03x with it.
   (Also tried: deciding pixels near movement afresh, without hold. It did not help.) */
static void mode5(Flat *f, const uint8_t *src, uint8_t *dst) {
    int w = f->w, h = f->h;
    for (int yy = 0; yy < h; yy++) for (int x = 0; x < w; x++) {
        uint8_t cnt[FLAT_MAX_COLORS] = {0}; int self = src[yy * w + x], best = self, bc = 0;
        for (int j = -2; j <= 2; j++) { int y2 = yy + j; if (y2 < 0 || y2 >= h) continue;
            for (int i = -2; i <= 2; i++) { int x2 = x + i; if (x2 < 0 || x2 >= w) continue;
                int l = src[y2 * w + x2]; if (++cnt[l] > bc || (cnt[l] == bc && l == self)) { bc = cnt[l]; best = l; } } }
        dst[yy * w + x] = (uint8_t)best;
    }
}


/* ---- motion compensation (0.34) ------------------------------------------------------------------------------------------------- */

/* Mean absolute difference, in sixteenths of a level, between the present picture's block (x0, y0, bw x bh) and the previous picture at that
   place moved by (dx, dy); -1 if the moved block leaves the picture. */
static int blockSad(const Flat *f, int x0, int y0, int bw, int bh, int dx, int dy) {
    int w = f->w, h = f->h;
    if (x0 + dx < 0 || y0 + dy < 0 || x0 + dx + bw > w || y0 + dy + bh > h) return -1;
    int s = 0;
    for (int yy = 0; yy < bh; yy++) {
        const uint8_t *a = f->y + (size_t)(y0 + yy) * w + x0, *b = f->ru + (size_t)(y0 + yy + dy) * w + x0 + dx;
        for (int x = 0; x < bw; x++) s += abs(a[x] - b[x]);
    }
    return s * 16 / (bw * bh);                                          /* sixteenths of a level */
}

/* The previous picture's brightness brought to the present one's mean and spread, into ru: phones change the exposure while filming (the
   kirland clip starts at mean 196 and settles at 117 within a second), and the motion search must compare shapes, not light. */
static void matchLight(Flat *f) {
    size_t n = (size_t)f->w * f->h; double sa = 0, sb = 0, qa = 0, qb = 0;
    for (size_t i = 0; i < n; i++) { double a = f->y[i], b = f->ry[i]; sa += a; sb += b; qa += a * a; qb += b * b; }
    double ma = sa / n, mb = sb / n, da = sqrt(fmax(qa / n - ma * ma, 1)), db = sqrt(fmax(qb / n - mb * mb, 1)), g = da / db;
    uint8_t lut[256];
    for (int v = 0; v < 256; v++) lut[v] = (uint8_t)clamp8((int)lround(ma + (v - mb) * g));
    for (size_t i = 0; i < n; i++) f->ru[i] = lut[f->ry[i]];
}

/* The whole picture's shift: full search on pictures about 40 pixels wide (box means), up to a third of the width each way, by the mean
   absolute difference over the overlap (at least half the picture); then refined at full size. Zero unless something fits clearly better. */
static void globalShift(Flat *f, int *gx, int *gy) {
    int w = f->w, h = f->h, s = w / 40 < 1 ? 1 : w / 40, cw = w / s, chh = h / s;
    uint8_t *a = f->ty, *b = f->tu;                                   /* scratch: the smoothing buffers are free here */
    for (int yy = 0; yy < chh; yy++) for (int x = 0; x < cw; x++) {
        int sa = 0, sb = 0;
        for (int j = 0; j < s; j++) for (int i = 0; i < s; i++) { size_t o = (size_t)(yy * s + j) * w + x * s + i; sa += f->y[o]; sb += f->ru[o]; }
        a[yy * cw + x] = (uint8_t)(sa / (s * s)); b[yy * cw + x] = (uint8_t)(sb / (s * s));
    }
    int R = cw / 3, best = 1 << 30, bx = 0, by = 0, zero = 1 << 30;
    for (int dy = -R; dy <= R; dy++) for (int dx = -R; dx <= R; dx++) {
        int x0 = dx < 0 ? -dx : 0, x1 = dx > 0 ? cw - dx : cw, y0 = dy < 0 ? -dy : 0, y1 = dy > 0 ? chh - dy : chh;
        if ((x1 - x0) * (y1 - y0) * 2 < cw * chh) continue;
        int sum = 0;
        for (int yy = y0; yy < y1; yy++) { const uint8_t *p = a + yy * cw, *q = b + (yy + dy) * cw + dx; for (int x = x0; x < x1; x++) sum += abs(p[x] - q[x]); }
        int m = sum * 16 / ((x1 - x0) * (y1 - y0));                       /* sixteenths of a level */
        if (dx == 0 && dy == 0) zero = m;
        if (m < best) { best = m; bx = dx; by = dy; }
    }
    if (best > zero - zero / 10 - 8) { bx = 0; by = 0; }                  /* not clearly better than standing still */
    bx *= s; by *= s;
    if (s > 1) {                                                         /* refine at full size, over the middle of the picture */
        int mx = w / 8, my = h / 8, rb = 1 << 30, rx = bx, ry = by;
        for (int dy = by - s; dy <= by + s; dy++) for (int dx = bx - s; dx <= bx + s; dx++) {
            int m = blockSad(f, mx, my, w - 2 * mx, h - 2 * my, dx, dy);
            if (m >= 0 && m < rb) { rb = m; rx = dx; ry = dy; }
        }
        if (rb < (1 << 30)) { bx = rx; by = ry; }
    }
    if (bx || by) {                                                      /* checked again at full size: clearly better than standing still, */
        int mx = w / 8, my = h / 8;                                      /* by a tenth and by a whole level (a plain wall or flickering */
        int z = blockSad(f, mx, my, w - 2 * mx, h - 2 * my, 0, 0), m = blockSad(f, mx, my, w - 2 * mx, h - 2 * my, bx, by);   /* leaves fit */
        if (m < 0 || m > z - z / 10 - 16) { bx = 0; by = 0; }           /* any shift about as well, and chance must not move them) */
    }
    *gx = bx; *gy = by;
}

/* Block size and count for the motion field: about 20 blocks across. */
static int motionBlock(const Flat *f) { int b = f->w / 20; return b < 6 ? 6 : b; }

/* The motion field: for each block the best of the whole picture's shift, standing still, and a search of +-R around that shift. The whole
   picture's shift is preferred: another vector must fit better by two levels, and by half a level more for each pixel it lies from that
   shift. In a smooth area every shift fits about as well: the first version, which preferred standing still, left soft borders behind as the
   camera panned (tools/pan/synth.py); with a weak preference, blocks followed the sway of a held face pixel by pixel and the pictures cost
   up to 45% more bytes in tests/hold_test.py. A block is matched if what it found differs from it by little more than the camera's noise
   (judged from the blocks that match best); an unmatched block keeps the colours and history at its own place, as before 0.34. */
#define PEN0 32  /* sixteenths of a level: what a vector other than the whole picture's shift must win by (tools/pan, tests/hold_test.py) */
#define PEN1 8   /* and per pixel it lies from that shift */
static void motionField(Flat *f) {
    int w = f->w, h = f->h, B = motionBlock(f), nx = (w + B - 1) / B, ny = (h + B - 1) / B, R = B / 2 < 6 ? B / 2 : 6;
    if (!f->mv) f->mv = malloc(sizeof(short) * 3 * (size_t)nx * ny);
    if (!f->mv) return;
    matchLight(f);
    int gx, gy; globalShift(f, &gx, &gy); f->gdx = gx; f->gdy = gy;
    int *sad = malloc(sizeof(int) * 2 * (size_t)nx * ny); if (!sad) return;
    int *gsad = sad + nx * ny;                                          /* each block's difference at the whole picture's shift */
    for (int j = 0; j < ny; j++) for (int i = 0; i < nx; i++) {
        int x0 = i * B, y0 = j * B, bw = x0 + B > w ? w - x0 : B, bh = y0 + B > h ? h - y0 : B;
        int best = 1 << 30, bsad = 1 << 30, bx = 0, by = 0, m;               /* best: the difference plus the penalty, in sixteenths */
        gsad[j * nx + i] = 1 << 30;
        if ((m = blockSad(f, x0, y0, bw, bh, gx, gy)) >= 0) { best = m; bsad = m; bx = gx; by = gy; gsad[j * nx + i] = (m + 8) / 16; }
        if ((gx || gy) && (m = blockSad(f, x0, y0, bw, bh, 0, 0)) >= 0 && m + PEN0 < best) { best = m + PEN0; bsad = m; bx = 0; by = 0; }
        for (int dy = gy - R; dy <= gy + R; dy++) for (int dx = gx - R; dx <= gx + R; dx++) {
            if (dx == gx && dy == gy) continue;
            int pen = PEN0 + PEN1 * (abs(dx - gx) + abs(dy - gy));
            if ((m = blockSad(f, x0, y0, bw, bh, dx, dy)) >= 0 && m + pen < best) { best = m + pen; bsad = m; bx = dx; by = dy; }
        }
        short *v = f->mv + 3 * (j * nx + i); v[0] = (short)bx; v[1] = (short)by; v[2] = 0;
        sad[j * nx + i] = bsad < (1 << 30) ? (bsad + 8) / 16 : 1 << 30;      /* whole levels, for the noise judgement below */
    }
    /* the noise: the tenth-best block's difference; a block is matched within 2 x noise + 4 levels */
    int n = nx * ny, cnt[256] = {0}, tenth = 0, acc = 0;
    for (int i = 0; i < n; i++) cnt[sad[i] > 255 ? 255 : sad[i]]++;
    for (int l = 0; l < 256; l++) { acc += cnt[l]; if (acc * 10 >= n) { tenth = l; break; } }
    int lim = 2 * tenth + 4, fresh = 0;
    for (int i = 0; i < n; i++) if (sad[i] <= lim) f->mv[3 * i + 2] = 1;
    /* A vector of its own only where a neighbouring matched block agrees with it (to a pixel): a real moving thing covers several blocks,
       while flickering leaves now and then fit a shifted copy of themselves by chance, and moving their history made the repeating-movement
       filter learn them again (tests/motion_test.py). A lone vector goes back to the whole picture's shift. */
    for (int j = 0; j < ny; j++) for (int i = 0; i < nx; i++) {
        short *v = f->mv + 3 * (j * nx + i);
        if (!v[2] || (v[0] == gx && v[1] == gy)) continue;
        int agree = 0;
        for (int q = -1; q <= 1 && !agree; q++) for (int p = -1; p <= 1 && !agree; p++) {
            int jj = j + q, ii = i + p; if ((!q && !p) || jj < 0 || ii < 0 || jj >= ny || ii >= nx) continue;
            const short *u = f->mv + 3 * (jj * nx + ii);
            agree = u[2] && abs(u[0] - v[0]) <= 1 && abs(u[1] - v[1]) <= 1;
        }
        if (!agree) { v[0] = (short)gx; v[1] = (short)gy; v[2] = gsad[j * nx + i] <= lim; }
    }
    for (int i = 0; i < n; i++) if (!f->mv[3 * i + 2]) fresh++;
    f->mFresh = fresh; f->mBlocks = n;
    free(sad);
}

/* Carries a per-pixel array (elem bytes a pixel) of the previous picture along the motion field into dst; pixels of unmatched blocks, or whose
   source falls outside the picture, get `none` in every byte. */
static void carry(const Flat *f, const uint8_t *src, uint8_t *dst, int elem, uint8_t none, int keep) {
    int w = f->w, h = f->h, B = motionBlock(f), nx = (w + B - 1) / B;
    for (int yy = 0; yy < h; yy++) for (int x = 0; x < w; x++) {
        const short *v = f->mv + 3 * ((yy / B) * nx + x / B);
        int sx = x + v[0], sy = yy + v[1];
        uint8_t *d = dst + ((size_t)yy * w + x) * elem;
        if (!v[2] && keep) memcpy(d, src + ((size_t)yy * w + x) * elem, (size_t)elem);   /* no match: as before 0.34, the same place */
        else if (!v[2] || sx < 0 || sy < 0 || sx >= w || sy >= h) memset(d, none, (size_t)elem);
        else memcpy(d, src + ((size_t)sy * w + sx) * elem, (size_t)elem);
    }
}

/* The repeating-movement filter's history carried along the motion field; where a block matched nothing it starts again from the present labels. */
static void carryHistory(Flat *f) {
    size_t n = (size_t)f->w * f->h; int k = f->k;
    uint8_t *c2 = malloc(n * (size_t)k); if (!c2) return;
    carry(f, f->cnt, c2, k, 0, 1); free(f->cnt); f->cnt = c2;
    uint8_t *arr[] = {f->disp, f->praw, f->run, f->act}; uint8_t none[] = {255, 255, 0, 0};
    for (int a = 0; a < 4; a++) {
        carry(f, arr[a], f->ru, 1, none[a], 1);
        for (size_t i = 0; i < n; i++) arr[a][i] = (none[a] == 255 && f->ru[i] == 255) ? f->raw[i] : f->ru[i];
    }
}

int flat_run(Flat *f, int smooth, int hold, int clean, int ignore) {
    int n = f->w * f->h, rebuilt = 0;
    if (smooth > 6) smooth = 6;
    mergeGathered(f);
    for (int i = 0; i < smooth; i++) bilateral(f);
    if (!f->have) { buildPalette(f, 0); f->baseErr = paletteError(f); f->bad = 0; rebuilt = 1; }
    else {
        /* The palette stays locked until the picture stops fitting it for several frames in a row. */
        double e = paletteError(f);
        if (e > 1.6 * f->baseErr + 4) f->bad++; else f->bad = 0;
        if (f->bad >= 3) { buildPalette(f, 1); f->baseErr = paletteError(f); f->bad = 0; rebuilt = 1; }
    }
    int moved = 0;
    if (f->track && !rebuilt) {
        if (f->trackFull == 2) { freshPalette(f); moved = 1; } else moved = trackPalette(f);
        if (moved) f->baseErr = paletteError(f);
    }
    int fresh = rebuilt || !f->have;
    /* Hold: a pixel keeps its colour until the picture has moved clearly past the border between that colour and the
       new one, by `hold`/2 colour steps. The border's place is then decided by the picture as it is now, the same for
       all pixels along it, so it stays as smooth as the picture; noise near the border still can't flip pixels.
       (Before 0.7 each pixel compared itself with its own past, so along a border pixels switched one by one as the
       camera's exposure drifted or things moved, and the border frayed until the next new palette.) */
    if (fresh || moved) { /* distance between each pair of colours, for the margin */
        for (int a = 0; a < f->k; a++) for (int b = 0; b < f->k; b++)
            f->sep[a][b] = (int)(sqrt((double)dist2(f->qy[a] - f->qy[b], f->qu[a] - f->qu[b], f->qv[a] - f->qv[b])) + 0.5);
    }
    /* Motion compensation (0.34): the previous labels moved with the scene, 255 where a block matched nothing (decided afresh). */
    int mc = f->motion && f->haveRy;                                    /* also on a new palette: the shift still counts for the coder */
    f->gdx = f->gdy = f->mFresh = f->mBlocks = 0;
    if (mc) { motionField(f); mc = f->mv != NULL; f->cumX += f->gdx; f->cumY += f->gdy; }
    mc = mc && !fresh;
    if (mc) carry(f, f->raw, f->tmp, 1, 255, 1);
    for (int i = 0; i < n; i++) {
        int y = f->y[i], u = f->u[i], v = f->v[i], bd;
        int best = nearest(f, y, u, v, &bd);
        if (!fresh) {
            int old = mc ? f->tmp[i] : f->raw[i];
            if (old == 255) { f->raw[i] = (uint8_t)best; continue; }
            if (best == old) { f->raw[i] = (uint8_t)old; continue; }
            /* dOld - dBest = 2 * (how far past the midpoint) * (distance between the two colours) */
            int dOld = dist2(y - f->qy[old], u - f->qu[old], v - f->qv[old]);
            if (dOld - bd <= hold * f->sep[old][best]) { f->raw[i] = (uint8_t)old; continue; }
        }
        f->raw[i] = (uint8_t)best;
    }
    f->have = 1;
    if (f->motion) { memcpy(f->ry, f->y, n); f->haveRy = 1; }
    const uint8_t *lab = f->raw;
    if (ignore > 0 && mc && f->ignoring) carryHistory(f);                 /* the repeating-movement history moves with the scene too */
    if (ignore > 0) { repeatFilter(f, ignore, fresh || !f->ignoring); lab = f->disp; } /* history restarts when it is switched on */
    f->ignoring = ignore > 0;
    if (clean <= 0) memcpy(f->out, lab, n);
    else {
        if (clean > 3) clean = 3;
        const uint8_t *src = lab;
        for (int p = 0; p < clean; p++) {
            uint8_t *dst = (p == clean - 1) ? f->out : (p & 1) ? f->ty : f->tmp;
            majority(f, src, dst); src = dst;
        }
    }
    for (int p = 0; p < f->round; p++) { mode5(f, f->out, f->ty); memcpy(f->out, f->ty, n); }
    if (f->coarse) coarsen(f);
    return rebuilt;
}

static void paletteRgb(const Flat *f, int c, int *r, int *g, int *b) {
    int y = f->py[c], u = f->pu[c] - 128, v = f->pv[c] - 128;
    *r = clamp8(y + ((359 * v + 128) >> 8));
    *g = clamp8(y - ((88 * u + 183 * v + 128) >> 8));
    *b = clamp8(y + ((454 * u + 128) >> 8));
}

void flat_palette_rgb(const Flat *f, uint8_t *rgb) {
    for (int c = 0; c < f->k; c++) { int r, g, b; paletteRgb(f, c, &r, &g, &b); rgb[3 * c] = (uint8_t)r; rgb[3 * c + 1] = (uint8_t)g; rgb[3 * c + 2] = (uint8_t)b; }
}

void flat_argb(const Flat *f, uint32_t *dst) {
    uint32_t pal[FLAT_MAX_COLORS];
    for (int c = 0; c < f->k; c++) { int r, g, b; paletteRgb(f, c, &r, &g, &b); pal[c] = 0xff000000u | ((uint32_t)r << 16) | ((uint32_t)g << 8) | (uint32_t)b; }
    int n = f->w * f->h;
    for (int i = 0; i < n; i++) dst[i] = pal[f->out[i]];
}

void flat_i420(const Flat *f, uint8_t *dst) {
    int w = f->w, h = f->h, n = w * h;
    uint8_t ly[FLAT_MAX_COLORS]; int lu[FLAT_MAX_COLORS], lv[FLAT_MAX_COLORS];
    for (int c = 0; c < f->k; c++) { /* full range to the limited range video encoders expect */
        ly[c] = (uint8_t)(16 + (f->py[c] * 219 + 127) / 255);
        lu[c] = 128 + ((f->pu[c] - 128) * 224) / 255; lv[c] = 128 + ((f->pv[c] - 128) * 224) / 255;
    }
    for (int i = 0; i < n; i++) dst[i] = ly[f->out[i]];
    uint8_t *du = dst + n, *dv = du + n / 4;
    for (int yy = 0; yy < h; yy += 2) for (int x = 0; x < w; x += 2) {
        int a = f->out[yy * w + x], b = f->out[yy * w + x + 1], c = f->out[(yy + 1) * w + x], d = f->out[(yy + 1) * w + x + 1];
        *du++ = (uint8_t)((lu[a] + lu[b] + lu[c] + lu[d] + 2) >> 2);
        *dv++ = (uint8_t)((lv[a] + lv[b] + lv[c] + lv[d] + 2) >> 2);
    }
}
