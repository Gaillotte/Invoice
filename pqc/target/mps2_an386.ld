/* Memory map of the Arm MPS2 board with the AN386 FPGA image (Cortex-M4),
 * as emulated by QEMU's mps2-an386 machine: 4 MB SSRAM at 0 for code and
 * 4 MB SSRAM at 0x20000000 for data. On a real microcontroller, change only
 * the MEMORY block (for example FLASH at 0x08000000, RAM at 0x20000000). */
MEMORY
{
  FLASH (rx)  : ORIGIN = 0x00000000, LENGTH = 4M
  RAM   (rwx) : ORIGIN = 0x20000000, LENGTH = 4M
}

STACK_SIZE = 64K; /* the stack meter paints this whole region */

ENTRY(Reset_Handler)

SECTIONS
{
  .text :
  {
    KEEP(*(.vectors))
    *(.text*)
    *(.rodata*)
    . = ALIGN(4);
  } > FLASH

  .ARM.exidx : { *(.ARM.exidx*) } > FLASH

  _sidata = LOADADDR(.data);
  .data :
  {
    . = ALIGN(4);
    _sdata = .;
    *(.data*)
    . = ALIGN(4);
    _edata = .;
  } > RAM AT > FLASH

  .bss (NOLOAD) :
  {
    . = ALIGN(4);
    _sbss = .;
    *(.bss*)
    *(COMMON)
    . = ALIGN(4);
    _ebss = .;
  } > RAM

  .stack (NOLOAD) :
  {
    . = ALIGN(8);
    __stack_bottom = .;
    . += STACK_SIZE;
    . = ALIGN(8);
    __stack_top = .;
  } > RAM

  /* newlib-nano's sbrk is never called (no malloc), but nosys.specs wants end. */
  end = .;
}
