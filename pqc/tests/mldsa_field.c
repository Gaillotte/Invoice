/* Exposes the ML-DSA rounding functions of one parameter-set compilation of
 * src/mldsa/mldsa.c to the unit tests (they are static there). Compiled with
 * MLDSA_PS = 44 and 65 into two objects; test programs only. */
#include "mldsa.c"

#define FIELD_CAT2(a, b) a##b
#define FIELD_CAT(a, b) FIELD_CAT2(a, b)

/* For r in [0, q): HighBits, UseHint(1, r), LowBits, |LowBits|. */
void FIELD_CAT(mldsa_field_, MLDSA_PS)(int32_t r, int32_t out[4])
{
  int32_t a0;
  out[0] = decompose(&a0, r);
  out[1] = use_hint(r, 1);
  out[2] = a0;
  out[3] = mldsa_abs(a0);
}
