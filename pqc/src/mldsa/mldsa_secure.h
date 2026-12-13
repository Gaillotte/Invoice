/*
 * Countermeasure switches of the ML-DSA code (docs/countermeasures-catalog,
 * chapter "ML-DSA").
 *
 *   MLDSA_SECURE=0 (default)  baseline build: constant-time code, FIPS 204
 *                             input checks, wiping. No platform hooks needed.
 *   MLDSA_SECURE=1            secure build: every countermeasure below is on
 *                             unless it is set to 0 by hand.
 *   PQC_SECURE=0|1            sets MLDSA_SECURE when it is not given.
 *
 *   MLDSA_CM_VERIFY    CM-F01  verify-after-sign: every signature is verified
 *                              before it is released, with t1 recomputed from
 *                              the secret key and H(pk) compared with tr (so a
 *                              corrupted key is caught too)
 *   MLDSA_CM_HARDENED  CM-F03  verification: two independent comparison
 *                              accumulators for c-tilde; z and hint loops
 *                      CM-F04  checked for completion; alarm checked twice
 *   MLDSA_CM_CFI       CM-F06  control-flow step counter per operation
 *   MLDSA_CM_PCT       CM-F05  pairwise consistency test after key generation
 *                              (sign a fixed message, verify with the new pk)
 *   MLDSA_CM_SHUFFLE   CM-S05  random order: the L rows of z = y + c s1 and the
 *                              coefficients of every product with c
 *   MLDSA_CM_DELAY     CM-S06  random delays between phases
 *                              (MLDSA_CM_DELAY_MAX: mask, default 31)
 *   MLDSA_CM_MASKING   CM-S04  not implemented: setting it is an error
 */
#ifndef MLDSA_SECURE_H
#define MLDSA_SECURE_H

#include <stdint.h>

#ifndef MLDSA_SECURE
#ifdef PQC_SECURE
#define MLDSA_SECURE PQC_SECURE
#else
#define MLDSA_SECURE 0
#endif
#endif
#ifndef MLDSA_CM_VERIFY
#define MLDSA_CM_VERIFY MLDSA_SECURE
#endif
#ifndef MLDSA_CM_HARDENED
#define MLDSA_CM_HARDENED MLDSA_SECURE
#endif
#ifndef MLDSA_CM_CFI
#define MLDSA_CM_CFI MLDSA_SECURE
#endif
#ifndef MLDSA_CM_PCT
#define MLDSA_CM_PCT MLDSA_SECURE
#endif
#ifndef MLDSA_CM_SHUFFLE
#define MLDSA_CM_SHUFFLE MLDSA_SECURE
#endif
#ifndef MLDSA_CM_DELAY
#define MLDSA_CM_DELAY MLDSA_SECURE
#endif
#ifndef MLDSA_CM_DELAY_MAX
#define MLDSA_CM_DELAY_MAX 31
#endif
#if defined(MLDSA_CM_MASKING) && MLDSA_CM_MASKING
#error "MLDSA_CM_MASKING: masking is not implemented (see CM-S04 in the countermeasures catalog)"
#endif

#define MLDSA_CM_FAULT_ANY (MLDSA_CM_VERIFY || MLDSA_CM_HARDENED || MLDSA_CM_CFI || MLDSA_CM_PCT)
#define MLDSA_CM_RNG_ANY (MLDSA_CM_SHUFFLE || MLDSA_CM_DELAY)

#if MLDSA_CM_FAULT_ANY || MLDSA_CM_RNG_ANY
#include "pqc_platform.h"
#endif

/* Fault-injection simulation (tests/fault_sim_mldsa.c only): the test arms
 * one point; the matching MLDSA_FI() returns 1 once, and the code at that
 * point behaves as if a fault had hit it. Compiled out everywhere else. */
#ifdef MLDSA_FAULT_SIM
extern volatile int mldsa_fi_armed;
static inline int mldsa_fi(int p)
{
  if (mldsa_fi_armed != p) return 0;
  mldsa_fi_armed = 0;
  return 1;
}
#define MLDSA_FI(p) mldsa_fi(p)
#else
#define MLDSA_FI(p) 0
#endif

/* Fault-simulation points (see tests/fault_sim_mldsa.c). */
#define FI_SIGN_C      1  /* one coefficient of c changed after c-tilde (DFA) */
#define FI_SIGN_Y      2  /* z computed with the wrong mask y */
#define FI_SKIP_ZCHECK 3  /* the ||z|| rejection skipped once */
#define FI_SIB_ABORT   4  /* SampleInBall loop aborted early (loop-abort) */
#define FI_SIGN_HINT   5  /* one hint bit flipped before encoding */
#define FI_KEYGEN_T    6  /* t corrupted during key generation */
#define FI_VER_CMP     7  /* verification comparison result cleared */
#define FI_VER_HINT    8  /* hint-encoding checks skipped in verification */

/* Control-flow step counter: each protected step adds its own constant; the
 * total is checked against the sum the compiler works out. volatile keeps the
 * compiler from folding the additions away. */
#if MLDSA_CM_CFI
#define CFI_DECL volatile uint32_t cfi_ = 0x5A3C0F1Du
#define CFI_STEP(c) (cfi_ += (uint32_t)(c))
#define CFI_OK(sum) (cfi_ == (uint32_t)(0x5A3C0F1Du + (uint32_t)(sum)))
#else
#define CFI_DECL
#define CFI_STEP(c) ((void)0)
#define CFI_OK(sum) 1
#endif

#endif
