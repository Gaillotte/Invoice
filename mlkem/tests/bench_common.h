/* Shared by run_vectors and kpi_bench: the table of the three parameter sets,
 * a painted-stack meter, and a monotonic clock. Host-side test code only. */
#ifndef MLKEM_BENCH_COMMON_H
#define MLKEM_BENCH_COMMON_H

#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "mlkem.h"

/* ------------------------------------------------------------ library table */

typedef struct {
  const char *name;
  size_t ek_len, dk_len, ct_len;
  int (*keypair)(uint8_t *, uint8_t *, const uint8_t *, const uint8_t *);
  int (*encaps)(uint8_t *, uint8_t *, const uint8_t *, size_t, const uint8_t *);
  int (*decaps)(uint8_t *, const uint8_t *, size_t, const uint8_t *, size_t);
  int (*check_ek)(const uint8_t *, size_t);
  int (*check_dk)(const uint8_t *, size_t);
} api_t;

static const api_t APIS[3] = {
  {"ML-KEM-512", MLKEM512_EK_BYTES, MLKEM512_DK_BYTES, MLKEM512_CT_BYTES,
   mlkem512_keypair_derand, mlkem512_encaps_derand, mlkem512_decaps,
   mlkem512_check_ek, mlkem512_check_dk},
  {"ML-KEM-768", MLKEM768_EK_BYTES, MLKEM768_DK_BYTES, MLKEM768_CT_BYTES,
   mlkem768_keypair_derand, mlkem768_encaps_derand, mlkem768_decaps,
   mlkem768_check_ek, mlkem768_check_dk},
  {"ML-KEM-1024", MLKEM1024_EK_BYTES, MLKEM1024_DK_BYTES, MLKEM1024_CT_BYTES,
   mlkem1024_keypair_derand, mlkem1024_encaps_derand, mlkem1024_decaps,
   mlkem1024_check_ek, mlkem1024_check_dk},
};

static inline const api_t *api_for(const char *ps)
{
  for (int i = 0; i < 3; i++)
    if (strcmp(APIS[i].name, ps) == 0) return &APIS[i];
  return NULL;
}

/* ----------------------------------------------------------------- jobs */

enum { OP_NONE, OP_KEYGEN, OP_ENCAPS, OP_DECAPS, OP_CHECK_EK, OP_CHECK_DK, OP_COUNT };
static const char *const OP_NAMES[OP_COUNT] = {"none", "keygen", "encaps", "decaps",
                                               "check_ek", "check_dk"};

typedef struct {
  const api_t *a;
  int op;
  uint8_t d[32], z[32], m[32];
  uint8_t ek[MLKEM1024_EK_BYTES], dk[MLKEM1024_DK_BYTES], ct[MLKEM1024_CT_BYTES], ss[32];
  size_t used;
} job_t;

static __attribute__((noinline)) void run_op(job_t *j)
{
  switch (j->op) {
    case OP_KEYGEN: j->a->keypair(j->ek, j->dk, j->d, j->z); break;
    case OP_ENCAPS: j->a->encaps(j->ct, j->ss, j->ek, j->a->ek_len, j->m); break;
    case OP_DECAPS: j->a->decaps(j->ss, j->ct, j->a->ct_len, j->dk, j->a->dk_len); break;
    case OP_CHECK_EK: j->a->check_ek(j->ek, j->a->ek_len); break;
    case OP_CHECK_DK: j->a->check_dk(j->dk, j->a->dk_len); break;
    default: break;
  }
}

/* Fixed, distinct inputs and a matching key pair and ciphertext. */
static inline void job_init(job_t *j, const api_t *a)
{
  memset(j, 0, sizeof *j);
  j->a = a;
  for (int b = 0; b < 32; b++) {
    j->d[b] = (uint8_t)b;
    j->z[b] = (uint8_t)(b + 32);
    j->m[b] = (uint8_t)(b + 64);
  }
  a->keypair(j->ek, j->dk, j->d, j->z);
  a->encaps(j->ct, j->ss, j->ek, a->ek_len, j->m);
}

/* --------------------------------------------------------- stack meter */

#define STK_SIZE (256 * 1024)
static uint8_t stk[STK_SIZE] __attribute__((aligned(4096)));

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

/* Raw peak stack of one call, in bytes below the measuring frame. */
static inline size_t stack_used_raw(job_t *j)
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

/* Overhead of the measurement itself: an empty call. */
static inline size_t stack_baseline(void)
{
  static job_t empty;
  empty.a = &APIS[0];
  empty.op = OP_NONE;
  return stack_used_raw(&empty);
}

/* Peak stack of j's operation, minus the empty-call baseline. */
static inline size_t stack_used(job_t *j, size_t baseline)
{
  size_t s = stack_used_raw(j);
  return s > baseline ? s - baseline : 0;
}

static inline double now_s(void)
{
  struct timespec ts;
  clock_gettime(CLOCK_MONOTONIC, &ts);
  return (double)ts.tv_sec + (double)ts.tv_nsec * 1e-9;
}

#endif
