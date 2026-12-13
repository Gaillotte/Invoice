/*
 * Constant-time check under Valgrind memcheck (the ctgrind / TIMECOP method).
 * Secret inputs are marked "undefined"; memcheck then reports every branch
 * ("conditional jump") and every memory index ("use of uninitialised value")
 * that depends on them. The library declassifies rho, which is public.
 *
 *   valgrind --error-exitcode=1 build/ct_check
 *
 * Without Valgrind the marks are no-ops and the program just runs.
 * It cannot see variable-time instructions (division, early-terminating
 * multipliers): those are checked by reading the target's disassembly.
 */
#include <stdio.h>
#include <string.h>
#include <valgrind/memcheck.h>

#include "mlkem.h"

#define SECRET(p, n) VALGRIND_MAKE_MEM_UNDEFINED((p), (n))
#define PUBLIC(p, n) VALGRIND_MAKE_MEM_DEFINED((p), (n))

#define RUN(PS, K)                                                                   \
  do {                                                                               \
    static uint8_t ek[MLKEM##PS##_EK_BYTES], dk[MLKEM##PS##_DK_BYTES];               \
    static uint8_t ct[MLKEM##PS##_CT_BYTES], bad[MLKEM##PS##_CT_BYTES];              \
    uint8_t d[32], z[32], m[32], ss[32];                                             \
    for (int i = 0; i < 32; i++) { d[i] = (uint8_t)(i * 7); z[i] = (uint8_t)(i + 1); \
                                   m[i] = (uint8_t)(i * 13); }                       \
    /* keygen: d and z secret */                                                     \
    SECRET(d, 32); SECRET(z, 32);                                                    \
    mlkem##PS##_keypair_derand(ek, dk, d, z);                                        \
    PUBLIC(ek, sizeof ek); /* ek is published */                                    \
    PUBLIC(dk, sizeof dk); /* re-marked below */                                     \
    printf("ML-KEM-" #PS " keygen done\n");                                          \
    /* encaps: m secret */                                                           \
    SECRET(m, 32);                                                                   \
    mlkem##PS##_encaps_derand(ct, ss, ek, sizeof ek, m);                             \
    PUBLIC(ct, sizeof ct);                                                           \
    printf("ML-KEM-" #PS " encaps done\n");                                          \
    /* decaps: s-hat and z secret; ek and H(ek) inside dk are public */              \
    SECRET(dk, 384 * (K));                                                           \
    SECRET(dk + sizeof dk - 32, 32);                                                 \
    mlkem##PS##_decaps(ss, ct, sizeof ct, dk, sizeof dk);                            \
    printf("ML-KEM-" #PS " decaps (valid ciphertext) done\n");                       \
    memcpy(bad, ct, sizeof ct);                                                      \
    bad[5] ^= 1;                                                                     \
    mlkem##PS##_decaps(ss, bad, sizeof bad, dk, sizeof dk);                          \
    printf("ML-KEM-" #PS " decaps (modified ciphertext) done\n");                    \
  } while (0)

int main(void)
{
  RUN(512, 2);
  RUN(768, 3);
  RUN(1024, 4);
  return 0;
}
