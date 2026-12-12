/* Compact, loop-based Keccak-f[1600]: small code, no tables beyond 24 round
 * constants and two 24-byte index tables. Endianness-independent: bytes are
 * moved in and out of the 64-bit lanes explicitly. */
#include "fips202.h"

static const uint64_t RC[24] = {
  0x0000000000000001ULL, 0x0000000000008082ULL, 0x800000000000808aULL,
  0x8000000080008000ULL, 0x000000000000808bULL, 0x0000000080000001ULL,
  0x8000000080008081ULL, 0x8000000000008009ULL, 0x000000000000008aULL,
  0x0000000000000088ULL, 0x0000000080008009ULL, 0x000000008000000aULL,
  0x000000008000808bULL, 0x800000000000008bULL, 0x8000000000008089ULL,
  0x8000000000008003ULL, 0x8000000000008002ULL, 0x8000000000000080ULL,
  0x000000000000800aULL, 0x800000008000000aULL, 0x8000000080008081ULL,
  0x8000000000008080ULL, 0x0000000080000001ULL, 0x8000000080008008ULL};

static const uint8_t ROTC[24] = {1,  3,  6,  10, 15, 21, 28, 36, 45, 55, 2,  14,
                                 27, 41, 56, 8,  25, 43, 62, 18, 39, 61, 20, 44};
static const uint8_t PILN[24] = {10, 7,  11, 17, 18, 3, 5,  16, 8,  21, 24, 4,
                                 15, 23, 19, 13, 12, 2, 20, 14, 22, 9,  6,  1};

#define ROL64(x, n) (((x) << (n)) | ((x) >> (64 - (n))))

void mlkem_keccak_f1600(uint64_t s[25])
{
  uint64_t bc[5], t;
  for (int r = 0; r < 24; r++) {
    for (int i = 0; i < 5; i++)
      bc[i] = s[i] ^ s[i + 5] ^ s[i + 10] ^ s[i + 15] ^ s[i + 20];
    for (int i = 0; i < 5; i++) {
      t = bc[(i + 4) % 5] ^ ROL64(bc[(i + 1) % 5], 1);
      for (int j = 0; j < 25; j += 5) s[j + i] ^= t;
    }
    t = s[1];
    for (int i = 0; i < 24; i++) {
      int j = PILN[i];
      bc[0] = s[j];
      s[j] = ROL64(t, ROTC[i]);
      t = bc[0];
    }
    for (int j = 0; j < 25; j += 5) {
      for (int i = 0; i < 5; i++) bc[i] = s[j + i];
      for (int i = 0; i < 5; i++) s[j + i] ^= (~bc[(i + 1) % 5]) & bc[(i + 2) % 5];
    }
    s[0] ^= RC[r];
  }
}

void mlkem_keccak_init(keccak_t *k, unsigned rate)
{
  for (int i = 0; i < 25; i++) k->s[i] = 0;
  k->pos = 0;
  k->rate = (uint8_t)rate;
}

void mlkem_keccak_absorb(keccak_t *k, const uint8_t *in, size_t n)
{
  for (size_t i = 0; i < n; i++) {
    k->s[k->pos >> 3] ^= (uint64_t)in[i] << (8 * (k->pos & 7));
    if (++k->pos == k->rate) {
      mlkem_keccak_f1600(k->s);
      k->pos = 0;
    }
  }
}

void mlkem_keccak_finalize(keccak_t *k, uint8_t ds)
{
  k->s[k->pos >> 3] ^= (uint64_t)ds << (8 * (k->pos & 7));
  k->s[(k->rate - 1) >> 3] ^= 0x80ULL << (8 * ((k->rate - 1) & 7));
  mlkem_keccak_f1600(k->s);
  k->pos = 0;
}

void mlkem_keccak_squeeze(keccak_t *k, uint8_t *out, size_t n)
{
  for (size_t i = 0; i < n; i++) out[i] = keccak_squeeze_byte(k);
}

void mlkem_sha3_256(keccak_t *k, uint8_t out[32], const uint8_t *in, size_t n)
{
  mlkem_keccak_init(k, SHA3_256_RATE);
  mlkem_keccak_absorb(k, in, n);
  mlkem_keccak_finalize(k, DS_SHA3);
  mlkem_keccak_squeeze(k, out, 32);
}
