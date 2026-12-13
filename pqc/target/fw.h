/* Board support used by the test firmware: a byte-stream link to the host,
 * a cycle or tick counter, and a way to end the run. One implementation per
 * board; board_mps2.c is the QEMU mps2-an386 one. */
#ifndef MLKEM_FW_H
#define MLKEM_FW_H

#include <stdint.h>

void fw_board_init(void);
int fw_getc(void);           /* blocking, returns 0..255 */
void fw_putc(uint8_t c);
void fw_flush(void);         /* end of a response: send anything buffered */
uint32_t fw_ticks(void);     /* free-running counter, wraps mod 2^fw_ticks_bits */
extern const unsigned fw_ticks_bits;
extern const char fw_ticks_name[]; /* what a tick is, for the report */
void fw_exit(int code) __attribute__((noreturn));

#endif
