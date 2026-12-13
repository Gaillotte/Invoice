/* Keccak state shared by the algorithms of the library. It is public only so
 * that callers can hold a streaming state on their own stack (for example
 * mldsa_mu_t, used to hash a message piece by piece). Treat it as opaque. */
#ifndef PQC_KECCAK_H
#define PQC_KECCAK_H

#include <stdint.h>

typedef struct pqc_keccak_s {
  uint64_t s[25];
  uint8_t pos;   /* next byte position inside the rate */
  uint8_t rate;  /* rate in bytes */
} pqc_keccak_t;

#endif
