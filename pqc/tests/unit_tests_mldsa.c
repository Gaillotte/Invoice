/* Unit tests for the ML-DSA arithmetic and hashing under the streamed
 * implementation: the zeta table, Montgomery and reduction ranges, NTT round
 * trip, NTT-domain multiplication against schoolbook negacyclic
 * convolution, CCTV's accumulated field-operation test (Power2Round,
 * Decompose, HighBits, LowBits, UseHint for every r in Z_q and both gamma2),
 * and the streaming mu interface against one-shot hashing.
 * Prints one line per check and "unit tests: N passed, M failed". */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "fips202.h"
#include "mldsa.h"
#include "mldsa_arith.h"

void mldsa_field_44(int32_t r, int32_t out[4]);
void mldsa_field_65(int32_t r, int32_t out[4]);

static int passed, failed;

static void check(int ok, const char *name)
{
  printf("%-62s %s\n", name, ok ? "PASS" : "FAIL");
  if (ok) passed++; else failed++;
}

static int32_t modq(int64_t a)
{
  a %= MLDSA_Q;
  return (int32_t)(a < 0 ? a + MLDSA_Q : a);
}

static int64_t powq(int64_t b, unsigned e)
{
  int64_t r = 1;
  b %= MLDSA_Q;
  while (e) {
    if (e & 1) r = r * b % MLDSA_Q;
    b = b * b % MLDSA_Q;
    e >>= 1;
  }
  return r;
}

static unsigned brv8(unsigned k)
{
  unsigned r = 0;
  for (int i = 0; i < 8; i++) r |= ((k >> i) & 1) << (7 - i);
  return r;
}

static uint32_t rng = 12345;
static int32_t rnd_q(void)
{
  rng = rng * 1103515245u + 12345u;
  uint32_t x = rng >> 8;
  rng = rng * 1103515245u + 12345u;
  x ^= rng << 8;
  return (int32_t)(x % MLDSA_Q);
}

static void test_zetas(void)
{
  int ok = 1;
  for (unsigned k = 1; k < 256; k++) {
    int32_t want = modq(powq(1753, brv8(k)) * ((int64_t)1 << 32));
    if (want > MLDSA_Q / 2) want -= MLDSA_Q;
    ok &= mldsa_zetas[k] == want;
  }
  check(ok, "zetas[k] = 1753^brv8(k) * 2^32 mod q (centred), k = 1..255");
  check(powq(1753, 256) == MLDSA_Q - 1 && powq(1753, 512) == 1, "1753 is a primitive 512th root of unity");
}

static void test_reduce(void)
{
  int ok = 1;
  for (int i = 0; i < 200000; i++) {
    int64_t a = ((int64_t)rnd_q() - MLDSA_Q / 2) * (int64_t)rnd_q() * 32;
    int32_t m = mldsa_mont(a);
    ok &= m > -MLDSA_Q && m < MLDSA_Q && modq((int64_t)m << 32) == modq(a);
  }
  check(ok, "mont(a) = a * 2^-32 mod q, in (-q, q), 200,000 random a");
  ok = 1;
  for (int64_t a = -(1LL << 31); a <= (1LL << 31) - (1 << 22) - 1; a += 7919) {
    int32_t r = mldsa_reduce32((int32_t)a);
    ok &= r >= -6283008 && r <= 6283008 && modq(r) == modq(a);
  }
  check(ok, "reduce32 range and value over its input range (step 7919)");
  ok = 1;
  for (int32_t a = -MLDSA_Q * 2; a < MLDSA_Q * 2; a += 997) ok &= mldsa_freeze(a) == modq(a);
  check(ok, "freeze(a) = a mod q in [0, q)");
  ok = 1;
  for (int32_t a = 0; a < 1 << 20; a += 3)
    for (int32_t b = 0; b < 1 << 20; b += 65537) ok &= mldsa_ge(a, b) == (uint32_t)(a >= b);
  check(ok, "ge(a, b) branch-free comparison");
}

static void test_ntt(void)
{
  int32_t a[256], b[256], c[256], ref[256], x[256];
  int ok = 1;
  for (int t = 0; t < 20; t++) {
    for (int i = 0; i < 256; i++) a[i] = x[i] = rnd_q() - MLDSA_Q / 2;
    mldsa_ntt(a);
    mldsa_poly_reduce(a);
    mldsa_invntt_tomont(a);
    for (int i = 0; i < 256; i++) ok &= modq(a[i]) == modq((int64_t)x[i] << 32);
  }
  check(ok, "invntt_tomont(ntt(a)) = a * 2^32 mod q, 20 random polynomials");

  ok = 1;
  for (int t = 0; t < 5; t++) {
    for (int i = 0; i < 256; i++) {
      a[i] = rnd_q() - MLDSA_Q / 2;
      b[i] = rnd_q() - MLDSA_Q / 2;
    }
    for (int i = 0; i < 256; i++) ref[i] = 0;
    for (int i = 0; i < 256; i++)
      for (int j = 0; j < 256; j++) {
        int64_t p = (int64_t)a[i] * b[j] % MLDSA_Q;
        int k = i + j;
        if (k >= 256) ref[k - 256] = modq(ref[k - 256] - p);
        else ref[k] = modq(ref[k] + p);
      }
    memcpy(c, a, sizeof c);
    mldsa_ntt(c);
    mldsa_ntt(b);
    for (int i = 0; i < 256; i++) c[i] = mldsa_mont((int64_t)c[i] * b[i]);
    mldsa_invntt_tomont(c);
    for (int i = 0; i < 256; i++) ok &= modq(c[i]) == ref[i];
  }
  check(ok, "NTT product = schoolbook product in Z_q[X]/(X^256 + 1)");
}

/* CCTV ML-DSA/accumulated "Field operation tests". */
static void put_line(keccak_t *k, int32_t v)
{
  char buf[16];
  int n = snprintf(buf, sizeof buf, "%ld\n", (long)v);
  pqc_keccak_absorb(k, (const uint8_t *)buf, (size_t)n);
}

static void test_field(void)
{
  static const char want[] = "f930663417278156ab05d940294a77210a809c924d8ab63ec72f4526247602c7";
  keccak_t k;
  uint8_t out[32];
  char got[65];
  int32_t f[4];
  pqc_keccak_init(&k, SHAKE128_RATE);
  for (int32_t r = 0; r < MLDSA_Q; r++) {
    int32_t c = r > (MLDSA_Q - 1) / 2 ? r - MLDSA_Q : r;
    int32_t r1 = (r + (1 << 12) - 1) >> 13, r0 = r - (r1 << 13);
    put_line(&k, c);
    put_line(&k, c < 0 ? -c : c);
    put_line(&k, r1);
    put_line(&k, r0 < 0 ? r0 + MLDSA_Q : r0);
    mldsa_field_44(r, f);
    for (int i = 0; i < 4; i++) put_line(&k, f[i]);
    mldsa_field_65(r, f);
    for (int i = 0; i < 4; i++) put_line(&k, f[i]);
  }
  pqc_keccak_finalize(&k, DS_SHAKE);
  pqc_keccak_squeeze(&k, out, 32);
  for (int i = 0; i < 32; i++) snprintf(got + 2 * i, 3, "%02x", out[i]);
  check(!strcmp(got, want), "CCTV field test: Power2Round, Decompose, UseHint, all r in Z_q");
}

static void test_mu(void)
{
  uint8_t tr[64], m[300], ctx[7] = "context", mu1[64], mu2[64];
  mldsa_mu_t st;
  keccak_t k;
  for (int i = 0; i < 64; i++) tr[i] = (uint8_t)i;
  for (int i = 0; i < 300; i++) m[i] = (uint8_t)(i * 3);
  /* one shot: H(tr || 0 || 7 || ctx || M) */
  pqc_keccak_init(&k, SHAKE256_RATE);
  pqc_keccak_absorb(&k, tr, 64);
  pqc_keccak_absorb(&k, (const uint8_t *)"\0\7", 2);
  pqc_keccak_absorb(&k, ctx, 7);
  pqc_keccak_absorb(&k, m, 300);
  pqc_keccak_finalize(&k, DS_SHAKE);
  pqc_keccak_squeeze(&k, mu1, 64);
  mldsa_mu_init_pure(&st, tr, ctx, 7);
  for (int i = 0; i < 300; i += 13) mldsa_mu_update(&st, m + i, 300 - i < 13 ? 300 - i : 13);
  mldsa_mu_final(&st, mu2);
  check(!memcmp(mu1, mu2, 64), "streamed mu (13-byte chunks) = one-shot H(tr || 0 || len || ctx || M)");
  {
    static uint8_t big[256];
    check(mldsa_mu_init_pure(&st, tr, big, 256) == MLDSA_ERR_LENGTH, "context of 256 bytes refused");
  }
}

int main(void)
{
  test_zetas();
  test_reduce();
  test_ntt();
  test_mu();
  test_field();
  printf("unit tests: %d passed, %d failed\n", passed, failed);
  return failed ? 1 : 0;
}
