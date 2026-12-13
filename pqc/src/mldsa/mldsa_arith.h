/* ML-DSA arithmetic modulo q = 8380417: Montgomery and Barrett-style
 * reduction, NTT. Shared by all parameter sets. All functions run in time
 * independent of their (secret) inputs. */
#ifndef MLDSA_ARITH_H
#define MLDSA_ARITH_H

#include <stddef.h>
#include <stdint.h>
#include "pqc_common.h"

#define MLDSA_Q 8380417
#define MLDSA_N 256
#define MLDSA_D 13
#define MLDSA_QINV 58728449  /* q^-1 mod 2^32 */

/* a * 2^-32 mod q for |a| < 2^31 * q; result in (-q, q). */
static inline int32_t mldsa_mont(int64_t a)
{
  int32_t t = (int32_t)(uint32_t)((uint64_t)a * (uint64_t)MLDSA_QINV);
  return (int32_t)((a - (int64_t)t * MLDSA_Q) >> 32);
}

/* Representative of a in [-6283008, 6283008] for a <= 2^31 - 2^22 - 1. */
static inline int32_t mldsa_reduce32(int32_t a)
{
  int32_t t = (a + (1 << 22)) >> 23;
  return a - t * MLDSA_Q;
}

/* Adds q if a is negative. */
static inline int32_t mldsa_caddq(int32_t a)
{
  return a + ((a >> 31) & MLDSA_Q);
}

/* Standard representative in [0, q). */
static inline int32_t mldsa_freeze(int32_t a)
{
  return mldsa_caddq(mldsa_reduce32(a));
}

/* |a| without a branch. */
static inline int32_t mldsa_abs(int32_t a)
{
  int32_t m = a >> 31;
  return (a ^ m) - m;
}

/* 1 if a >= b (both in [0, 2^31)), else 0, without a branch. */
static inline uint32_t mldsa_ge(int32_t a, int32_t b)
{
  return (uint32_t)((uint32_t)(b - a - 1) >> 31);
}

extern const int32_t mldsa_zetas[256];

void mldsa_ntt(int32_t a[MLDSA_N]);          /* in place; |output| < 9q for |input| < q */
void mldsa_invntt_tomont(int32_t a[MLDSA_N]); /* in place; input reduced, output in (-q, q) */
void mldsa_poly_reduce(int32_t a[MLDSA_N]);   /* mldsa_reduce32 on every coefficient */

#endif
