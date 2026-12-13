/*
 * ML-DSA KPI measurement for one build mode: peak stack and timing of key
 * generation, signing and verification for the three parameter sets.
 * Writes JSON for tools/kpi_report.py.
 *
 *   kpi_bench_mldsa [--iterations N] [--out kpi_mldsa_<mode>.json]
 *
 * Signing time depends on the number of rejected attempts, which depends on
 * the message. Each timed signing call gets a different message (and key
 * generation a different seed), so the mean over many calls is the expected
 * signing time and the spread (min, p95, max) shows the rejection tail.
 */
#include "mldsa_common.h"
#include "platform.h"

#ifndef MODE_NAME
#define MODE_NAME "recompute"
#endif
#ifndef KPI_CFLAGS
#define KPI_CFLAGS "unknown"
#endif

enum { OP_NONE, OP_KEYGEN, OP_SIGN, OP_VERIFY, OP_COUNT };
static const char *const OP_NAMES[OP_COUNT] = {"none", "keygen", "sign", "verify"};

typedef struct {
  const dsa_api_t *a;
  int op;
  uint8_t xi[32], msg[64];
  uint8_t pk[DSA_MAX_PK], sk[DSA_MAX_SK], sig[DSA_MAX_SIG];
} job_t;

static PLAT_NOINLINE void run_op(job_t *j)
{
  switch (j->op) {
    case OP_KEYGEN: j->a->keypair(j->pk, j->sk, j->xi); break;
    case OP_SIGN:
      j->a->sign(j->sig, j->msg, sizeof j->msg, (const uint8_t *)"ctx", 3, NULL, j->sk, j->a->sk_len);
      break;
    case OP_VERIFY:
      j->a->verify(j->sig, j->a->sig_len, j->msg, sizeof j->msg, (const uint8_t *)"ctx", 3, j->pk,
                   j->a->pk_len);
      break;
    default: break;
  }
}

static void run_op_void(void *j) { run_op((job_t *)j); }

static void job_init(job_t *j, const dsa_api_t *a)
{
  memset(j, 0, sizeof *j);
  j->a = a;
  for (int b = 0; b < 32; b++) j->xi[b] = (uint8_t)b;
  for (int b = 0; b < 64; b++) j->msg[b] = (uint8_t)(b * 5);
  a->keypair(j->pk, j->sk, j->xi);
  j->op = OP_SIGN;
  run_op(j);
}

static int cmp_double(const void *x, const void *y)
{
  double a = *(const double *)x, b = *(const double *)y;
  return (a > b) - (a < b);
}

int main(int argc, char **argv)
{
  int iters = 200;
  const char *outpath = NULL;
  for (int i = 1; i < argc; i++) {
    if (!strcmp(argv[i], "--iterations") && i + 1 < argc) iters = atoi(argv[++i]);
    else if (!strcmp(argv[i], "--out") && i + 1 < argc) outpath = argv[++i];
    else { fprintf(stderr, "usage: %s [--iterations N] [--out FILE]\n", argv[0]); return 2; }
  }
  if (iters < 10) iters = 10;
  FILE *out = outpath ? fopen(outpath, "w") : stdout;
  if (!out) { perror(outpath); return 2; }

  double *us = malloc(sizeof(double) * (size_t)iters);
  static job_t job, w;
  job.a = &DSA_APIS[0];
  job.op = OP_NONE;
  size_t base = plat_stack_used(run_op_void, &job);

  fprintf(out, "{\n  \"mode\": \"%s\",\n  \"compiler\": \"%s\",\n  \"cflags\": \"%s\",\n"
          "  \"iterations\": %d,\n  \"stack_baseline_bytes\": %zu,\n  \"results\": [\n",
          MODE_NAME, PLAT_COMPILER, KPI_CFLAGS, iters, base);
  int first = 1;
  for (int p = 0; p < 3; p++) {
    for (int op = OP_KEYGEN; op < OP_COUNT; op++) {
      job_init(&job, &DSA_APIS[p]);
      job.op = op;
      size_t s = plat_stack_used(run_op_void, &job);
      s = s > base ? s - base : 0;
      job_init(&job, &DSA_APIS[p]);
      w = job;
      w.op = op;
      for (int i = 0; i < 5; i++) run_op(&w); /* warm-up */
      for (int i = 0; i < iters; i++) {
        if (op == OP_KEYGEN) { w.xi[0] = (uint8_t)i; w.xi[1] = (uint8_t)(i >> 8); }
        if (op == OP_SIGN) { w.msg[0] = (uint8_t)i; w.msg[1] = (uint8_t)(i >> 8); }
        double t0 = plat_now_s();
        run_op(&w);
        us[i] = (plat_now_s() - t0) * 1e6;
      }
      double mean = 0;
      for (int i = 0; i < iters; i++) mean += us[i];
      mean /= iters;
      qsort(us, (size_t)iters, sizeof us[0], cmp_double);
      fprintf(out,
              "%s    {\"ps\": \"%s\", \"op\": \"%s\", \"stack_bytes\": %zu, \"us_min\": %.3f, "
              "\"us_median\": %.3f, \"us_mean\": %.3f, \"us_p95\": %.3f, \"us_max\": %.3f}",
              first ? "" : ",\n", DSA_APIS[p].name, OP_NAMES[op], s, us[0], us[iters / 2], mean,
              us[(iters * 95) / 100], us[iters - 1]);
      first = 0;
      fprintf(stderr, "[%s] %s %-6s stack %5zu B  mean %9.1f us\n", MODE_NAME, DSA_APIS[p].name,
              OP_NAMES[op], s, mean);
    }
  }
  fprintf(out, "\n  ]\n}\n");
  free(us);
  if (out != stdout) fclose(out);
  return 0;
}
