/*
 * Fault-injection simulation for ML-DSA-65.
 *
 * The library is compiled with MLDSA_FAULT_SIM: at eight places a test can
 * make the code behave as if a fault had hit it (a coefficient changed, a
 * loop aborted, a check skipped, a register cleared). Each scenario arms one
 * point, runs the operation and classifies the result:
 *   EXPLOITED  the fault took effect and the call still succeeded: a faulty
 *              signature was released (material for differential fault
 *              analysis of deterministic signing, or a direct leak of s1),
 *              a broken key pair was published, or a bad signature accepted
 *   DETECTED   the call returned MLDSA_ERR_FAULT and wiped its output
 *   NO EFFECT  the fault changed nothing visible
 *
 * A fault in signing only matters in the attempt that is accepted, so the
 * signing scenarios try up to 64 messages until the armed fault fires in an
 * accepted attempt.
 *
 * Built twice: against the baseline library, where every scenario must be
 * EXPLOITED (the negative control: each simulated fault matters), and against
 * the secure build, where every scenario must be DETECTED.
 *
 *   fault_sim_mldsa [--out report.md]
 */
#include <stdio.h>
#include <string.h>

#include "mldsa.h"
#include "mldsa_secure.h"

#ifndef FS_SECURE
#define FS_SECURE 0
#endif

volatile int mldsa_fi_armed = 0;
extern int mlkem_test_fault_count, mlkem_test_last_fault; /* tests/hooks.c */

#define PKB MLDSA65_PK_BYTES
#define SKB MLDSA65_SK_BYTES
#define SGB MLDSA65_SIG_BYTES
#define OMEGA 55
#define KROWS 6

static uint8_t pk[PKB], sk[SKB], sig0[SGB];
static const uint8_t xi[32] = {1, 2, 3, 4};

enum { EXPLOITED, DETECTED, NO_EFFECT, NOT_REACHED };
static const char *const NAMES[] = {"EXPLOITED", "DETECTED", "NO EFFECT", "NOT REACHED"};

typedef struct {
  int point;
  const char *fault, *attack, *counter;
} scenario_t;

static const scenario_t S[] = {
  {FI_SIGN_C, "One coefficient of c changed after c-tilde is computed",
   "Faulty deterministic signature released: with the correct one it gives s1 (Bruinderink-Pessl DFA)",
   "CM-F01 verify-after-sign"},
  {FI_SIGN_Y, "z computed with the wrong mask y",
   "Faulty signature released: z - z' reveals c s1 relations (DFA on the mask)",
   "CM-F01 verify-after-sign"},
  {FI_SKIP_ZCHECK, "The ||z|| rejection skipped once",
   "Signature with ||z|| >= gamma1 - beta released: its distribution leaks s1",
   "CM-F01 verify-after-sign (norm check)"},
  {FI_SIB_ABORT, "SampleInBall loop aborted early (loop-abort)",
   "Sparse or zero c used for z: z close to y + few s1 terms leaks s1 (Espitau et al.)",
   "CM-F01 verify-after-sign"},
  {FI_SIGN_HINT, "One hint bit flipped before encoding",
   "Invalid signature released (denial of service; fault confirmation oracle)",
   "CM-F01 verify-after-sign"},
  {FI_KEYGEN_T, "t corrupted during key generation",
   "Broken key pair published; the faulty t1 relation can leak s1 and s2",
   "CM-F05 key-pair consistency check"},
  {FI_VER_CMP, "Verification comparison result cleared",
   "Forged signature accepted", "CM-F03 second accumulator"},
  {FI_VER_HINT, "Hint-encoding checks skipped in verification",
   "Modified (non-canonical) signature accepted: strong unforgeability broken",
   "CM-F06 control-flow counter"},
};

static int sign_msg(uint8_t *sig, unsigned i)
{
  uint8_t m[24];
  memcpy(m, "fault simulation ", 17);
  m[17] = (uint8_t)i;
  return mldsa65_sign(sig, m, 18, NULL, 0, NULL, sk, SKB);
}

static int verify_msg(const uint8_t *sig, unsigned i)
{
  uint8_t m[24];
  memcpy(m, "fault simulation ", 17);
  m[17] = (uint8_t)i;
  return mldsa65_verify(sig, SGB, m, 18, NULL, 0, pk, PKB);
}

static int run(int point)
{
  static uint8_t sig[SGB], ref[SGB], pk2[PKB], sk2[SKB];
  int rc;
  switch (point) {
    case FI_SIGN_C:
    case FI_SIGN_Y:
    case FI_SKIP_ZCHECK:
    case FI_SIB_ABORT:
    case FI_SIGN_HINT:
      for (unsigned i = 0; i < 64; i++) {
        if (sign_msg(ref, i)) return NOT_REACHED; /* fault-free reference */
        mldsa_fi_armed = point;
        rc = sign_msg(sig, i);
        if (mldsa_fi_armed) {
          mldsa_fi_armed = 0;
          continue; /* the point was not reached for this message */
        }
        if (rc == MLDSA_ERR_FAULT) return DETECTED;
        if (rc == 0 && memcmp(sig, ref, SGB)) return EXPLOITED;
        /* fired in a rejected attempt: try the next message */
      }
      return NO_EFFECT;
    case FI_KEYGEN_T:
      mldsa_fi_armed = point;
      rc = mldsa65_keypair_internal(pk2, sk2, xi);
      if (mldsa_fi_armed) return NOT_REACHED;
      if (rc == MLDSA_ERR_FAULT) return DETECTED;
      if (rc) return NO_EFFECT;
      if (mldsa65_sign(sig, (const uint8_t *)"m", 1, NULL, 0, NULL, sk2, SKB)) return NO_EFFECT;
      return mldsa65_verify(sig, SGB, (const uint8_t *)"m", 1, NULL, 0, pk2, PKB) ? EXPLOITED
                                                                                 : NO_EFFECT;
    case FI_VER_CMP:
      memcpy(sig, sig0, SGB);
      sig[0] ^= 1; /* c-tilde changed: a forgery */
      mldsa_fi_armed = point;
      rc = verify_msg(sig, 0);
      if (mldsa_fi_armed) return NOT_REACHED;
      if (rc == MLDSA_ERR_FAULT) return DETECTED;
      return rc == 0 ? EXPLOITED : NO_EFFECT;
    case FI_VER_HINT:
      memcpy(sig, sig0, SGB);
      if (sig[SGB - 1] >= OMEGA) return NOT_REACHED; /* no unused hint slot */
      sig[SGB - KROWS - 1] = 1; /* last unused hint slot made non-zero */
      mldsa_fi_armed = point;
      rc = verify_msg(sig, 0);
      if (mldsa_fi_armed) return NOT_REACHED;
      if (rc == MLDSA_ERR_FAULT) return DETECTED;
      return rc == 0 ? EXPLOITED : NO_EFFECT;
  }
  return NOT_REACHED;
}

int main(int argc, char **argv)
{
  const char *outpath = NULL;
  for (int i = 1; i < argc; i++) {
    if (!strcmp(argv[i], "--out") && i + 1 < argc) outpath = argv[++i];
    else { fprintf(stderr, "usage: %s [--out FILE]\n", argv[0]); return 2; }
  }
  const char *build = FS_SECURE ? "secure (MLDSA_SECURE=1)" : "baseline (MLDSA_SECURE=0)";
  const int want = FS_SECURE ? DETECTED : EXPLOITED;

  /* Fault-free reference: key pair and a signature that verifies. */
  if (mldsa65_keypair_internal(pk, sk, xi) || sign_msg(sig0, 0) || verify_msg(sig0, 0)) {
    fprintf(stderr, "fault-free setup failed\n");
    return 1;
  }
  {
    uint8_t bad[SGB];
    memcpy(bad, sig0, SGB);
    bad[0] ^= 1;
    if (verify_msg(bad, 0) != MLDSA_ERR_VERIFY || mlkem_test_fault_count) {
      fprintf(stderr, "fault-free verification wrong (or a false alarm)\n");
      return 1;
    }
  }

  FILE *out = outpath ? fopen(outpath, "w") : NULL;
  if (outpath && !out) { perror(outpath); return 2; }
  int bad_count = 0, n = (int)(sizeof S / sizeof S[0]);
  if (out) {
    fprintf(out, "Build: %s. Expected result for every scenario: %s.\n\n", build, NAMES[want]);
    fprintf(out, "| # | Simulated fault | What the attacker gains if undetected | Countermeasure | Result |\n");
    fprintf(out, "| ---: | --- | --- | --- | --- |\n");
  }
  printf("Fault simulation, ML-DSA-65, %s\n", build);
  for (int i = 0; i < n; i++) {
    int before = mlkem_test_fault_count;
    int r = run(S[i].point);
    int hook = mlkem_test_fault_count > before;
    int pass = (r == want) && (want != DETECTED || hook);
    bad_count += !pass;
    printf("  %d. %-55s %-11s %s\n", i + 1, S[i].fault, NAMES[r], pass ? "ok" : "UNEXPECTED");
    if (out)
      fprintf(out, "| %d | %s | %s | %s | %s%s |\n", i + 1, S[i].fault, S[i].attack, S[i].counter,
              NAMES[r], (r == DETECTED && hook) ? " (hook called)" : "");
  }
  if (out) {
    fprintf(out, "\n%s: %d of %d scenarios as expected.\n", bad_count ? "FAIL" : "PASS", n - bad_count, n);
    fclose(out);
  }
  printf("%s: %d of %d scenarios as expected\n", bad_count ? "FAIL" : "PASS", n - bad_count, n);
  return bad_count ? 1 : 0;
}
