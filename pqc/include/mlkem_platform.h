/* Compatibility header: the platform hooks are shared by every algorithm of
 * the library and now live in pqc_platform.h. */
#ifndef MLKEM_PLATFORM_H
#define MLKEM_PLATFORM_H
#include "pqc_platform.h"
#define mlkem_platform_random32 pqc_platform_random32
#define mlkem_platform_fault pqc_platform_fault
#define MLKEM_FAULT_COMPARE PQC_FAULT_COMPARE
#define MLKEM_FAULT_LOOP PQC_FAULT_LOOP
#define MLKEM_FAULT_SELECT PQC_FAULT_SELECT
#define MLKEM_FAULT_REDUNDANCY PQC_FAULT_REDUNDANCY
#define MLKEM_FAULT_FLOW PQC_FAULT_FLOW
#define MLKEM_FAULT_PCT PQC_FAULT_PCT
#endif
