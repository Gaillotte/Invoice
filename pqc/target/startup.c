/* Minimal Cortex-M startup: vector table, .data copy, .bss clear, main.
 * Faults end the run: under QEMU through semihosting (exit code 3), on a
 * board by stopping in a loop where a debugger can inspect them. */
#include <stdint.h>

#include "fw.h"

extern uint32_t _sidata, _sdata, _edata, _sbss, _ebss, __stack_top;
int main(void);

void Reset_Handler(void)
{
  uint32_t *src = &_sidata, *dst = &_sdata;
  while (dst < &_edata) *dst++ = *src++;
  for (dst = &_sbss; dst < &_ebss; dst++) *dst = 0;
  fw_exit(main());
}

static void Fault_Handler(void)
{
  fw_exit(3);
}

typedef void (*vector_t)(void);

__attribute__((section(".vectors"), used))
static const vector_t vectors[16] = {
  (vector_t)(uintptr_t)&__stack_top, /* initial stack pointer */
  Reset_Handler,
  Fault_Handler, /* NMI */
  Fault_Handler, /* HardFault */
  Fault_Handler, /* MemManage */
  Fault_Handler, /* BusFault */
  Fault_Handler, /* UsageFault */
  0, 0, 0, 0,
  Fault_Handler, /* SVCall */
  Fault_Handler, /* DebugMon */
  0,
  Fault_Handler, /* PendSV */
  Fault_Handler, /* SysTick (not enabled as an interrupt) */
};
