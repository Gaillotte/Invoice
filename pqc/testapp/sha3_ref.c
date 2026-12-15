/*
 * Small, independent SHA3-256 and SHAKE256 for TESTAPP (FIPS 202).
 *
 * TESTAPP checks the library's outputs against digests of the official
 * vectors. It uses this file, not the library's Keccak, so that a bug in the
 * library cannot hide itself. Written for clarity, not speed.
 */
#include "sha3_ref.h"

#include <string.h>

#define ROL(a, n) (((a) << (n)) | ((a) >> (64 - (n))))

static const uint64_t RC[24] = {
  0x0000000000000001ull, 0x0000000000008082ull, 0x800000000000808aull, 0x8000000080008000ull,
  0x000000000000808bull, 0x0000000080000001ull, 0x8000000080008081ull, 0x8000000000008009ull,
  0x000000000000008aull, 0x0000000000000088ull, 0x0000000080008009ull, 0x000000008000000aull,
  0x000000008000808bull, 0x800000000000008bull, 0x8000000000008089ull, 0x8000000000008003ull,
  0x8000000000008002ull, 0x8000000000000080ull, 0x000000000000800aull, 0x800000008000000aull,
  0x8000000080008081ull, 0x8000000000008080ull, 0x0000000080000001ull, 0x8000000080008008ull};

static const unsigned ROT[25] = {0, 1, 62, 28, 27, 36, 44, 6, 55, 20, 3, 10, 43,
                                 25, 39, 41, 45, 15, 21, 8, 18, 2, 61, 56, 14};

static void keccak_f(uint64_t a[25])
{
  for (int r = 0; r < 24; r++) {
    uint64_t c[5], b[25];
    for (int x = 0; x < 5; x++)
      c[x] = a[x] ^ a[x + 5] ^ a[x + 10] ^ a[x + 15] ^ a[x + 20];
    for (int x = 0; x < 5; x++) {
      uint64_t d = c[(x + 4) % 5] ^ ROL(c[(x + 1) % 5], 1);
      for (int y = 0; y < 25; y += 5)
        a[y + x] ^= d;
    }
    for (int x = 0; x < 5; x++) /* rho and pi: B[y][2x+3y] = rot(A[x][y]) */
      for (int y = 0; y < 5; y++) {
        unsigned n = ROT[x + 5 * y];
        uint64_t v = a[x + 5 * y];
        b[y + 5 * ((2 * x + 3 * y) % 5)] = n ? ROL(v, n) : v;
      }
    for (int y = 0; y < 25; y += 5) /* chi */
      for (int x = 0; x < 5; x++)
        a[y + x] = b[y + x] ^ (~b[y + (x + 1) % 5] & b[y + (x + 2) % 5]);
    a[0] ^= RC[r]; /* iota */
  }
}

void sha3ref_init(sha3ref_t *st, unsigned rate, uint8_t ds)
{
  memset(st, 0, sizeof *st);
  st->rate = rate;
  st->ds = ds;
}

static void xor_byte(sha3ref_t *st, unsigned i, uint8_t v)
{
  st->a[i / 8] ^= (uint64_t)v << (8 * (i % 8));
}

void sha3ref_absorb(sha3ref_t *st, const uint8_t *in, size_t n)
{
  while (n--) {
    xor_byte(st, st->pos++, *in++);
    if (st->pos == st->rate) {
      keccak_f(st->a);
      st->pos = 0;
    }
  }
}

void sha3ref_squeeze(sha3ref_t *st, uint8_t *out, size_t n)
{
  if (!st->squeezing) {
    xor_byte(st, st->pos, st->ds);
    xor_byte(st, st->rate - 1, 0x80);
    keccak_f(st->a);
    st->pos = 0;
    st->squeezing = 1;
  }
  while (n--) {
    if (st->pos == st->rate) {
      keccak_f(st->a);
      st->pos = 0;
    }
    *out++ = (uint8_t)(st->a[st->pos / 8] >> (8 * (st->pos % 8)));
    st->pos++;
  }
}

void sha3ref_256(uint8_t out[32], const uint8_t *in, size_t n)
{
  sha3ref_t st;
  sha3ref_init(&st, 136, 0x06);
  sha3ref_absorb(&st, in, n);
  sha3ref_squeeze(&st, out, 32);
}
