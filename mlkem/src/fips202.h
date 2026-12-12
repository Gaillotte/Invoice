/* Compact Keccak / SHA-3 / SHAKE with byte-level absorb and squeeze.
 * Output bytes are read straight from the state: no rate buffer. */
#ifndef MLKEM_FIPS202_H
#define MLKEM_FIPS202_H

#include <stddef.h>
#include <stdint.h>

#define SHAKE128_RATE 168
#define SHAKE256_RATE 136
#define SHA3_256_RATE 136
#define SHA3_512_RATE 72

#define DS_SHA3  0x06
#define DS_SHAKE 0x1F

typedef struct {
  uint64_t s[25];
  uint8_t pos;   /* next byte position inside the rate */
  uint8_t rate;  /* rate in bytes */
} keccak_t;

void mlkem_keccak_f1600(uint64_t s[25]);
void mlkem_keccak_init(keccak_t *k, unsigned rate);
void mlkem_keccak_absorb(keccak_t *k, const uint8_t *in, size_t n);
void mlkem_keccak_finalize(keccak_t *k, uint8_t ds);
void mlkem_keccak_squeeze(keccak_t *k, uint8_t *out, size_t n);

static inline uint8_t keccak_squeeze_byte(keccak_t *k)
{
  if (k->pos == k->rate) {
    mlkem_keccak_f1600(k->s);
    k->pos = 0;
  }
  uint8_t b = (uint8_t)(k->s[k->pos >> 3] >> (8 * (k->pos & 7)));
  k->pos++;
  return b;
}

/* SHA3-256 on a caller-provided state, so no second state is ever live. */
void mlkem_sha3_256(keccak_t *k, uint8_t out[32], const uint8_t *in, size_t n);

#endif
