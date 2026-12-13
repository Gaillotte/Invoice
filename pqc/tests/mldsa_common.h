/* Shared by the ML-DSA test programs (run_vectors_mldsa, kpi_bench_mldsa):
 * the table of the three parameter sets and one dispatcher per message
 * interface. Host-side test code only. */
#ifndef MLDSA_TEST_COMMON_H
#define MLDSA_TEST_COMMON_H

#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "mldsa.h"

typedef struct {
  const char *name;
  size_t pk_len, sk_len, sig_len;
  int (*keypair)(uint8_t *, uint8_t *, const uint8_t *);
  int (*sign_mu)(uint8_t *, const uint8_t *, const uint8_t *, const uint8_t *, size_t);
  int (*sign)(uint8_t *, const uint8_t *, size_t, const uint8_t *, size_t, const uint8_t *,
              const uint8_t *, size_t);
  int (*sign_internal)(uint8_t *, const uint8_t *, size_t, const uint8_t *, const uint8_t *,
                       size_t);
  int (*sign_prehash)(uint8_t *, const uint8_t *, size_t, const uint8_t *, size_t,
                      const uint8_t *, size_t, const uint8_t *, const uint8_t *, size_t);
  int (*verify_mu)(const uint8_t *, size_t, const uint8_t *, const uint8_t *, size_t);
  int (*verify)(const uint8_t *, size_t, const uint8_t *, size_t, const uint8_t *, size_t,
                const uint8_t *, size_t);
  int (*verify_internal)(const uint8_t *, size_t, const uint8_t *, size_t, const uint8_t *,
                         size_t);
  int (*verify_prehash)(const uint8_t *, size_t, const uint8_t *, size_t, const uint8_t *,
                        size_t, const uint8_t *, size_t, const uint8_t *, size_t);
  int (*check_sk)(const uint8_t *, size_t);
} dsa_api_t;

#define DSA_API(ps)                                                                       \
  {"ML-DSA-" #ps, MLDSA##ps##_PK_BYTES, MLDSA##ps##_SK_BYTES, MLDSA##ps##_SIG_BYTES,      \
   mldsa##ps##_keypair_internal, mldsa##ps##_sign_mu, mldsa##ps##_sign,                   \
   mldsa##ps##_sign_internal, mldsa##ps##_sign_prehash, mldsa##ps##_verify_mu,            \
   mldsa##ps##_verify, mldsa##ps##_verify_internal, mldsa##ps##_verify_prehash,           \
   mldsa##ps##_check_sk}

static const dsa_api_t DSA_APIS[3] = {DSA_API(44), DSA_API(65), DSA_API(87)};

#define DSA_MAX_PK MLDSA87_PK_BYTES
#define DSA_MAX_SK MLDSA87_SK_BYTES
#define DSA_MAX_SIG MLDSA87_SIG_BYTES

static inline const dsa_api_t *dsa_api_for(const char *ps)
{
  for (int i = 0; i < 3; i++)
    if (strcmp(DSA_APIS[i].name, ps) == 0) return &DSA_APIS[i];
  return NULL;
}

/* Message input of one call, by interface. */
typedef enum { IF_INTERNAL, IF_PURE, IF_PREHASH, IF_MU } dsa_iface_t;

typedef struct {
  dsa_iface_t iface;
  const uint8_t *msg, *ctx, *oid, *ph, *mu;
  size_t msg_len, ctx_len, oid_len, ph_len;
} dsa_msg_t;

static inline int dsa_sign(const dsa_api_t *a, uint8_t *sig, const dsa_msg_t *m,
                           const uint8_t *rnd, const uint8_t *sk, size_t sk_len)
{
  switch (m->iface) {
    case IF_INTERNAL: return a->sign_internal(sig, m->msg, m->msg_len, rnd, sk, sk_len);
    case IF_PURE: return a->sign(sig, m->msg, m->msg_len, m->ctx, m->ctx_len, rnd, sk, sk_len);
    case IF_PREHASH:
      return a->sign_prehash(sig, m->ph, m->ph_len, m->oid, m->oid_len, m->ctx, m->ctx_len, rnd,
                             sk, sk_len);
    default: return a->sign_mu(sig, m->mu, rnd, sk, sk_len);
  }
}

static inline int dsa_verify(const dsa_api_t *a, const uint8_t *sig, size_t sig_len,
                             const dsa_msg_t *m, const uint8_t *pk, size_t pk_len)
{
  switch (m->iface) {
    case IF_INTERNAL: return a->verify_internal(sig, sig_len, m->msg, m->msg_len, pk, pk_len);
    case IF_PURE: return a->verify(sig, sig_len, m->msg, m->msg_len, m->ctx, m->ctx_len, pk, pk_len);
    case IF_PREHASH:
      return a->verify_prehash(sig, sig_len, m->ph, m->ph_len, m->oid, m->oid_len, m->ctx,
                               m->ctx_len, pk, pk_len);
    default: return a->verify_mu(sig, sig_len, m->mu, pk, pk_len);
  }
}

#endif
