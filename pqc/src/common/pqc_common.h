/* Helpers shared by every algorithm of the library: wiping, value barriers
 * and the hooks of the constant-time test build. */
#ifndef PQC_COMMON_H
#define PQC_COMMON_H

#include <stddef.h>
#include <stdint.h>

/* Valgrind hooks for the constant-time test build; empty otherwise.
 * PQC_CT_TEST builds mark secrets as undefined, so memcheck reports any
 * branch or memory address that depends on them. PQC_DECLASSIFY marks a value
 * that is public by design (for example a hash of public data) as defined. */
#if (defined(PQC_CT_TEST) || defined(MLKEM_CT_TEST)) && \
    !defined(PQC_CT_NO_DECLASSIFY) && !defined(MLKEM_CT_NO_DECLASSIFY)
#include <valgrind/memcheck.h>
#define PQC_DECLASSIFY(p, n) VALGRIND_MAKE_MEM_DEFINED((p), (n))
#else
#define PQC_DECLASSIFY(p, n) ((void)0)
#endif

void pqc_wipe(void *p, size_t n);  /* not removed by the compiler */

/* Hide a value from the optimiser, so it cannot turn masked selections
 * into branches. */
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

static inline uint32_t ct_barrier_u32(uint32_t b)
{
#if defined(__GNUC__) || defined(__clang__)
  __asm__("" : "+r"(b));
  return b;
#else
  volatile uint32_t v = b;
  return v;
#endif
}

#endif
