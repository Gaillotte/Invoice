/*
 * Runs every ML-DSA vector in the test-vector database against the library,
 * then CCTV's accumulated tests, and writes a Markdown report section:
 * results by source, parameter set, operation and interface, the
 * accumulated hashes, and every failure.
 *
 *   run_vectors_mldsa --db mldsa_vectors.sqlite [--out report.md]
 *                     [--accumulated N] [--max-failures N]
 *
 * --accumulated N: run CCTV's accumulated test with N iterations per
 * parameter set (N must be one the database has a hash for: 100 or 10000;
 * 0 skips it; default 100).
 *
 * Pass rules (testvectors/mldsa/README.md):
 *   keygen  pk and sk equal the expected ones
 *   sign    valid: the signature is byte-exact and verifies (when pk is
 *           known); invalid: signing is refused
 *   verify  accepted if and only if the vector is valid
 *   full    keygen, then sign (byte-exact), then verify
 *
 * Exit status: 0 if everything passed, 1 otherwise.
 */
#include <sqlite3.h>
#include <stdarg.h>

#include "fips202.h"
#include "mldsa_common.h"
#include "platform.h"

#ifndef MODE_NAME
#define MODE_NAME "recompute"
#endif

typedef struct { const uint8_t *p; size_t n; } blob_t;

typedef struct {
  long long id;
  char source[32], ps[16], op[16], iface[16], kf[16], expected[16], test[32];
  char reason[160];
  int det;
  blob_t xi, pk, sk, msg, ctx, rnd, mu, oid, ph, sig;
} row_t;

static void copy_text(char *dst, size_t cap, sqlite3_stmt *s, int col)
{
  const unsigned char *t = sqlite3_column_text(s, col);
  snprintf(dst, cap, "%s", t ? (const char *)t : "");
}

static blob_t col_blob(sqlite3_stmt *s, int col)
{
  blob_t b = {NULL, 0};
  if (sqlite3_column_type(s, col) != SQLITE_NULL) {
    b.p = sqlite3_column_blob(s, col);
    b.n = (size_t)sqlite3_column_bytes(s, col);
    if (!b.p) b.p = (const uint8_t *)""; /* empty blob */
  }
  return b;
}

static const uint8_t *ptr(blob_t b) { return b.p ? b.p : (const uint8_t *)""; }

static int blob_eq(blob_t b, const uint8_t *x, size_t n)
{
  return b.p && b.n == n && memcmp(b.p, x, n) == 0;
}

/* ------------------------------------------------------------- evaluation */

typedef struct {
  int pass, harness;
  char msg[200];
} outcome_t;

#define FAILF(...) do { snprintf(o->msg, sizeof o->msg, __VA_ARGS__); return; } while (0)

static int msg_of(const row_t *r, dsa_msg_t *m)
{
  memset(m, 0, sizeof *m);
  m->msg = ptr(r->msg); m->msg_len = r->msg.n;
  m->ctx = ptr(r->ctx); m->ctx_len = r->ctx.n;
  m->oid = ptr(r->oid); m->oid_len = r->oid.n;
  m->ph = ptr(r->ph); m->ph_len = r->ph.n;
  m->mu = r->mu.p;
  if (!strcmp(r->iface, "internal")) m->iface = IF_INTERNAL;
  else if (!strcmp(r->iface, "pure")) m->iface = IF_PURE;
  else if (!strcmp(r->iface, "prehash")) m->iface = IF_PREHASH;
  else if (!strcmp(r->iface, "mu")) {
    m->iface = IF_MU;
    if (!r->mu.p || r->mu.n != 64) return 0;
  } else return 0;
  return 1;
}

static void evaluate(const dsa_api_t *a, const row_t *r, outcome_t *o)
{
  static uint8_t pk[DSA_MAX_PK], sk[DSA_MAX_SK], sig[DSA_MAX_SIG];
  int valid = strcmp(r->expected, "valid") == 0;
  dsa_msg_t m;
  int rc;

  o->pass = 0;
  o->harness = 0;
  o->msg[0] = 0;

  if (!strcmp(r->op, "keygen")) {
    if (!r->xi.p || r->xi.n != 32) FAILF("xi missing");
    a->keypair(pk, sk, r->xi.p);
    if (!blob_eq(r->pk, pk, a->pk_len)) FAILF("pk differs");
    if (!blob_eq(r->sk, sk, a->sk_len)) FAILF("sk differs");
    o->pass = 1;
    return;
  }
  if (!msg_of(r, &m)) FAILF("bad interface or mu");

  if (!strcmp(r->op, "verify")) {
    rc = dsa_verify(a, ptr(r->sig), r->sig.n, &m, ptr(r->pk), r->pk.n);
    o->pass = valid ? rc == 0 : rc != 0;
    if (!o->pass) FAILF("verify returned %d, expected %s", rc, r->expected);
    return;
  }

  /* sign and full: the key comes from xi (seed) or is given (expanded) */
  const uint8_t *key = ptr(r->sk);
  size_t key_len = r->sk.n;
  const uint8_t *vpk = r->pk.p;
  const uint8_t *rnd = r->det ? NULL : r->rnd.p;
  if (!r->det && (!r->rnd.p || r->rnd.n != 32)) FAILF("rnd missing");
  if (!strcmp(r->kf, "seed")) {
    if (!r->xi.p || r->xi.n != 32) {
      /* the API takes a fixed 32-byte xi: the harness refuses others */
      o->harness = 1;
      o->pass = !valid;
      if (!o->pass) FAILF("xi missing or wrong length");
      return;
    }
    a->keypair(pk, sk, r->xi.p);
    if (r->pk.p && !blob_eq(r->pk, pk, a->pk_len)) FAILF("pk derived from xi differs");
    if (r->sk.p && !blob_eq(r->sk, sk, a->sk_len)) FAILF("sk derived from xi differs");
    key = sk;
    key_len = a->sk_len;
    vpk = pk;
  }
  rc = dsa_sign(a, sig, &m, rnd, key, key_len);
  if (!valid) {
    o->pass = rc != 0;
    if (!o->pass) FAILF("invalid input accepted for signing");
    return;
  }
  if (rc) FAILF("sign returned %d", rc);
  if (r->sig.p && !blob_eq(r->sig, sig, a->sig_len)) FAILF("signature differs");
  if (vpk) {
    rc = dsa_verify(a, sig, a->sig_len, &m, vpk, a->pk_len);
    if (rc) FAILF("own signature rejected (%d)", rc);
  }
  o->pass = 1;
}

/* ---------------------------------------------------------------- stats */

typedef struct {
  char source[32], ps[16], op[16], iface[16], expected[16];
  long total, passed, failed, harness;
} stat_t;

static stat_t stats[256];
static int nstats;

static stat_t *stat_for(const row_t *r)
{
  for (int i = 0; i < nstats; i++)
    if (!strcmp(stats[i].source, r->source) && !strcmp(stats[i].ps, r->ps) &&
        !strcmp(stats[i].op, r->op) && !strcmp(stats[i].iface, r->iface) &&
        !strcmp(stats[i].expected, r->expected))
      return &stats[i];
  if (nstats == 256) { fprintf(stderr, "too many stat groups\n"); exit(2); }
  stat_t *s = &stats[nstats++];
  memset(s, 0, sizeof *s);
  snprintf(s->source, sizeof s->source, "%s", r->source);
  snprintf(s->ps, sizeof s->ps, "%s", r->ps);
  snprintf(s->op, sizeof s->op, "%s", r->op);
  snprintf(s->iface, sizeof s->iface, "%s", r->iface);
  snprintf(s->expected, sizeof s->expected, "%s", r->expected);
  return s;
}

/* Growing text buffer (portable replacement for open_memstream). */
typedef struct {
  char *p;
  size_t len, cap;
} strbuf_t;

static void sb_printf(strbuf_t *b, const char *fmt, ...)
{
  va_list ap;
  va_start(ap, fmt);
  int n = vsnprintf(NULL, 0, fmt, ap);
  va_end(ap);
  if (n < 0) return;
  if (b->len + (size_t)n + 1 > b->cap) {
    size_t cap = b->cap ? b->cap : 4096;
    while (b->len + (size_t)n + 1 > cap) cap *= 2;
    char *q = realloc(b->p, cap);
    if (!q) return;
    b->p = q;
    b->cap = cap;
  }
  va_start(ap, fmt);
  vsnprintf(b->p + b->len, b->cap - b->len, fmt, ap);
  va_end(ap);
  b->len += (size_t)n;
}

/* ---------------------------------------------------- accumulated tests */
/* CCTV ML-DSA/accumulated: seeds are read from SHAKE128("") 32 bytes at a
 * time; pk and the deterministic signature of the empty message (empty
 * context) are written to a second SHAKE128; the result is its first 32
 * bytes. */
static void accumulated(const dsa_api_t *a, long iters, uint8_t out[32])
{
  static uint8_t pk[DSA_MAX_PK], sk[DSA_MAX_SK], sig[DSA_MAX_SIG];
  keccak_t src, acc;
  uint8_t xi[32];
  pqc_keccak_init(&src, SHAKE128_RATE);
  pqc_keccak_finalize(&src, DS_SHAKE);
  pqc_keccak_init(&acc, SHAKE128_RATE);
  for (long i = 0; i < iters; i++) {
    pqc_keccak_squeeze(&src, xi, 32);
    a->keypair(pk, sk, xi);
    pqc_keccak_absorb(&acc, pk, a->pk_len);
    if (a->sign(sig, (const uint8_t *)"", 0, (const uint8_t *)"", 0, NULL, sk, a->sk_len))
      memset(sig, 0, a->sig_len);
    pqc_keccak_absorb(&acc, sig, a->sig_len);
  }
  pqc_keccak_finalize(&acc, DS_SHAKE);
  pqc_keccak_squeeze(&acc, out, 32);
}

/* Bounded hex encoder: writes 2*n digits and a NUL, or an empty string if
 * dst (dstlen bytes) is too small. No sprintf (CWE-120). */
static void hex(char *dst, size_t dstlen, const uint8_t *b, size_t n)
{
  static const char digits[] = "0123456789abcdef";
  if (dstlen == 0) return;
  if (n > (dstlen - 1) / 2) { dst[0] = '\0'; return; }
  for (size_t i = 0; i < n; i++) {
    dst[2 * i] = digits[b[i] >> 4];
    dst[2 * i + 1] = digits[b[i] & 15];
  }
  dst[2 * n] = '\0';
}

/* ------------------------------------------------------------------- main */

int main(int argc, char **argv)
{
  const char *dbpath = NULL, *outpath = NULL;
  int max_fail = 100;
  long acc_iters = 100;
  for (int i = 1; i < argc; i++) {
    if (!strcmp(argv[i], "--db") && i + 1 < argc) dbpath = argv[++i];
    else if (!strcmp(argv[i], "--out") && i + 1 < argc) outpath = argv[++i];
    else if (!strcmp(argv[i], "--max-failures") && i + 1 < argc) max_fail = atoi(argv[++i]);
    else if (!strcmp(argv[i], "--accumulated") && i + 1 < argc) acc_iters = atol(argv[++i]);
    else {
      fprintf(stderr, "usage: %s --db FILE [--out FILE] [--accumulated N] [--max-failures N]\n", argv[0]);
      return 2;
    }
  }
  if (!dbpath) { fprintf(stderr, "--db is required\n"); return 2; }

  sqlite3 *db;
  if (sqlite3_open_v2(dbpath, &db, SQLITE_OPEN_READONLY, NULL) != SQLITE_OK) {
    fprintf(stderr, "cannot open %s: %s\n", dbpath, sqlite3_errmsg(db));
    return 2;
  }
  FILE *out = outpath ? fopen(outpath, "w") : stdout;
  if (!out) { perror(outpath); return 2; }

  const char *sql =
    "SELECT v.id, s.name, v.parameter_set, v.operation, coalesce(v.interface,''),"
    " coalesce(v.key_format,''), v.expected_result, coalesce(v.src_test,''),"
    " coalesce(v.reason,''), coalesce(v.deterministic,1),"
    " v.xi, v.pk, v.sk, v.msg, v.ctx, v.rnd, v.mu, v.oid, v.ph, v.sig"
    " FROM vectors v JOIN sources s ON s.id = v.source_id ORDER BY v.id";
  sqlite3_stmt *st;
  if (sqlite3_prepare_v2(db, sql, -1, &st, NULL) != SQLITE_OK) {
    fprintf(stderr, "query failed: %s\n", sqlite3_errmsg(db));
    return 2;
  }

  long total = 0, passed = 0, failed = 0, harness = 0, shown = 0;
  strbuf_t fails = {NULL, 0, 0};
  double t0 = plat_now_s();

  while (sqlite3_step(st) == SQLITE_ROW) {
    row_t r;
    memset(&r, 0, sizeof r);
    r.id = sqlite3_column_int64(st, 0);
    copy_text(r.source, sizeof r.source, st, 1);
    copy_text(r.ps, sizeof r.ps, st, 2);
    copy_text(r.op, sizeof r.op, st, 3);
    copy_text(r.iface, sizeof r.iface, st, 4);
    copy_text(r.kf, sizeof r.kf, st, 5);
    copy_text(r.expected, sizeof r.expected, st, 6);
    copy_text(r.test, sizeof r.test, st, 7);
    copy_text(r.reason, sizeof r.reason, st, 8);
    r.det = sqlite3_column_int(st, 9);
    blob_t *b[10] = {&r.xi, &r.pk, &r.sk, &r.msg, &r.ctx, &r.rnd, &r.mu, &r.oid, &r.ph, &r.sig};
    for (int c = 0; c < 10; c++) *b[c] = col_blob(st, 10 + c);

    const dsa_api_t *a = dsa_api_for(r.ps);
    outcome_t o;
    if (!a) { o.pass = 0; o.harness = 0; snprintf(o.msg, sizeof o.msg, "unknown parameter set"); }
    else evaluate(a, &r, &o);

    stat_t *s = stat_for(&r);
    s->total++;
    total++;
    if (o.harness) { s->harness++; harness++; }
    if (o.pass) { s->passed++; passed++; }
    else {
      s->failed++;
      failed++;
      if (shown++ < max_fail)
        sb_printf(&fails, "| %lld | %s | %s | %s | %s | %s | %s | %s | %s |\n", r.id, r.source,
                  r.ps, r.op, r.iface, r.expected, r.test, r.reason, o.msg);
    }
  }
  double elapsed = plat_now_s() - t0;
  sqlite3_finalize(st);

  /* accumulated tests */
  strbuf_t accs = {NULL, 0, 0};
  long acc_fail = 0, acc_run = 0;
  if (acc_iters > 0) {
    sqlite3_stmt *q;
    sqlite3_prepare_v2(db, "SELECT shake128_hex FROM accumulated_hashes WHERE parameter_set = ?"
                       " AND test_count = ?", -1, &q, NULL);
    for (int i = 0; i < 3; i++) {
      const dsa_api_t *a = &DSA_APIS[i];
      char want[65] = "", got[65];
      uint8_t res[32];
      sqlite3_reset(q);
      sqlite3_bind_text(q, 1, a->name, -1, SQLITE_STATIC);
      sqlite3_bind_int64(q, 2, acc_iters);
      if (sqlite3_step(q) == SQLITE_ROW) copy_text(want, sizeof want, q, 0);
      double ta = plat_now_s();
      accumulated(a, acc_iters, res);
      ta = plat_now_s() - ta;
      hex(got, sizeof got, res, 32);
      int ok = want[0] && !strcmp(want, got);
      acc_run++;
      acc_fail += !ok;
      sb_printf(&accs, "| %s | %ld | `%.16s…` | %s | %.1f s |\n", a->name, acc_iters, got,
                ok ? "match" : (want[0] ? "**MISMATCH**" : "**no expected hash**"), ta);
    }
    sqlite3_finalize(q);
  }

  /* ------------------------------------------------------------ report */
  fprintf(out, "## Mode: %s\n\n", MODE_NAME);
  fprintf(out, "%s: **%ld of %ld vectors passed, %ld failed** (%.1f s).\n\n",
          failed ? "Result" : "All vectors passed", passed, total, failed, elapsed);

  fprintf(out, "### Results by source, parameter set, operation and interface\n\n");
  fprintf(out, "| Source | Parameter set | Operation | Interface | Expected | Tests | Passed | Failed |\n");
  fprintf(out, "| --- | --- | --- | --- | --- | ---: | ---: | ---: |\n");
  for (int i = 0; i < nstats; i++)
    fprintf(out, "| %s | %s | %s | %s | %s | %ld | %ld | %ld |\n", stats[i].source, stats[i].ps,
            stats[i].op, stats[i].iface[0] ? stats[i].iface : "-", stats[i].expected,
            stats[i].total, stats[i].passed, stats[i].failed);
  fprintf(out, "| **Total** | | | | | **%ld** | **%ld** | **%ld** |\n\n", total, passed, failed);

  if (harness)
    fprintf(out, "%ld invalid vectors were rejected by the test harness rather than the library: "
            "their seed has the wrong length, and the library API takes a fixed 32-byte xi, "
            "so such inputs cannot be passed to it.\n\n", harness);

  if (acc_run) {
    fprintf(out, "### CCTV accumulated tests\n\n");
    fprintf(out, "Key generation from %ld SHAKE128-derived seeds per parameter set, each followed "
            "by a deterministic signature of the empty message; pk and signature are hashed "
            "into one SHAKE128 value, compared with CCTV's.\n\n", acc_iters);
    fprintf(out, "| Parameter set | Iterations | Result (first 8 bytes) | Expected | Time |\n");
    fprintf(out, "| --- | ---: | --- | --- | ---: |\n");
    if (accs.p) fputs(accs.p, out);
    fprintf(out, "\n");
  }
  free(accs.p);

  fprintf(out, "### Failures\n\n");
  if (!failed) {
    fprintf(out, "None.\n\n");
  } else {
    fprintf(out, "Showing %ld of %ld.\n\n", shown < max_fail ? shown : (long)max_fail, failed);
    fprintf(out, "| Vector id | Source | Parameter set | Operation | Interface | Expected | Source id | Reason | Problem |\n");
    fprintf(out, "| ---: | --- | --- | --- | --- | --- | --- | --- | --- |\n");
    if (fails.p) fputs(fails.p, out);
    fprintf(out, "\n");
  }
  free(fails.p);

  if (out != stdout) fclose(out);
  sqlite3_close(db);
  fprintf(stderr, "[ML-DSA %s] %ld/%ld passed, %ld failed; accumulated %ld/%ld\n", MODE_NAME,
          passed, total, failed, acc_run - acc_fail, acc_run);
  return (failed || acc_fail) ? 1 : 0;
}
