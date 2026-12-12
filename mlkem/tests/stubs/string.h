/* Minimal <string.h> for the freestanding Cortex-M cross-build used by the
 * KPI report (code size and static stack only; nothing is linked). */
#ifndef MLKEM_STUB_STRING_H
#define MLKEM_STUB_STRING_H
#include <stddef.h>
void *memcpy(void *dst, const void *src, size_t n);
void *memset(void *dst, int c, size_t n);
int memcmp(const void *a, const void *b, size_t n);
#endif
