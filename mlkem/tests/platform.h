/* Portability layer for the test programs (not the library): a monotonic
 * clock, a cycle/tick counter, a painted-stack meter and a compiler name.
 * Implemented in platform.c for Windows and for POSIX systems. */
#ifndef MLKEM_TEST_PLATFORM_H
#define MLKEM_TEST_PLATFORM_H

#include <stddef.h>
#include <stdint.h>

#if defined(_MSC_VER) && !defined(__clang__)
#define PLAT_NOINLINE __declspec(noinline)
#else
#define PLAT_NOINLINE __attribute__((noinline))
#endif

/* Seconds from an arbitrary start, monotonic, sub-microsecond resolution. */
double plat_now_s(void);

/* Time-stamp counter on x86 (constant rate, not core cycles); 0 elsewhere. */
uint64_t plat_ticks(void);
int plat_have_ticks(void);

/* Runs fn(arg) on a fresh thread with a large committed stack, painted
 * before the call. Returns how many bytes below the measuring frame the call
 * wrote, including the call overhead (subtract an empty call). */
size_t plat_stack_used(void (*fn)(void *), void *arg);

/* Human-readable compiler name and version. */
#if defined(__clang__)
#define PLAT_COMPILER "clang " __clang_version__
#elif defined(__GNUC__)
#define PLAT_COMPILER "gcc " __VERSION__
#elif defined(_MSC_VER)
#define PLAT_STR2(x) #x
#define PLAT_STR(x) PLAT_STR2(x)
#define PLAT_COMPILER "MSVC " PLAT_STR(_MSC_FULL_VER)
#else
#define PLAT_COMPILER "unknown compiler"
#endif

#endif
