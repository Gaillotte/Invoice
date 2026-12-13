/*
 * Platform hooks of the secure build.
 *
 * A library compiled with PQC_SECURE=1 (or MLKEM_SECURE=1, MLDSA_SECURE=1, or
 * with any shuffling, delay or fault countermeasure switched on by hand) calls
 * these two functions, which the application must provide. The default build
 * never calls them and does not need them.
 *
 * See docs/countermeasures-catalog.pdf for what each countermeasure does.
 */
#ifndef PQC_PLATFORM_H
#define PQC_PLATFORM_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* 32 fresh random bits. Used only to randomise the order of operations
 * (shuffling) and the length of random delays, never as key material.
 * Must come from a TRNG or a DRBG seeded from one: an attacker who can
 * predict these bits removes the benefit of shuffling and delays. */
uint32_t pqc_platform_random32(void);

/* Called when a countermeasure detects a fault. `where` identifies the check
 * (MLKEM_FAULT_* below). A high-security product counts these events and,
 * past a small threshold, erases its keys and refuses to run (fault attacks
 * need many faulty runs). The function may also reset the device and never
 * return. If it returns, the library wipes its outputs and the call returns
 * MLKEM_ERR_FAULT or MLDSA_ERR_FAULT. */
void pqc_platform_fault(int where);

/* Values of `where`. */
#define PQC_FAULT_COMPARE     1  /* the two comparison accumulators disagree */
#define PQC_FAULT_LOOP        2  /* a loop did not run to completion */
#define PQC_FAULT_SELECT      3  /* the shared-key selection was altered */
#define PQC_FAULT_REDUNDANCY  4  /* two executions of the same step disagree */
#define PQC_FAULT_FLOW        5  /* the control-flow step counter is wrong */
#define PQC_FAULT_PCT         6  /* pairwise consistency test failed after keygen */
#define PQC_FAULT_VERIFY      7  /* ML-DSA: the new signature failed verify-after-sign */

#ifdef __cplusplus
}
#endif
#endif
