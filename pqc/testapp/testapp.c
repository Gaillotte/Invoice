/*
 * TESTAPP: a small application on top of libpqc that checks ML-KEM and
 * ML-DSA with a few known-answer vectors, without the test-vector databases.
 *
 * It uses only the public API (pqc.h). The vectors are embedded in
 * testapp_vectors.h (official KAT chains; large values as SHA3-256 digests),
 * and the digests are recomputed with TESTAPP's own SHA3 (sha3_ref.c), so the
 * library never checks itself. Build it against any variant of the library
 * (pqc, pqc_balanced, pqc_secure, pqc_v2, pqc_v2_secure): the results must be
 * the same.
 *
 * Per ML-KEM parameter set, 2 chains: keygen(d, z), the ek and dk checks,
 * encaps(ek, m), decaps; then two negative tests: implicit rejection of a
 * modified ciphertext (the key must be SHAKE256(z || c', 32), computed here)
 * and an encapsulation key with a coefficient >= q (must be refused).
 * Per ML-DSA parameter set, 4 chains (pure deterministic, pure hedged,
 * HashML-DSA, internal): keygen(xi), sign, verify; then negative tests: a
 * modified signature and a modified context or message must not verify, and a
 * context of 256 bytes must be refused.
 *
 * Usage: testapp [--verbose]. Exit code 0 if every check passed.
 */
#include <stdio.h>
#include <string.h>

#include "pqc.h"
#include "sha3_ref.h"
#include "testapp_vectors.h"

#ifndef TESTAPP_VARIANT
#define TESTAPP_VARIANT "unnamed"
#endif

extern int testapp_fault_count;

static int verbose, checks, failures;

/* Records one check; prints it when it fails, or always with --verbose. */
static void check(int ok, const char *what, const char *step)
{
  checks++;
  if (!ok)
    failures++;
  if (!ok || verbose)
    printf("    %s  %-38s %s\n", ok ? "pass" : "FAIL", what, step);
}

static int digest_is(const uint8_t *buf, size_t n, const uint8_t want[32])
{
  uint8_t d[32];
  sha3ref_256(d, buf, n);
  return memcmp(d, want, 32) == 0;
}

/* ------------------------------------------------------------------ ML-KEM */
typedef struct {
  int k;
  size_t ek_len, dk_len, ct_len;
  int (*keypair)(uint8_t *, uint8_t *, const uint8_t *, const uint8_t *);
  int (*encaps)(uint8_t *, uint8_t *, const uint8_t *, size_t, const uint8_t *);
  int (*decaps)(uint8_t *, const uint8_t *, size_t, const uint8_t *, size_t);
  int (*check_ek)(const uint8_t *, size_t);
  int (*check_dk)(const uint8_t *, size_t);
} kem_api_t;

static const kem_api_t KEM[] = {
  {512, MLKEM512_EK_BYTES, MLKEM512_DK_BYTES, MLKEM512_CT_BYTES, mlkem512_keypair_derand,
   mlkem512_encaps_derand, mlkem512_decaps, mlkem512_check_ek, mlkem512_check_dk},
  {768, MLKEM768_EK_BYTES, MLKEM768_DK_BYTES, MLKEM768_CT_BYTES, mlkem768_keypair_derand,
   mlkem768_encaps_derand, mlkem768_decaps, mlkem768_check_ek, mlkem768_check_dk},
  {1024, MLKEM1024_EK_BYTES, MLKEM1024_DK_BYTES, MLKEM1024_CT_BYTES, mlkem1024_keypair_derand,
   mlkem1024_encaps_derand, mlkem1024_decaps, mlkem1024_check_ek, mlkem1024_check_dk},
};

static uint8_t ek[MLKEM1024_EK_BYTES], dk[MLKEM1024_DK_BYTES], ct[MLKEM1024_CT_BYTES];

static void kem_test(const kem_vec_t *v)
{
  const kem_api_t *api = NULL;
  for (size_t i = 0; i < sizeof KEM / sizeof KEM[0]; i++)
    if (KEM[i].k == v->k)
      api = &KEM[i];
  char what[64];
  snprintf(what, sizeof what, "ML-KEM-%-5d KAT #%d", v->k, v->test);
  int f0 = failures;
  uint8_t ss[32], ss2[32], want[32];

  check(api->keypair(ek, dk, v->d, v->z) == 0, what, "keygen returns 0");
  check(digest_is(ek, api->ek_len, v->ek_h), what, "keygen: ek = expected");
  check(digest_is(dk, api->dk_len, v->dk_h), what, "keygen: dk = expected");
  check(api->check_ek(ek, api->ek_len) == 0, what, "ek passes the input check");
  check(api->check_dk(dk, api->dk_len) == 0, what, "dk passes the input check");
  check(api->encaps(ct, ss, ek, api->ek_len, v->m) == 0, what, "encaps returns 0");
  check(digest_is(ct, api->ct_len, v->c_h), what, "encaps: ciphertext = expected");
  check(memcmp(ss, v->ss, 32) == 0, what, "encaps: shared key = expected");
  check(api->decaps(ss2, ct, api->ct_len, dk, api->dk_len) == 0, what, "decaps returns 0");
  check(memcmp(ss2, v->ss, 32) == 0, what, "decaps: shared key = expected");

  /* Implicit rejection: a modified ciphertext gives K = SHAKE256(z || c', 32). */
  ct[0] ^= 1;
  sha3ref_t st;
  sha3ref_init(&st, 136, 0x1f);
  sha3ref_absorb(&st, v->z, 32);
  sha3ref_absorb(&st, ct, api->ct_len);
  sha3ref_squeeze(&st, want, 32);
  check(api->decaps(ss2, ct, api->ct_len, dk, api->dk_len) == 0, what,
        "modified ciphertext: decaps returns 0");
  check(memcmp(ss2, want, 32) == 0, what, "modified ciphertext: implicit rejection key");
  ct[0] ^= 1;

  /* An encapsulation key with a coefficient >= q must be refused. */
  ek[0] = 0xff;
  ek[1] |= 0x0f; /* first 12-bit coefficient = 4095 */
  check(api->check_ek(ek, api->ek_len) != 0, what, "ek with coefficient >= q: check fails");
  check(api->encaps(ct, ss, ek, api->ek_len, v->m) == MLKEM_ERR_INPUT, what,
        "ek with coefficient >= q: encaps refuses");

  printf("  %s  %-27s %s\n", failures == f0 ? "PASS" : "FAIL", what,
         "keygen, encaps, decaps, implicit rejection, ek check");
}

/* ------------------------------------------------------------------ ML-DSA */
typedef struct {
  int ps;
  size_t pk_len, sk_len, sig_len;
  int (*keypair)(uint8_t *, uint8_t *, const uint8_t *);
  int (*sign)(uint8_t *, const uint8_t *, size_t, const uint8_t *, size_t, const uint8_t *,
              const uint8_t *, size_t);
  int (*sign_prehash)(uint8_t *, const uint8_t *, size_t, const uint8_t *, size_t,
                      const uint8_t *, size_t, const uint8_t *, const uint8_t *, size_t);
  int (*sign_internal)(uint8_t *, const uint8_t *, size_t, const uint8_t *, const uint8_t *,
                       size_t);
  int (*verify)(const uint8_t *, size_t, const uint8_t *, size_t, const uint8_t *, size_t,
                const uint8_t *, size_t);
  int (*verify_prehash)(const uint8_t *, size_t, const uint8_t *, size_t, const uint8_t *,
                        size_t, const uint8_t *, size_t, const uint8_t *, size_t);
  int (*verify_internal)(const uint8_t *, size_t, const uint8_t *, size_t, const uint8_t *,
                         size_t);
} dsa_api_t;

#define DSA_API(ps)                                                                        \
  {ps, MLDSA##ps##_PK_BYTES, MLDSA##ps##_SK_BYTES, MLDSA##ps##_SIG_BYTES,                  \
   mldsa##ps##_keypair_internal, mldsa##ps##_sign, mldsa##ps##_sign_prehash,               \
   mldsa##ps##_sign_internal, mldsa##ps##_verify, mldsa##ps##_verify_prehash,              \
   mldsa##ps##_verify_internal}

static const dsa_api_t DSA[] = {DSA_API(44), DSA_API(65), DSA_API(87)};

static uint8_t pk[MLDSA87_PK_BYTES], sk[MLDSA87_SK_BYTES], sig[MLDSA87_SIG_BYTES];

/* Signs or verifies v's message through the interface the vector names. */
static int dsa_sign(const dsa_api_t *a, const dsa_vec_t *v, const uint8_t *ctx)
{
  const uint8_t *rnd = v->deterministic ? NULL : v->rnd;
  if (strcmp(v->iface, "prehash") == 0)
    return a->sign_prehash(sig, v->msg, v->msg_len, v->oid, v->oid_len, ctx, v->ctx_len, rnd,
                           sk, a->sk_len);
  if (strcmp(v->iface, "internal") == 0)
    return a->sign_internal(sig, v->msg, v->msg_len, rnd, sk, a->sk_len);
  return a->sign(sig, v->msg, v->msg_len, ctx, v->ctx_len, rnd, sk, a->sk_len);
}

static int dsa_verify(const dsa_api_t *a, const dsa_vec_t *v, const uint8_t *msg,
                      const uint8_t *ctx)
{
  if (strcmp(v->iface, "prehash") == 0)
    return a->verify_prehash(sig, a->sig_len, msg, v->msg_len, v->oid, v->oid_len, ctx,
                             v->ctx_len, pk, a->pk_len);
  if (strcmp(v->iface, "internal") == 0)
    return a->verify_internal(sig, a->sig_len, msg, v->msg_len, pk, a->pk_len);
  return a->verify(sig, a->sig_len, msg, v->msg_len, ctx, v->ctx_len, pk, a->pk_len);
}

static void dsa_test(const dsa_vec_t *v)
{
  const dsa_api_t *api = NULL;
  for (size_t i = 0; i < sizeof DSA / sizeof DSA[0]; i++)
    if (DSA[i].ps == v->ps)
      api = &DSA[i];
  char what[64], how[96];
  snprintf(what, sizeof what, "ML-DSA-%-5d KAT #%d %s", v->ps, v->test, v->iface);
  snprintf(how, sizeof how, "keygen, %s sign%s%s, verify, negative tests",
           v->deterministic ? "deterministic" : "hedged", v->hash_alg ? " with " : "",
           v->hash_alg ? v->hash_alg : "");
  int f0 = failures;
  uint8_t ctx2[32], msg2[64];

  check(api->keypair(pk, sk, v->xi) == 0, what, "keygen returns 0");
  check(digest_is(pk, api->pk_len, v->pk_h), what, "keygen: pk = expected");
  check(digest_is(sk, api->sk_len, v->sk_h), what, "keygen: sk = expected");
  check(dsa_sign(api, v, v->ctx) == 0, what, "sign returns 0");
  check(digest_is(sig, api->sig_len, v->sig_h), what, "sign: signature = expected");
  check(dsa_verify(api, v, v->msg, v->ctx) == 0, what, "verify accepts the signature");

  /* A modified message or context must not verify. */
  memcpy(msg2, v->msg, v->msg_len);
  memcpy(ctx2, v->ctx, sizeof ctx2);
  if (strcmp(v->iface, "internal") == 0)
    msg2[0] ^= 1;
  else
    ctx2[0] ^= 1;
  check(dsa_verify(api, v, msg2, ctx2) == MLDSA_ERR_VERIFY, what,
        strcmp(v->iface, "internal") == 0 ? "modified message is rejected"
                                          : "modified context is rejected");

  /* A modified signature (one bit of z) must not verify. */
  sig[api->sig_len / 2] ^= 0x10;
  check(dsa_verify(api, v, v->msg, v->ctx) == MLDSA_ERR_VERIFY, what,
        "modified signature is rejected");
  sig[api->sig_len / 2] ^= 0x10;

  /* Pure ML-DSA allows contexts of at most 255 bytes. */
  if (strcmp(v->iface, "pure") == 0 && v->deterministic) {
    static const uint8_t big[256];
    check(api->sign(sig, v->msg, v->msg_len, big, sizeof big, NULL, sk, api->sk_len) ==
              MLDSA_ERR_LENGTH,
          what, "256-byte context is refused");
  }

  printf("  %s  %-27s %s\n", failures == f0 ? "PASS" : "FAIL", what, how);
}

int main(int argc, char **argv)
{
  for (int i = 1; i < argc; i++) {
    if (strcmp(argv[i], "--verbose") == 0 || strcmp(argv[i], "-v") == 0) {
      verbose = 1;
    } else {
      printf("usage: %s [--verbose]\n", argv[0]);
      return strcmp(argv[i], "--help") == 0 ? 0 : 2;
    }
  }

  /* The app's own SHA3 must be right before it judges anything. */
  static const uint8_t abc_h[32] = {
    0x3a, 0x98, 0x5d, 0xa7, 0x4f, 0xe2, 0x25, 0xb2, 0x04, 0x5c, 0x17, 0x2d, 0x6b, 0xd3, 0x90,
    0xbd, 0x85, 0x5f, 0x08, 0x6e, 0x3e, 0x9d, 0x52, 0x5b, 0x46, 0xbf, 0xe2, 0x45, 0x11, 0x43,
    0x15, 0x32};
  printf("TESTAPP: ML-KEM and ML-DSA known-answer tests, library variant: %s\n\n",
         TESTAPP_VARIANT);
  check(digest_is((const uint8_t *)"abc", 3, abc_h), "SHA3-256(\"abc\")", "self-test");

  printf("ML-KEM (FIPS 203)\n");
  for (size_t i = 0; i < KEM_VEC_COUNT; i++)
    kem_test(&KEM_VECS[i]);
  printf("\nML-DSA (FIPS 204)\n");
  for (size_t i = 0; i < DSA_VEC_COUNT; i++)
    dsa_test(&DSA_VECS[i]);

  /* The secure builds must not have seen a fault in a normal run. */
  check(testapp_fault_count == 0, "fault hook", "never called");

  printf("\nTESTAPP %s: %d of %d checks passed (%u ML-KEM and %u ML-DSA vectors)\n",
         failures ? "FAILED" : "PASSED", checks - failures, checks, (unsigned)KEM_VEC_COUNT,
         (unsigned)DSA_VEC_COUNT);
  return failures ? 1 : 0;
}
