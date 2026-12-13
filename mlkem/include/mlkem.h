/*
 * Low-memory ML-KEM (FIPS 203) for embedded targets.
 *
 * Each parameter set is compiled from the same source (src/mlkem.c) with
 * MLKEM_K = 2, 3 or 4, which prefixes its functions with mlkem512_,
 * mlkem768_ or mlkem1024_. An embedded build normally links one of them.
 *
 * Memory model: the caller owns every key and ciphertext buffer; the library
 * keeps no state between calls, uses no heap and no writable globals, and
 * holds at most two 512-byte polynomials on the stack (see README.md).
 *
 * Return codes: 0 on success, MLKEM_ERR_LENGTH for a wrong input length,
 * MLKEM_ERR_INPUT for an input that fails a FIPS 203 input check, and, in the
 * secure build (MLKEM_SECURE=1, see mlkem_platform.h), MLKEM_ERR_FAULT when a
 * countermeasure detected a fault; the outputs are then wiped.
 * Decapsulation of a well-formed but wrong ciphertext returns 0 and the
 * implicit-rejection key, as FIPS 203 requires.
 */
#ifndef MLKEM_H
#define MLKEM_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define MLKEM_ERR_LENGTH (-1)
#define MLKEM_ERR_INPUT  (-2)
#define MLKEM_ERR_FAULT  (-3)  /* secure build only: a countermeasure detected a fault */

#define MLKEM_SEED_BYTES 32   /* d, z and m are 32 bytes each */
#define MLKEM_SS_BYTES   32

#define MLKEM512_EK_BYTES   800
#define MLKEM512_DK_BYTES   1632
#define MLKEM512_CT_BYTES   768
#define MLKEM768_EK_BYTES   1184
#define MLKEM768_DK_BYTES   2400
#define MLKEM768_CT_BYTES   1088
#define MLKEM1024_EK_BYTES  1568
#define MLKEM1024_DK_BYTES  3168
#define MLKEM1024_CT_BYTES  1568

#define MLKEM_DECLARE_API(ps, EK, DK, CT)                                          \
  /* ML-KEM.KeyGen_internal(d, z): writes ek and dk. dk doubles as scratch,      \
   * so ek and dk must not overlap d or z. */                                      \
  int mlkem##ps##_keypair_derand(uint8_t ek[EK], uint8_t dk[DK],                    \
                                 const uint8_t d[32], const uint8_t z[32]);         \
  /* ML-KEM.Encaps_internal(ek, m): checks ek, writes ct and the shared key. */     \
  int mlkem##ps##_encaps_derand(uint8_t ct[CT], uint8_t ss[32],                     \
                                const uint8_t *ek, size_t ek_len,                   \
                                const uint8_t m[32]);                               \
  /* ML-KEM.Decaps_internal(dk, c): checks lengths and the dk hash. */              \
  int mlkem##ps##_decaps(uint8_t ss[32], const uint8_t *ct, size_t ct_len,          \
                         const uint8_t *dk, size_t dk_len);                         \
  /* FIPS 203 input checks on their own (length + modulus / hash check). */         \
  int mlkem##ps##_check_ek(const uint8_t *ek, size_t ek_len);                       \
  int mlkem##ps##_check_dk(const uint8_t *dk, size_t dk_len);

MLKEM_DECLARE_API(512,  MLKEM512_EK_BYTES,  MLKEM512_DK_BYTES,  MLKEM512_CT_BYTES)
MLKEM_DECLARE_API(768,  MLKEM768_EK_BYTES,  MLKEM768_DK_BYTES,  MLKEM768_CT_BYTES)
MLKEM_DECLARE_API(1024, MLKEM1024_EK_BYTES, MLKEM1024_DK_BYTES, MLKEM1024_CT_BYTES)

#undef MLKEM_DECLARE_API

#ifdef __cplusplus
}
#endif
#endif
