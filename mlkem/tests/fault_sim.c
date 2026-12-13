/*
 * Fault-injection simulation for ML-KEM-768.
 *
 * The library is compiled with MLKEM_FAULT_SIM: at eight places a test can
 * make the code behave as if a fault had hit it (a register cleared, a loop
 * left early, a check skipped, a bit flipped). Each scenario arms one point,
 * runs the operation and classifies the result:
 *   EXPLOITED  the fault took effect and the call still succeeded, so the
 *              attacker gets a wrong or forbidden result (or an oracle)
 *   DETECTED   the call returned MLKEM_ERR_FAULT and wiped its outputs
 *   NO EFFECT  the fault changed nothing visible
 *
 * Built twice: against the baseline library, where every scenario must be
 * EXPLOITED (this shows each simulated fault matters: the negative control),
 * and against the secure build, where every scenario must be DETECTED.
 *
 *   fault_sim [--out report.md]
 */
#include <stdio.h>
#include <string.h>

#include "mlkem.h"
#include "secure.h"

#ifndef FS_SECURE
#define FS_SECURE 0
#endif

volatile int mlkem_fi_armed = 0;
extern int mlkem_test_fault_count, mlkem_test_last_fault;

#define EKB MLKEM768_EK_BYTES
#define DKB MLKEM768_DK_BYTES
#define CTB MLKEM768_CT_BYTES

static uint8_t ek[EKB], dk[DKB], ct[CTB], key[32];
static const uint8_t d[32] = {1, 2, 3}, z[32] = {4, 5, 6}, m[32] = {7, 8, 9};

enum { EXPLOITED, DETECTED, NO_EFFECT, NOT_REACHED };
static const char *const NAMES[] = {"EXPLOITED", "DETECTED", "NO EFFECT", "NOT REACHED"};

typedef struct {
  int point;
  const char *fault, *attack, *counter;
} scenario_t;

static const scenario_t S[] = {
  {FI_DIFF_ZERO, "Comparison result cleared after re-encryption",
   "Modified ciphertext accepted: decapsulation returns the real key (CCA key-recovery oracle)",
   "CM-F03 second accumulator; CM-F01 second re-encryption"},
  {FI_ENC_ABORT, "Re-encryption loop left before v is compared",
   "Modification in v not seen: real key returned", "CM-F04 loop-completion check; CM-F01"},
  {FI_MASK_ZERO, "Selection mask forced to accept",
   "Real key returned for a modified ciphertext", "CM-F03 verified selection"},
  {FI_SKIP_HASH, "dk hash check skipped",
   "Corrupted decapsulation key used (FIPS 203 input check bypassed)", "CM-F06 control-flow counter"},
  {FI_DECODE_BIT, "One decoded message bit flipped (Pessl-Prokop)",
   "Valid ciphertext rejected only when the fault is effective: secret-dependent oracle",
   "CM-F01 redundant decryption; CM-F08 fault counter"},
  {FI_KEYGEN_T, "t-hat corrupted during key generation",
   "Broken key pair accepted and published", "CM-F05 pairwise consistency test"},
  {FI_ENCAPS_CT, "Ciphertext byte corrupted during encapsulation",
   "Wrong ciphertext sent: peers disagree on the key", "CM-F01 redundant encapsulation"},
  {FI_SKIP_REENC, "Whole re-encryption skipped",
   "Any ciphertext accepted: real key returned", "CM-F06 control-flow counter; CM-F04"},
};

static int run(int point)
{
  uint8_t ss[32], bad[CTB], dk2[DKB], ek2[EKB], ct2[CTB], ss2[32];
  int rc = 0;
  memcpy(bad, ct, CTB);
  mlkem_fi_armed = point;
  switch (point) {
    case FI_DIFF_ZERO:
    case FI_MASK_ZERO:
    case FI_SKIP_REENC:
      bad[0] ^= 1; /* in u */
      rc = mlkem768_decaps(ss, bad, CTB, dk, DKB);
      if (mlkem_fi_armed) return NOT_REACHED;
      if (rc == MLKEM_ERR_FAULT) return DETECTED;
      return (rc == 0 && !memcmp(ss, key, 32)) ? EXPLOITED : NO_EFFECT;
    case FI_ENC_ABORT:
      bad[CTB - 1] ^= 1; /* in v */
      rc = mlkem768_decaps(ss, bad, CTB, dk, DKB);
      if (mlkem_fi_armed) return NOT_REACHED;
      if (rc == MLKEM_ERR_FAULT) return DETECTED;
      return (rc == 0 && !memcmp(ss, key, 32)) ? EXPLOITED : NO_EFFECT;
    case FI_SKIP_HASH:
      memcpy(dk2, dk, DKB);
      dk2[DKB - 64] ^= 1; /* H(ek) */
      rc = mlkem768_decaps(ss, ct, CTB, dk2, DKB);
      if (mlkem_fi_armed) return NOT_REACHED;
      if (rc == MLKEM_ERR_FAULT) return DETECTED;
      return rc == 0 ? EXPLOITED : NO_EFFECT;
    case FI_DECODE_BIT:
      rc = mlkem768_decaps(ss, ct, CTB, dk, DKB);
      if (mlkem_fi_armed) return NOT_REACHED;
      if (rc == MLKEM_ERR_FAULT) return DETECTED;
      return (rc == 0 && memcmp(ss, key, 32)) ? EXPLOITED : NO_EFFECT;
    case FI_KEYGEN_T:
      rc = mlkem768_keypair_derand(ek2, dk2, d, z);
      if (mlkem_fi_armed) return NOT_REACHED;
      if (rc == MLKEM_ERR_FAULT) return DETECTED;
      if (rc) return NO_EFFECT;
      mlkem768_encaps_derand(ct2, ss2, ek2, EKB, m);
      mlkem768_decaps(ss, ct2, CTB, dk2, DKB);
      return memcmp(ss, ss2, 32) ? EXPLOITED : NO_EFFECT;
    case FI_ENCAPS_CT:
      rc = mlkem768_encaps_derand(ct2, ss2, ek, EKB, m);
      if (mlkem_fi_armed) return NOT_REACHED;
      if (rc == MLKEM_ERR_FAULT) return DETECTED;
      if (rc) return NO_EFFECT;
      mlkem768_decaps(ss, ct2, CTB, dk, DKB);
      return memcmp(ss, ss2, 32) ? EXPLOITED : NO_EFFECT;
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
  const char *build = FS_SECURE ? "secure (MLKEM_SECURE=1)" : "baseline (MLKEM_SECURE=0)";
  const int want = FS_SECURE ? DETECTED : EXPLOITED;

  /* Fault-free reference: key pair, ciphertext, key. */
  if (mlkem768_keypair_derand(ek, dk, d, z) || mlkem768_encaps_derand(ct, key, ek, EKB, m)) {
    fprintf(stderr, "fault-free setup failed\n");
    return 1;
  }
  {
    uint8_t ss[32], bad[CTB];
    int ok = !mlkem768_decaps(ss, ct, CTB, dk, DKB) && !memcmp(ss, key, 32);
    memcpy(bad, ct, CTB);
    bad[0] ^= 1;
    ok &= !mlkem768_decaps(ss, bad, CTB, dk, DKB) && memcmp(ss, key, 32);
    if (!ok || mlkem_test_fault_count) {
      fprintf(stderr, "fault-free decapsulation wrong (or a false alarm)\n");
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
  printf("Fault simulation, ML-KEM-768, %s\n", build);
  for (int i = 0; i < n; i++) {
    int before = mlkem_test_fault_count;
    int r = run(S[i].point);
    int hook = mlkem_test_fault_count > before;
    int pass = (r == want) && (want != DETECTED || hook);
    bad_count += !pass;
    printf("  %d. %-50s %-11s %s\n", i + 1, S[i].fault, NAMES[r], pass ? "ok" : "UNEXPECTED");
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
