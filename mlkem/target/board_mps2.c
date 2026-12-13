/* Board support for QEMU's mps2-an386 (Cortex-M4).
 *
 *  - Output: CMSDK APB UART0 at 0x40004000 (QEMU's first -serial).
 *  - Input, FW_LINK_BATCH=0: the same UART, request by request, as on a
 *    real board.
 *  - Input, FW_LINK_BATCH=1 (default under QEMU): a batch of requests that
 *    the host preloads into the 16 MB PSRAM at 0x21000000 with
 *    "-device loader". QEMU's UART models accept one byte per main-loop
 *    pass (about 17 KB/s), too slow for the 17 MB of the vector database.
 *  - Ticks: SysTick on the 25 MHz CPU clock. Run QEMU with -icount shift=0
 *    so one instruction takes 1 ns of virtual time; the host calibrates
 *    ticks per instruction with a loop of known length.
 *  - Exit: Arm semihosting SYS_EXIT_EXTENDED, which ends QEMU with the code.
 *
 * For a real board, write a board_<name>.c with the same functions: its UART
 * driver, the DWT cycle counter (DWT->CYCCNT, 32 bits) and an exit that
 * stops in a loop. */
#include <stdint.h>

#include "fw.h"

#define REG(a) (*(volatile uint32_t *)(a))

#define UART0 0x40004000u
#define UART_DATA (UART0 + 0x00)
#define UART_STATE (UART0 + 0x04) /* bit0 TX full, bit1 RX full */
#define UART_CTRL (UART0 + 0x08)  /* bit0 TX enable, bit1 RX enable */
#define UART_BAUDDIV (UART0 + 0x10)

#define SYST_CSR 0xE000E010u
#define SYST_RVR 0xE000E014u
#define SYST_CVR 0xE000E018u

#ifndef FW_LINK_BATCH
#define FW_LINK_BATCH 0
#endif

const unsigned fw_ticks_bits = 24;
const char fw_ticks_name[] = "SysTick at 25 MHz under QEMU -icount (instruction count)";

#if FW_LINK_BATCH
#define BATCH_ADDR 0x21000000u
#define BATCH_MAGIC 0x31424B4Du /* "MKB1" */
static const uint8_t *batch;
static uint32_t batch_len, batch_pos;
#endif

void fw_board_init(void)
{
  REG(UART_BAUDDIV) = 16;
  REG(UART_CTRL) = 3;
  REG(SYST_RVR) = 0x00FFFFFFu;
  REG(SYST_CVR) = 0;
  REG(SYST_CSR) = 5; /* enable, processor clock, no interrupt */
#if FW_LINK_BATCH
  const volatile uint32_t *hdr = (const volatile uint32_t *)BATCH_ADDR;
  if (hdr[0] != BATCH_MAGIC) fw_exit(4);
  batch_len = hdr[1];
  batch = (const uint8_t *)(BATCH_ADDR + 8);
#endif
}

int fw_getc(void)
{
#if FW_LINK_BATCH
  if (batch_pos >= batch_len) fw_exit(0); /* end of the batch */
  return batch[batch_pos++];
#else
  while (!(REG(UART_STATE) & 2)) {
  }
  return (int)(REG(UART_DATA) & 0xFF);
#endif
}

void fw_putc(uint8_t c)
{
  while (REG(UART_STATE) & 1) {
  }
  REG(UART_DATA) = c;
}

void fw_flush(void) {}

/* SysTick counts down; return an up-counter. */
uint32_t fw_ticks(void)
{
  return (0x00FFFFFFu - REG(SYST_CVR)) & 0x00FFFFFFu;
}

void fw_exit(int code)
{
  /* SYS_EXIT_EXTENDED (0x20): reason ADP_Stopped_ApplicationExit + code. */
  uint32_t block[2] = {0x20026u, (uint32_t)code};
  register uint32_t r0 __asm__("r0") = 0x20;
  register uint32_t *r1 __asm__("r1") = block;
  __asm__ volatile("bkpt 0xAB" : "+r"(r0) : "r"(r1) : "memory");
  for (;;) {
  }
}

/* Platform hooks of the secure build (include/mlkem_platform.h).
 * QEMU's mps2-an386 has no TRNG, so the random words come from a xorshift
 * generator: enough to exercise shuffling and delays, NOT for a product.
 * A real board reads its TRNG here (e.g. the STM32 RNG peripheral). */
#include "mlkem_platform.h"

volatile int fw_fault_count = 0;

uint32_t mlkem_platform_random32(void)
{
  static uint32_t s = 0x2545F491u;
  s ^= s << 13;
  s ^= s >> 17;
  s ^= s << 5;
  return s;
}

/* A product erases its keys and stops after a few faults. The test firmware
 * only counts; the library then returns MLKEM_ERR_FAULT, which the host
 * runner reports as a failed vector. */
void mlkem_platform_fault(int where)
{
  (void)where;
  fw_fault_count++;
}
