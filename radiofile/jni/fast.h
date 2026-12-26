#ifndef FAST_H
#define FAST_H
#include <stdint.h>
typedef struct fast fast;
fast *fast_open(int kind, int frames_per_burst);
void fast_close(fast *f);
int fast_payload(fast *f);              /* bytes per frame for the caller */
int fast_frame_n(fast *f);              /* samples of one frame */
int fast_step_n(fast *f);               /* samples of the preamble */
int fast_preamble(fast *f, short *out);
int fast_postamble(fast *f, short *out); /* fast_tail samples longer: the shaping filters' delay */
int fast_tail(fast *f);
int fast_tx(fast *f, const uint8_t *payload, short *out);
int fast_nin(fast *f);
int fast_rx(fast *f, const short *in, uint8_t *out);  /* takes fast_nin samples; 1 when out holds a good frame */
void fast_stats(fast *f, int *sync, float *snr);
#endif
