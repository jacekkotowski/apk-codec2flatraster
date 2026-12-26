/* The sender's edge net and line picker (jni/teed.h, jni/netlines.h) for pl.flatraster.Nets. Built with -O3 -ffast-math. */
#include <jni.h>
#include "ink.h"
#include "netlines.h"
/* rgba fw x fh. The edge strength at w x h (multiples of 8) as bytes of 0 to 255, or null. */
JNIEXPORT jbyteArray JNICALL Java_pl_flatraster_Nets_edges(JNIEnv *e, jclass c, jfloatArray k, jbyteArray rgba, jint fw, jint fh, jint w, jint h) {
    (void)c; if ((*e)->GetArrayLength(e, k) != TEED_WEIGHTS || fw <= 0 || fh <= 0 || w < 16 || h < 16 || (*e)->GetArrayLength(e, rgba) < fw * fh * 4) return NULL;
    size_t n = (size_t)w * h; float *kf = (float *)malloc(TEED_WEIGHTS * 4), *f = (float *)malloc(n * 4); uint8_t *o = (uint8_t *)malloc(n * 3); jbyteArray r = NULL;
    if (kf && f && o) {
        (*e)->GetFloatArrayRegion(e, k, 0, TEED_WEIGHTS, kf);
        jbyte *p = (*e)->GetByteArrayElements(e, rgba, NULL); int ok = p != NULL;
        if (p) { nl_scale((const uint8_t *)p, fw, fh, o, w, h); (*e)->ReleaseByteArrayElements(e, rgba, p, JNI_ABORT); }
        if (ok && !teed_run(kf, o, w, h, f)) { for (size_t i = 0; i < n; i++) o[i] = (uint8_t)(f[i] * 255 + 0.5f); r = (*e)->NewByteArray(e, (jsize)n); if (r) (*e)->SetByteArrayRegion(e, r, 0, (jsize)n, (const jbyte *)o); }
    }
    free(kf); free(f); free(o); return r;
}
/* edges ew x eh from edges(); cls cw x ch or null; the line map w x h for ink.h, or null. */
JNIEXPORT jbyteArray JNICALL Java_pl_flatraster_Nets_lines(JNIEnv *e, jclass c, jbyteArray rgba, jint fw, jint fh, jbyteArray edges, jint ew, jint eh, jbyteArray cls, jint cw, jint ch, jint w, jint h, jint pixels) {
    (void)c; if (w < 16 || h < 16 || (*e)->GetArrayLength(e, rgba) < fw * fh * 4 || (*e)->GetArrayLength(e, edges) < ew * eh || (cls && (*e)->GetArrayLength(e, cls) < cw * ch)) return NULL;
    size_t n = (size_t)w * h; uint8_t *m = (uint8_t *)malloc(5 * n); float *f = (float *)malloc(n * 4); jbyteArray r = NULL;
    if (m && f) {
        jbyte *p = (*e)->GetByteArrayElements(e, rgba, NULL), *g = (*e)->GetByteArrayElements(e, edges, NULL), *k = cls ? (*e)->GetByteArrayElements(e, cls, NULL) : NULL;
        if (p && g && (k || !cls)) {
            nl_scale((const uint8_t *)p, fw, fh, m, w, h);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int y0 = y * eh / h, y1 = (y + 1) * eh / h, x0 = x * ew / w, x1 = (x + 1) * ew / w, s = 0, q = 0; if (y1 <= y0) y1 = y0 + 1; if (x1 <= x0) x1 = x0 + 1;
                for (int v = y0; v < y1; v++) for (int u = x0; u < x1; u++) { s += (uint8_t)g[v * ew + u]; q++; }
                f[(size_t)y * w + x] = s / (255.0f * q); if (k) m[3 * n + (size_t)y * w + x] = (uint8_t)k[(2 * y + 1) * ch / (2 * h) * cw + (2 * x + 1) * cw / (2 * w)];
            }
            if (!nl_lines(m, f, k ? m + 3 * n : NULL, w, h, pixels, m + 4 * n)) { r = (*e)->NewByteArray(e, (jsize)n); if (r) (*e)->SetByteArrayRegion(e, r, 0, (jsize)n, (const jbyte *)(m + 4 * n)); }
        }
        if (k) (*e)->ReleaseByteArrayElements(e, cls, k, JNI_ABORT); if (g) (*e)->ReleaseByteArrayElements(e, edges, g, JNI_ABORT); if (p) (*e)->ReleaseByteArrayElements(e, rgba, p, JNI_ABORT);
    }
    free(m); free(f); return r;
}
