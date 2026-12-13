/*
 * Low-memory ML-DSA (FIPS 204) for embedded targets.
 *
 * Each parameter set is compiled from the same source (src/mldsa/mldsa.c)
 * with MLDSA_PS = 44, 65 or 87, which prefixes its functions with mldsa44_,
 * mldsa65_ or mldsa87_. The functions that do not depend on the parameter set
 * (mldsa_mu_*, mldsa_tr_from_pk) live in src/mldsa/mldsa_shared.c.
 *
 * Memory model: the caller owns every key, message and signature buffer; the
 * library keeps no state between calls, uses no heap and no writable globals.
 * The secret key and the public key may be in flash. The matrix A is never
 * stored, the secret vectors are read packed from the secret key, the mask y
 * is regenerated when needed and the message is hashed as it arrives, so the
 * stack holds at most three 1 KB polynomials (see docs/mldsa-design.pdf).
 *
 * Return codes: 0 on success (or, for verification, a valid signature);
 *   MLDSA_ERR_LENGTH    a wrong input length (key, signature, context > 255);
 *   MLDSA_ERR_INPUT     a secret key whose s1 or s2 is out of range;
 *   MLDSA_ERR_VERIFY    the signature does not verify (including a malformed
 *                       hint encoding or a too-large z);
 *   MLDSA_ERR_ATTEMPTS  signing gave up after MLDSA_MAX_ATTEMPTS rejections
 *                       (probability far below 2^-128 with the default);
 *   MLDSA_ERR_FAULT     secure build only: a countermeasure detected a fault.
 * On any error the signature buffer is wiped.
 *
 * Randomness: rnd is the 32-byte signing randomness of FIPS 204 (Algorithm 2,
 * line 5). Pass 32 fresh random bytes for hedged signing (recommended: it
 * defeats the fault attacks on deterministic signing) or NULL for the
 * deterministic variant. Key generation takes the 32-byte seed xi.
 */
#ifndef MLDSA_H
#define MLDSA_H

#include <stddef.h>
#include <stdint.h>
#include "pqc_keccak.h"

#ifdef __cplusplus
extern "C" {
#endif

#define MLDSA_ERR_LENGTH   (-1)
#define MLDSA_ERR_INPUT    (-2)
#define MLDSA_ERR_FAULT    (-3)
#define MLDSA_ERR_ATTEMPTS (-4)
#define MLDSA_ERR_VERIFY   (-5)

#define MLDSA_SEED_BYTES 32  /* xi and rnd */
#define MLDSA_TR_BYTES   64
#define MLDSA_MU_BYTES   64

#define MLDSA44_PK_BYTES  1312
#define MLDSA44_SK_BYTES  2560
#define MLDSA44_SIG_BYTES 2420
#define MLDSA65_PK_BYTES  1952
#define MLDSA65_SK_BYTES  4032
#define MLDSA65_SIG_BYTES 3309
#define MLDSA87_PK_BYTES  2592
#define MLDSA87_SK_BYTES  4896
#define MLDSA87_SIG_BYTES 4627

/* Streaming hash of the message representative mu = H(tr || M', 64), so a
 * message never has to be held in RAM. tr = H(pk, 64) is stored in the secret
 * key (bytes 64..127) and can be computed from the public key with
 * mldsa_tr_from_pk. */
typedef pqc_keccak_t mldsa_mu_t;

void mldsa_tr_from_pk(uint8_t tr[64], const uint8_t *pk, size_t pk_len);
/* Internal interface (M' supplied by the caller): absorbs tr only. */
void mldsa_mu_init(mldsa_mu_t *st, const uint8_t tr[64]);
/* Pure ML-DSA: absorbs tr || 0 || |ctx| || ctx. Fails if |ctx| > 255. */
int mldsa_mu_init_pure(mldsa_mu_t *st, const uint8_t tr[64], const uint8_t *ctx, size_t ctx_len);
/* HashML-DSA: absorbs tr || 1 || |ctx| || ctx || OID || PH(M); the caller
 * hashes the message with the hash function named by the DER-encoded OID. */
int mldsa_mu_init_prehash(mldsa_mu_t *st, const uint8_t tr[64], const uint8_t *ctx,
                          size_t ctx_len, const uint8_t *oid, size_t oid_len,
                          const uint8_t *ph, size_t ph_len);
void mldsa_mu_update(mldsa_mu_t *st, const uint8_t *in, size_t n);
void mldsa_mu_final(mldsa_mu_t *st, uint8_t mu[64]);

#define MLDSA_DECLARE_API(ps, PK, SK, SIG)                                              \
  /* ML-DSA.KeyGen_internal(xi). */                                                      \
  int mldsa##ps##_keypair_internal(uint8_t pk[PK], uint8_t sk[SK], const uint8_t xi[32]);\
  /* Signing from mu (external mu, or the end of a streamed message). */                 \
  int mldsa##ps##_sign_mu(uint8_t sig[SIG], const uint8_t mu[64], const uint8_t *rnd,    \
                          const uint8_t *sk, size_t sk_len);                             \
  /* ML-DSA.Sign: pure ML-DSA with a context string (may be empty). */                   \
  int mldsa##ps##_sign(uint8_t sig[SIG], const uint8_t *m, size_t m_len,                 \
                       const uint8_t *ctx, size_t ctx_len, const uint8_t *rnd,           \
                       const uint8_t *sk, size_t sk_len);                                \
  /* ML-DSA.Sign_internal: M' given as it is. */                                         \
  int mldsa##ps##_sign_internal(uint8_t sig[SIG], const uint8_t *mp, size_t mp_len,      \
                                const uint8_t *rnd, const uint8_t *sk, size_t sk_len);   \
  /* HashML-DSA.Sign: the caller supplies PH(M) and the hash function's OID. */          \
  int mldsa##ps##_sign_prehash(uint8_t sig[SIG], const uint8_t *ph, size_t ph_len,       \
                               const uint8_t *oid, size_t oid_len, const uint8_t *ctx,   \
                               size_t ctx_len, const uint8_t *rnd, const uint8_t *sk,    \
                               size_t sk_len);                                           \
  /* Verification counterparts. 0 = valid signature. */                                  \
  int mldsa##ps##_verify_mu(const uint8_t *sig, size_t sig_len, const uint8_t mu[64],    \
                            const uint8_t *pk, size_t pk_len);                           \
  int mldsa##ps##_verify(const uint8_t *sig, size_t sig_len, const uint8_t *m,           \
                         size_t m_len, const uint8_t *ctx, size_t ctx_len,               \
                         const uint8_t *pk, size_t pk_len);                              \
  int mldsa##ps##_verify_internal(const uint8_t *sig, size_t sig_len, const uint8_t *mp, \
                                  size_t mp_len, const uint8_t *pk, size_t pk_len);      \
  int mldsa##ps##_verify_prehash(const uint8_t *sig, size_t sig_len, const uint8_t *ph,  \
                                 size_t ph_len, const uint8_t *oid, size_t oid_len,      \
                                 const uint8_t *ctx, size_t ctx_len, const uint8_t *pk,  \
                                 size_t pk_len);                                         \
  /* Secret-key check: length, and s1, s2 within [-eta, eta]. Signing runs it too. */    \
  int mldsa##ps##_check_sk(const uint8_t *sk, size_t sk_len);

MLDSA_DECLARE_API(44, MLDSA44_PK_BYTES, MLDSA44_SK_BYTES, MLDSA44_SIG_BYTES)
MLDSA_DECLARE_API(65, MLDSA65_PK_BYTES, MLDSA65_SK_BYTES, MLDSA65_SIG_BYTES)
MLDSA_DECLARE_API(87, MLDSA87_PK_BYTES, MLDSA87_SK_BYTES, MLDSA87_SIG_BYTES)

#ifdef __cplusplus
}
#endif
#endif
