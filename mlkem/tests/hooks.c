/*
 * Platform hooks for the test programs of the secure build (see
 * include/mlkem_platform.h). NOT for products:
 *  - the random words come from a fixed-seed xorshift generator, which is
 *    enough to exercise shuffling and delays but predictable;
 *  - a fault is only counted. A product erases its keys and stops after a
 *    few faults.
 */
#include <stdint.h>

#include "mlkem_platform.h"

int mlkem_test_fault_count = 0;
int mlkem_test_last_fault = 0;

uint32_t mlkem_platform_random32(void)
{
  static uint64_t s = 0x9E3779B97F4A7C15ull;
  s ^= s << 13;
  s ^= s >> 7;
  s ^= s << 17;
  return (uint32_t)(s >> 16);
}

void mlkem_platform_fault(int where)
{
  mlkem_test_fault_count++;
  mlkem_test_last_fault = where;
}
