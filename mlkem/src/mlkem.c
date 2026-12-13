/*
 * Low-memory ML-KEM (FIPS 203), streamed as in the design document:
 *  - the matrix A-hat is never stored: coefficients are sampled two at a time
 *    and multiplied straight into one accumulator polynomial;
 *  - secret and public vectors stay 12-bit packed in the caller's buffers;
 *  - noise added in the normal domain comes straight from the PRF stream;
 *  - decapsulation compares the re-encrypted ciphertext group by group
 *    instead of storing it;
 *  - one Keccak state is reused for every hash.
 *
 * Compile with -DMLKEM_K=2|3|4. -DMLKEM_RECOMPUTE_R=1 (default) regenerates
 * r-hat for every output polynomial (two polynomials of RAM); 0 stores r-hat
 * packed once (one polynomial plus 384*K bytes).
 *
 * -DMLKEM_SECURE=1 adds the countermeasures of src/secure.h (fault detection,
 * shuffling, random delays); see docs/countermeasures-catalog.pdf.
 */
#include <string.h>

#include "mlkem.h"
#include "arith.h"
#include "fips202.h"
#include "secure.h"

#if MLKEM_K == 2
#define NS(x) mlkem512_##x
#define ETA1 3
#define DU 10
#define DV 4
#elif MLKEM_K == 3
#define NS(x) mlkem768_##x
#define ETA1 2
#define DU 10
#define DV 4
#elif MLKEM_K == 4
#define NS(x) mlkem1024_##x
#define ETA1 2
#define DU 11
#define DV 5
#else
#error "MLKEM_K must be 2, 3 or 4"
#endif

#ifndef MLKEM_RECOMPUTE_R
#define MLKEM_RECOMPUTE_R 1
#endif

#define K MLKEM_K
#define ETA2 2
#define POLYBYTES 384
#define EK_BYTES (POLYBYTES * K + 32)
#define DK_BYTES (2 * POLYBYTES * K + 96)
#define CT_BYTES (32 * (DU * K + DV))
#define N MLKEM_N
#define Q MLKEM_Q

/* dk = s-hat (384K) || ek (384K+32) || H(ek) (32) || z (32) */
#define DK_EK_OFF (POLYBYTES * K)
#define DK_H_OFF (DK_EK_OFF + EK_BYTES)
#define DK_Z_OFF (DK_H_OFF + 32)

/* EK_BYTES >= CT_BYTES for every parameter set: the PCT uses the caller's ek
 * buffer as scratch for its test ciphertext. */
typedef char ek_holds_ct[(EK_BYTES >= CT_BYTES) ? 1 : -1];

#if defined(__GNUC__) || defined(__clang__)
#define NOINLINE __attribute__((noinline))
#elif defined(_MSC_VER)
#define NOINLINE __declspec(noinline)
#else
#define NOINLINE
#endif

/* keygen_core is kept separate only when the PCT runs after it, so that the
 * PCT's stack frames do not stack on top of key generation's. */
#if MLKEM_CM_PCT
#define KEYGEN_INLINE NOINLINE
#else
#define KEYGEN_INLINE inline
#endif

/* ---------------------------------------------------- countermeasure helpers */

/* 1 if x != 0, else 0, without a branch. */
static inline uint32_t nz32(uint32_t x) { return (x | (0u - x)) >> 31; }

#if MLKEM_CM_RNG_ANY
static uint32_t rnd32(void) { return mlkem_platform_random32(); }
#endif

#if MLKEM_CM_DELAY
/* Random delay (CM-S06): 0..MLKEM_CM_DELAY_MAX empty iterations. */
static void cm_delay(void)
{
  volatile uint32_t n = rnd32() & MLKEM_CM_DELAY_MAX;
  while (n) n--;
}
#define DELAY() cm_delay()
#else
#define DELAY() ((void)0)
#endif

#if MLKEM_CM_SHUFFLE
#include "ntt_shuffled.h"
/* Shuffling (CM-S05): random start offsets; the loops wrap around. */
#define NTT(r) do { uint32_t a_ = rnd32(), b_ = rnd32(); mlkem_ntt_shuffled((r), a_, b_); } while (0)
#define INVNTT(r) do { uint32_t a_ = rnd32(), b_ = rnd32(); mlkem_invntt_shuffled((r), a_, b_); } while (0)
#define OFF_PAIR() (rnd32() & (N / 2 - 1))
#define OFF_COEF() (rnd32() & (N - 1))
#define OFF_K() (rnd32() % K)
#else
#define NTT(r) mlkem_ntt(r)
#define INVNTT(r) mlkem_invntt(r)
#define OFF_PAIR() 0u
#define OFF_COEF() 0u
#define OFF_K() 0u
#endif

/* ------------------------------------------------------------------ sampling */

/* Start SampleNTT(rho || x || y) on the shared Keccak state. */
static void xof_start(keccak_t *st, const uint8_t rho[32], uint8_t x, uint8_t y)
{
  mlkem_keccak_init(st, SHAKE128_RATE);
  mlkem_keccak_absorb(st, rho, 32);
  mlkem_keccak_absorb(st, &x, 1);
  mlkem_keccak_absorb(st, &y, 1);
  mlkem_keccak_finalize(st, DS_SHAKE);
}

/* Next accepted coefficient of SampleNTT. Rejection depends only on rho,
 * which is public, so branching here leaks nothing. *pending holds the
 * second candidate of a 3-byte group (-1 when empty). */
static int16_t xof_next(keccak_t *st, int16_t *pending)
{
  if (*pending >= 0) {
    int16_t v = *pending;
    *pending = -1;
    return v;
  }
  for (;;) {
    uint16_t b0 = keccak_squeeze_byte(st);
    uint16_t b1 = keccak_squeeze_byte(st);
    uint16_t b2 = keccak_squeeze_byte(st);
    uint16_t d1 = (uint16_t)(b0 | ((b1 & 0x0F) << 8));
    uint16_t d2 = (uint16_t)((b1 >> 4) | (b2 << 4));
    if (d1 < Q) {
      if (d2 < Q) *pending = (int16_t)d2;
      return (int16_t)d1;
    }
    if (d2 < Q) return (int16_t)d2;
  }
}

/* SamplePolyCBD_eta(PRF_eta(seed, nonce)), streamed from the Keccak state.
 * add = 0 writes r, add = 1 adds to r. Branch-free on secret bits. */
static void cbd_stream(int16_t r[N], keccak_t *st, const uint8_t seed[32],
                       uint8_t nonce, unsigned eta, int add)
{
  mlkem_keccak_init(st, SHAKE256_RATE);
  mlkem_keccak_absorb(st, seed, 32);
  mlkem_keccak_absorb(st, &nonce, 1);
  mlkem_keccak_finalize(st, DS_SHAKE);
  int16_t keep = (int16_t)(add ? -1 : 0); /* mask: keep old value or not */
  if (eta == 2) {
    for (unsigned i = 0; i < N / 2; i++) {
      uint8_t b = keccak_squeeze_byte(st);
      int16_t c0 = (int16_t)(((b >> 0) & 1) + ((b >> 1) & 1) - ((b >> 2) & 1) - ((b >> 3) & 1));
      int16_t c1 = (int16_t)(((b >> 4) & 1) + ((b >> 5) & 1) - ((b >> 6) & 1) - ((b >> 7) & 1));
      r[2 * i] = (int16_t)((r[2 * i] & keep) + c0);
      r[2 * i + 1] = (int16_t)((r[2 * i + 1] & keep) + c1);
    }
  } else { /* eta == 3 */
    for (unsigned i = 0; i < N / 4; i++) {
      uint32_t t = keccak_squeeze_byte(st);
      t |= (uint32_t)keccak_squeeze_byte(st) << 8;
      t |= (uint32_t)keccak_squeeze_byte(st) << 16;
      for (unsigned j = 0; j < 4; j++) {
        uint32_t x = t >> (6 * j);
        int16_t c = (int16_t)((x & 1) + ((x >> 1) & 1) + ((x >> 2) & 1)
                              - ((x >> 3) & 1) - ((x >> 4) & 1) - ((x >> 5) & 1));
        r[4 * i + j] = (int16_t)((r[4 * i + j] & keep) + c);
      }
    }
  }
}

/* ------------------------------------------------- streamed multiplication */

/* acc += A-entry(rho, x, y) o b, with b packed (384 bytes). The order follows
 * the XOF stream, so it cannot be shuffled without storing the entry. */
static void acc_matrix_packed(int16_t acc[N], keccak_t *st, const uint8_t rho[32],
                              uint8_t x, uint8_t y, const uint8_t *b)
{
  int16_t pending = -1;
  xof_start(st, rho, x, y);
  for (unsigned p = 0; p < N / 2; p++) {
    int16_t a0 = xof_next(st, &pending);
    int16_t a1 = xof_next(st, &pending);
    int16_t b0, b1;
    unpack12_pair(b + 3 * p, &b0, &b1);
    basemul_acc(&acc[2 * p], a0, a1, b0, b1, gamma_pair(p));
  }
}

#if MLKEM_RECOMPUTE_R
/* acc += A-entry(rho, x, y) o b, with b a polynomial in RAM. */
static void acc_matrix_poly(int16_t acc[N], keccak_t *st, const uint8_t rho[32],
                            uint8_t x, uint8_t y, const int16_t b[N])
{
  int16_t pending = -1;
  xof_start(st, rho, x, y);
  for (unsigned p = 0; p < N / 2; p++) {
    int16_t a0 = xof_next(st, &pending);
    int16_t a1 = xof_next(st, &pending);
    basemul_acc(&acc[2 * p], a0, a1, b[2 * p], b[2 * p + 1], gamma_pair(p));
  }
}

/* acc += a o b, a packed, b in RAM. Pair order shuffled in the secure build. */
static void acc_packed_poly(int16_t acc[N], const uint8_t *a, const int16_t b[N])
{
  unsigned off = OFF_PAIR();
  for (unsigned q = 0; q < N / 2; q++) {
    unsigned p = (q + off) & (N / 2 - 1);
    int16_t a0, a1;
    unpack12_pair(a + 3 * p, &a0, &a1);
    basemul_acc(&acc[2 * p], a0, a1, b[2 * p], b[2 * p + 1], gamma_pair(p));
  }
}
#endif

#if !MLKEM_RECOMPUTE_R
/* acc += a o b, both packed. Pair order shuffled in the secure build. */
static void acc_packed_packed(int16_t acc[N], const uint8_t *a, const uint8_t *b)
{
  unsigned off = OFF_PAIR();
  for (unsigned q = 0; q < N / 2; q++) {
    unsigned p = (q + off) & (N / 2 - 1);
    int16_t a0, a1, b0, b1;
    unpack12_pair(a + 3 * p, &a0, &a1);
    unpack12_pair(b + 3 * p, &b0, &b1);
    basemul_acc(&acc[2 * p], a0, a1, b0, b1, gamma_pair(p));
  }
}
#endif

/* ------------------------------------------------------- output / compare */

/* Where compressed ciphertext bytes go: written to out, or compared with cmp.
 * off counts the bytes handled, so a loop left early is visible (CM-F04).
 * The hardened build keeps a second, independent comparison accumulator
 * (sum of byte differences, computed with subtraction instead of XOR), so one
 * fault on the comparison result cannot turn a mismatch into a match (CM-F03). */
typedef struct {
  uint8_t *out;
  const uint8_t *cmp;
  size_t off;
  uint8_t diff;
#if MLKEM_CM_FAULT_ANY
  uint32_t sum;
#endif
} sink_t;
#if MLKEM_CM_FAULT_ANY
#define SINK(out, cmp) {(out), (cmp), 0, 0, 0}
#else
#define SINK(out, cmp) {(out), (cmp), 0, 0}
#endif

static void sink_put(sink_t *s, const uint8_t *g, size_t n)
{
  if (s->out) {
    memcpy(s->out + s->off, g, n);
  } else {
    for (size_t i = 0; i < n; i++) {
      s->diff |= (uint8_t)(g[i] ^ s->cmp[s->off + i]);
#if MLKEM_CM_HARDENED
      s->sum += (uint8_t)(g[i] - s->cmp[s->off + i]);
#endif
    }
  }
  s->off += n;
}

/* Compress a reduced polynomial to d bits per coefficient and emit it in
 * groups of 8 coefficients (d bytes each, at most 11). */
static void compress_emit(sink_t *s, const int16_t a[N], unsigned d)
{
  uint8_t g[11];
  for (unsigned i = 0; i < N; i += 8) {
    uint32_t bits = 0;
    unsigned nbits = 0, o = 0;
    for (unsigned j = 0; j < 8; j++) {
      bits |= (uint32_t)compress_d(canonical(a[i + j]), d) << nbits;
      nbits += d;
      while (nbits >= 8) {
        g[o++] = (uint8_t)bits;
        bits >>= 8;
        nbits -= 8;
      }
    }
    sink_put(s, g, d);
  }
}

/* Read 256 d-bit values (ByteDecode_d) and decompress them into r. */
static void decompress_poly(int16_t r[N], const uint8_t *in, unsigned d)
{
  uint32_t bits = 0;
  unsigned nbits = 0;
  for (unsigned i = 0; i < N; i++) {
    while (nbits < d) {
      bits |= (uint32_t)(*in++) << nbits;
      nbits += 8;
    }
    r[i] = (int16_t)decompress_d((uint16_t)(bits & ((1u << d) - 1)), d);
    bits >>= d;
    nbits -= d;
  }
}

/* The i-th d-bit value (d <= 8) of a ByteEncode_d string; random access, so
 * the message decoding can run in any order. Index and length are public. */
static uint16_t get_bits(const uint8_t *in, unsigned i, unsigned d)
{
  unsigned pos = i * d, byte = pos >> 3, sh = pos & 7;
  uint32_t w = in[byte];
  if (sh + d > 8) w |= (uint32_t)in[byte + 1] << 8;
  return (uint16_t)((w >> sh) & ((1u << d) - 1));
}

/* ------------------------------------------------------------ K-PKE.Encrypt */

/* Scratch for r-hat: in recompute mode one polynomial, in balanced mode the
 * packed vector (its first 512 bytes double as a polynomial buffer). */
typedef union {
  int16_t poly[N];
#if !MLKEM_RECOMPUTE_R
  uint8_t packed[POLYBYTES * K];
#endif
} rscratch_t;

static void encrypt_core(sink_t *sink, const uint8_t *ek, const uint8_t m[32],
                         const uint8_t coins[32], int16_t acc[N], rscratch_t *rs,
                         keccak_t *st)
{
  const uint8_t *rho = ek + POLYBYTES * K;

#if !MLKEM_RECOMPUTE_R
  /* Sample r-hat once, packed. acc serves as the temporary polynomial. */
  for (unsigned j = 0; j < K; j++) {
    cbd_stream(acc, st, coins, (uint8_t)j, ETA1, 0);
    NTT(acc);
    mlkem_pack12(rs->packed + POLYBYTES * j, acc);
  }
#endif

  /* u_i = InvNTT(sum_j A-hat[j][i] o r-hat_j) + e1_i, compressed at once. */
  for (unsigned i = 0; i < K; i++) {
    memset(acc, 0, N * sizeof acc[0]);
    for (unsigned j = 0; j < K; j++) {
#if MLKEM_RECOMPUTE_R
      cbd_stream(rs->poly, st, coins, (uint8_t)j, ETA1, 0);
      NTT(rs->poly);
      acc_matrix_poly(acc, st, rho, (uint8_t)i, (uint8_t)j, rs->poly);
#else
      acc_matrix_packed(acc, st, rho, (uint8_t)i, (uint8_t)j, rs->packed + POLYBYTES * j);
#endif
    }
    INVNTT(acc);
    cbd_stream(acc, st, coins, (uint8_t)(K + i), ETA2, 1);
    mlkem_poly_reduce(acc);
    compress_emit(sink, acc, DU);
  }
  if (MLKEM_FI(FI_ENC_ABORT)) return;

  /* v = InvNTT(sum_j t-hat_j o r-hat_j) + e2 + Decompress_1(m). */
  memset(acc, 0, N * sizeof acc[0]);
  unsigned j0 = OFF_K();
  for (unsigned t = 0; t < K; t++) {
    unsigned j = j0 + t;
    if (j >= K) j -= K;
#if MLKEM_RECOMPUTE_R
    cbd_stream(rs->poly, st, coins, (uint8_t)j, ETA1, 0);
    NTT(rs->poly);
    acc_packed_poly(acc, ek + POLYBYTES * j, rs->poly);
#else
    acc_packed_packed(acc, ek + POLYBYTES * j, rs->packed + POLYBYTES * j);
#endif
  }
  INVNTT(acc);
  cbd_stream(acc, st, coins, (uint8_t)(2 * K), ETA2, 1);
  unsigned i0 = OFF_COEF();
  for (unsigned t = 0; t < N; t++) {
    unsigned i = (t + i0) & (N - 1);
    /* The barrier hides that bit is 0 or 1; without it clang turns the
     * masked add into a branch on the secret message bit ("Clangover"). */
    int16_t bit = (int16_t)ct_barrier_u8((uint8_t)((m[i >> 3] >> (i & 7)) & 1));
    acc[i] = (int16_t)(acc[i] + ((-bit) & ((Q + 1) / 2)));
  }
  mlkem_poly_reduce(acc);
  compress_emit(sink, acc, DV);
}

/* ------------------------------------------------------------ K-PKE.Decrypt */

/* m' = Compress_1(v - InvNTT(s-hat^T o NTT(u))). tmp is a second polynomial.
 * The secure build shuffles the order of the K terms, of the coefficient
 * pairs and of the message bits. */
static inline void decrypt(uint8_t mp[32], const uint8_t *ct, const uint8_t *dk,
                    int16_t acc[N], int16_t tmp[N])
{
  memset(acc, 0, N * sizeof acc[0]);
  unsigned j0 = OFF_K();
  for (unsigned t = 0; t < K; t++) {
    unsigned j = j0 + t;
    if (j >= K) j -= K;
    decompress_poly(tmp, ct + 32 * DU * j, DU);
    NTT(tmp);
    unsigned off = OFF_PAIR();
    for (unsigned q = 0; q < N / 2; q++) {
      unsigned p = (q + off) & (N / 2 - 1);
      int16_t s0, s1;
      unpack12_pair(dk + POLYBYTES * j + 3 * p, &s0, &s1);
      basemul_acc(&acc[2 * p], s0, s1, tmp[2 * p], tmp[2 * p + 1], gamma_pair(p));
    }
  }
  INVNTT(acc);
  const uint8_t *vin = ct + 32 * DU * K;
  memset(mp, 0, 32);
  unsigned i0 = OFF_COEF();
  for (unsigned t = 0; t < N; t++) {
    unsigned i = (t + i0) & (N - 1);
    int16_t v = (int16_t)decompress_d(get_bits(vin, i, DV), DV);
    int16_t w = barrett_reduce((int16_t)(v - acc[i]));
    mp[i >> 3] |= (uint8_t)(compress_d(canonical(w), 1) << (i & 7));
  }
  if (MLKEM_FI(FI_DECODE_BIT)) mp[0] ^= 1;
}

/* -------------------------------------------------------------- input checks */

static int ek_modulus_ok(const uint8_t *ek)
{
  /* Public data: early exit is fine. */
  for (unsigned p = 0; p < N / 2 * K; p++) {
    int16_t a0, a1;
    unpack12_pair(ek + 3 * p, &a0, &a1);
    if (a0 >= Q || a1 >= Q) return 0;
  }
  return 1;
}

static int dk_hash_ok(keccak_t *st, const uint8_t *dk)
{
  uint8_t h[32];
  mlkem_sha3_256(st, h, dk + DK_EK_OFF, EK_BYTES);
  return memcmp(h, dk + DK_H_OFF, 32) == 0; /* public: ek and H(ek) */
}

int NS(check_ek)(const uint8_t *ek, size_t ek_len)
{
  if (ek_len != EK_BYTES) return MLKEM_ERR_LENGTH;
  return ek_modulus_ok(ek) ? 0 : MLKEM_ERR_INPUT;
}

int NS(check_dk)(const uint8_t *dk, size_t dk_len)
{
  if (dk_len != DK_BYTES) return MLKEM_ERR_LENGTH;
  keccak_t st;
  int ok = dk_hash_ok(&st, dk);
  mlkem_wipe(&st, sizeof st);
  return ok ? 0 : MLKEM_ERR_INPUT;
}

#if MLKEM_CM_FAULT_ANY
/* Common fault response: wipe the outputs, tell the platform, report. The
 * alarm word has one bit per check (1 << MLKEM_FAULT_*). */
static int fault_out(uint32_t alarm, uint8_t *o1, size_t n1, uint8_t *o2, size_t n2)
{
  int where = 1;
  while (where < 31 && !(alarm & (1u << where))) where++;
  if (o1) mlkem_wipe(o1, n1);
  if (o2) mlkem_wipe(o2, n2);
  mlkem_platform_fault(where);
  return MLKEM_ERR_FAULT;
}
/* Alarm checked twice: one skipped branch does not let a fault through.
 * The alarm is 0 in every fault-free run, whatever the secrets, so revealing
 * it to the constant-time check leaks nothing. */
#define ALARM_CHECK(alarm, o1, n1, o2, n2)                          \
  do {                                                              \
    MLKEM_DECLASSIFY((const void *)&(alarm), sizeof(alarm));        \
    if (alarm) return fault_out((alarm), (o1), (n1), (o2), (n2));   \
    if (alarm) return fault_out((alarm), (o1), (n1), (o2), (n2));   \
  } while (0)
#define ABIT(w) (1u << (w))
#endif

/* ------------------------------------------------------------------- KeyGen */

static KEYGEN_INLINE int keygen_core(uint8_t dk[DK_BYTES], const uint8_t d[32], const uint8_t z[32])
{
  keccak_t st;
  int16_t acc[N]; /* the only polynomial in RAM */
  uint8_t kbyte = K;
  uint8_t *ek_in_dk = dk + DK_EK_OFF;
  /* rho and sigma live in the output: rho in its final place at the end of
   * ek, sigma in the H(ek) slot until H(ek) overwrites it. No stack copy. */
  uint8_t *rho = ek_in_dk + POLYBYTES * K, *sigma = dk + DK_H_OFF;
#if MLKEM_CM_HARDENED
  volatile unsigned rows = 0; /* loop-completion counter (CM-F04) */
#endif

  /* (rho, sigma) = G(d || k) */
  mlkem_keccak_init(&st, SHA3_512_RATE);
  mlkem_keccak_absorb(&st, d, 32);
  mlkem_keccak_absorb(&st, &kbyte, 1);
  mlkem_keccak_finalize(&st, DS_SHA3);
  mlkem_keccak_squeeze(&st, rho, 32);
  mlkem_keccak_squeeze(&st, sigma, 32);
  MLKEM_DECLASSIFY(rho, 32); /* rho is public */
  DELAY();

  /* s-hat_j, packed straight into dk. */
  for (unsigned j = 0; j < K; j++) {
    cbd_stream(acc, &st, sigma, (uint8_t)j, ETA1, 0);
    NTT(acc);
    mlkem_pack12(dk + POLYBYTES * j, acc);
  }
  DELAY();

  /* t-hat_i = sum_j A-hat[i][j] o s-hat_j + e-hat_i, one row at a time. */
  for (unsigned i = 0; i < K; i++) {
    cbd_stream(acc, &st, sigma, (uint8_t)(K + i), ETA1, 0);
    NTT(acc);
    for (unsigned n = 0; n < N; n++) acc[n] = fqmul(acc[n], 1); /* scale by R^-1 */
    for (unsigned j = 0; j < K; j++)
      acc_matrix_packed(acc, &st, rho, (uint8_t)j, (uint8_t)i, dk + POLYBYTES * j);
    for (unsigned n = 0; n < N; n++) acc[n] = fqmul(acc[n], MLKEM_MONT_R2); /* undo */
    mlkem_poly_reduce(acc);
    mlkem_pack12(ek_in_dk + POLYBYTES * i, acc);
    if (i == 0 && MLKEM_FI(FI_KEYGEN_T)) ek_in_dk[2] ^= 0x80;
#if MLKEM_CM_HARDENED
    rows++;
#endif
  }
  /* dk = s-hat || ek || H(ek) || z (H(ek) overwrites sigma) */
  mlkem_sha3_256(&st, dk + DK_H_OFF, ek_in_dk, EK_BYTES);
  memcpy(dk + DK_Z_OFF, z, 32);

  mlkem_wipe(&st, sizeof st);
  mlkem_wipe(acc, sizeof acc);
#if MLKEM_CM_HARDENED
  return rows == K ? 0 : -1;
#else
  return 0;
#endif
}

int NS(keypair_derand)(uint8_t ek[EK_BYTES], uint8_t dk[DK_BYTES],
                       const uint8_t d[32], const uint8_t z[32])
{
  int rc = keygen_core(dk, d, z);
#if MLKEM_CM_FAULT_ANY
  volatile uint32_t alarm = rc ? ABIT(MLKEM_FAULT_LOOP) : 0;
#else
  (void)rc;
#endif
#if MLKEM_CM_PCT
  {
    /* Pairwise consistency test (CM-F05, FIPS 140-3 IG 10.3.A): encapsulate
     * to the new ek and decapsulate with the new dk; both keys must match.
     * The test ciphertext goes into the caller's ek buffer (it is at least as
     * long), so no extra RAM is needed; ek is written afterwards. The message
     * is H(ek): public, and the test key is thrown away. Separate calls, so
     * their stack frames do not add to keygen_core's. */
    uint8_t ss1[32], ss2[32];
    uint32_t bad = 0;
    MLKEM_DECLASSIFY(dk + DK_EK_OFF, EK_BYTES + 32); /* ek and H(ek): public */
    int r1 = NS(encaps_derand)(ek, ss1, dk + DK_EK_OFF, EK_BYTES, dk + DK_H_OFF);
    int r2 = NS(decaps)(ss2, ek, CT_BYTES, dk, DK_BYTES);
    for (unsigned i = 0; i < 32; i++) bad |= (uint32_t)(ss1[i] ^ ss2[i]);
    alarm |= (nz32(bad) | nz32((uint32_t)r1) | nz32((uint32_t)r2)) << MLKEM_FAULT_PCT;
    mlkem_wipe(ss1, sizeof ss1);
    mlkem_wipe(ss2, sizeof ss2);
  }
#endif
#if MLKEM_CM_FAULT_ANY
  ALARM_CHECK(alarm, ek, EK_BYTES, dk, DK_BYTES);
#endif
  memcpy(ek, dk + DK_EK_OFF, EK_BYTES);
  return 0;
}

/* ------------------------------------------------------------------- Encaps */

int NS(encaps_derand)(uint8_t ct[CT_BYTES], uint8_t ss[32], const uint8_t *ek,
                      size_t ek_len, const uint8_t m[32])
{
  int rc = NS(check_ek)(ek, ek_len);
  if (rc) return rc;

  keccak_t st;
  int16_t acc[N];
  rscratch_t rs;
  uint8_t kr[64]; /* H(ek) in the upper half first, then K || r */
#if MLKEM_CM_FAULT_ANY
  volatile uint32_t alarm = 0;
#endif

  mlkem_sha3_256(&st, kr + 32, ek, EK_BYTES);
  mlkem_keccak_init(&st, SHA3_512_RATE); /* (K, r) = G(m || H(ek)) */
  mlkem_keccak_absorb(&st, m, 32);
  mlkem_keccak_absorb(&st, kr + 32, 32);
  mlkem_keccak_finalize(&st, DS_SHA3);
  mlkem_keccak_squeeze(&st, kr, 64);
  DELAY();

  sink_t sink = SINK(ct, NULL);
  encrypt_core(&sink, ek, m, kr + 32, acc, &rs, &st);
  if (MLKEM_FI(FI_ENCAPS_CT)) ct[3] ^= 0x10;
#if MLKEM_CM_HARDENED
  alarm |= nz32((uint32_t)(sink.off ^ CT_BYTES)) << MLKEM_FAULT_LOOP;
#endif
#if MLKEM_CM_REDUNDANT
  {
    /* Temporal redundancy (CM-F01): compute the ciphertext again and compare
     * it with the one written. */
    sink_t chk = SINK(NULL, ct);
    DELAY();
    encrypt_core(&chk, ek, m, kr + 32, acc, &rs, &st);
    alarm |= (nz32(chk.diff) | nz32(chk.sum)) << MLKEM_FAULT_REDUNDANCY;
    alarm |= nz32((uint32_t)(chk.off ^ CT_BYTES)) << MLKEM_FAULT_LOOP;
  }
#endif
  memcpy(ss, kr, 32);

  mlkem_wipe(&st, sizeof st);
  mlkem_wipe(acc, sizeof acc);
  mlkem_wipe(&rs, sizeof rs);
  mlkem_wipe(kr, sizeof kr);
#if MLKEM_CM_FAULT_ANY
  ALARM_CHECK(alarm, ct, CT_BYTES, ss, 32);
#endif
  return 0;
}

/* ------------------------------------------------------------------- Decaps */

/* Control-flow steps of decapsulation (CM-F06). */
#define STEP_HASH   0x1E3u
#define STEP_DEC    0x2C5u
#define STEP_DEC2   0x3A7u
#define STEP_REENC  0x4B9u
#define STEP_REENC2 0x5DBu
#define STEP_SELECT 0x6FDu
#if MLKEM_CM_REDUNDANT
#define STEPS_DECAPS (STEP_HASH + STEP_DEC + STEP_DEC2 + STEP_REENC + STEP_REENC2 + STEP_SELECT)
#else
#define STEPS_DECAPS (STEP_HASH + STEP_DEC + STEP_REENC + STEP_SELECT)
#endif

int NS(decaps)(uint8_t ss[32], const uint8_t *ct, size_t ct_len,
               const uint8_t *dk, size_t dk_len)
{
  if (ct_len != CT_BYTES || dk_len != DK_BYTES) return MLKEM_ERR_LENGTH;

  const uint8_t *ek = dk + DK_EK_OFF;
  const uint8_t *h = dk + DK_H_OFF;
  const uint8_t *z = dk + DK_Z_OFF;
  keccak_t st;
  CFI_DECL;
#if MLKEM_CM_FAULT_ANY
  volatile uint32_t alarm = 0;
#endif
  if (!MLKEM_FI(FI_SKIP_HASH)) {
    if (!dk_hash_ok(&st, dk)) {
      mlkem_wipe(&st, sizeof st);
      return MLKEM_ERR_INPUT;
    }
    CFI_STEP(STEP_HASH);
  }
  int16_t acc[N];
  rscratch_t rs; /* also the second polynomial during decryption */
  uint8_t mp[32];
  uint8_t kr[64];
  uint8_t kbar[32];

  /* K-PKE.Decrypt */
  DELAY();
  decrypt(mp, ct, dk, acc, rs.poly);
  CFI_STEP(STEP_DEC);
#if MLKEM_CM_REDUNDANT
  {
    /* Decrypt again (in another random order) and compare: a fault in one
     * run, e.g. a skipped instruction in the decoding (Pessl-Prokop), makes
     * the two messages differ (CM-F01). */
    uint8_t mp2[32];
    uint32_t d2 = 0;
    DELAY();
    decrypt(mp2, ct, dk, acc, rs.poly);
    for (unsigned i = 0; i < 32; i++) d2 |= (uint32_t)(mp[i] ^ mp2[i]);
    alarm |= nz32(d2) << MLKEM_FAULT_REDUNDANCY;
    mlkem_wipe(mp2, sizeof mp2);
    CFI_STEP(STEP_DEC2);
  }
#endif

  /* (K', r') = G(m' || h) */
  mlkem_keccak_init(&st, SHA3_512_RATE);
  mlkem_keccak_absorb(&st, mp, 32);
  mlkem_keccak_absorb(&st, h, 32);
  mlkem_keccak_finalize(&st, DS_SHA3);
  mlkem_keccak_squeeze(&st, kr, 64);

  /* Re-encrypt and compare on the fly. */
  sink_t sink = SINK(NULL, ct);
  DELAY();
  if (!MLKEM_FI(FI_SKIP_REENC)) {
    encrypt_core(&sink, ek, mp, kr + 32, acc, &rs, &st);
    CFI_STEP(STEP_REENC);
  }
  if (MLKEM_FI(FI_DIFF_ZERO)) sink.diff = 0;
#if MLKEM_CM_HARDENED
  /* The two accumulators must agree, and every byte must have been compared. */
  alarm |= (nz32(sink.diff) ^ nz32(sink.sum)) << MLKEM_FAULT_COMPARE;
  alarm |= nz32((uint32_t)(sink.off ^ CT_BYTES)) << MLKEM_FAULT_LOOP;
#endif
#if MLKEM_CM_REDUNDANT
  {
    sink_t s2 = SINK(NULL, ct);
    DELAY();
    encrypt_core(&s2, ek, mp, kr + 32, acc, &rs, &st);
    alarm |= (nz32(sink.diff) ^ nz32(s2.diff)) << MLKEM_FAULT_REDUNDANCY;
    alarm |= nz32((uint32_t)(s2.off ^ CT_BYTES)) << MLKEM_FAULT_LOOP;
    CFI_STEP(STEP_REENC2);
  }
#endif

  /* K-bar = J(z || c) */
  mlkem_keccak_init(&st, SHAKE256_RATE);
  mlkem_keccak_absorb(&st, z, 32);
  mlkem_keccak_absorb(&st, ct, CT_BYTES);
  mlkem_keccak_finalize(&st, DS_SHAKE);
  mlkem_keccak_squeeze(&st, kbar, 32);

  /* Constant-time select: K' if the ciphertexts match, else K-bar. */
  DELAY();
  uint8_t fail = (uint8_t)nz32(sink.diff);
  uint8_t mask = ct_barrier_u8((uint8_t)(0u - fail));
  if (MLKEM_FI(FI_MASK_ZERO)) mask = 0;
  for (unsigned i = 0; i < 32; i++)
    ss[i] = (uint8_t)(kr[i] ^ (mask & (kr[i] ^ kbar[i])));
#if MLKEM_CM_HARDENED
  {
    /* Verify the selection with the second accumulator (CM-F03): a fault on
     * the mask or in the select loop is caught here. */
    uint8_t mask2 = ct_barrier_u8((uint8_t)(0u - nz32(sink.sum)));
    uint32_t chk = 0;
    for (unsigned i = 0; i < 32; i++)
      chk |= (uint32_t)(ss[i] ^ kr[i] ^ (mask2 & (kr[i] ^ kbar[i])));
    alarm |= nz32(chk) << MLKEM_FAULT_SELECT;
  }
#endif
  CFI_STEP(STEP_SELECT);
#if MLKEM_CM_CFI
  alarm |= (uint32_t)(!CFI_OK(STEPS_DECAPS)) << MLKEM_FAULT_FLOW;
#endif

  mlkem_wipe(&st, sizeof st);
  mlkem_wipe(acc, sizeof acc);
  mlkem_wipe(&rs, sizeof rs);
  mlkem_wipe(mp, sizeof mp);
  mlkem_wipe(kr, sizeof kr);
  mlkem_wipe(kbar, sizeof kbar);
#if MLKEM_CM_FAULT_ANY
  ALARM_CHECK(alarm, ss, 32, NULL, 0);
#endif
  return 0;
}
