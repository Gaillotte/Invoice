# Cortex-M4 test firmware

This firmware runs the ML-KEM library on a Cortex-M4. It runs every test vector from the database and measures on-target stack, instruction counts and linked code size. It runs under QEMU's `mps2-an386` machine (a Cortex-M4), and the same protocol works on a real board.

```sh
cmake --preset m4-qemu && cmake --build --preset m4-qemu && ctest --preset m4-qemu   # or: make qemu
```

Running the `kpi` and `report` build targets afterwards adds these results to `report/KPI.md` and `report/REPORT.md`.

**What it needs:**
- The Arm GNU Toolchain (`arm-none-eabi-gcc` with newlib-nano). On Ubuntu, install the packages `gcc-arm-none-eabi` and `libnewlib-arm-none-eabi`.
- QEMU 7 or later (`qemu-system-arm`).
- Python 3.

On Windows, `tools\setup-windows.ps1 -Embedded` installs all of them.

## How it works

No test data is stored on the device. The host sends requests, and the firmware answers each one:

```
request   'M' 'K'  op  ps  nfields  { len:u32  bytes }*      len 0xFFFFFFFF = value kept on the device
response  'R' 'S'  status:i32  stack:u32  ticks:u32  nfields  { len:u32  bytes }*
```

- **Operations:** keygen, encaps, decaps, check_ek and check_dk, plus info, calibrate, nop and exit.
- **Kept values:** the firmware keeps the ek and dk of the last key generation and the ct of the last encapsulation. A test can therefore chain operations without sending keys back and forth.
- **Replies:** long outputs (ek, dk, ct) come back as SHA3-256 hashes.
- **Measurement:** before each library call, the firmware paints the whole stack (64 KB) and reads the tick counter. After the call, it finds the deepest byte written. It subtracts the measurement's own overhead, an empty call, on the host.

`tools/qemu_runner.py` turns every database vector into requests. It checks the answers with the same rules as `tests/run_vectors.c` and writes `qemu_<mode>.md` and `qemu_<mode>.json` to the build folder.

## Under QEMU

| Firmware | Link | Use |
| --- | --- | --- |
| `fw_<mode>.elf` | **Batch.** The runner writes the requests to a file, and `-device loader` places it in the board's 16 MB PSRAM at `0x21000000`. Answers go out of UART0 into a file. Batches run in parallel QEMU processes. | All 10,830 vectors in about 20 s per mode |
| `fw_<mode>_uart.elf` | **Interactive.** Request by request over UART0 (a TCP socket), exactly as on a board. QEMU's UART models take one byte per main-loop pass, about 17 KB/s. | Smoke test on every 100th vector |

**Timing.** QEMU runs with `-icount shift=0`, so one instruction takes 1 ns of virtual time. SysTick runs on the 25 MHz board clock, which makes one tick 40 instructions. The runner calibrates this with a loop of known length.

The result is an instruction count, not a cycle count. On real silicon, multi-cycle loads, multiplies, taken branches and flash wait states add cycles.

## On a real board

1. **Board support.** Copy `board_mps2.c` to `board_<yourboard>.c` and change three things:
   - **Link:** your UART driver in `fw_getc` and `fw_putc`.
   - **Ticks:** the DWT cycle counter. Set `CoreDebug->DEMCR |= TRCENA`, then `DWT->CTRL |= 1`, and read `DWT->CYCCNT`. Set `fw_ticks_bits = 32` and `fw_ticks_name = "DWT cycles"`.
   - **Exit:** stop in a loop. Semihosting would fault without a debugger.
2. **Memory.** Set the `MEMORY` block in `mps2_an386.ld` to your part's flash and RAM. The firmware uses about 13 KB of flash, and 64 KB of stack plus about 21 KB of buffers. Lower `STACK_SIZE` and `FIELD_CAP` for a smaller part; the library itself needs less than 3 KB of stack.
3. **Run.** Flash the board, connect its UART, and run:
   ```sh
   pip install pyserial
   python tools/qemu_runner.py --serial COM5 --baud 921600 --elf fw.elf --db build/<preset>/mlkem_vectors.sqlite \
       --out-json board.json --out-md board.md
   ```
   The report then gives real cycle counts. Run at the clock where flash has no wait states (pqm4 uses 24 MHz) if you want figures comparable with published results.
