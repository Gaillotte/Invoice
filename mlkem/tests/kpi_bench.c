/*
 * KPI measurement for one build mode: peak stack and timing of every public
 * operation for the three parameter sets. Writes JSON for tools/kpi_report.py.
 *
 *   kpi_bench [--iterations N] [--out kpi_<mode>.json]
 *
 * Timing: each call is timed on its own after a warm-up; the report uses the
 * median, with min, mean and 95th percentile alongside. On x86-64 the median
 * time-stamp-counter delta is recorded too (TSC ticks, not core cycles).
 */
#define _POSIX_C_SOURCE 200809L
#include "bench_common.h"

#if defined(__x86_64__) || defined(__i386__)
#include <x86intrin.h>
#define HAVE_TSC 1
static inline uint64_t tsc(void) { return __rdtsc(); }
#else
#define HAVE_TSC 0
static inline uint64_t tsc(void) { return 0; }
#endif

#ifndef MODE_NAME
#define MODE_NAME "recompute"
#endif
#ifndef KPI_CFLAGS
#define KPI_CFLAGS "unknown"
#endif

static int cmp_double(const void *a, const void *b)
{
  double x = *(const double *)a, y = *(const double *)b;
  return (x > y) - (x < y);
}
static int cmp_u64(const void *a, const void *b)
{
  uint64_t x = *(const uint64_t *)a, y = *(const uint64_t *)b;
  return (x > y) - (x < y);
}

/* Time n calls of op, one at a time. Varies the input of keygen and encaps
 * per call; decaps always gets the same valid ciphertext (its time does not
 * depend on the input). */
static void time_op(job_t *j, int op, int n, double *us, uint64_t *ticks)
{
  job_t w = *j; /* work on a copy so the reference key pair stays intact */
  w.op = op;
  for (int i = 0; i < 20; i++) run_op(&w); /* warm-up */
  for (int i = 0; i < n; i++) {
    if (op == OP_KEYGEN) w.d[0] = (uint8_t)i;
    if (op == OP_ENCAPS) w.m[0] = (uint8_t)i;
    double t0 = now_s();
    uint64_t c0 = tsc();
    run_op(&w);
    uint64_t c1 = tsc();
    double t1 = now_s();
    us[i] = (t1 - t0) * 1e6;
    ticks[i] = c1 - c0;
  }
  qsort(us, (size_t)n, sizeof us[0], cmp_double);
  qsort(ticks, (size_t)n, sizeof ticks[0], cmp_u64);
}

int main(int argc, char **argv)
{
  int iters = 2000;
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
  uint64_t *ticks = malloc(sizeof(uint64_t) * (size_t)iters);
  static job_t job;
  size_t base = stack_baseline();

  fprintf(out, "{\n  \"mode\": \"%s\",\n  \"compiler\": \"%s\",\n  \"cflags\": \"%s\",\n"
          "  \"iterations\": %d,\n  \"stack_baseline_bytes\": %zu,\n  \"tsc\": %s,\n"
          "  \"results\": [\n", MODE_NAME, __VERSION__, KPI_CFLAGS, iters, base,
          HAVE_TSC ? "true" : "false");
  int first = 1;
  for (int p = 0; p < 3; p++) {
    for (int op = OP_KEYGEN; op < OP_COUNT; op++) {
      job_init(&job, &APIS[p]);
      job.op = op;
      size_t stack = stack_used(&job, base);
      job_init(&job, &APIS[p]);
      time_op(&job, op, iters, us, ticks);
      double mean = 0;
      for (int i = 0; i < iters; i++) mean += us[i];
      mean /= iters;
      fprintf(out,
              "%s    {\"ps\": \"%s\", \"op\": \"%s\", \"stack_bytes\": %zu, "
              "\"us_min\": %.3f, \"us_median\": %.3f, \"us_mean\": %.3f, \"us_p95\": %.3f, "
              "\"tsc_median\": %llu}",
              first ? "" : ",\n", APIS[p].name, OP_NAMES[op], stack, us[0], us[iters / 2],
              mean, us[(iters * 95) / 100], (unsigned long long)ticks[iters / 2]);
      first = 0;
      fprintf(stderr, "[%s] %s %-8s stack %5zu B  median %8.1f us\n", MODE_NAME,
              APIS[p].name, OP_NAMES[op], stack, us[iters / 2]);
    }
  }
  fprintf(out, "\n  ]\n}\n");
  free(us);
  free(ticks);
  if (out != stdout) fclose(out);
  return 0;
}
