/*
 * Low-memory ML-DSA (FIPS 204), one parameter set per compilation:
 *   MLDSA_PS = 44, 65 or 87          (required)
 *   MLDSA_RECOMPUTE = 1 (default)    least RAM: y and the matrix product are
 *                                    recomputed when needed
 *   MLDSA_RECOMPUTE = 0              balanced: keeps w (signing), NTT(z)
 *                                    (verification) and NTT(s1) (key
 *                                    generation) on the stack; faster
 *   MLDSA_MAX_ATTEMPTS               signing attempts before giving up
 *   MLDSA_SECURE = 0 (default) or 1  countermeasures (src/mldsa/mldsa_secure.h)
 *   MLDSA_VERSION = 1 (default) or 2 V2 lowers the signing and key-generation
 *                                    stack (recompute mode only):
 *     - c is kept as two 32-byte bit masks instead of NTT(c) (1 KB); the
 *       z pass rebuilds NTT(c) in the accumulator, which is free there, and
 *       the second pass computes c s2 and c t0 one coefficient at a time
 *       (constant time: every product runs over all 256 positions);
 *     - the hints are written straight into the signature buffer with
 *       masked stores, instead of a k x 256-bit bitmap;
 *     - key generation derives its seeds in a separate frame and keeps
 *       only rho' (rho is read back from sk).
 *     V1 and V2 give byte-identical keys and signatures.
 *
 * Streaming rules (docs/mldsa-design.pdf):
 *   - the matrix A is never stored: each entry is sampled from SHAKE128 and
 *     multiplied straight into an accumulator;
 *   - s1, s2 and t0 stay packed in the secret key and are unpacked one
 *     polynomial at a time; the secret key may sit in flash;
 *   - the mask y is regenerated from (rho'', kappa) whenever it is needed;
 *   - w1 is hashed into c-tilde one row at a time, never stored;
 *   - z is written straight into the caller's signature buffer, which is
 *     wiped if signing fails;
 *   - the message is absorbed into mu as it arrives (mldsa_mu_*).
 */
#include <string.h>
#include "mldsa.h"
#include "mldsa_arith.h"
#include "fips202.h"
#include "mldsa_secure.h"

#ifndef MLDSA_PS
#error "define MLDSA_PS = 44, 65 or 87"
#endif
#ifndef MLDSA_RECOMPUTE
#define MLDSA_RECOMPUTE 1
#endif
#ifndef MLDSA_MAX_ATTEMPTS
#define MLDSA_MAX_ATTEMPTS 1000  /* about 4-5 are needed on average */
#endif
#ifndef MLDSA_VERSION
#define MLDSA_VERSION 1
#endif
#if MLDSA_VERSION != 1 && MLDSA_VERSION != 2
#error "MLDSA_VERSION must be 1 or 2"
#endif
#define MLDSA_V2 (MLDSA_VERSION == 2)
#if MLDSA_V2 && !MLDSA_RECOMPUTE
#error "MLDSA_VERSION=2 needs MLDSA_RECOMPUTE=1: balanced mode keeps w and has no use for V2"
#endif

#define N MLDSA_N
#define Q MLDSA_Q

#if MLDSA_PS == 44
#define K 4
#define L 4
#define ETA 2
#define TAU 39
#define BETA 78
#define GAMMA1 (1 << 17)
#define GAMMA2 ((MLDSA_Q - 1) / 88)
#define OMEGA 80
#define CTILDE 32
#define FN(x) mldsa44_##x
#define PK_BYTES MLDSA44_PK_BYTES
#define SK_BYTES MLDSA44_SK_BYTES
#define SIG_BYTES MLDSA44_SIG_BYTES
#elif MLDSA_PS == 65
#define K 6
#define L 5
#define ETA 4
#define TAU 49
#define BETA 196
#define GAMMA1 (1 << 19)
#define GAMMA2 ((MLDSA_Q - 1) / 32)
#define OMEGA 55
#define CTILDE 48
#define FN(x) mldsa65_##x
#define PK_BYTES MLDSA65_PK_BYTES
#define SK_BYTES MLDSA65_SK_BYTES
#define SIG_BYTES MLDSA65_SIG_BYTES
#elif MLDSA_PS == 87
#define K 8
#define L 7
#define ETA 2
#define TAU 60
#define BETA 120
#define GAMMA1 (1 << 19)
#define GAMMA2 ((MLDSA_Q - 1) / 32)
#define OMEGA 75
#define CTILDE 64
#define FN(x) mldsa87_##x
#define PK_BYTES MLDSA87_PK_BYTES
#define SK_BYTES MLDSA87_SK_BYTES
#define SIG_BYTES MLDSA87_SIG_BYTES
#else
#error "MLDSA_PS must be 44, 65 or 87"
#endif

#define ETA_BITS (ETA == 2 ? 3 : 4)
#define Z_BITS (GAMMA1 == (1 << 17) ? 18 : 20)
#define W1_BITS (GAMMA2 == (MLDSA_Q - 1) / 88 ? 6 : 4)
#define POLY_ETA (32 * ETA_BITS)
#define POLY_Z (32 * Z_BITS)
#define POLY_T1 320
#define POLY_T0 416

#define SK_S1 128
#define SK_S2 (SK_S1 + L * POLY_ETA)
#define SK_T0 (SK_S2 + K * POLY_ETA)
#define SIG_Z CTILDE
#define SIG_H (CTILDE + L * POLY_Z)

typedef char pk_size_ok[(32 + K * POLY_T1 == PK_BYTES) ? 1 : -1];
typedef char sk_size_ok[(SK_T0 + K * POLY_T0 == SK_BYTES) ? 1 : -1];
typedef char sig_size_ok[(SIG_H + OMEGA + K == SIG_BYTES) ? 1 : -1];

#if defined(_MSC_VER)
#define NOINLINE __declspec(noinline)
#elif defined(__GNUC__) || defined(__clang__)
#define NOINLINE __attribute__((noinline))
#else
#define NOINLINE
#endif

#if MLDSA_CM_FAULT_ANY
static inline uint32_t nz32(uint32_t x) { return (x | (0u - x)) >> 31; }
#endif

#if MLDSA_CM_RNG_ANY
static uint32_t rnd32(void) { return pqc_platform_random32(); }
#endif
#if MLDSA_CM_DELAY
/* Random delay (CM-S06): 0..MLDSA_CM_DELAY_MAX empty iterations. */
static void cm_delay(void)
{
  volatile uint32_t n = rnd32() & MLDSA_CM_DELAY_MAX;
  while (n) n--;
}
#define DELAY() cm_delay()
#else
#define DELAY() ((void)0)
#endif
/* Random start offset for coefficient loops (CM-S05); 0 without shuffling.
 * The offset is public: it hides which step handles which coefficient. */
#if MLDSA_CM_SHUFFLE
#define SHUF_OFF(m) (rnd32() & (m))
#else
#define SHUF_OFF(m) 0u
#endif

/* --------------------------------------------------------- bit packing */
/* Little-endian bit fields, as FIPS 204 packs them. Positions are public. */
static uint32_t get_bits(const uint8_t *b, size_t pos, unsigned n)
{
  uint32_t v = 0;
  unsigned got = 0;
  while (got < n) {
    unsigned off = (unsigned)(pos & 7), take = 8 - off;
    if (take > n - got) take = n - got;
    v |= (uint32_t)((b[pos >> 3] >> off) & ((1u << take) - 1)) << got;
    got += take;
    pos += take;
  }
  return v;
}

static void put_bits(uint8_t *b, size_t pos, unsigned n, uint32_t v)
{
  while (n) {
    unsigned off = (unsigned)(pos & 7), take = 8 - off;
    if (take > n) take = n;
    uint8_t m = (uint8_t)(((1u << take) - 1) << off);
    b[pos >> 3] = (uint8_t)((b[pos >> 3] & ~m) | ((v << off) & m));
    v >>= take;
    n -= take;
    pos += take;
  }
}

static void unpack_eta(int32_t a[N], const uint8_t *p)
{
  for (unsigned i = 0; i < N; i++) a[i] = ETA - (int32_t)get_bits(p, (size_t)i * ETA_BITS, ETA_BITS);
}

static void unpack_t0(int32_t a[N], const uint8_t *p)
{
  for (unsigned i = 0; i < N; i++) a[i] = (1 << 12) - (int32_t)get_bits(p, (size_t)i * 13, 13);
}

/* --------------------------------------------------------------- hashing */
static void shake256_seed(keccak_t *k, const uint8_t *seed, size_t n, unsigned nonce)
{
  uint8_t t[2];
  t[0] = (uint8_t)nonce;
  t[1] = (uint8_t)(nonce >> 8);
  pqc_keccak_init(k, SHAKE256_RATE);
  pqc_keccak_absorb(k, seed, n);
  pqc_keccak_absorb(k, t, 2);
  pqc_keccak_finalize(k, DS_SHAKE);
}

/* acc[n] (+)= A[i][j][n] * b[n] * 2^-32, with A[i][j] = RejNTTPoly(rho||j||i)
 * sampled on the fly (FIPS 204 Algorithms 30 and 32). A is public, so the
 * rejection branch leaks nothing. */
static NOINLINE void mat_acc(int32_t acc[N], const uint8_t rho[32], unsigned i, unsigned j,
                             const int32_t b[N], int first)
{
  keccak_t k;
  uint8_t ji[2];
  ji[0] = (uint8_t)j;
  ji[1] = (uint8_t)i;
  pqc_keccak_init(&k, SHAKE128_RATE);
  pqc_keccak_absorb(&k, rho, 32);
  pqc_keccak_absorb(&k, ji, 2);
  pqc_keccak_finalize(&k, DS_SHAKE);
  for (unsigned n = 0; n < N;) {
    uint32_t t = keccak_squeeze_byte(&k);
    t |= (uint32_t)keccak_squeeze_byte(&k) << 8;
    t |= (uint32_t)(keccak_squeeze_byte(&k) & 0x7F) << 16;
    if (t < Q) {
      int32_t p = mldsa_mont((int64_t)t * b[n]);
      acc[n] = first ? p : acc[n] + p;
      n++;
    }
  }
}

/* y = ExpandMask(rho'', nonce) (FIPS 204 Algorithm 34, one polynomial):
 * add != 0 adds it to a (then reduces), otherwise writes it. */
static NOINLINE void expand_mask(int32_t a[N], const uint8_t rho2[64], unsigned nonce, int add)
{
  keccak_t k;
  uint32_t buf = 0;
  unsigned nb = 0;
  shake256_seed(&k, rho2, 64, nonce);
  for (unsigned n = 0; n < N; n++) {
    while (nb < Z_BITS) {
      buf |= (uint32_t)keccak_squeeze_byte(&k) << nb;
      nb += 8;
    }
    int32_t y = GAMMA1 - (int32_t)(buf & ((1u << Z_BITS) - 1));
    buf >>= Z_BITS;
    nb -= Z_BITS;
    a[n] = add ? mldsa_reduce32(a[n] + y) : y;
  }
  pqc_wipe(&k, sizeof k);
}

/* s = RejBoundedPoly(rho'||nonce) (FIPS 204 Algorithm 31). Which half-bytes
 * are rejected is independent of the accepted values, so the decision is
 * declassified for the constant-time check. */
static void rej_bounded(int32_t a[N], const uint8_t rhop[64], unsigned nonce)
{
  keccak_t k;
  shake256_seed(&k, rhop, 64, nonce);
  for (unsigned n = 0; n < N;) {
    uint32_t b = keccak_squeeze_byte(&k);
    for (unsigned h = 0; h < 2 && n < N; h++) {
      uint32_t t = h ? b >> 4 : b & 15, ok;
#if ETA == 2
      ok = (uint32_t)(t - 15) >> 31;               /* t < 15 */
      int32_t v = 2 - (int32_t)(t - 5 * ((205 * t) >> 10));
#else
      ok = (uint32_t)(t - 9) >> 31;                /* t < 9 */
      int32_t v = 4 - (int32_t)t;
#endif
      PQC_DECLASSIFY(&ok, sizeof ok);
      if (ok) a[n++] = v;
    }
  }
  pqc_wipe(&k, sizeof k);
}

/* c = SampleInBall(c-tilde) (FIPS 204 Algorithm 29). The swaps are done with
 * masks over the whole prefix, so the positions of c do not show in the
 * memory access pattern; only the byte rejections (independent of the
 * accepted positions) are declassified. */
static NOINLINE void sample_in_ball(int32_t c[N], const uint8_t *ctilde)
{
  keccak_t k;
  uint64_t signs = 0;
  pqc_keccak_init(&k, SHAKE256_RATE);
  pqc_keccak_absorb(&k, ctilde, CTILDE);
  pqc_keccak_finalize(&k, DS_SHAKE);
  for (unsigned i = 0; i < 8; i++) signs |= (uint64_t)keccak_squeeze_byte(&k) << (8 * i);
  for (unsigned i = 0; i < N; i++) c[i] = 0;
  for (unsigned i = N - TAU; i < N; i++) {
    uint32_t j, rej;
    if (MLDSA_FI(FI_SIB_ABORT)) break; /* fault simulation only */
    do {
      j = keccak_squeeze_byte(&k);
      rej = (uint32_t)(i - j) >> 31; /* j > i */
      PQC_DECLASSIFY(&rej, sizeof rej);
    } while (rej);
    int32_t cj = 0, s = 1 - 2 * (int32_t)(signs & 1);
    signs >>= 1;
    /* The barrier keeps clang from turning the masked selections into
     * conditional moves on j (the positions of c are secret until the
     * signature is released). */
    for (unsigned m = 0; m <= i; m++) {
      int32_t mask = -(int32_t)ct_barrier_u32(((uint32_t)(m ^ j) - 1) >> 31);
      cj |= c[m] & mask;
    }
    c[i] = cj;
    for (unsigned m = 0; m <= i; m++) {
      int32_t mask = -(int32_t)ct_barrier_u32(((uint32_t)(m ^ j) - 1) >> 31);
      c[m] = (c[m] & ~mask) | (s & mask);
    }
  }
  pqc_wipe(&k, sizeof k);
}

/* ------------------------------------------------------------ rounding */
/* Decompose(a) for a in [0, q): returns r1, writes r0 (FIPS 204 Alg. 36). */
static int32_t decompose(int32_t *a0, int32_t a)
{
  int32_t a1 = (a + 127) >> 7;
#if GAMMA2 == (MLDSA_Q - 1) / 32
  a1 = (a1 * 1025 + (1 << 21)) >> 22;
  a1 &= 15;
#else
  a1 = (a1 * 11275 + (1 << 23)) >> 24;
  a1 ^= (int32_t)ct_barrier_u32((uint32_t)((43 - a1) >> 31)) & a1; /* a1 = 44 -> 0 */
#endif
  *a0 = a - a1 * 2 * GAMMA2;
  *a0 -= (int32_t)ct_barrier_u32((uint32_t)(((MLDSA_Q - 1) / 2 - *a0) >> 31)) & MLDSA_Q;
  return a1;
}

static int32_t highbits(int32_t a)
{
  int32_t a0;
  return decompose(&a0, a);
}

/* UseHint (FIPS 204 Algorithm 40); verification only, public data. */
static int32_t use_hint(int32_t a, unsigned h)
{
  int32_t a0, a1 = decompose(&a0, a);
  if (!h) return a1;
#if GAMMA2 == (MLDSA_Q - 1) / 32
  return a0 > 0 ? (a1 + 1) & 15 : (a1 - 1) & 15;
#else
  if (a0 > 0) return a1 == 43 ? 0 : a1 + 1;
  return a1 == 0 ? 43 : a1 - 1;
#endif
}

/* Packs fixed-width values into bytes and absorbs them into a hash: w1 for
 * c-tilde (W1_BITS) and, in the secure build, t1 for H(pk) (10 bits). */
typedef struct {
  keccak_t *k;
  uint32_t buf;
  unsigned nb, bits;
} w1_sink;

static void sink_init(w1_sink *s, keccak_t *k, unsigned bits)
{
  s->k = k;
  s->buf = 0;
  s->nb = 0;
  s->bits = bits;
}

static void w1_put(w1_sink *s, int32_t v)
{
  s->buf |= (uint32_t)v << s->nb;
  s->nb += s->bits;
  while (s->nb >= 8) {
    uint8_t b = (uint8_t)s->buf;
    pqc_keccak_absorb(s->k, &b, 1);
    s->buf >>= 8;
    s->nb -= 8;
  }
}

/* r_hat[n] = r_hat[n] * c_hat[n] * 2^-32, then back to the normal domain. */
static void mul_c(int32_t r[N], const int32_t chat[N])
{
  unsigned off = SHUF_OFF(N - 1);
  mldsa_ntt(r);
  for (unsigned t = 0; t < N; t++) {
    unsigned n = (t + off) & (N - 1);
    r[n] = mldsa_mont((int64_t)r[n] * chat[n]);
  }
  mldsa_invntt_tomont(r);
}

#if MLDSA_V2
/* c packed as two bit masks (64 bytes): nz = coefficient is not 0, neg =
 * coefficient is -1. c has only coefficients in {-1, 0, 1}. */
typedef struct {
  uint32_t nz[N / 32], neg[N / 32];
} cpack_t;

static void c_pack(cpack_t *cp, const int32_t c[N])
{
  memset(cp, 0, sizeof *cp);
  for (unsigned n = 0; n < N; n++) {
    cp->nz[n >> 5] |= ((uint32_t)c[n] & 1u) << (n & 31);
    cp->neg[n >> 5] |= ((uint32_t)c[n] >> 31) << (n & 31);
  }
}

/* (c a)[m] in Z[X]/(X^256 + 1), exactly, for a small polynomial a in the
 * normal domain. Runs over all 256 coefficients of c whatever their value;
 * only the loop indices (public) choose the sign of the wrap-around. The
 * sum starts at coefficient off (random in the secure build, CM-S05). */
static int32_t c_mul_coef(const cpack_t *cp, const int32_t a[N], unsigned m, unsigned off)
{
  int32_t s = 0;
  for (unsigned k = 0; k < N; k++) {
    unsigned i = (k + off) & (N - 1), w = i >> 5, b = i & 31;
    int32_t nz = (int32_t)((cp->nz[w] >> b) & 1), ng = (int32_t)((cp->neg[w] >> b) & 1);
    int32_t t = (nz - 2 * (nz & ng)) * a[(m - i) & (N - 1)];
    s += i <= m ? t : -t;
  }
  return s;
}

/* Hint encoding without a bitmap: if bit, h[idx] = n. idx and bit are
 * secret until the signature is accepted, so every slot is written with a
 * mask (no secret-dependent address). idx >= OMEGA writes nothing; such an
 * attempt is rejected by the hint count. */
static void hint_put(uint8_t *h, uint32_t idx, uint32_t bit, unsigned n)
{
  for (unsigned s = 0; s < OMEGA; s++) {
    uint32_t eq = ct_barrier_u32(((uint32_t)(s ^ idx) - 1) >> 31) & bit;
    uint8_t m = (uint8_t)(0u - eq);
    h[s] = (uint8_t)((h[s] & (uint8_t)~m) | ((uint8_t)n & m));
  }
}
#endif

#if MLDSA_CM_VERIFY || MLDSA_CM_PCT
/* Row i of t1 recomputed from the secret key (A s1 + s2, then Power2Round):
 * acc = t1_i, which is public. tmp is scratch. */
static void t1_row(int32_t acc[N], int32_t tmp[N], const uint8_t *sk, unsigned i)
{
  for (unsigned j = 0; j < L; j++) {
    unpack_eta(tmp, sk + SK_S1 + (size_t)j * POLY_ETA);
    mldsa_ntt(tmp);
    mat_acc(acc, sk, i, j, tmp, j == 0);
  }
  mldsa_poly_reduce(acc);
  mldsa_invntt_tomont(acc);
  unpack_eta(tmp, sk + SK_S2 + (size_t)i * POLY_ETA);
  for (unsigned n = 0; n < N; n++) {
    int32_t t = mldsa_freeze(acc[n] + tmp[n]);
    acc[n] = (t + (1 << (MLDSA_D - 1)) - 1) >> MLDSA_D;
  }
  PQC_DECLASSIFY(acc, sizeof(int32_t) * N);
}
#endif

#if MLDSA_CM_FAULT_ANY
/* Common fault response: wipe the output, tell the platform, report. The
 * alarm word has one bit per check (1 << PQC_FAULT_*). */
static int fault_out(uint32_t alarm, uint8_t *o, size_t n)
{
  int where = 1;
  while (where < 31 && !(alarm & (1u << where))) where++;
  if (o) pqc_wipe(o, n);
  pqc_platform_fault(where);
  return MLDSA_ERR_FAULT;
}
/* Checked twice: one skipped branch does not let a fault through. The alarm
 * is 0 in every fault-free run, so revealing it leaks nothing. */
#define ALARM_CHECK(alarm, o, n)                                   \
  do {                                                             \
    PQC_DECLASSIFY((const void *)&(alarm), sizeof(alarm));         \
    if (alarm) return fault_out((alarm), (o), (n));                \
    if (alarm) return fault_out((alarm), (o), (n));                \
  } while (0)
#define ABIT(w) (1u << (w))
#endif

/* ------------------------------------------------------------- KeyGen */
#if MLDSA_V2
/* (rho, rho', K) = H(xi || k || l, 128) in its own frame, so the Keccak
 * state is gone before the matrix product: rho goes to pk and sk, K to sk,
 * rho' to the caller. */
static NOINLINE void keygen_seeds(uint8_t pk[PK_BYTES], uint8_t sk[SK_BYTES], uint8_t rhop[64],
                                  const uint8_t xi[32])
{
  uint8_t kl[2] = {K, L};
  keccak_t k;
  pqc_keccak_init(&k, SHAKE256_RATE);
  pqc_keccak_absorb(&k, xi, 32);
  pqc_keccak_absorb(&k, kl, 2);
  pqc_keccak_finalize(&k, DS_SHAKE);
  pqc_keccak_squeeze(&k, sk, 32);
  PQC_DECLASSIFY(sk, 32); /* rho is public */
  memcpy(pk, sk, 32);
  pqc_keccak_squeeze(&k, rhop, 64);
  pqc_keccak_squeeze(&k, sk + 32, 32);
  pqc_wipe(&k, sizeof k);
}
#endif

static NOINLINE void keygen_core(uint8_t pk[PK_BYTES], uint8_t sk[SK_BYTES], const uint8_t xi[32])
{
#if MLDSA_V2
  uint8_t seeds[64]; /* rho' only: rho is read back from sk */
  const uint8_t *rho = sk, *rhop = seeds;
#else
  uint8_t seeds[128]; /* rho (32) | rho' (64) | K (32) */
  uint8_t kl[2] = {K, L};
  keccak_t k;
  const uint8_t *rho = seeds, *rhop = seeds + 32;
#endif
  int32_t acc[N], tmp[N];
#if !MLDSA_RECOMPUTE
  int32_t s1hat[L][N];
#endif

#if MLDSA_V2
  keygen_seeds(pk, sk, seeds, xi);
#else
  pqc_keccak_init(&k, SHAKE256_RATE);
  pqc_keccak_absorb(&k, xi, 32);
  pqc_keccak_absorb(&k, kl, 2);
  pqc_keccak_finalize(&k, DS_SHAKE);
  pqc_keccak_squeeze(&k, seeds, 128);
  pqc_wipe(&k, sizeof k);
  PQC_DECLASSIFY(seeds, 32); /* rho is public */
  memcpy(pk, seeds, 32);
  memcpy(sk, seeds, 32);
  memcpy(sk + 32, seeds + 96, 32);
#endif

  /* s1 then s2, sampled and packed straight into sk (they are contiguous). */
  for (unsigned r = 0; r < L + K; r++) {
    rej_bounded(tmp, rhop, r);
    uint8_t *p = sk + SK_S1 + (size_t)r * POLY_ETA;
    for (unsigned n = 0; n < N; n++) put_bits(p, (size_t)n * ETA_BITS, ETA_BITS, (uint32_t)(ETA - tmp[n]));
  }
#if !MLDSA_RECOMPUTE
  for (unsigned j = 0; j < L; j++) {
    unpack_eta(s1hat[j], sk + SK_S1 + (size_t)j * POLY_ETA);
    mldsa_ntt(s1hat[j]);
  }
#endif

  /* t = A s1 + s2, one row at a time; t1 goes to pk, t0 to sk at once. */
  for (unsigned i = 0; i < K; i++) {
    for (unsigned j = 0; j < L; j++) {
#if MLDSA_RECOMPUTE
      unpack_eta(tmp, sk + SK_S1 + (size_t)j * POLY_ETA);
      mldsa_ntt(tmp);
      mat_acc(acc, rho, i, j, tmp, j == 0);
#else
      mat_acc(acc, rho, i, j, s1hat[j], j == 0);
#endif
    }
    mldsa_poly_reduce(acc);
    mldsa_invntt_tomont(acc);
    unpack_eta(tmp, sk + SK_S2 + (size_t)i * POLY_ETA);
    for (unsigned n = 0; n < N; n++) {
      int32_t t = mldsa_freeze(acc[n] + tmp[n]);
      if (n == 0 && MLDSA_FI(FI_KEYGEN_T)) t ^= 1 << 20; /* fault simulation only */
      int32_t t1 = (t + (1 << (MLDSA_D - 1)) - 1) >> MLDSA_D;
      int32_t t0 = t - (t1 << MLDSA_D);
      PQC_DECLASSIFY(&t1, sizeof t1); /* t1 is the public key */
      put_bits(pk + 32, ((size_t)i * N + n) * 10, 10, (uint32_t)t1);
      put_bits(sk + SK_T0, ((size_t)i * N + n) * 13, 13, (uint32_t)((1 << 12) - t0));
    }
  }
  mldsa_tr_from_pk(sk + 64, pk, PK_BYTES);

  pqc_wipe(seeds, sizeof seeds);
  pqc_wipe(acc, sizeof acc);
  pqc_wipe(tmp, sizeof tmp);
#if !MLDSA_RECOMPUTE
  pqc_wipe(s1hat, sizeof s1hat);
#endif
}

#if MLDSA_CM_PCT
/* Key-pair consistency check (CM-F05): t1 recomputed from s1 and s2 must be
 * the t1 in pk, and H(pk) must be the tr in sk. A full sign-then-verify test
 * would need a second signature-sized buffer; this check catches the same
 * faults in key generation (any corrupted s1, s2, t or packing). The
 * application can add a FIPS 140-3 sign/verify self-test with its own
 * buffer. */
static NOINLINE uint32_t pk_check(const uint8_t *pk, const uint8_t *sk)
{
  int32_t acc[N], tmp[N];
  uint8_t tr[64];
  uint32_t d = 0, rows = 0;
  for (unsigned n = 0; n < 32; n++) d |= (uint32_t)(pk[n] ^ sk[n]);
  for (unsigned i = 0; i < K; i++, rows++) {
    t1_row(acc, tmp, sk, i);
    for (unsigned n = 0; n < N; n++)
      d |= get_bits(pk + 32, ((size_t)i * N + n) * 10, 10) ^ (uint32_t)acc[n];
  }
  mldsa_tr_from_pk(tr, pk, PK_BYTES);
  for (unsigned n = 0; n < 64; n++) d |= (uint32_t)(tr[n] ^ sk[64 + n]);
  d |= rows ^ K;
  pqc_wipe(acc, sizeof acc);
  pqc_wipe(tmp, sizeof tmp);
  return nz32(d);
}
#endif

int FN(keypair_internal)(uint8_t pk[PK_BYTES], uint8_t sk[SK_BYTES], const uint8_t xi[32])
{
  keygen_core(pk, sk, xi);
#if MLDSA_CM_PCT
  {
    volatile uint32_t alarm = pk_check(pk, sk) << PQC_FAULT_PCT;
    if (alarm) pqc_wipe(sk, SK_BYTES);
    ALARM_CHECK(alarm, pk, PK_BYTES);
  }
#endif
  return 0;
}

/* --------------------------------------------------------------- Sign */
int FN(check_sk)(const uint8_t *sk, size_t sk_len)
{
  uint32_t bad = 0;
  if (sk_len != SK_BYTES) return MLDSA_ERR_LENGTH;
  for (size_t i = 0; i < (size_t)(L + K) * N; i++)
    bad |= mldsa_ge((int32_t)get_bits(sk + SK_S1, i * ETA_BITS, ETA_BITS), 2 * ETA + 1);
  PQC_DECLASSIFY(&bad, sizeof bad);
  return bad ? MLDSA_ERR_INPUT : 0;
}

/* Sign_internal from mu (FIPS 204 Algorithm 7, lines 7 to 33). */
static NOINLINE int sign_core(uint8_t sig[SIG_BYTES], const uint8_t mu[64], const uint8_t *rnd,
                              const uint8_t *sk)
{
  static const uint8_t zero32[32] = {0};
  const uint8_t *rho = sk;
  uint8_t rho2[64];
#if MLDSA_V2
  cpack_t cp;              /* c as bit masks; NTT(c) lives in acc in the z pass */
  uint8_t *hs = sig + SIG_H; /* hints written in place */
#define CHAT acc
#else
  uint8_t hbits[K][N / 8];
  int32_t chat[N];
#define CHAT chat
#endif
  int32_t tmp[N];
#if MLDSA_RECOMPUTE
  int32_t acc[N];
#else
  int32_t w[K][N];
#endif
  keccak_t hc;
  unsigned kappa = 0;
  int ret = MLDSA_ERR_ATTEMPTS;
#if MLDSA_CM_HARDENED
  unsigned rows_z = 0, rows_h = 0; /* loop completion (CM-F04) */
#endif

  /* rho'' = H(K || rnd || mu, 64) */
  pqc_keccak_init(&hc, SHAKE256_RATE);
  pqc_keccak_absorb(&hc, sk + 32, 32);
  pqc_keccak_absorb(&hc, rnd ? rnd : zero32, 32);
  pqc_keccak_absorb(&hc, mu, 64);
  pqc_keccak_finalize(&hc, DS_SHAKE);
  pqc_keccak_squeeze(&hc, rho2, 64);

  for (unsigned attempt = 0; attempt < MLDSA_MAX_ATTEMPTS; attempt++, kappa += L) {
    uint32_t bad = 0, cnt = 0;

    /* w = A NTT(y); w1 = HighBits(w) hashed row by row into c-tilde. */
    w1_sink ws;
    DELAY();
    pqc_keccak_init(&hc, SHAKE256_RATE);
    pqc_keccak_absorb(&hc, mu, 64);
    sink_init(&ws, &hc, W1_BITS);
#if MLDSA_RECOMPUTE
    for (unsigned i = 0; i < K; i++) {
      for (unsigned j = 0; j < L; j++) {
        expand_mask(tmp, rho2, kappa + j, 0);
        mldsa_ntt(tmp);
        mat_acc(acc, rho, i, j, tmp, j == 0);
      }
      mldsa_poly_reduce(acc);
      mldsa_invntt_tomont(acc);
      for (unsigned n = 0; n < N; n++) w1_put(&ws, highbits(mldsa_freeze(acc[n])));
    }
#else
    for (unsigned j = 0; j < L; j++) {
      expand_mask(tmp, rho2, kappa + j, 0);
      mldsa_ntt(tmp);
      for (unsigned i = 0; i < K; i++) mat_acc(w[i], rho, i, j, tmp, j == 0);
    }
    for (unsigned i = 0; i < K; i++) {
      mldsa_poly_reduce(w[i]);
      mldsa_invntt_tomont(w[i]);
      for (unsigned n = 0; n < N; n++) w1_put(&ws, highbits(mldsa_freeze(w[i][n])));
    }
#endif
    pqc_keccak_finalize(&hc, DS_SHAKE);
    pqc_keccak_squeeze(&hc, sig, CTILDE);

    /* c_hat = NTT(SampleInBall(c-tilde)) */
    sample_in_ball(CHAT, sig);
    if (MLDSA_FI(FI_SIGN_C)) CHAT[0] += 1; /* fault simulation only */
#if MLDSA_V2
    c_pack(&cp, CHAT);
#endif
    mldsa_ntt(CHAT);
    DELAY();

    /* z = y + c s1, checked and packed into the signature; the row order is
     * random in the secure build. */
    unsigned roff = SHUF_OFF(0xFFFF) % L;
#if MLDSA_CM_HARDENED
    rows_z = 0;
#endif
    for (unsigned t = 0; t < L; t++) {
      unsigned r = (t + roff) % L;
      unpack_eta(tmp, sk + SK_S1 + (size_t)r * POLY_ETA);
      mul_c(tmp, CHAT);
      expand_mask(tmp, rho2, kappa + r + (unsigned)MLDSA_FI(FI_SIGN_Y), 1);
      uint8_t *p = sig + SIG_Z + (size_t)r * POLY_Z;
      for (unsigned n = 0; n < N; n++) {
        bad |= mldsa_ge(mldsa_abs(tmp[n]), GAMMA1 - BETA);
        put_bits(p, (size_t)n * Z_BITS, Z_BITS, (uint32_t)(GAMMA1 - tmp[n]));
      }
#if MLDSA_CM_HARDENED
      rows_z++;
#endif
    }
    PQC_DECLASSIFY(&bad, sizeof bad); /* the restart decision is public */
    if (bad && MLDSA_FI(FI_SKIP_ZCHECK)) bad = 0; /* fault simulation only */
    if (bad) continue;
    DELAY();

    /* r0 = LowBits(w - c s2), c t0 and the hints, row by row. */
#if MLDSA_V2
    memset(hs, 0, OMEGA + K);
#else
    memset(hbits, 0, sizeof hbits);
#endif
#if MLDSA_CM_HARDENED
    rows_h = 0;
#endif
    for (unsigned i = 0; i < K; i++) {
#if MLDSA_RECOMPUTE
      for (unsigned j = 0; j < L; j++) {
        expand_mask(tmp, rho2, kappa + j, 0);
        mldsa_ntt(tmp);
        mat_acc(acc, rho, i, j, tmp, j == 0);
      }
      mldsa_poly_reduce(acc);
      mldsa_invntt_tomont(acc);
      int32_t *wi = acc;
#else
      int32_t *wi = w[i];
#endif
      unpack_eta(tmp, sk + SK_S2 + (size_t)i * POLY_ETA);
#if MLDSA_V2
      unsigned coff = SHUF_OFF(N - 1);
#else
      mul_c(tmp, chat);
#endif
      for (unsigned n = 0; n < N; n++) {
        int32_t a0;
#if MLDSA_V2
        wi[n] = mldsa_freeze(wi[n] - c_mul_coef(&cp, tmp, n, coff));
#else
        wi[n] = mldsa_freeze(wi[n] - tmp[n]);
#endif
        (void)decompose(&a0, wi[n]);
        bad |= mldsa_ge(mldsa_abs(a0), GAMMA2 - BETA);
      }
      unpack_t0(tmp, sk + SK_T0 + (size_t)i * POLY_T0);
#if !MLDSA_V2
      mul_c(tmp, chat);
#endif
      for (unsigned n = 0; n < N; n++) {
#if MLDSA_V2
        int32_t ct0 = c_mul_coef(&cp, tmp, n, coff);
#else
        int32_t ct0 = mldsa_reduce32(tmp[n]);
#endif
        bad |= mldsa_ge(mldsa_abs(ct0), GAMMA2);
        uint32_t h = (uint32_t)(highbits(mldsa_freeze(wi[n] + ct0)) ^ highbits(wi[n]));
        h = (h | (0u - h)) >> 31; /* 1 if the high bits differ */
#if MLDSA_V2
        hint_put(hs, cnt, h, n);
#else
        hbits[i][n >> 3] |= (uint8_t)(h << (n & 7));
#endif
        cnt += h;
      }
#if MLDSA_V2
      hs[OMEGA + i] = (uint8_t)cnt; /* > OMEGA only in a rejected attempt */
#endif
#if MLDSA_CM_HARDENED
      rows_h++;
#endif
    }
    bad |= mldsa_ge((int32_t)cnt, OMEGA + 1);
    PQC_DECLASSIFY(&bad, sizeof bad);
    if (bad) continue;

    /* Accepted: the hints are part of the public signature. */
#if MLDSA_V2
    PQC_DECLASSIFY(hs, OMEGA + K);
    if (cnt < OMEGA && MLDSA_FI(FI_SIGN_HINT)) hs[0] ^= 1; /* fault simulation only */
#else
    PQC_DECLASSIFY(hbits, sizeof hbits);
    if (cnt < OMEGA && MLDSA_FI(FI_SIGN_HINT)) hbits[0][0] ^= 1; /* fault simulation only */
    {
      uint8_t *h = sig + SIG_H;
      unsigned idx = 0;
      memset(h, 0, OMEGA + K);
      for (unsigned i = 0; i < K; i++) {
        for (unsigned n = 0; n < N; n++)
          if ((hbits[i][n >> 3] >> (n & 7)) & 1) h[idx++] = (uint8_t)n;
        h[OMEGA + i] = (uint8_t)idx;
      }
    }
#endif
    ret = 0;
#if MLDSA_CM_HARDENED
    if (rows_z != L || rows_h != K) ret = MLDSA_ERR_FAULT;
#endif
    break;
  }

  if (ret) pqc_wipe(sig, SIG_BYTES);
  pqc_wipe(rho2, sizeof rho2);
#if MLDSA_V2
  pqc_wipe(&cp, sizeof cp);
#else
  pqc_wipe(hbits, sizeof hbits);
  pqc_wipe(chat, sizeof chat);
#endif
#undef CHAT
  pqc_wipe(tmp, sizeof tmp);
#if MLDSA_RECOMPUTE
  pqc_wipe(acc, sizeof acc);
#else
  pqc_wipe(w, sizeof w);
#endif
  pqc_wipe(&hc, sizeof hc);
  return ret;
}

#if MLDSA_CM_VERIFY
static NOINLINE int verify_core(const uint8_t *sig, const uint8_t mu[64], const uint8_t *pk,
                                const uint8_t *sk);
#endif

int FN(sign_mu)(uint8_t sig[SIG_BYTES], const uint8_t mu[64], const uint8_t *rnd,
                const uint8_t *sk, size_t sk_len)
{
  CFI_DECL;
  int r = FN(check_sk)(sk, sk_len);
  if (r) {
    pqc_wipe(sig, SIG_BYTES);
    return r;
  }
  CFI_STEP(1);
  r = sign_core(sig, mu, rnd, sk);
  if (r == MLDSA_ERR_ATTEMPTS) return r;
#if MLDSA_CM_FAULT_ANY
  {
    volatile uint32_t alarm = nz32((uint32_t)r) << PQC_FAULT_LOOP;
    CFI_STEP(2);
#if MLDSA_CM_VERIFY
    /* Verify-after-sign (CM-F01): a fault anywhere in signing (c, y, z, the
     * rejection checks, the hints, the key) gives a signature that does not
     * verify, or a key whose t1 does not hash to tr. */
    DELAY();
    PQC_DECLASSIFY(sig, SIG_BYTES); /* the signature is the public output */
    alarm |= nz32((uint32_t)verify_core(sig, mu, NULL, sk)) << PQC_FAULT_VERIFY;
    CFI_STEP(4);
#endif
    alarm |= (uint32_t)(!CFI_OK(3 + 4 * MLDSA_CM_VERIFY)) << PQC_FAULT_FLOW;
    ALARM_CHECK(alarm, sig, SIG_BYTES);
  }
#endif
  return r;
}

/* mu for the three message interfaces; kind 0 = internal, 1 = pure,
 * 2 = pre-hash. Kept out of line so the Keccak state is gone before the
 * signing or verification core runs. */
static NOINLINE int make_mu(uint8_t mu[64], const uint8_t tr[64], int kind, const uint8_t *m,
                            size_t m_len, const uint8_t *ctx, size_t ctx_len,
                            const uint8_t *oid, size_t oid_len)
{
  mldsa_mu_t st;
  int r = 0;
  if (kind == 0)
    mldsa_mu_init(&st, tr);
  else if (kind == 1)
    r = mldsa_mu_init_pure(&st, tr, ctx, ctx_len);
  else
    r = mldsa_mu_init_prehash(&st, tr, ctx, ctx_len, oid, oid_len, m, m_len);
  if (r) return r;
  if (kind != 2) mldsa_mu_update(&st, m, m_len);
  mldsa_mu_final(&st, mu);
  return 0;
}

static int sign_any(uint8_t sig[SIG_BYTES], int kind, const uint8_t *m, size_t m_len,
                    const uint8_t *ctx, size_t ctx_len, const uint8_t *oid, size_t oid_len,
                    const uint8_t *rnd, const uint8_t *sk, size_t sk_len)
{
  uint8_t mu[64];
  int r;
  if (sk_len != SK_BYTES) {
    pqc_wipe(sig, SIG_BYTES);
    return MLDSA_ERR_LENGTH;
  }
  r = make_mu(mu, sk + 64, kind, m, m_len, ctx, ctx_len, oid, oid_len);
  if (r) {
    pqc_wipe(sig, SIG_BYTES);
    return r;
  }
  return FN(sign_mu)(sig, mu, rnd, sk, sk_len);
}

int FN(sign)(uint8_t sig[SIG_BYTES], const uint8_t *m, size_t m_len, const uint8_t *ctx,
             size_t ctx_len, const uint8_t *rnd, const uint8_t *sk, size_t sk_len)
{
  return sign_any(sig, 1, m, m_len, ctx, ctx_len, NULL, 0, rnd, sk, sk_len);
}

int FN(sign_internal)(uint8_t sig[SIG_BYTES], const uint8_t *mp, size_t mp_len,
                      const uint8_t *rnd, const uint8_t *sk, size_t sk_len)
{
  return sign_any(sig, 0, mp, mp_len, NULL, 0, NULL, 0, rnd, sk, sk_len);
}

int FN(sign_prehash)(uint8_t sig[SIG_BYTES], const uint8_t *ph, size_t ph_len,
                     const uint8_t *oid, size_t oid_len, const uint8_t *ctx, size_t ctx_len,
                     const uint8_t *rnd, const uint8_t *sk, size_t sk_len)
{
  return sign_any(sig, 2, ph, ph_len, ctx, ctx_len, oid, oid_len, rnd, sk, sk_len);
}

/* ------------------------------------------------------------- Verify */
/* Verify_internal from mu (FIPS 204 Algorithm 8). Everything is public.
 * Exactly one of pk and sk is given. With sk (verify-after-sign in the
 * secure build), t1 is recomputed from the secret key row by row and H(pk)
 * is compared with the tr stored in sk. Returns 0, MLDSA_ERR_VERIFY, or
 * MLDSA_ERR_FAULT when a hardened check sees an impossible state. */
static NOINLINE int verify_core(const uint8_t *sig, const uint8_t mu[64], const uint8_t *pk,
                                const uint8_t *sk)
{
  const uint8_t *h = sig + SIG_H, *zp = sig + SIG_Z;
  const uint8_t *rho = pk ? pk : sk;
  int32_t acc[N], tmp[N];
#if !MLDSA_RECOMPUTE
  int32_t zhat[L][N];
#endif
  uint8_t c2[CTILDE];
  keccak_t hc;
  w1_sink ws;
  unsigned idx = 0;
  size_t zc = 0;
#if MLDSA_CM_VERIFY
  keccak_t ht;
  w1_sink ts;
#endif
  CFI_DECL;
  (void)sk;

  /* HintBitUnpack checks (Algorithm 21). */
  if (!MLDSA_FI(FI_VER_HINT)) { /* fault simulation: the whole check skipped */
    for (unsigned i = 0; i < K; i++) {
      unsigned lim = h[OMEGA + i];
      if (lim < idx || lim > OMEGA) return MLDSA_ERR_VERIFY;
      for (unsigned m = idx + 1; m < lim; m++)
        if (h[m - 1] >= h[m]) return MLDSA_ERR_VERIFY;
      idx = lim;
    }
    for (unsigned m = idx; m < OMEGA; m++)
      if (h[m]) return MLDSA_ERR_VERIFY;
    CFI_STEP(1);
  }
  /* ||z|| < gamma1 - beta */
  for (; zc < (size_t)L * N; zc++) {
    int32_t z = GAMMA1 - (int32_t)get_bits(zp, zc * Z_BITS, Z_BITS);
    if (mldsa_abs(z) >= GAMMA1 - BETA) return MLDSA_ERR_VERIFY;
  }
  CFI_STEP(2);
#if !MLDSA_RECOMPUTE
  for (unsigned j = 0; j < L; j++) {
    for (unsigned n = 0; n < N; n++)
      zhat[j][n] = GAMMA1 - (int32_t)get_bits(zp, ((size_t)j * N + n) * Z_BITS, Z_BITS);
    mldsa_ntt(zhat[j]);
  }
#endif

  pqc_keccak_init(&hc, SHAKE256_RATE);
  pqc_keccak_absorb(&hc, mu, 64);
  sink_init(&ws, &hc, W1_BITS);
#if MLDSA_CM_VERIFY
  if (!pk) { /* tr' = H(rho || t1), t1 recomputed below */
    pqc_keccak_init(&ht, SHAKE256_RATE);
    pqc_keccak_absorb(&ht, sk, 32);
    sink_init(&ts, &ht, 10);
  }
#endif
  idx = 0;
  for (unsigned i = 0; i < K; i++) {
    /* acc = -NTT(c) o NTT(t1_i * 2^d) + sum_j A[i][j] o NTT(z_j) */
#if MLDSA_CM_VERIFY
    if (!pk) {
      t1_row(acc, tmp, sk, i);
      for (unsigned n = 0; n < N; n++) {
        w1_put(&ts, acc[n]);
        acc[n] <<= MLDSA_D;
      }
    } else
#endif
    for (unsigned n = 0; n < N; n++)
      acc[n] = (int32_t)get_bits(pk + 32, ((size_t)i * N + n) * 10, 10) << MLDSA_D;
    sample_in_ball(tmp, sig);
    mldsa_ntt(tmp);
    mldsa_ntt(acc);
    for (unsigned n = 0; n < N; n++) acc[n] = -mldsa_mont((int64_t)acc[n] * tmp[n]);
    for (unsigned j = 0; j < L; j++) {
#if MLDSA_RECOMPUTE
      for (unsigned n = 0; n < N; n++)
        tmp[n] = GAMMA1 - (int32_t)get_bits(zp, ((size_t)j * N + n) * Z_BITS, Z_BITS);
      mldsa_ntt(tmp);
      mat_acc(acc, rho, i, j, tmp, 0);
#else
      mat_acc(acc, rho, i, j, zhat[j], 0);
#endif
    }
    mldsa_poly_reduce(acc);
    mldsa_invntt_tomont(acc);
    unsigned end = h[OMEGA + i];
    for (unsigned n = 0; n < N; n++) {
      unsigned hint = 0;
      if (idx < end && h[idx] == n) {
        hint = 1;
        idx++;
      }
      w1_put(&ws, use_hint(mldsa_freeze(acc[n]), hint));
    }
    CFI_STEP(4);
  }
  pqc_keccak_finalize(&hc, DS_SHAKE);
  pqc_keccak_squeeze(&hc, c2, CTILDE);

  /* c-tilde comparison. The hardened build keeps a second, independent
   * accumulator (sum of byte differences), so one fault on the result
   * cannot turn a mismatch into a match (CM-F03). */
  {
    uint32_t d1 = 0, d2 = 0;
    unsigned cmp = 0;
    for (; cmp < CTILDE; cmp++) {
      d1 |= (uint32_t)(c2[cmp] ^ sig[cmp]);
      d2 += (uint8_t)(c2[cmp] - sig[cmp]);
    }
    if (MLDSA_FI(FI_VER_CMP)) d1 = 0; /* fault simulation only */
#if MLDSA_CM_VERIFY
    if (!pk) { /* the key must hash to its own tr */
      uint8_t tr[64];
      pqc_keccak_finalize(&ht, DS_SHAKE);
      pqc_keccak_squeeze(&ht, tr, 64);
      for (unsigned n = 0; n < 64; n++) d1 |= (uint32_t)(tr[n] ^ sk[64 + n]);
      for (unsigned n = 0; n < 64; n++) d2 |= (uint32_t)(tr[n] ^ sk[64 + n]);
    }
#endif
#if MLDSA_CM_HARDENED || MLDSA_CM_CFI
    {
      volatile uint32_t alarm = 0;
      CFI_STEP(8);
#if MLDSA_CM_HARDENED
      alarm |= (nz32(d1) ^ nz32(d2)) << PQC_FAULT_COMPARE;
      alarm |= nz32((uint32_t)(cmp ^ CTILDE) | (uint32_t)(zc ^ (size_t)L * N)) << PQC_FAULT_LOOP;
#endif
      alarm |= (uint32_t)(!CFI_OK(1 + 2 + 4 * K + 8)) << PQC_FAULT_FLOW;
      ALARM_CHECK(alarm, NULL, 0);
    }
#endif
    (void)zc;
    (void)d2; /* used by the hardened build only */
    return d1 ? MLDSA_ERR_VERIFY : 0;
  }
}

int FN(verify_mu)(const uint8_t *sig, size_t sig_len, const uint8_t mu[64], const uint8_t *pk,
                  size_t pk_len)
{
  if (sig_len != SIG_BYTES || pk_len != PK_BYTES) return MLDSA_ERR_LENGTH;
  return verify_core(sig, mu, pk, NULL);
}

static int verify_any(const uint8_t *sig, size_t sig_len, int kind, const uint8_t *m,
                      size_t m_len, const uint8_t *ctx, size_t ctx_len, const uint8_t *oid,
                      size_t oid_len, const uint8_t *pk, size_t pk_len)
{
  uint8_t mu[64];
  int r;
  if (sig_len != SIG_BYTES || pk_len != PK_BYTES) return MLDSA_ERR_LENGTH;
  mldsa_tr_from_pk(mu, pk, PK_BYTES); /* tr, then replaced by mu */
  r = make_mu(mu, mu, kind, m, m_len, ctx, ctx_len, oid, oid_len);
  if (r) return r;
  return verify_core(sig, mu, pk, NULL);
}

int FN(verify)(const uint8_t *sig, size_t sig_len, const uint8_t *m, size_t m_len,
               const uint8_t *ctx, size_t ctx_len, const uint8_t *pk, size_t pk_len)
{
  return verify_any(sig, sig_len, 1, m, m_len, ctx, ctx_len, NULL, 0, pk, pk_len);
}

int FN(verify_internal)(const uint8_t *sig, size_t sig_len, const uint8_t *mp, size_t mp_len,
                        const uint8_t *pk, size_t pk_len)
{
  return verify_any(sig, sig_len, 0, mp, mp_len, NULL, 0, NULL, 0, pk, pk_len);
}

int FN(verify_prehash)(const uint8_t *sig, size_t sig_len, const uint8_t *ph, size_t ph_len,
                       const uint8_t *oid, size_t oid_len, const uint8_t *ctx, size_t ctx_len,
                       const uint8_t *pk, size_t pk_len)
{
  return verify_any(sig, sig_len, 2, ph, ph_len, ctx, ctx_len, oid, oid_len, pk, pk_len);
}
