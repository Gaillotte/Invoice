/*
 * Runs every ML-KEM vector in the test-vector database against the library
 * and writes a Markdown report section: results by source, parameter set
 * and operation, and every failure. KPIs come from kpi_bench.
 *
 *   run_vectors --db mlkem_vectors.sqlite [--out report.md] [--max-failures N]
 *
 * Exit status: 0 if every vector passed, 1 otherwise.
 */
#include <sqlite3.h>
#include <stdarg.h>

#include "bench_common.h"

#ifndef MODE_NAME
#define MODE_NAME "recompute"
#endif

/* -------------------------------------------------------------- vector rows */

typedef struct { const uint8_t *p; size_t n; } blob_t;

typedef struct {
  long long id;
  char source[64], ps[16], op[16], kf[16], expected[16], group[96], test[32];
  char reason[160];
  blob_t d, z, seed, m, ek, dk, c, k;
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

static int blob_eq(blob_t b, const uint8_t *x, size_t n)
{
  return b.p && b.n == n && memcmp(b.p, x, n) == 0;
}

/* ------------------------------------------------------------- evaluation */

typedef struct {
  int pass;
  int harness;      /* rejected by this harness (seed or m of wrong length) */
  char msg[200];
} outcome_t;

#define FAILF(...) do { snprintf(o->msg, sizeof o->msg, __VA_ARGS__); return; } while (0)

/* Get (d, z) from d/z columns or the 64-byte Wycheproof seed = d || z. */
static int seed_of(const row_t *r, const uint8_t **d, const uint8_t **z)
{
  if (r->d.p && r->z.p) {
    if (r->d.n != 32 || r->z.n != 32) return 0;
    *d = r->d.p;
    *z = r->z.p;
    return 1;
  }
  if (r->seed.p && r->seed.n == 64) {
    *d = r->seed.p;
    *z = r->seed.p + 32;
    return 1;
  }
  return 0;
}

static void evaluate(const api_t *a, const row_t *r, outcome_t *o)
{
  static uint8_t ek[MLKEM1024_EK_BYTES], dk[MLKEM1024_DK_BYTES], ct[MLKEM1024_CT_BYTES];
  uint8_t ss[32], ss2[32];
  int want_ok = strcmp(r->expected, "invalid") != 0;
  int acceptable = strcmp(r->expected, "acceptable") == 0;
  const uint8_t *d = NULL, *z = NULL;
  int rc;

  o->pass = 0;
  o->harness = 0;
  o->msg[0] = 0;

  if (!strcmp(r->op, "keygen") || !strcmp(r->op, "full")) {
    if (!seed_of(r, &d, &z)) {
      o->harness = 1;
      o->pass = !want_ok || acceptable;
      if (!o->pass) FAILF("seed missing or wrong length");
      return;
    }
    a->keypair(ek, dk, d, z);
    if (r->ek.p && !blob_eq(r->ek, ek, a->ek_len)) FAILF("ek differs");
    if (r->dk.p && !blob_eq(r->dk, dk, a->dk_len)) FAILF("dk differs");
    if (!strcmp(r->op, "keygen")) { o->pass = 1; return; }
    if (!r->m.p || r->m.n != 32) FAILF("m missing");
    rc = a->encaps(ct, ss, ek, a->ek_len, r->m.p);
    if (rc) FAILF("encaps returned %d", rc);
    if (r->c.p && !blob_eq(r->c, ct, a->ct_len)) FAILF("ciphertext differs");
    if (r->k.p && !blob_eq(r->k, ss, 32)) FAILF("encaps shared key differs");
    rc = a->decaps(ss2, ct, a->ct_len, dk, a->dk_len);
    if (rc) FAILF("decaps returned %d", rc);
    if (memcmp(ss, ss2, 32)) FAILF("decaps key differs from encaps key");
    o->pass = 1;
    return;
  }

  if (!strcmp(r->op, "encaps")) {
    if (!r->m.p || r->m.n != 32) {
      o->harness = 1;
      o->pass = !want_ok || acceptable;
      if (!o->pass) FAILF("m missing or wrong length");
      return;
    }
    rc = a->encaps(ct, ss, r->ek.p ? r->ek.p : (const uint8_t *)"", r->ek.n, r->m.p);
    if (!want_ok) {
      o->pass = rc != 0 || acceptable;
      if (!o->pass) FAILF("invalid ek accepted");
      return;
    }
    if (rc) FAILF("encaps returned %d", rc);
    if (r->c.p && !blob_eq(r->c, ct, a->ct_len)) FAILF("ciphertext differs");
    if (r->k.p && !blob_eq(r->k, ss, 32)) FAILF("shared key differs");
    o->pass = 1;
    return;
  }

  if (!strcmp(r->op, "decaps")) {
    const uint8_t *dkp;
    size_t dkn;
    if (!strcmp(r->kf, "seed")) {
      if (!seed_of(r, &d, &z)) {
        o->harness = 1;
        o->pass = !want_ok || acceptable;
        if (!o->pass) FAILF("seed missing or wrong length");
        return;
      }
      a->keypair(ek, dk, d, z);
      if (want_ok && r->ek.p && !blob_eq(r->ek, ek, a->ek_len)) FAILF("ek derived from seed differs");
      dkp = dk;
      dkn = a->dk_len;
    } else {
      dkp = r->dk.p ? r->dk.p : (const uint8_t *)"";
      dkn = r->dk.n;
    }
    rc = a->decaps(ss, r->c.p ? r->c.p : (const uint8_t *)"", r->c.n, dkp, dkn);
    if (!want_ok) {
      o->pass = rc != 0 || acceptable;
      if (!o->pass) FAILF("invalid input accepted");
      return;
    }
    if (rc) FAILF("decaps returned %d", rc);
    if (r->k.p && !blob_eq(r->k, ss, 32)) FAILF("shared key differs");
    o->pass = 1;
    return;
  }

  if (!strcmp(r->op, "ek_check") || !strcmp(r->op, "dk_check")) {
    int is_ek = r->op[0] == 'e';
    blob_t b = is_ek ? r->ek : r->dk;
    rc = is_ek ? a->check_ek(b.p ? b.p : (const uint8_t *)"", b.n)
               : a->check_dk(b.p ? b.p : (const uint8_t *)"", b.n);
    o->pass = acceptable || (want_ok ? rc == 0 : rc != 0);
    if (!o->pass) FAILF("check returned %d, expected %s", rc, r->expected);
    return;
  }
  FAILF("unknown operation %s", r->op);
}

/* ---------------------------------------------------------------- stats */

typedef struct {
  char source[64], ps[16], op[16], expected[16];
  long total, passed, failed, harness;
} stat_t;

static stat_t stats[256];
static int nstats;

static stat_t *stat_for(const row_t *r)
{
  for (int i = 0; i < nstats; i++)
    if (!strcmp(stats[i].source, r->source) && !strcmp(stats[i].ps, r->ps) &&
        !strcmp(stats[i].op, r->op) && !strcmp(stats[i].expected, r->expected))
      return &stats[i];
  if (nstats == 256) { fprintf(stderr, "too many stat groups\n"); exit(2); }
  stat_t *s = &stats[nstats++];
  memset(s, 0, sizeof *s);
  snprintf(s->source, sizeof s->source, "%s", r->source);
  snprintf(s->ps, sizeof s->ps, "%s", r->ps);
  snprintf(s->op, sizeof s->op, "%s", r->op);
  snprintf(s->expected, sizeof s->expected, "%s", r->expected);
  return s;
}

/* ------------------------------------------------------------------- main */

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

int main(int argc, char **argv)
{
  const char *dbpath = NULL, *outpath = NULL;
  int max_fail = 100;
  for (int i = 1; i < argc; i++) {
    if (!strcmp(argv[i], "--db") && i + 1 < argc) dbpath = argv[++i];
    else if (!strcmp(argv[i], "--out") && i + 1 < argc) outpath = argv[++i];
    else if (!strcmp(argv[i], "--max-failures") && i + 1 < argc) max_fail = atoi(argv[++i]);
    else { fprintf(stderr, "usage: %s --db FILE [--out FILE] [--max-failures N]\n", argv[0]); return 2; }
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
    "SELECT v.id, s.name, v.parameter_set, v.operation, coalesce(v.key_format,''),"
    " v.expected_result, coalesce(v.src_group,''), coalesce(v.src_test,''),"
    " coalesce(v.reason,''), v.d, v.z, v.seed, v.m, v.ek, v.dk, v.c, v.k"
    " FROM vectors v JOIN sources s ON s.id = v.source_id ORDER BY v.id";
  sqlite3_stmt *st;
  if (sqlite3_prepare_v2(db, sql, -1, &st, NULL) != SQLITE_OK) {
    fprintf(stderr, "query failed: %s\n", sqlite3_errmsg(db));
    return 2;
  }

  long total = 0, passed = 0, failed = 0, harness = 0, shown = 0;
  strbuf_t fails = {NULL, 0, 0};
  double t0 = now_s();

  while (sqlite3_step(st) == SQLITE_ROW) {
    row_t r;
    memset(&r, 0, sizeof r);
    r.id = sqlite3_column_int64(st, 0);
    copy_text(r.source, sizeof r.source, st, 1);
    copy_text(r.ps, sizeof r.ps, st, 2);
    copy_text(r.op, sizeof r.op, st, 3);
    copy_text(r.kf, sizeof r.kf, st, 4);
    copy_text(r.expected, sizeof r.expected, st, 5);
    copy_text(r.group, sizeof r.group, st, 6);
    copy_text(r.test, sizeof r.test, st, 7);
    copy_text(r.reason, sizeof r.reason, st, 8);
    r.d = col_blob(st, 9); r.z = col_blob(st, 10); r.seed = col_blob(st, 11);
    r.m = col_blob(st, 12); r.ek = col_blob(st, 13); r.dk = col_blob(st, 14);
    r.c = col_blob(st, 15); r.k = col_blob(st, 16);

    const api_t *a = api_for(r.ps);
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
        sb_printf(&fails, "| %lld | %s | %s | %s | %s | %s/%s | %s | %s |\n", r.id, r.source, r.ps,
                r.op, r.expected, r.group, r.test, r.reason, o.msg);
    }
  }
  double elapsed = now_s() - t0;
  sqlite3_finalize(st);

  /* ------------------------------------------------------------ report */
  fprintf(out, "## Mode: %s\n\n", MODE_NAME);
  fprintf(out, "%s: **%ld of %ld vectors passed, %ld failed** (%.1f s).\n\n",
          failed ? "Result" : "All vectors passed", passed, total, failed, elapsed);

  fprintf(out, "### Results by source, parameter set and operation\n\n");
  fprintf(out, "| Source | Parameter set | Operation | Expected | Tests | Passed | Failed |\n");
  fprintf(out, "| --- | --- | --- | --- | ---: | ---: | ---: |\n");
  for (int i = 0; i < nstats; i++)
    fprintf(out, "| %s | %s | %s | %s | %ld | %ld | %ld |\n", stats[i].source, stats[i].ps,
            stats[i].op, stats[i].expected, stats[i].total, stats[i].passed, stats[i].failed);
  fprintf(out, "| **Total** | | | | **%ld** | **%ld** | **%ld** |\n\n", total, passed, failed);

  if (harness)
    fprintf(out, "%ld invalid vectors were rejected by the test harness rather than the library: "
            "their seed or message has the wrong length, and the library API takes fixed "
            "32-byte d, z and m, so such inputs cannot be passed to it.\n\n", harness);

  fprintf(out, "### Failures\n\n");
  if (!failed) {
    fprintf(out, "None.\n\n");
  } else {
    fprintf(out, "Showing %ld of %ld.\n\n", shown < max_fail ? shown : (long)max_fail, failed);
    fprintf(out, "| Vector id | Source | Parameter set | Operation | Expected | Source id | Reason | Problem |\n");
    fprintf(out, "| ---: | --- | --- | --- | --- | --- | --- | --- |\n");
    if (fails.p) fputs(fails.p, out);
    fprintf(out, "\n");
  }
  free(fails.p);

  fprintf(out, "Stack, RAM, code size and speed are in the KPI report (KPI.md).\n\n");

  if (out != stdout) fclose(out);
  sqlite3_close(db);
  fprintf(stderr, "[%s] %ld/%ld passed, %ld failed\n", MODE_NAME, passed, total, failed);
  return failed ? 1 : 0;
}
