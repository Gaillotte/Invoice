/*
 * Platform hooks the secure builds of the library call (include/pqc_platform.h),
 * as an application provides them. TESTAPP links them with every variant; the
 * builds without countermeasures never call them.
 *
 * NOT for products: the random words come from a fixed-seed xorshift
 * generator (a product uses its TRNG), and a fault is only counted (a product
 * erases its keys and stops after a few faults).
 */
#include <stdint.h>

#include "pqc_platform.h"

int testapp_fault_count = 0;

uint32_t pqc_platform_random32(void)
{
  static uint64_t s = 0x2545F4914F6CDD1Dull;
  s ^= s << 13;
  s ^= s >> 7;
  s ^= s << 17;
  return (uint32_t)(s >> 16);
}

void pqc_platform_fault(int where)
{
  (void)where;
  testapp_fault_count++;
}
