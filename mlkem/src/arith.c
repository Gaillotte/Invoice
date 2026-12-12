#include "arith.h"

/* zeta^BitRev7(i) * 2^16 mod q, centered; zeta = 17. Generated, see tests. */
const int16_t mlkem_zetas[128] = {
  -1044, -758,  -359,  -1517, 1493,  1422,  287,   202,  -171,  622,   1577,
  182,   962,   -1202, -1474, 1468,  573,   -1325, 264,  383,   -829,  1458,
  -1602, -130,  -681,  1017,  732,   608,   -1542, 411,  -205,  -1571, 1223,
  652,   -552,  1015,  -1293, 1491,  -282,  -1544, 516,  -8,    -320,  -666,
  -1618, -1162, 126,   1469,  -853,  -90,   -271,  830,  107,   -1421, -247,
  -951,  -398,  961,   -1508, -725,  448,   -1065, 677,  -1275, -1103, 430,
  555,   843,   -1251, 871,   1550,  105,   422,   587,  177,   -235,  -291,
  -460,  1574,  1653,  -246,  778,   1159,  -147,  -777, 1483,  -602,  1119,
  -1590, 644,   -872,  349,   418,   329,   -156,  -75,  817,   1097,  603,
  610,   1322,  -1285, -1465, 384,   -1215, -136,  1218, -1335, -874,  220,
  -1187, -1659, -1185, -1530, -1278, 794,   -1510, -854, -870,  478,   -108,
  -308,  996,   991,   958,   -1460, 1522,  1628};

void mlkem_ntt(int16_t r[MLKEM_N])
{
  unsigned k = 1;
  for (unsigned len = 128; len >= 2; len >>= 1) {
    for (unsigned start = 0; start < MLKEM_N; start += 2 * len) {
      int16_t zeta = mlkem_zetas[k++];
      for (unsigned j = start; j < start + len; j++) {
        int16_t t = fqmul(zeta, r[j + len]);
        r[j + len] = (int16_t)(r[j] - t);
        r[j] = (int16_t)(r[j] + t);
      }
    }
  }
  mlkem_poly_reduce(r);
}

void mlkem_invntt(int16_t r[MLKEM_N])
{
  const int16_t f = 1441; /* R^2 / 128 mod q */
  unsigned k = 127;
  for (unsigned len = 2; len <= 128; len <<= 1) {
    for (unsigned start = 0; start < MLKEM_N; start += 2 * len) {
      int16_t zeta = mlkem_zetas[k--];
      for (unsigned j = start; j < start + len; j++) {
        int16_t t = r[j];
        r[j] = barrett_reduce((int16_t)(t + r[j + len]));
        r[j + len] = (int16_t)(r[j + len] - t);
        r[j + len] = fqmul(zeta, r[j + len]);
      }
    }
  }
  for (unsigned j = 0; j < MLKEM_N; j++) r[j] = fqmul(r[j], f);
}

void mlkem_poly_reduce(int16_t r[MLKEM_N])
{
  for (unsigned i = 0; i < MLKEM_N; i++) r[i] = barrett_reduce(r[i]);
}

void mlkem_pack12(uint8_t r[384], const int16_t a[MLKEM_N])
{
  for (unsigned i = 0; i < MLKEM_N / 2; i++) {
    uint16_t t0 = canonical(a[2 * i]), t1 = canonical(a[2 * i + 1]);
    r[3 * i + 0] = (uint8_t)t0;
    r[3 * i + 1] = (uint8_t)((t0 >> 8) | (t1 << 4));
    r[3 * i + 2] = (uint8_t)(t1 >> 4);
  }
}

void mlkem_wipe(void *p, size_t n)
{
  volatile uint8_t *v = (volatile uint8_t *)p;
  while (n--) *v++ = 0;
}
