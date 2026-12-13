/* Shuffled NTT and inverse NTT, included by mlkem.c only when
 * MLKEM_CM_SHUFFLE is on, so the baseline build carries none of this code. */
#ifndef MLKEM_NTT_SHUFFLED_H
#define MLKEM_NTT_SHUFFLED_H

#include "arith.h"

/* Shuffled NTT (countermeasure CM-S05). Within one layer the 128
 * butterflies are independent, so they can run in any order: each layer starts
 * at a random butterfly (7 random bits per layer) and wraps around. The result
 * is identical to mlkem_ntt; the time at which a given coefficient is handled
 * is not. rnd0 gives layers 0-3, rnd1 layers 4-6. */
static void mlkem_ntt_shuffled(int16_t r[MLKEM_N], uint32_t rnd0, uint32_t rnd1)
{
  unsigned k0 = 1, layer = 0;
  for (unsigned len = 128, lg = 7; len >= 2; len >>= 1, lg--, layer++) {
    unsigned off = (unsigned)((layer < 4 ? rnd0 >> (7 * layer) : rnd1 >> (7 * (layer - 4))) & 127);
    for (unsigned t = 0; t < 128; t++) {
      unsigned b = (t + off) & 127;
      unsigned g = b >> lg, j = (g << (lg + 1)) + (b & (len - 1));
      int16_t zeta = mlkem_zetas[k0 + g];
      int16_t u = fqmul(zeta, r[j + len]);
      r[j + len] = (int16_t)(r[j] - u);
      r[j] = (int16_t)(r[j] + u);
    }
    k0 += 128 >> lg;
  }
  mlkem_poly_reduce(r);
}

static void mlkem_invntt_shuffled(int16_t r[MLKEM_N], uint32_t rnd0, uint32_t rnd1)
{
  const int16_t f = 1441;
  unsigned kstart = 127, layer = 0;
  for (unsigned len = 2, lg = 1; len <= 128; len <<= 1, lg++, layer++) {
    unsigned off = (unsigned)((layer < 4 ? rnd0 >> (7 * layer) : rnd1 >> (7 * (layer - 4))) & 127);
    for (unsigned t = 0; t < 128; t++) {
      unsigned b = (t + off) & 127;
      unsigned g = b >> lg, j = (g << (lg + 1)) + (b & (len - 1));
      int16_t zeta = mlkem_zetas[kstart - g];
      int16_t u = r[j];
      r[j] = barrett_reduce((int16_t)(u + r[j + len]));
      r[j + len] = fqmul(zeta, (int16_t)(r[j + len] - u));
    }
    kstart -= 128 >> lg;
  }
  for (unsigned j = 0; j < MLKEM_N; j++) r[j] = fqmul(r[j], f);
}

#endif
