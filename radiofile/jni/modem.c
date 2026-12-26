/* The modems behind pl.radiofile.Modem: FreeDV's data modes from Codec 2 1.2, and the faster one of fast.c.
   Frames of fixed size in bursts. All audio is 8 kHz, 16 bit, mono. */
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "fast.h"
#include "freedv_api.h"

#define FIFO 16384
typedef struct { struct freedv *f; fast *q; int payload; short fifo[FIFO]; int have; uint8_t *bytes; } modem;

static void modem_close(modem *r) { if (!r) return; if (r->f) freedv_close(r->f); fast_close(r->q); free(r->bytes); free(r); }

/* 0: fast (fast.c), 1: DATAC1, 2: DATAC3, 3: DATAC4 */
static modem *modem_open(int mode, int per_burst) {
  static const int fm[] = {0, FREEDV_MODE_DATAC1, FREEDV_MODE_DATAC3, FREEDV_MODE_DATAC4};
  if (mode < 0 || mode > 3) return NULL;
  modem *r = calloc(1, sizeof(modem)); if (!r) return NULL;
  if (mode == 0) { r->q = fast_open(0, per_burst); if (!r->q) { free(r); return NULL; } r->payload = fast_payload(r->q); }
  else { r->f = freedv_open(fm[mode]); if (!r->f) { free(r); return NULL; } freedv_set_frames_per_burst(r->f, per_burst); r->payload = freedv_get_bits_per_modem_frame(r->f) / 8 - 2; }
  r->bytes = malloc(r->payload + 2); return r;
}
static int step_n(modem *r) { return r->q ? fast_step_n(r->q) : freedv_get_n_nom_modem_samples(r->f); }
static int frame_n(modem *r) { return r->q ? fast_frame_n(r->q) : freedv_get_n_tx_modem_samples(r->f); }

static int modem_frame(modem *r, const uint8_t *payload, short *out) {
  if (r->q) return fast_tx(r->q, payload, out);
  memcpy(r->bytes, payload, r->payload); unsigned short crc = freedv_gen_crc16(r->bytes, r->payload);
  r->bytes[r->payload] = crc >> 8; r->bytes[r->payload + 1] = crc & 0xff;
  freedv_rawdatatx(r->f, out, r->bytes); return frame_n(r);
}

/* Takes any number of samples. Writes whole good frames to out (payload bytes each), returns how many. */
static int modem_rx(modem *r, const short *in, int n, uint8_t *out, int max) {
  int frames = 0;
  while (n > 0) {
    int take = FIFO - r->have; if (take > n) take = n;
    memcpy(r->fifo + r->have, in, take * sizeof(short)); r->have += take; in += take; n -= take;
    int pos = 0, nin;
    while ((nin = r->q ? fast_nin(r->q) : freedv_nin(r->f)) <= r->have - pos) {
      int ok;
      if (r->q) ok = fast_rx(r->q, r->fifo + pos, r->bytes);
      else {
        ok = freedv_rawdatarx(r->f, r->bytes, r->fifo + pos) == r->payload + 2;
        if (ok) { unsigned short crc = freedv_gen_crc16(r->bytes, r->payload); ok = r->bytes[r->payload] == (crc >> 8) && r->bytes[r->payload + 1] == (crc & 0xff); }
      }
      pos += nin;
      if (ok && frames < max) { memcpy(out + frames * r->payload, r->bytes, r->payload); frames++; }
    }
    memmove(r->fifo, r->fifo + pos, (r->have - pos) * sizeof(short)); r->have -= pos;
  }
  return frames;
}
static void stats(modem *r, int *sync, float *snr) { if (r->q) fast_stats(r->q, sync, snr); else freedv_get_modem_stats(r->f, sync, snr); }

#define F(n) Java_pl_radiofile_Modem_##n
#define M ((modem *)(intptr_t)h)
JNIEXPORT jlong JNICALL F(open)(JNIEnv *e, jclass c, jint mode, jint per) { return (jlong)(intptr_t)modem_open(mode, per); }
JNIEXPORT void JNICALL F(close)(JNIEnv *e, jclass c, jlong h) { modem_close(M); }
JNIEXPORT jint JNICALL F(payload)(JNIEnv *e, jclass c, jlong h) { return M->payload; }
JNIEXPORT jint JNICALL F(frameN)(JNIEnv *e, jclass c, jlong h) { return frame_n(M); }
JNIEXPORT jint JNICALL F(stepN)(JNIEnv *e, jclass c, jlong h) { return step_n(M); }
JNIEXPORT jint JNICALL F(edge)(JNIEnv *e, jclass c, jlong h, jboolean end, jshortArray out) {
  jshort *o = (*e)->GetShortArrayElements(e, out, 0); modem *r = M;
  int n = r->q ? (end ? fast_postamble(r->q, o) : fast_preamble(r->q, o)) : (end ? freedv_rawdatapostambletx(r->f, o) : freedv_rawdatapreambletx(r->f, o));
  (*e)->ReleaseShortArrayElements(e, out, o, 0); return n;
}
JNIEXPORT jint JNICALL F(frame)(JNIEnv *e, jclass c, jlong h, jbyteArray in, jshortArray out) {
  jbyte *b = (*e)->GetByteArrayElements(e, in, 0); jshort *o = (*e)->GetShortArrayElements(e, out, 0);
  int n = modem_frame(M, (const uint8_t *)b, o);
  (*e)->ReleaseByteArrayElements(e, in, b, JNI_ABORT); (*e)->ReleaseShortArrayElements(e, out, o, 0); return n;
}
JNIEXPORT jint JNICALL F(receive)(JNIEnv *e, jclass c, jlong h, jshortArray in, jint n, jbyteArray out) {
  jshort *s = (*e)->GetShortArrayElements(e, in, 0); jbyte *b = (*e)->GetByteArrayElements(e, out, 0);
  int k = modem_rx(M, s, n, (uint8_t *)b, (*e)->GetArrayLength(e, out) / M->payload);
  (*e)->ReleaseShortArrayElements(e, in, s, JNI_ABORT); (*e)->ReleaseByteArrayElements(e, out, b, 0); return k;
}
JNIEXPORT jboolean JNICALL F(sync)(JNIEnv *e, jclass c, jlong h) { int s = 0; float x = 0; stats(M, &s, &x); return s != 0; }
JNIEXPORT jfloat JNICALL F(snr)(JNIEnv *e, jclass c, jlong h) { int s = 0; float x = 0; stats(M, &s, &x); return x; }
