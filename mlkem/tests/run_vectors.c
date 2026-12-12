/*
 * Runs every ML-KEM vector in the test-vector database against the library
 * and writes a Markdown report: results by source, parameter set and
 * operation; every failure; measured peak stack per operation; timing.
 *
 *   run_vectors --db mlkem_vectors.sqlite [--out report.md] [--max-failures N]
 *
 * Exit status: 0 if every vector passed, 1 otherwise.
 */
#define _POSIX_C_SOURCE 200809L
#include <pthread.h>
#include <stdint.h>
#include <sqlite3.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "mlkem.h"

#ifndef MODE_NAME
#define MODE_NAME "recompute"
#endif

/* ------------------------------------------------------------ library table */

typedef struct {
  const char *name;
  size_t ek_len, dk_len, ct_len;
  int (*keypair)(uint8_t *, uint8_t *, const uint8_t *, const uint8_t *);
  int (*encaps)(uint8_t *, uint8_t *, const uint8_t *, size_t, const uint8_t *);
  int (*decaps)(uint8_t *, const uint8_t *, size_t, const uint8_t *, size_t);
  int (*check_ek)(const uint8_t *, size_t);
  int (*check_dk)(const uint8_t *, size_t);
  double design_kb[3]; /* design-document estimate for keygen, encaps, decaps */
} api_t;

static const api_t APIS[3] = {
  {"ML-KEM-512", MLKEM512_EK_BYTES, MLKEM512_DK_BYTES, MLKEM512_CT_BYTES,
   mlkem512_keypair_derand, mlkem512_encaps_derand, mlkem512_decaps,
   mlkem512_check_ek, mlkem512_check_dk, {0, 0, 0}},
  {"ML-KEM-768", MLKEM768_EK_BYTES, MLKEM768_DK_BYTES, MLKEM768_CT_BYTES,
   mlkem768_keypair_derand, mlkem768_encaps_derand, mlkem768_decaps,
   mlkem768_check_ek, mlkem768_check_dk, {0.8, 1.3, 1.5}},
  {"ML-KEM-1024", MLKEM1024_EK_BYTES, MLKEM1024_DK_BYTES, MLKEM1024_CT_BYTES,
   mlkem1024_keypair_derand, mlkem1024_encaps_derand, mlkem1024_decaps,
   mlkem1024_check_ek, mlkem1024_check_dk, {0, 0, 0}},
};

static const api_t *api_for(const char *ps)
{
  for (int i = 0; i < 3; i++)
    if (strcmp(APIS[i].name, ps) == 0) return &APIS[i];
  return NULL;
}

/* -------------------------------------------------------------- vector rows */

typedef struct { const uint8_t *p; size_t n; } blob_t;

typedef struct {
  long id;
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

/* --------------------------------------------------------- stack measure */

#define STK_SIZE (256 * 1024)
static uint8_t stk[STK_SIZE] __attribute__((aligned(4096)));

typedef struct {
  const api_t *a;
  int op; /* 0 none, 1 keygen, 2 encaps, 3 decaps, 4 check_ek, 5 check_dk */
  uint8_t d[32], z[32], m[32];
  uint8_t ek[MLKEM1024_EK_BYTES], dk[MLKEM1024_DK_BYTES], ct[MLKEM1024_CT_BYTES], ss[32];
  size_t used;
} job_t;

static __attribute__((noinline)) void run_op(job_t *j)
{
  switch (j->op) {
    case 1: j->a->keypair(j->ek, j->dk, j->d, j->z); break;
    case 2: j->a->encaps(j->ct, j->ss, j->ek, j->a->ek_len, j->m); break;
    case 3: j->a->decaps(j->ss, j->ct, j->a->ct_len, j->dk, j->a->dk_len); break;
    case 4: j->a->check_ek(j->ek, j->a->ek_len); break;
    case 5: j->a->check_dk(j->dk, j->a->dk_len); break;
    default: break;
  }
}

/* Runs on a thread whose stack is the buffer stk. Paints the unused part
 * of that buffer below the current frame, makes the call, then finds the
 * deepest byte the call wrote. */
static void *job_main(void *p)
{
  job_t *j = p;
  volatile uint8_t marker = 0;
  uintptr_t sp = (uintptr_t)&marker;
  size_t below = (size_t)(sp - (uintptr_t)stk) - 256; /* keep clear of this frame */
  memset(stk, 0xA5, below);
  run_op(j);
  size_t i = 0;
  while (i < below && stk[i] == 0xA5) i++;
  j->used = (size_t)(sp - ((uintptr_t)stk + i));
  (void)marker;
  return NULL;
}

/* Peak stack of one call, in bytes below the caller's frame. */
static size_t stack_used(job_t *j)
{
  pthread_attr_t at;
  pthread_t t;
  pthread_attr_init(&at);
  pthread_attr_setstack(&at, stk, STK_SIZE);
  if (pthread_create(&t, &at, job_main, j)) { perror("pthread_create"); exit(2); }
  pthread_join(t, NULL);
  pthread_attr_destroy(&at);
  return j->used;
}

static double now_s(void)
{
  struct timespec ts;
  clock_gettime(CLOCK_MONOTONIC, &ts);
  return (double)ts.tv_sec + (double)ts.tv_nsec * 1e-9;
}

/* ------------------------------------------------------------------- main */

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
  char *failbuf = NULL;
  size_t failcap = 0;
  FILE *fails = open_memstream(&failbuf, &failcap);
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
        fprintf(fails, "| %ld | %s | %s | %s | %s | %s/%s | %s | %s |\n", r.id, r.source, r.ps,
                r.op, r.expected, r.group, r.test, r.reason, o.msg);
    }
  }
  double elapsed = now_s() - t0;
  fclose(fails);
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
    fputs(failbuf, out);
    fprintf(out, "\n");
  }
  free(failbuf);

  /* Stack and timing, on fixed inputs for each parameter set. */
  static job_t job;
  size_t base;
  memset(&job, 0, sizeof job);
  job.a = &APIS[0];
  job.op = 0;
  base = stack_used(&job);

  fprintf(out, "### Peak stack per operation\n\n");
  fprintf(out, "Measured by filling the unused stack with a pattern, making the call, and "
          "finding the deepest byte it wrote; an empty call (%zu bytes) is subtracted, so "
          "\"negligible\" means no deeper than an empty call. "
          "Host x86-64 build with the flags above; a 32-bit microcontroller build will "
          "differ somewhat.\n\n", base);
  fprintf(out, "| Parameter set | keygen | encaps | decaps | check_ek | check_dk | Design estimate (keygen / encaps / decaps) |\n");
  fprintf(out, "| --- | ---: | ---: | ---: | ---: | ---: | --- |\n");
  for (int i = 0; i < 3; i++) {
    size_t u[6];
    job.a = &APIS[i];
    for (int b = 0; b < 32; b++) { job.d[b] = (uint8_t)b; job.z[b] = (uint8_t)(b + 32); job.m[b] = (uint8_t)(b + 64); }
    for (int op = 1; op <= 5; op++) {
      job.op = op;
      size_t s = stack_used(&job);
      u[op] = s > base ? s - base : 0;
    }
    char est[64] = "not estimated";
    if (APIS[i].design_kb[0] > 0)
      snprintf(est, sizeof est, "~%.1f / ~%.1f / ~%.1f KB (" "%s" ")", APIS[i].design_kb[0],
               APIS[i].design_kb[1], APIS[i].design_kb[2], "recompute mode");
    char cell[6][24];
    for (int op = 1; op <= 5; op++) {
      if (u[op]) snprintf(cell[op], sizeof cell[op], "%zu B", u[op]);
      else snprintf(cell[op], sizeof cell[op], "negligible");
    }
    fprintf(out, "| %s | %s | %s | %s | %s | %s | %s |\n", APIS[i].name, cell[1], cell[2],
            cell[3], cell[4], cell[5], est);
  }
  fprintf(out, "\n");

  fprintf(out, "### Timing\n\n");
  fprintf(out, "Average over 200 calls on this host, one core. The design favours memory over speed.\n\n");
  fprintf(out, "| Parameter set | keygen | encaps | decaps |\n| --- | ---: | ---: | ---: |\n");
  for (int i = 0; i < 3; i++) {
    const api_t *a = &APIS[i];
    double t[3];
    const int iters = 200;
    double s = now_s();
    for (int n = 0; n < iters; n++) { job.d[0] = (uint8_t)n; a->keypair(job.ek, job.dk, job.d, job.z); }
    t[0] = (now_s() - s) / iters;
    s = now_s();
    for (int n = 0; n < iters; n++) { job.m[0] = (uint8_t)n; a->encaps(job.ct, job.ss, job.ek, a->ek_len, job.m); }
    t[1] = (now_s() - s) / iters;
    s = now_s();
    for (int n = 0; n < iters; n++) a->decaps(job.ss, job.ct, a->ct_len, job.dk, a->dk_len);
    t[2] = (now_s() - s) / iters;
    fprintf(out, "| %s | %.0f µs | %.0f µs | %.0f µs |\n", a->name, t[0] * 1e6, t[1] * 1e6, t[2] * 1e6);
  }
  fprintf(out, "\n");

  if (out != stdout) fclose(out);
  sqlite3_close(db);
  fprintf(stderr, "[%s] %ld/%ld passed, %ld failed\n", MODE_NAME, passed, total, failed);
  return failed ? 1 : 0;
}
