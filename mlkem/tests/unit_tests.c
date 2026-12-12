/* Unit tests for the primitives under the streamed ML-KEM:
 * Keccak/SHA-3 known answers (incremental and byte-wise), the twiddle table,
 * exhaustive Compress/Decompress, Barrett/Montgomery ranges, NTT round trip
 * and NTT-domain multiplication against schoolbook negacyclic convolution.
 * Prints one line per check and "unit tests: N passed, M failed". */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "arith.h"
#include "fips202.h"

static int passed, failed;

static void check(int ok, const char *name)
{
  printf("%-58s %s\n", name, ok ? "PASS" : "FAIL");
  if (ok) passed++; else failed++;
}

static int hexeq(const uint8_t *b, size_t n, const char *hex)
{
  char buf[3];
  if (strlen(hex) != 2 * n) return 0;
  for (size_t i = 0; i < n; i++) {
    snprintf(buf, sizeof buf, "%02x", b[i]);
    if (buf[0] != hex[2 * i] || buf[1] != hex[2 * i + 1]) return 0;
  }
  return 1;
}

static void hash(uint8_t *out, size_t outlen, unsigned rate, uint8_t ds,
                 const uint8_t *in, size_t n, size_t chunk)
{
  keccak_t k;
  mlkem_keccak_init(&k, rate);
  for (size_t i = 0; i < n; i += chunk)
    mlkem_keccak_absorb(&k, in + i, (n - i < chunk) ? n - i : chunk);
  mlkem_keccak_finalize(&k, ds);
  mlkem_keccak_squeeze(&k, out, outlen);
}

static void test_keccak(void)
{
  uint8_t msg[512], out[300];
  for (int i = 0; i < 512; i++) msg[i] = (uint8_t)i;

  hash(out, 32, SHA3_256_RATE, DS_SHA3, msg, 0, 1);
  check(hexeq(out, 32, "a7ffc6f8bf1ed76651c14756a061d662f580ff4de43b49fa82d80a4b80f8434a"),
        "SHA3-256(empty)");
  hash(out, 16, SHAKE128_RATE, DS_SHAKE, msg, 0, 1);
  check(hexeq(out, 16, "7f9c2ba4e88f827d616045507605853e"), "SHAKE128(empty) first 16 bytes");

  size_t chunks[3] = {512, 1, 37};
  for (int c = 0; c < 3; c++) {
    char name[80];
    hash(out, 32, SHA3_256_RATE, DS_SHA3, msg, 512, chunks[c]);
    snprintf(name, sizeof name, "SHA3-256(512 B), absorbed in %zu-byte chunks", chunks[c]);
    check(hexeq(out, 32, "d4728ea5e9f3819f2b4760151a8f802dbe9f941fd6fb59b3715892436555772a"), name);
  }
  hash(out, 64, SHA3_512_RATE, DS_SHA3, msg, 512, 512);
  check(hexeq(out, 64, "584cc702c2229a0abc789bfa64b4271fb8f0bb78671588b9ef1d093ea3d472584c6d43b5683359472f441b33856f682859f0c3954b56808fd1fba0b59c9d1954"),
        "SHA3-512(512 B)");
  hash(out, 200, SHAKE128_RATE, DS_SHAKE, msg, 512, 512);
  check(hexeq(out, 200, "8890ed204d2289e172e9ae68481823770820908060a4df3351a3f184ebb6dd0f9d231560680f2c658ac48497adb5a4839936a3165516fa5e13bf8a15babc141f864500e3013ed50904be703d8176b3fa9c41c86a2938dab6e6e5872a2ce378c278cec5e32690877e77ffd415530238bc4205db89221d6ea9598bf5530a38fac23d5611333c68d04e45757a78a57f132c7a1bc7c338ed699079087f7ebd90e7237e0df69d9ea201effda1c54667daa8d5e30c1e334e23cf38ff9b5c6ca8ea36b936b3f6ad27682387"),
        "SHAKE128(512 B), 200 bytes (crosses a block)");
  hash(out, 300, SHAKE256_RATE, DS_SHAKE, msg, 512, 512);
  check(hexeq(out, 300, "a1d71885b0a841f03d1dc7f2738a15cc984071a17ffed5ecacb9f58720a473be1f2d28b96d543a367c81114206f5af3718e7315b57f290b64d8d29cf437e404c80de4b42b9f529d5cc1ff9e3a0870c35ae9eb9b45498b858a935471a5fcd1ed1a5bfe06067c2adcca86b1210922180536da1c1779da8f3da077139d390d9b1c8c86f69b611761f0f3ddf1e1b89b8826c16357919150df5a9e4c90a836c74d2c4300bc7810dfdca4bd3f330c7efdfa13ad9efffaf0c3c4bf21e3a8ed329cddf3a7407643336ce98740362bdef74940f3538c05cbdd4f66f71fd466d8fb584725646656ddc60a6e67b88499adfe292eb70432b6f014b882ec368321ae36ff39dc3954a2a11ebb9b3f8b8b99e932b294ea08b4216e42760743067f7c39f53691c7cc70f83e3ee2d856da2d72c80"),
        "SHAKE256(512 B), 300 bytes (crosses two blocks)");
}

static long modq(long x) { x %= MLKEM_Q; return x < 0 ? x + MLKEM_Q : x; }

static long powmod(long b, long e)
{
  long r = 1;
  b = modq(b);
  while (e) { if (e & 1) r = r * b % MLKEM_Q; b = b * b % MLKEM_Q; e >>= 1; }
  return r;
}

static void test_tables_and_reduction(void)
{
  int ok = 1;
  for (int i = 0; i < 128; i++) {
    int br = 0;
    for (int b = 0; b < 7; b++) br |= ((i >> b) & 1) << (6 - b);
    long want = powmod(17, br) * 65536 % MLKEM_Q;
    if (modq(mlkem_zetas[i]) != want || mlkem_zetas[i] > MLKEM_Q / 2 || mlkem_zetas[i] < -MLKEM_Q / 2) ok = 0;
  }
  check(ok, "zetas[i] = 17^BitRev7(i) * 2^16 mod q, centered");

  ok = 1;
  for (int a = -32768; a <= 32767; a++) {
    int16_t r = barrett_reduce((int16_t)a);
    if (modq(r) != modq(a) || r < -(MLKEM_Q - 1) / 2 || r > (MLKEM_Q - 1) / 2) { ok = 0; break; }
  }
  check(ok, "barrett_reduce: all int16 inputs, centered and correct");

  ok = 1;
  long rinv = powmod(65536, MLKEM_Q - 2);
  for (long a = -MLKEM_Q * 32768L; a < MLKEM_Q * 32768L; a += 7919) {
    int16_t r = montgomery_reduce((int32_t)a);
    if (modq(r) != modq(a % MLKEM_Q * rinv) || r <= -MLKEM_Q || r >= MLKEM_Q) { ok = 0; break; }
  }
  check(ok, "montgomery_reduce: sampled over (-q*2^15, q*2^15)");
}

static void test_compress(void)
{
  unsigned ds[5] = {1, 4, 5, 10, 11};
  for (int i = 0; i < 5; i++) {
    unsigned d = ds[i];
    int ok = 1;
    for (uint32_t x = 0; x < MLKEM_Q; x++) {
      /* exact: round(2^d x / q) mod 2^d, ties up (never occur: q is odd) */
      uint32_t want = (uint32_t)(((x << (d + 1)) + MLKEM_Q) / (2 * MLKEM_Q)) & ((1u << d) - 1);
      if (compress_d((uint16_t)x, d) != want) { ok = 0; break; }
    }
    for (uint32_t y = 0; y < (1u << d) && ok; y++) {
      uint32_t want = ((y * MLKEM_Q << 1) + (1u << d)) >> (d + 1);
      if (decompress_d((uint16_t)y, d) != want) ok = 0;
    }
    char name[80];
    snprintf(name, sizeof name, "Compress/Decompress d=%u, all inputs exhaustively", d);
    check(ok, name);
  }
}

static void test_ntt(void)
{
  int16_t a[256], b[256], acc[256];
  long sa[256], sb[256], c[256];
  srand(12345);
  int ok_rt = 1, ok_mul = 1;
  long R = 65536 % MLKEM_Q;
  for (int iter = 0; iter < 200; iter++) {
    for (int i = 0; i < 256; i++) {
      sa[i] = rand() % MLKEM_Q;
      sb[i] = (rand() % 7) - 3; /* small, like noise */
      a[i] = (int16_t)sa[i];
      b[i] = (int16_t)sb[i];
    }
    /* round trip: invntt(ntt(x)) = x * R */
    int16_t t[256];
    memcpy(t, a, sizeof t);
    mlkem_ntt(t);
    mlkem_invntt(t);
    for (int i = 0; i < 256; i++)
      if (modq(t[i]) != modq(sa[i] * R)) ok_rt = 0;
    /* multiplication: invntt(sum basemul(ntt a, ntt b)) = a*b mod X^256+1 */
    mlkem_ntt(a);
    mlkem_ntt(b);
    memset(acc, 0, sizeof acc);
    for (unsigned p = 0; p < 128; p++)
      basemul_acc(&acc[2 * p], a[2 * p], a[2 * p + 1], b[2 * p], b[2 * p + 1], gamma_pair(p));
    mlkem_invntt(acc);
    for (int i = 0; i < 256; i++) c[i] = 0;
    for (int i = 0; i < 256; i++)
      for (int j = 0; j < 256; j++) {
        int k = i + j;
        if (k < 256) c[k] += sa[i] * sb[j];
        else c[k - 256] -= sa[i] * sb[j];
      }
    for (int i = 0; i < 256; i++)
      if (modq(acc[i]) != modq(c[i])) ok_mul = 0;
  }
  check(ok_rt, "NTT then inverse NTT = x * R (200 random polynomials)");
  check(ok_mul, "NTT-domain product = negacyclic schoolbook product (200)");
}

int main(void)
{
  test_keccak();
  test_tables_and_reduction();
  test_compress();
  test_ntt();
  printf("unit tests: %d passed, %d failed\n", passed, failed);
  return failed ? 1 : 0;
}
