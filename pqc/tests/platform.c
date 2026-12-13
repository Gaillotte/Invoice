/* Portability layer for the test programs: Windows and POSIX. */
#if !defined(_WIN32)
#define _POSIX_C_SOURCE 200809L
#endif
#include "platform.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#if defined(_WIN32)
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#else
#include <pthread.h>
#include <time.h>
#endif

#if defined(__x86_64__) || defined(__i386__) || defined(_M_X64) || defined(_M_IX86)
#if defined(_MSC_VER)
#include <intrin.h>
#else
#include <x86intrin.h>
#endif
uint64_t plat_ticks(void) { return (uint64_t)__rdtsc(); }
int plat_have_ticks(void) { return 1; }
#else
uint64_t plat_ticks(void) { return 0; }
int plat_have_ticks(void) { return 0; }
#endif

/* ------------------------------------------------------------------ clock */

#if defined(_WIN32)
double plat_now_s(void)
{
  static LARGE_INTEGER freq;
  LARGE_INTEGER c;
  if (!freq.QuadPart) QueryPerformanceFrequency(&freq);
  QueryPerformanceCounter(&c);
  return (double)c.QuadPart / (double)freq.QuadPart;
}
#else
double plat_now_s(void)
{
  struct timespec ts;
  clock_gettime(CLOCK_MONOTONIC, &ts);
  return (double)ts.tv_sec + (double)ts.tv_nsec * 1e-9;
}
#endif

/* ------------------------------------------------------------ stack meter */

/* The thread gets a 256 KB stack, fully committed up front, so painting the
 * 128 KB below the measuring frame never touches a guard page. */
#define THREAD_STACK (256 * 1024)
#define PAINT (128 * 1024)
#define GAP 256 /* left untouched just below the measuring frame */

static void (*g_fn)(void *);
static void *g_arg;
static size_t g_used;

static PLAT_NOINLINE void measure(void)
{
  volatile uint8_t marker = 0;
  /* Address arithmetic through uintptr_t: the painted area is outside any
   * C object, which compilers would otherwise warn about. */
  uintptr_t sp = (uintptr_t)&marker;
  uint8_t *lo = (uint8_t *)(sp - GAP - PAINT);
  memset(lo, 0xA5, PAINT);
  g_fn(g_arg);
  size_t i = 0;
  while (i < PAINT && lo[i] == 0xA5) i++;
  g_used = (size_t)(sp - ((uintptr_t)lo + i));
  (void)marker;
}

#if defined(_WIN32)
static DWORD WINAPI thread_main(LPVOID p)
{
  (void)p;
  measure();
  return 0;
}

size_t plat_stack_used(void (*fn)(void *), void *arg)
{
  g_fn = fn;
  g_arg = arg;
  /* Without STACK_SIZE_PARAM_IS_A_RESERVATION the size is the initial
   * commit, so the whole stack is usable without guard-page growth. */
  HANDLE t = CreateThread(NULL, THREAD_STACK, thread_main, NULL, 0, NULL);
  if (!t) { fprintf(stderr, "CreateThread failed (%lu)\n", GetLastError()); exit(2); }
  WaitForSingleObject(t, INFINITE);
  CloseHandle(t);
  return g_used;
}
#else
static uint8_t stk[THREAD_STACK] __attribute__((aligned(4096)));

static void *thread_main(void *p)
{
  (void)p;
  measure();
  return NULL;
}

size_t plat_stack_used(void (*fn)(void *), void *arg)
{
  pthread_attr_t at;
  pthread_t t;
  g_fn = fn;
  g_arg = arg;
  pthread_attr_init(&at);
  pthread_attr_setstack(&at, stk, sizeof stk);
  if (pthread_create(&t, &at, thread_main, NULL)) { perror("pthread_create"); exit(2); }
  pthread_join(t, NULL);
  pthread_attr_destroy(&at);
  return g_used;
}
#endif
