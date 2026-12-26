/* A faster file mode than FreeDV's DATAC1: 35 carriers (400 to 2600 Hz) for 27, code rate 0.6 for 0.5, and its own channel
   estimate and soft decisions; 1640 bit/s for 951 and, measured at the same peak level, lost no more often from about 7 dB up
   (README.md has the figures; below that DATAC1 is better). Built on the OFDM modem, the LDPC codes and the sync of Codec 2 1.2, whose files stay as they are. The two
   16-QAM kinds are 2.9 and 3.4 times as fast as DATAC1, but only over one short sound path or a cable: measured, not offered. */
#include <complex.h>
#include <math.h>
#include <stdlib.h>
#include <string.h>
#include "fast.h"
#include "freedv_api.h"
#include "gp_interleaver.h"
#include "interldpc.h"
#include "ldpc_codes.h"
#include "ofdm_internal.h"

typedef struct { int nc, ns, np, bits, uw; float tcp; char *code; float amp, clip; } kind_t;
static const kind_t KIND[] = {
  {35, 5, 58, 2, 40, 0.004f, "H_16200_9720", 105E3f, 2.7f},   /* 0: QPSK, rate 0.6: the one in use */
  {37, 5, 14, 4, 48, 0.004f, "H_4096_8192_3d", 100E3f, 1.6f}, /* 1: 16-QAM, rate 0.5 */
  {35, 5, 29, 4, 20, 0.004f, "H_16200_9720", 105E3f, 1.6f},   /* 2: 16-QAM, rate 0.6 */
};
/* Shaping of the sound sent: the peaks are cut and what that splashes outside the signal is filtered off, STAGES times over, so the signal stays
   within an SSB voice channel (2.4 kHz at -26 dB) and is still loud for its peak. Upstream cuts once more after its filter, which made this mode 3.1 kHz
   wide. Measured at the same peak: a stronger drive (3.5 to 6 for 2.7) is louder and lost more frames, a weaker one (2.2) too. LEVEL gives DATAC1's peak. */
#define STAGES 3
#define EDGE 1215.0   /* Hz each side of the middle, 1500 */
#define LEVEL 0.92f
#define TAPS 201
#define TAIL (STAGES * (TAPS / 2))   /* the filters' delay in samples: the burst's end comes this much later */
#define PEAK 16384.0f
struct fast {
  struct OFDM *o; struct LDPC l; int bits, nsym, npay, k, nframe; float snr;
  complex float *y, *h;   /* one packet: symbols as received, and the channel at each */
  complex float lp[TAPS]; float drive; complex float past[STAGES][TAPS - 1]; /* sending */
};

/* Gray code per axis: bits 00 01 11 10 -> -3 -1 1 3, mean power 1. */
#define A1 0.31622777f
static float axis(int b1, int b0) { return (b1 ? 1 : -1) * (b0 ? 1 : 3) * A1; }

fast *fast_open(int kind, int fpb) {
  const kind_t *q = &KIND[kind]; struct OFDM_CONFIG c; ofdm_init_mode("datac1", &c);
  strcpy(c.mode, "fast"); c.nc = q->nc; c.ns = q->ns; c.np = q->np; c.tcp = q->tcp; c.nuwbits = q->uw; c.bad_uw_errors = q->uw * 3 / 8;
  c.codename = q->code; c.amp_scale = q->amp; c.clip_en = false; c.tx_bpf_en = false; c.tx_bpf_proto = NULL; c.tx_bpf_proto_n = 0;
  c.ftwindowwidth = 80; unsigned s = 0x2F6E2B1; for (int i = 0; i < q->uw; i++) { s = s * 1103515245u + 12345u; c.tx_uw[i] = (s >> 16) & 1; }
  fast *f = calloc(1, sizeof(fast)); f->o = ofdm_create(&c); f->bits = q->bits;
  ldpc_codes_setup(&f->l, q->code);
  f->nframe = f->o->bitsperframe / 2; f->nsym = f->o->bitsperpacket / 2; f->npay = f->nsym - q->uw / 2; f->k = f->l.data_bits_per_frame;
  if (f->npay * f->bits != f->l.coded_bits_per_frame) { fast_close(f); return NULL; }
  f->y = calloc(f->nsym, sizeof(complex float)); f->h = calloc(f->nsym, sizeof(complex float));
  double sum = 0; for (int i = 0; i < TAPS; i++) { double t = i - TAPS / 2, w = 0.54 + 0.46 * cos(2 * M_PI * t / (TAPS - 1)); sum += w *= t == 0 ? 2 * EDGE / 8000 : sin(2 * M_PI * EDGE / 8000 * t) / (M_PI * t); f->lp[i] = w * cexp(-I * 2 * M_PI * f->o->tx_centre / f->o->fs * t); }
  for (int i = 0; i < TAPS; i++) f->lp[i] /= sum;
  f->drive = q->clip; ofdm_set_packets_per_burst(f->o, fpb); return f;
}
void fast_close(fast *f) { if (!f) return; ofdm_destroy(f->o); free(f->y); free(f->h); free(f); }
int fast_payload(fast *f) { return f->k / 8 - 2; }
int fast_frame_n(fast *f) { return ofdm_get_samples_per_packet(f->o); }
int fast_step_n(fast *f) { return f->o->samplesperframe; }
int fast_nin(fast *f) { return ofdm_get_nin(f->o); }

int fast_tail(fast *f) { return TAIL; }

/* Upstream's samples to the sound sent: shaped around the signal's middle frequency. */
static int put(fast *f, complex float *x, int n, short *out) {
  complex float *in = malloc((n + TAPS - 1) * sizeof(*in));
  for (int i = 0; i < n; i++) x[i] *= f->drive;
  for (int g = 0; g < STAGES; g++) {
    for (int i = 0; i < n; i++) { float m = cabsf(x[i]); if (m > PEAK) x[i] *= PEAK / m; }
    memcpy(in, f->past[g], sizeof f->past[g]); memcpy(in + TAPS - 1, x, n * sizeof(*x)); memcpy(f->past[g], in + n, sizeof f->past[g]);
    for (int i = 0; i < n; i++) { complex float a = 0; for (int k = 0; k < TAPS; k++) a += in[i + k] * f->lp[k]; x[i] = a; }
  }
  for (int i = 0; i < n; i++) { float v = crealf(x[i]) * LEVEL; out[i] = (short)lrintf(v > 32767 ? 32767 : v < -32767 ? -32767 : v); }
  free(in); return n;
}
/* The preamble or the postamble as upstream made it, scaled as its own path would. */
static int amble(fast *f, COMP *from, int more, short *out) {
  int n = f->o->samplesperframe; complex float *x = calloc(n + more, sizeof(*x)); memcpy(x, from, n * sizeof(*x));
  for (int i = 0; i < n; i++) x[i] *= f->o->amp_scale;
  n = put(f, x, n + more, out); free(x); return n;
}
int fast_preamble(fast *f, short *out) { memset(f->past, 0, sizeof f->past); return amble(f, f->o->tx_preamble, 0, out); }
int fast_postamble(fast *f, short *out) { return amble(f, f->o->tx_postamble, TAIL, out); }

int fast_tx(fast *f, const uint8_t *payload, short *out) {
  int nb = f->k / 8, n = fast_frame_n(f); uint8_t *by = malloc(nb), *bit = malloc(f->k); int *cw = malloc(sizeof(int) * f->l.coded_bits_per_frame);
  COMP *a = malloc(sizeof(COMP) * f->npay), *b = malloc(sizeof(COMP) * f->npay); complex float *s = malloc(sizeof(*s) * f->nsym), *x = malloc(sizeof(*x) * n);
  memcpy(by, payload, nb - 2); unsigned short crc = freedv_gen_crc16(by, nb - 2); by[nb - 2] = crc >> 8; by[nb - 1] = crc & 255;
  for (int i = 0; i < f->k; i++) bit[i] = by[i >> 3] >> (7 - (i & 7)) & 1;
  ldpc_encode_frame(&f->l, cw, bit);
  if (f->bits == 2) for (int i = 0; i < f->npay; i++) { a[i].real = (cw[2 * i] ? 1 : -1) * 0.70710678f; a[i].imag = (cw[2 * i + 1] ? 1 : -1) * 0.70710678f; }
  else { /* the two strong and the two weak bits of a symbol from different parts of the code word */
    int q = f->npay; for (int i = 0; i < q; i++) { a[i].real = axis(cw[i], cw[2 * q + i]); a[i].imag = axis(cw[q + i], cw[3 * q + i]); }
  }
  gp_interleave_comp(b, a, f->npay); ofdm_assemble_qpsk_modem_packet_symbols(f->o, s, b, NULL); 
  float amp = f->o->amp_scale; f->o->amp_scale = amp / 16; ofdm_txframe(f->o, x, s); f->o->amp_scale = amp; /* 16: below upstream's own last cut */
  for (int i = 0; i < n; i++) x[i] *= 16;
  put(f, x, n, out);
  free(by); free(bit); free(cw); free(a); free(b); free(s); free(x); return n;
}

/* The channel at every symbol of this modem frame: the pilots before and after it, evened out over neighbouring carriers once
   the common delay is taken out, and a straight line between them in time. */
static void channel(fast *f, complex float *h) {
  struct OFDM *o = f->o; int nc = o->nc; complex float p[2][nc + 2], q[2][nc + 2], sl = 0;
  for (int t = 0; t < 2; t++) for (int i = 0; i < nc + 2; i++) p[t][i] = o->rx_sym[t ? o->ns + 1 : 1][i] * conjf(o->pilots[i]);
  for (int t = 0; t < 2; t++) for (int i = 1; i < nc; i++) sl += p[t][i + 1] * conjf(p[t][i]);
  float a = cargf(sl);
  for (int t = 0; t < 2; t++) {
    for (int i = 1; i <= nc; i++) p[t][i] *= cexpf(-I * a * i);
    for (int i = 1; i <= nc; i++) {
      complex float s = p[t][i]; float w = 1; if (i > 1) { s += 0.5f * p[t][i - 1]; w += 0.5f; } if (i < nc) { s += 0.5f * p[t][i + 1]; w += 0.5f; }
      if (i == 1 || i == nc) { s = p[t][i]; w = 1; }
      q[t][i] = s / w * cexpf(I * a * i);
    }
  }
  for (int r = 0; r < o->ns - 1; r++) { float u = (r + 1.0f) / o->ns; for (int i = 1; i <= nc; i++) h[r * nc + i - 1] = (1 - u) * q[0][i] + u * q[1][i]; }
}

static float near4(float v) { v /= A1; return (v < -2 ? -3 : v < 0 ? -1 : v < 2 ? 1 : 3) * A1; }

static int decode(fast *f, uint8_t *out) {
  struct OFDM *o = f->o; int np = f->npay, nc = o->nc, txt; float nv[nc]; int cnt[nc]; double sig = 0, noi = 0;
  complex float *z = malloc(sizeof(*z) * f->nsym); float *w = malloc(sizeof(float) * f->nsym);
  memset(nv, 0, sizeof nv); memset(cnt, 0, sizeof cnt);
  for (int i = 0; i < f->nsym; i++) {
    complex float h = f->h[i]; float g = crealf(h * conjf(h)) + 1e-12f; z[i] = f->y[i] * conjf(h) / g; w[i] = g;
    float re = crealf(z[i]), im = cimagf(z[i]); complex float d = f->bits == 4 ? near4(re) + I * near4(im) : ((re > 0 ? 1 : -1) + I * (im > 0 ? 1 : -1)) * 0.70710678f;
    complex float e = f->y[i] - h * d; nv[i % nc] += crealf(e * conjf(e)); cnt[i % nc]++; sig += g; noi += crealf(e * conjf(e));
  }
  float all = noi / f->nsym; for (int c = 0; c < nc; c++) nv[c] = 0.8f * nv[c] / cnt[c] + 0.2f * all + 1e-12f;
  for (int i = 0; i < f->nsym; i++) w[i] /= nv[i % nc];
  f->snr = 10 * log10f(sig / (noi + 1e-12) * nc * o->rs / 3000.0f);
  COMP *ps = malloc(sizeof(COMP) * np), *pd = malloc(sizeof(COMP) * np); float *pw = malloc(sizeof(float) * np), *pe = malloc(sizeof(float) * np), *llr = malloc(sizeof(float) * np * f->bits); short tb[4];
  ofdm_disassemble_qpsk_modem_packet_with_text_amps(o, z, w, ps, pw, tb, &txt);
  gp_deinterleave_comp(pd, ps, np); gp_deinterleave_float(pe, pw, np);
  for (int i = 0; i < np; i++) for (int ax = 0; ax < 2; ax++) {
    float v = ax ? pd[i].imag : pd[i].real, g = pe[i];
    if (f->bits == 2) llr[2 * i + ax] = -4 * 0.70710678f * v * g;
    else { /* log-likelihoods over the four points of an axis; negative means 1, as this decoder wants */
      float m[4]; for (int k = 0; k < 4; k++) { float p = (2 * k - 3) * A1; m[k] = -(v - p) * (v - p) * g; }  /* 00 01 11 10 */
#define LS(a, b) (fmaxf(a, b) + log1pf(expf(-fabsf((a) - (b)))))
      llr[ax * np + i] = LS(m[0], m[1]) - LS(m[2], m[3]); llr[(2 + ax) * np + i] = LS(m[0], m[3]) - LS(m[1], m[2]);
    }
  }
  for (int i = 0; i < np * f->bits; i++) llr[i] = fmaxf(-30, fminf(30, llr[i]));
  uint8_t *cw = malloc(f->l.coded_bits_per_frame), by[f->k / 8]; int it, pc; ldpc_decode_frame(&f->l, &pc, &it, cw, llr);
  memset(by, 0, sizeof by); for (int i = 0; i < f->k; i++) by[i >> 3] |= (cw[i] & 1) << (7 - (i & 7));
  int nb = f->k / 8; unsigned short crc = freedv_gen_crc16(by, nb - 2); int ok = by[nb - 2] == (crc >> 8) && by[nb - 1] == (crc & 255); if (ok) memcpy(out, by, nb - 2);
  free(z); free(w); free(ps); free(pd); free(pw); free(pe); free(llr); free(cw); return ok;
}

int fast_rx(fast *f, const short *in, uint8_t *out) {
  struct OFDM *o = f->o; float g = 1.0f / o->amp_scale; uint8_t uw[MAX_UW_BITS]; int ok = 0; memset(uw, 0, sizeof uw);
  if (o->sync_state == search) ofdm_sync_search_shorts(o, (short *)in, g);
  if (o->sync_state == synced || o->sync_state == trial) {
    int rb[o->bitsperframe], m = f->nframe, keep = f->nsym - m; ofdm_demod_shorts(o, rb, (short *)in, g);
    memmove(f->y, f->y + m, keep * sizeof(*f->y)); memmove(f->h, f->h + m, keep * sizeof(*f->h));
    for (int r = 0; r < o->ns - 1; r++) for (int i = 1; i <= o->nc; i++) f->y[keep + r * o->nc + i - 1] = o->rx_sym[r + 2][i];
    channel(f, f->h + keep);
    /* the unique word, for the sync: corrected symbols of the frames it spans */
    int st = f->nsym - o->nuwframes * m, n = o->nuwframes * m; complex float *z = malloc(sizeof(*z) * n); float *a = malloc(sizeof(float) * n);
    for (int i = 0; i < n; i++) { z[i] = f->y[st + i] * conjf(f->h[st + i]); a[i] = 1; }
    ofdm_extract_uw(o, z, a, uw); free(z); free(a);
    if (o->modem_frame == o->np - 1) ok = decode(f, out);
  }
  ofdm_sync_state_machine(o, uw); return ok;
}
void fast_stats(fast *f, int *sync, float *snr) { *sync = f->o->sync_state != search; *snr = f->snr; }
