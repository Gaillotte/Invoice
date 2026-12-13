/*
 * ML-DSA constant-time check under Valgrind memcheck (see ct_check.c for the
 * method). Secrets are marked "undefined": xi for key generation; K, s1, s2,
 * t0 and rnd for signing. The library declassifies only what FIPS 204 makes
 * public or what does not depend on the secrets: rho, t1, the rejection-
 * sampling decisions on independent bytes, each attempt's accept/restart
 * decision, and the accepted signature.
 *
 *   valgrind --error-exitcode=1 build/ct_check_mldsa
 *
 * Built a second time with PQC_CT_NO_DECLASSIFY as a negative control:
 * memcheck must then report the (harmless, by design) rejection branches,
 * which shows the check sees secret-dependent branches.
 */
#include <stdio.h>
#include <string.h>
#include <valgrind/memcheck.h>

#include "mldsa.h"

#define SECRET(p, n) VALGRIND_MAKE_MEM_UNDEFINED((p), (n))
#define PUBLIC(p, n) VALGRIND_MAKE_MEM_DEFINED((p), (n))

#define RUN(PS)                                                                        \
  do {                                                                                 \
    static uint8_t pk[MLDSA##PS##_PK_BYTES], sk[MLDSA##PS##_SK_BYTES];                 \
    static uint8_t sig[MLDSA##PS##_SIG_BYTES];                                         \
    uint8_t xi[32], rnd[32], msg[33] = "constant-time check message";                  \
    for (int i = 0; i < 32; i++) { xi[i] = (uint8_t)(i * 7); rnd[i] = (uint8_t)(i + 9); } \
    SECRET(xi, 32);                                                                    \
    mldsa##PS##_keypair_internal(pk, sk, xi);                                          \
    PUBLIC(pk, sizeof pk);                                                             \
    printf("ML-DSA-" #PS " keygen done\n");                                            \
    /* rho and tr are public; K, s1, s2 and t0 are secret */                           \
    PUBLIC(sk, sizeof sk);                                                             \
    SECRET(sk + 32, 32);                                                               \
    SECRET(sk + 128, sizeof sk - 128);                                                 \
    mldsa##PS##_sign(sig, msg, sizeof msg, (const uint8_t *)"ctx", 3, NULL, sk, sizeof sk); \
    PUBLIC(sig, sizeof sig);                                                           \
    printf("ML-DSA-" #PS " deterministic sign done\n");                                \
    SECRET(rnd, 32);                                                                   \
    mldsa##PS##_sign(sig, msg, sizeof msg, NULL, 0, rnd, sk, sizeof sk);               \
    PUBLIC(sig, sizeof sig);                                                           \
    printf("ML-DSA-" #PS " hedged sign done\n");                                       \
    PUBLIC(sk, sizeof sk);                                                             \
    if (mldsa##PS##_verify(sig, sizeof sig, msg, sizeof msg, NULL, 0, pk, sizeof pk))  \
      printf("ML-DSA-" #PS " verification FAILED\n");                                  \
  } while (0)

int main(void)
{
  RUN(44);
  RUN(65);
  RUN(87);
  return 0;
}
