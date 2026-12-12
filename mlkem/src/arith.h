/* Arithmetic modulo q = 3329: Montgomery/Barrett reduction, NTT, compression.
 * Shared by all parameter sets. */
#ifndef MLKEM_ARITH_H
#define MLKEM_ARITH_H

#include <stddef.h>
#include <stdint.h>

#define MLKEM_Q 3329
#define MLKEM_N 256
#define MLKEM_QINV (-3327)   /* q^-1 mod 2^16 */
#define MLKEM_MONT_R2 1353   /* 2^32 mod q: fqmul(x, R2) = x*R */

/* Valgrind hooks for the constant-time test build; empty otherwise. */
#if defined(MLKEM_CT_TEST) && !defined(MLKEM_CT_NO_DECLASSIFY)
#include <valgrind/memcheck.h>
#define MLKEM_DECLASSIFY(p, n) VALGRIND_MAKE_MEM_DEFINED((p), (n))
#else
#define MLKEM_DECLASSIFY(p, n) ((void)0)
#endif

extern const int16_t mlkem_zetas[128];

static inline int16_t montgomery_reduce(int32_t a)
{
  int16_t t = (int16_t)((int16_t)a * MLKEM_QINV);
  return (int16_t)((a - (int32_t)t * MLKEM_Q) >> 16);
}

/* a*b*R^-1 mod q, result in (-q, q). */
static inline int16_t fqmul(int16_t a, int16_t b)
{
  return montgomery_reduce((int32_t)a * b);
}

/* Centered representative of a mod q, in [-(q-1)/2, (q-1)/2]. */
static inline int16_t barrett_reduce(int16_t a)
{
  const int16_t v = (int16_t)(((1 << 26) + MLKEM_Q / 2) / MLKEM_Q);
  int16_t t = (int16_t)(((int32_t)v * a + (1 << 25)) >> 26);
  return (int16_t)(a - t * MLKEM_Q);
}

/* Map (-q, q) to [0, q) without a branch. */
static inline uint16_t canonical(int16_t a)
{
  return (uint16_t)(a + ((a >> 15) & MLKEM_Q));
}

/* Compress_d(x) for x in [0, q): round(2^d * x / q) mod 2^d.
 * Multiply-and-shift only: no division (KyberSlash). */
static inline uint16_t compress_d(uint16_t x, unsigned d)
{
  uint64_t t = (uint64_t)x << d;
  switch (d) {
    case 1:  t += 1665; t *= 80635;   t >>= 28; break;
    case 4:  t += 1665; t *= 80635;   t >>= 28; break;
    case 5:  t += 1664; t *= 40318;   t >>= 27; break;
    case 10: t += 1665; t *= 1290167; t >>= 32; break;
    case 11: t += 1664; t *= 645084;  t >>= 31; break;
    default: return 0;
  }
  return (uint16_t)(t & ((1u << d) - 1));
}

/* Decompress_d(y) = round(q * y / 2^d). Operates on public ciphertext data. */
static inline uint16_t decompress_d(uint16_t y, unsigned d)
{
  return (uint16_t)(((uint32_t)y * MLKEM_Q + (1u << (d - 1))) >> d);
}

/* Multiply-accumulate one degree-1 pair in the NTT domain:
 * acc += (a0 + a1 X)(b0 + b1 X) mod (X^2 - gamma), scaled by R^-1. */
static inline void basemul_acc(int16_t acc[2], int16_t a0, int16_t a1,
                               int16_t b0, int16_t b1, int16_t gamma)
{
  int16_t t = fqmul(fqmul(a1, b1), gamma);
  acc[0] = barrett_reduce((int16_t)(acc[0] + fqmul(a0, b0) + t));
  acc[1] = barrett_reduce((int16_t)(acc[1] + fqmul(a0, b1) + fqmul(a1, b0)));
}

/* gamma_p = zeta^(2*BitRev7(p)+1), Montgomery form. */
static inline int16_t gamma_pair(unsigned p)
{
  int16_t z = mlkem_zetas[64 + (p >> 1)];
  return (p & 1) ? (int16_t)-z : z;
}

static inline void unpack12_pair(const uint8_t b[3], int16_t *c0, int16_t *c1)
{
  *c0 = (int16_t)((b[0] | ((uint16_t)b[1] << 8)) & 0x0FFF);
  *c1 = (int16_t)(((b[1] >> 4) | ((uint16_t)b[2] << 4)) & 0x0FFF);
}

void mlkem_ntt(int16_t r[MLKEM_N]);      /* in place, output Barrett-reduced */
void mlkem_invntt(int16_t r[MLKEM_N]);   /* in place, includes R scaling */
void mlkem_poly_reduce(int16_t r[MLKEM_N]);
void mlkem_pack12(uint8_t r[384], const int16_t a[MLKEM_N]);
void mlkem_wipe(void *p, size_t n);      /* not removed by the compiler */

static inline uint8_t ct_barrier_u8(uint8_t b)
{
#if defined(__GNUC__) || defined(__clang__)
  __asm__("" : "+r"(b));
  return b;
#else
  volatile uint8_t v = b; /* MSVC: no inline asm on x64; force a reload */
  return v;
#endif
}

#endif
