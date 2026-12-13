/*
 * Build configuration of the countermeasures (docs/countermeasures-catalog).
 *
 *   MLKEM_SECURE=0 (default)  baseline build: constant-time code, FIPS 203
 *                             input checks, wiping. No platform hooks needed.
 *   MLKEM_SECURE=1            secure build: every countermeasure below is on
 *                             unless it is set to 0 by hand.
 *   PQC_SECURE=0|1            sets MLKEM_SECURE (and MLDSA_SECURE) when they
 *                             are not given.
 *
 * Each switch can also be set alone, e.g. -DMLKEM_CM_SHUFFLE=1.
 *
 *   MLKEM_CM_REDUNDANT  CM-F01  decryption run twice; re-encryption run twice;
 *                               encapsulation output re-computed and compared
 *   MLKEM_CM_HARDENED   CM-F03  two independent comparison accumulators,
 *                       CM-F04  verified key selection, loop-completion
 *                               checks, double-checked alarm
 *   MLKEM_CM_CFI        CM-F06  control-flow step counter per operation
 *   MLKEM_CM_PCT        CM-F05  pairwise consistency test after keygen
 *   MLKEM_CM_SHUFFLE    CM-S05  random order: NTT butterflies, inner products,
 *                               message encoding and decoding
 *   MLKEM_CM_DELAY      CM-S06  random delays between phases
 *                               (MLKEM_CM_DELAY_MAX: mask, default 31)
 *   MLKEM_CM_MASKING    CM-S04  not implemented: setting it is an error
 */
#ifndef MLKEM_SECURE_H
#define MLKEM_SECURE_H

#include <stdint.h>

#ifndef MLKEM_SECURE
#ifdef PQC_SECURE
#define MLKEM_SECURE PQC_SECURE
#else
#define MLKEM_SECURE 0
#endif
#endif
#ifndef MLKEM_CM_REDUNDANT
#define MLKEM_CM_REDUNDANT MLKEM_SECURE
#endif
#ifndef MLKEM_CM_HARDENED
#define MLKEM_CM_HARDENED MLKEM_SECURE
#endif
#ifndef MLKEM_CM_CFI
#define MLKEM_CM_CFI MLKEM_SECURE
#endif
#ifndef MLKEM_CM_PCT
#define MLKEM_CM_PCT MLKEM_SECURE
#endif
#ifndef MLKEM_CM_SHUFFLE
#define MLKEM_CM_SHUFFLE MLKEM_SECURE
#endif
#ifndef MLKEM_CM_DELAY
#define MLKEM_CM_DELAY MLKEM_SECURE
#endif
#ifndef MLKEM_CM_DELAY_MAX
#define MLKEM_CM_DELAY_MAX 31
#endif
#if defined(MLKEM_CM_MASKING) && MLKEM_CM_MASKING
#error "MLKEM_CM_MASKING: masking is not implemented (see CM-S04 in the countermeasures catalog)"
#endif

#define MLKEM_CM_FAULT_ANY (MLKEM_CM_REDUNDANT || MLKEM_CM_HARDENED || MLKEM_CM_CFI || MLKEM_CM_PCT)
#define MLKEM_CM_RNG_ANY (MLKEM_CM_SHUFFLE || MLKEM_CM_DELAY)

#if MLKEM_CM_FAULT_ANY || MLKEM_CM_RNG_ANY
#include "pqc_platform.h"
#endif

/* Fault-injection simulation (tests/fault_sim.c only): the test arms one
 * point; the matching MLKEM_FI() returns 1 once, and the code at that point
 * behaves as if a fault had hit it. Compiled out everywhere else. */
#ifdef MLKEM_FAULT_SIM
extern volatile int mlkem_fi_armed;
static inline int mlkem_fi(int p)
{
  if (mlkem_fi_armed != p) return 0;
  mlkem_fi_armed = 0;
  return 1;
}
#define MLKEM_FI(p) mlkem_fi(p)
#else
#define MLKEM_FI(p) 0
#endif

/* Fault-simulation points (see tests/fault_sim.c). */
#define FI_DIFF_ZERO     1  /* comparison result register cleared */
#define FI_ENC_ABORT     2  /* re-encryption loop left before v is compared */
#define FI_MASK_ZERO     3  /* selection mask forced to "accept" */
#define FI_SKIP_HASH     4  /* dk hash check skipped */
#define FI_DECODE_BIT    5  /* one decoded message bit flipped (Pessl-Prokop) */
#define FI_KEYGEN_T      6  /* t-hat corrupted during key generation */
#define FI_ENCAPS_CT     7  /* ciphertext byte corrupted during encapsulation */
#define FI_SKIP_REENC    8  /* whole re-encryption skipped */

/* Control-flow step counter: each protected step adds its own constant; the
 * total is checked against the sum the compiler works out. volatile keeps the
 * compiler from folding the additions away. */
#if MLKEM_CM_CFI
#define CFI_DECL volatile uint32_t cfi_ = 0x3C5A0F1Du
#define CFI_STEP(c) (cfi_ += (uint32_t)(c))
#define CFI_OK(sum) (cfi_ == (uint32_t)(0x3C5A0F1Du + (uint32_t)(sum)))
#else
#define CFI_DECL
#define CFI_STEP(c) ((void)0)
#define CFI_OK(sum) 1
#endif

#endif
