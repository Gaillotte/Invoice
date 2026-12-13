/*
 * ML-KEM and ML-DSA test firmware for Cortex-M. The host drives it with a stream of
 * requests: each names an operation, a parameter set and its inputs; the
 * firmware runs the library call with the stack painted and a tick counter
 * running, and returns the result, the peak stack and the ticks. No test data
 * is stored on the device, so the whole vector database goes through it.
 *
 * The stream comes from the UART (a board, answered request by request) or,
 * under QEMU, from a batch preloaded into memory (see board_mps2.c).
 *
 * Request:  'M' 'K' op:u8 ps:u8 nfields:u8 { len:u32le bytes }*
 *           len = 0xFFFFFFFF means "the value kept on the device": the ek and
 *           dk of the last key generation, the ct of the last encapsulation.
 * Response: 'R' 'S' status:i32le stack:u32le ticks:u32le nfields:u8 { len:u32le bytes }*
 *           Long outputs (ek, dk, ct) come back as SHA3-256 hashes; shared
 *           keys come back as they are.
 *
 * ML-DSA requests (ps 0, 1, 2 = ML-DSA-44, -65, -87):
 *   DSA_KEYGEN  fields: xi                      -> hash(pk), hash(sk)
 *   DSA_SIGN    fields: iface, sk|KEEP, m, ctx, oid, rnd (empty = deterministic)
 *                                               -> hash(signature)
 *   DSA_VERIFY  fields: iface, pk|KEEP, m, ctx, oid, sig|KEEP -> status only
 *   iface (one byte): 0 internal (m = M'), 1 pure (m = message), 2 pre-hash
 *   (m = PH(M)), 3 external mu (m = mu). KEEP refers to the pk and sk of the
 *   last ML-DSA key generation and to the last signature.
 */
#include <stdint.h>
#include <string.h>

#include "fips202.h"
#include "fw.h"
#include "mldsa.h"
#include "mlkem.h"

enum {
  OP_INFO = 0, OP_KEYGEN = 1, OP_ENCAPS = 2, OP_DECAPS = 3, OP_CHECK_EK = 4,
  OP_CHECK_DK = 5, OP_CALIBRATE = 6, OP_NOP = 7, OP_EXIT = 8,
  OP_DSA_KEYGEN = 10, OP_DSA_SIGN = 11, OP_DSA_VERIFY = 12
};
#define ST_BAD_REQUEST (-100)
#define FIELD_CAP 8192 /* ML-DSA messages of up to 8 KB (ACVP) */
#define MAX_FIELDS 6
#define KEEP 0xFFFFFFFFu

typedef struct {
  uint32_t ek_len, dk_len, ct_len;
  int (*keypair)(uint8_t *, uint8_t *, const uint8_t *, const uint8_t *);
  int (*encaps)(uint8_t *, uint8_t *, const uint8_t *, size_t, const uint8_t *);
  int (*decaps)(uint8_t *, const uint8_t *, size_t, const uint8_t *, size_t);
  int (*check_ek)(const uint8_t *, size_t);
  int (*check_dk)(const uint8_t *, size_t);
} api_t;

static const api_t APIS[3] = {
  {MLKEM512_EK_BYTES, MLKEM512_DK_BYTES, MLKEM512_CT_BYTES, mlkem512_keypair_derand,
   mlkem512_encaps_derand, mlkem512_decaps, mlkem512_check_ek, mlkem512_check_dk},
  {MLKEM768_EK_BYTES, MLKEM768_DK_BYTES, MLKEM768_CT_BYTES, mlkem768_keypair_derand,
   mlkem768_encaps_derand, mlkem768_decaps, mlkem768_check_ek, mlkem768_check_dk},
  {MLKEM1024_EK_BYTES, MLKEM1024_DK_BYTES, MLKEM1024_CT_BYTES, mlkem1024_keypair_derand,
   mlkem1024_encaps_derand, mlkem1024_decaps, mlkem1024_check_ek, mlkem1024_check_dk},
};

typedef struct {
  uint32_t pk_len, sk_len, sig_len;
  int (*keypair)(uint8_t *, uint8_t *, const uint8_t *);
  int (*sign_mu)(uint8_t *, const uint8_t *, const uint8_t *, const uint8_t *, size_t);
  int (*sign)(uint8_t *, const uint8_t *, size_t, const uint8_t *, size_t, const uint8_t *,
              const uint8_t *, size_t);
  int (*sign_internal)(uint8_t *, const uint8_t *, size_t, const uint8_t *, const uint8_t *,
                       size_t);
  int (*sign_prehash)(uint8_t *, const uint8_t *, size_t, const uint8_t *, size_t,
                      const uint8_t *, size_t, const uint8_t *, const uint8_t *, size_t);
  int (*verify_mu)(const uint8_t *, size_t, const uint8_t *, const uint8_t *, size_t);
  int (*verify)(const uint8_t *, size_t, const uint8_t *, size_t, const uint8_t *, size_t,
                const uint8_t *, size_t);
  int (*verify_internal)(const uint8_t *, size_t, const uint8_t *, size_t, const uint8_t *,
                         size_t);
  int (*verify_prehash)(const uint8_t *, size_t, const uint8_t *, size_t, const uint8_t *,
                        size_t, const uint8_t *, size_t, const uint8_t *, size_t);
} dsa_api_t;

#define DSA_API(ps)                                                                      \
  {MLDSA##ps##_PK_BYTES, MLDSA##ps##_SK_BYTES, MLDSA##ps##_SIG_BYTES,                    \
   mldsa##ps##_keypair_internal, mldsa##ps##_sign_mu, mldsa##ps##_sign,                  \
   mldsa##ps##_sign_internal, mldsa##ps##_sign_prehash, mldsa##ps##_verify_mu,           \
   mldsa##ps##_verify, mldsa##ps##_verify_internal, mldsa##ps##_verify_prehash}
static const dsa_api_t DSA_APIS[3] = {DSA_API(44), DSA_API(65), DSA_API(87)};

/* Request, kept and result buffers: static, outside the measured stack. */
static uint8_t field[MAX_FIELDS][FIELD_CAP];
static uint32_t flen[MAX_FIELDS];
static const uint8_t *in_p[MAX_FIELDS];
static uint32_t in_n[MAX_FIELDS];
static uint8_t kept_ek[MLKEM1024_EK_BYTES], kept_dk[MLKEM1024_DK_BYTES];
static uint8_t kept_ct[MLKEM1024_CT_BYTES];
static uint32_t kept_ek_n, kept_dk_n, kept_ct_n;
static uint8_t out_ek[MLKEM1024_EK_BYTES], out_dk[MLKEM1024_DK_BYTES];
static uint8_t out_ct[MLKEM1024_CT_BYTES], out_ss[32];
static keccak_t hash_state;
static uint8_t kept_pk[MLDSA87_PK_BYTES], kept_sk[MLDSA87_SK_BYTES], kept_sig[MLDSA87_SIG_BYTES];
static uint32_t kept_pk_n, kept_sk_n, kept_sig_n;
static uint8_t out_pk[MLDSA87_PK_BYTES], out_sk[MLDSA87_SK_BYTES], out_sig[MLDSA87_SIG_BYTES];

static struct {
  const api_t *a;
  const dsa_api_t *d;
  int iface;
  int op;
  uint32_t n;
  int rc;
} job;

/* ------------------------------------------------------------------ link */

static uint32_t get_u32(void)
{
  uint32_t v = 0;
  for (int i = 0; i < 4; i++) v |= (uint32_t)fw_getc() << (8 * i);
  return v;
}

static void put_u32(uint32_t v)
{
  for (int i = 0; i < 4; i++) fw_putc((uint8_t)(v >> (8 * i)));
}

static void put_field(const void *p, uint32_t n)
{
  const uint8_t *b = p;
  put_u32(n);
  for (uint32_t i = 0; i < n; i++) fw_putc(b[i]);
}

static void put_hash(const uint8_t *p, uint32_t n)
{
  uint8_t h[32];
  pqc_sha3_256(&hash_state, h, p, n);
  put_field(h, 32);
}

static void respond(int32_t status, uint32_t stack, uint32_t ticks, int nfields)
{
  fw_putc('R');
  fw_putc('S');
  put_u32((uint32_t)status);
  put_u32(stack);
  put_u32(ticks);
  fw_putc((uint8_t)nfields);
}

/* ----------------------------------------------------------- measurement */

/* Two instructions per iteration: the host divides ticks by 2n to get ticks
 * per instruction. */
static __attribute__((noinline)) void spin(uint32_t n)
{
  __asm__ volatile("1: subs %0, %0, #1\n\tbne 1b" : "+r"(n));
}

static __attribute__((noinline)) void run_job(void)
{
  const api_t *a = job.a;
  switch (job.op) {
    case OP_KEYGEN: job.rc = a->keypair(out_ek, out_dk, in_p[0], in_p[1]); break;
    case OP_ENCAPS: job.rc = a->encaps(out_ct, out_ss, in_p[0], in_n[0], in_p[1]); break;
    case OP_DECAPS: job.rc = a->decaps(out_ss, in_p[0], in_n[0], in_p[1], in_n[1]); break;
    case OP_CHECK_EK: job.rc = a->check_ek(in_p[0], in_n[0]); break;
    case OP_CHECK_DK: job.rc = a->check_dk(in_p[0], in_n[0]); break;
    case OP_DSA_KEYGEN: job.rc = job.d->keypair(out_pk, out_sk, in_p[0]); break;
    case OP_DSA_SIGN: {
      const dsa_api_t *d = job.d;
      const uint8_t *rnd = in_n[5] ? in_p[5] : 0;
      switch (job.iface) {
        case 0: job.rc = d->sign_internal(out_sig, in_p[2], in_n[2], rnd, in_p[1], in_n[1]); break;
        case 1: job.rc = d->sign(out_sig, in_p[2], in_n[2], in_p[3], in_n[3], rnd, in_p[1], in_n[1]); break;
        case 2:
          job.rc = d->sign_prehash(out_sig, in_p[2], in_n[2], in_p[4], in_n[4], in_p[3], in_n[3], rnd,
                                   in_p[1], in_n[1]);
          break;
        default: job.rc = d->sign_mu(out_sig, in_p[2], rnd, in_p[1], in_n[1]); break;
      }
      break;
    }
    case OP_DSA_VERIFY: {
      const dsa_api_t *d = job.d;
      switch (job.iface) {
        case 0: job.rc = d->verify_internal(in_p[5], in_n[5], in_p[2], in_n[2], in_p[1], in_n[1]); break;
        case 1:
          job.rc = d->verify(in_p[5], in_n[5], in_p[2], in_n[2], in_p[3], in_n[3], in_p[1], in_n[1]);
          break;
        case 2:
          job.rc = d->verify_prehash(in_p[5], in_n[5], in_p[2], in_n[2], in_p[4], in_n[4], in_p[3],
                                     in_n[3], in_p[1], in_n[1]);
          break;
        default: job.rc = d->verify_mu(in_p[5], in_n[5], in_p[2], in_p[1], in_n[1]); break;
      }
      break;
    }
    case OP_CALIBRATE: spin(job.n); job.rc = 0; break;
    default: job.rc = 0; break; /* OP_NOP: the measurement's own overhead */
  }
}

extern uint8_t __stack_bottom[];
#define PAINT 0xA5u
#define GAP 64 /* bytes left untouched below the measuring frame */

/* Paints the free stack, runs the job, finds the deepest byte written. */
static __attribute__((noinline)) void measure(uint32_t *stack, uint32_t *ticks)
{
  uintptr_t sp;
  __asm__ volatile("mov %0, sp" : "=r"(sp));
  volatile uint8_t *lo = __stack_bottom;
  volatile uint8_t *hi = (volatile uint8_t *)(sp - GAP);
  for (volatile uint8_t *p = lo; p < hi; p++) *p = PAINT;
  uint32_t t0 = fw_ticks();
  run_job();
  uint32_t t1 = fw_ticks();
  volatile uint8_t *p = lo;
  while (p < hi && *p == PAINT) p++;
  *stack = (uint32_t)(sp - (uintptr_t)p);
  *ticks = (t1 - t0) & (fw_ticks_bits >= 32 ? 0xFFFFFFFFu : ((1u << fw_ticks_bits) - 1));
}

/* ------------------------------------------------------------------ main */

static const char INFO[] =
  "pqc-fw (ML-KEM, ML-DSA); mode=" FW_MODE "; link=" FW_LINK_NAME "; compiler=gcc " __VERSION__
  "; cflags=" FW_CFLAGS "; ticks=";

/* Resolves field i to the request bytes or to a kept value. */
static int resolve(int i, const uint8_t *kept, uint32_t kept_n)
{
  if (flen[i] == KEEP) {
    if (!kept || !kept_n) return 0;
    in_p[i] = kept;
    in_n[i] = kept_n;
  } else {
    in_p[i] = field[i];
    in_n[i] = flen[i];
  }
  return 1;
}

int main(void)
{
  fw_board_init();
  for (;;) {
    fw_flush();
    /* Resynchronise on the magic. */
    if (fw_getc() != 'M' || fw_getc() != 'K') continue;
    int op = fw_getc(), ps = fw_getc(), nf = fw_getc();
    int ok = nf <= MAX_FIELDS && ps <= 2;
    for (int i = 0; i < MAX_FIELDS; i++) flen[i] = 0;
    for (int i = 0; i < nf; i++) {
      uint32_t n = get_u32();
      if (i < MAX_FIELDS) flen[i] = n;
      if (n == KEEP) continue;
      for (uint32_t j = 0; j < n; j++) {
        uint8_t c = (uint8_t)fw_getc();
        if (i < MAX_FIELDS && j < FIELD_CAP) field[i][j] = c;
      }
      if (n > FIELD_CAP) ok = 0;
    }
    if (!ok) { respond(ST_BAD_REQUEST, 0, 0, 0); continue; }

    if (op == OP_INFO) {
      respond(0, 0, 0, 1);
      put_u32((uint32_t)(sizeof INFO - 1 + strlen(fw_ticks_name)));
      for (const char *s = INFO; *s; s++) fw_putc((uint8_t)*s);
      for (const char *s = fw_ticks_name; *s; s++) fw_putc((uint8_t)*s);
      continue;
    }
    if (op == OP_EXIT) {
      respond(0, 0, 0, 0);
      fw_exit(0);
    }
    if (op > OP_NOP && (op < OP_DSA_KEYGEN || op > OP_DSA_VERIFY)) {
      respond(ST_BAD_REQUEST, 0, 0, 0);
      continue;
    }

    /* Inputs: request bytes or kept values. */
    switch (op) {
      case OP_KEYGEN: ok = resolve(0, 0, 0) && resolve(1, 0, 0) && in_n[0] == 32 && in_n[1] == 32; break;
      case OP_ENCAPS: ok = resolve(0, kept_ek, kept_ek_n) && resolve(1, 0, 0) && in_n[1] == 32; break;
      case OP_DECAPS: ok = resolve(0, kept_ct, kept_ct_n) && resolve(1, kept_dk, kept_dk_n); break;
      case OP_CHECK_EK: ok = resolve(0, kept_ek, kept_ek_n); break;
      case OP_CHECK_DK: ok = resolve(0, kept_dk, kept_dk_n); break;
      case OP_CALIBRATE: ok = resolve(0, 0, 0) && in_n[0] == 4; break;
      case OP_DSA_KEYGEN: ok = nf == 1 && resolve(0, 0, 0) && in_n[0] == 32; break;
      case OP_DSA_SIGN:
      case OP_DSA_VERIFY:
        ok = nf == 6 && resolve(0, 0, 0) && in_n[0] == 1 && field[0][0] <= 3 &&
             (op == OP_DSA_SIGN ? resolve(1, kept_sk, kept_sk_n) : resolve(1, kept_pk, kept_pk_n)) &&
             resolve(2, 0, 0) && resolve(3, 0, 0) && resolve(4, 0, 0) &&
             (op == OP_DSA_SIGN ? resolve(5, 0, 0) && (in_n[5] == 0 || in_n[5] == 32)
                                : resolve(5, kept_sig, kept_sig_n)) &&
             (field[0][0] != 3 || in_n[2] == 64);
        break;
      default: break;
    }
    if (!ok) { respond(ST_BAD_REQUEST, 0, 0, 0); continue; }

    job.a = &APIS[ps];
    job.d = &DSA_APIS[ps];
    job.iface = field[0][0];
    job.op = op;
    job.n = op == OP_CALIBRATE ? (uint32_t)field[0][0] | (uint32_t)field[0][1] << 8 |
                                 (uint32_t)field[0][2] << 16 | (uint32_t)field[0][3] << 24
                               : 0;
    uint32_t stack, ticks;
    measure(&stack, &ticks);

    const api_t *a = job.a;
    const dsa_api_t *d = job.d;
    if (op == OP_DSA_KEYGEN && job.rc == 0) {
      memcpy(kept_pk, out_pk, d->pk_len);
      memcpy(kept_sk, out_sk, d->sk_len);
      kept_pk_n = d->pk_len;
      kept_sk_n = d->sk_len;
      respond(0, stack, ticks, 2);
      put_hash(out_pk, d->pk_len);
      put_hash(out_sk, d->sk_len);
    } else if (op == OP_DSA_SIGN && job.rc == 0) {
      memcpy(kept_sig, out_sig, d->sig_len);
      kept_sig_n = d->sig_len;
      respond(0, stack, ticks, 1);
      put_hash(out_sig, d->sig_len);
    } else if (job.rc != 0 || op >= OP_CHECK_EK) {
      respond(job.rc, stack, ticks, 0);
    } else if (op == OP_KEYGEN) {
      memcpy(kept_ek, out_ek, a->ek_len);
      memcpy(kept_dk, out_dk, a->dk_len);
      kept_ek_n = a->ek_len;
      kept_dk_n = a->dk_len;
      respond(0, stack, ticks, 2);
      put_hash(out_ek, a->ek_len);
      put_hash(out_dk, a->dk_len);
    } else if (op == OP_ENCAPS) {
      memcpy(kept_ct, out_ct, a->ct_len);
      kept_ct_n = a->ct_len;
      respond(0, stack, ticks, 2);
      put_hash(out_ct, a->ct_len);
      put_field(out_ss, 32);
    } else {
      respond(0, stack, ticks, 1);
      put_field(out_ss, 32);
    }
  }
}
