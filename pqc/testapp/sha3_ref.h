/* Independent SHA3-256 and SHAKE256 used by TESTAPP to check the library. */
#ifndef SHA3_REF_H
#define SHA3_REF_H

#include <stddef.h>
#include <stdint.h>

typedef struct {
  uint64_t a[25];
  unsigned rate, pos;
  uint8_t ds;
  int squeezing;
} sha3ref_t;

/* rate 136 and ds 0x06: SHA3-256; rate 136 and ds 0x1f: SHAKE256. */
void sha3ref_init(sha3ref_t *st, unsigned rate, uint8_t ds);
void sha3ref_absorb(sha3ref_t *st, const uint8_t *in, size_t n);
void sha3ref_squeeze(sha3ref_t *st, uint8_t *out, size_t n);
void sha3ref_256(uint8_t out[32], const uint8_t *in, size_t n);

#endif
