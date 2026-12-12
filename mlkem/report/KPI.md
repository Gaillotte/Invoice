# Low-memory ML-KEM: KPI report

All 6 budgets met. Generated 2026-12-12 22:29 UTC by the `kpi` build target.

## Scorecard: ML-KEM-768, default (recompute) mode

| KPI | keygen | encaps | decaps |
| --- | ---: | ---: | ---: |
| Worst-case stack, Cortex-M4 | 984 B | 1,640 B | 1,736 B |
| Peak stack, Cortex-M4 under QEMU (measured) | 936 B | 1,584 B | 1,688 B |
| Peak stack, host (measured) | 839 B | 1,543 B | 1,639 B |
| Static RAM (.data + .bss) | 0 B | 0 B | 0 B |
| Median time, host | 165 µs | 281 µs | 333 µs |
| Instructions, Cortex-M4 under QEMU | 2,815,561 | 3,715,251 | 4,377,357 |

Code size (flash), Cortex-M4, ML-KEM-768 alone: **6,104 B** (clang objects), **4,900 B** linked with gcc in the QEMU firmware.

On the emulated Cortex-M4: 10830 of 10830 database vectors passed.

## Budgets

Checked against `kpi_budgets.json`.

| Budget | Limit | Value | Source | Status |
| --- | ---: | ---: | --- | --- |
| stack ML-KEM-768 recompute keygen | 1,024 B | 984 B | Cortex-M4 worst case | met |
| stack ML-KEM-768 recompute encaps | 1,664 B | 1,640 B | Cortex-M4 worst case | met |
| stack ML-KEM-768 recompute decaps | 1,920 B | 1,736 B | Cortex-M4 worst case | met |
| stack ML-KEM-768 balanced keygen | 1,024 B | 976 B | Cortex-M4 worst case | met |
| stack ML-KEM-768 balanced encaps | 2,560 B | 2,272 B | Cortex-M4 worst case | met |
| stack ML-KEM-768 balanced decaps | 2,688 B | 2,368 B | Cortex-M4 worst case | met |

## Stack

Worst-case stack on a Cortex-M4: each function's frame from `-fstack-usage`, summed along the deepest path of the call graph read from the object code. Tail calls count as nested calls, and libc calls (`memcpy`, `memset`, `memcmp`) as 32 B each, so the figure is an upper bound. No recursion and no indirect calls exist.

| Mode | Parameter set | keygen | encaps | decaps | check_ek | check_dk |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| recompute | ML-KEM-512 | 984 B | 1,640 B | 1,744 B | 0 B | 416 B |
| recompute | ML-KEM-768 | 984 B | 1,640 B | 1,736 B | 0 B | 416 B |
| recompute | ML-KEM-1024 | 984 B | 1,640 B | 1,744 B | 0 B | 416 B |
| balanced | ML-KEM-512 | 992 B | 1,888 B | 1,992 B | 0 B | 416 B |
| balanced | ML-KEM-768 | 976 B | 2,272 B | 2,368 B | 0 B | 416 B |
| balanced | ML-KEM-1024 | 976 B | 2,656 B | 2,752 B | 0 B | 416 B |

Deepest path, ML-KEM-768 decaps (recompute): mlkem768_decaps (1464 B) → encrypt_core (104 B) → cbd_stream (40 B) → mlkem_keccak_absorb (40 B) → mlkem_keccak_f1600 (88 B).

Measured peak stack on the host (Linux x86_64, gcc 13.3.0, `-Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -fstack-usage`): stack painted, call made, deepest byte found, empty call (256 B) subtracted. "negligible" means no deeper than the empty call.

| Mode | Parameter set | keygen | encaps | decaps | check_ek | check_dk |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| recompute | ML-KEM-512 | 855 B | 1,559 B | 1,655 B | negligible | 263 B |
| recompute | ML-KEM-768 | 839 B | 1,543 B | 1,639 B | negligible | 263 B |
| recompute | ML-KEM-1024 | 839 B | 1,543 B | 1,639 B | negligible | 263 B |
| balanced | ML-KEM-512 | 887 B | 1,863 B | 1,959 B | negligible | 263 B |
| balanced | ML-KEM-768 | 903 B | 2,247 B | 2,343 B | negligible | 263 B |
| balanced | ML-KEM-1024 | 903 B | 2,631 B | 2,727 B | negligible | 263 B |

## RAM footprint

Total RAM for one operation = library stack (Cortex-M4 worst-case stack) + static RAM (none) + the buffers the caller must provide. Encapsulation counts ek in RAM; it can stay in flash, which saves its size.

| Mode | Parameter set | Operation | Library stack | Caller buffers | Total |
| --- | --- | --- | ---: | ---: | ---: |
| recompute | ML-KEM-512 | keygen | 984 B | 2,496 B | 3,480 B |
| recompute | ML-KEM-512 | encaps | 1,640 B | 1,632 B | 3,272 B |
| recompute | ML-KEM-512 | decaps | 1,744 B | 2,432 B | 4,176 B |
| recompute | ML-KEM-768 | keygen | 984 B | 3,648 B | 4,632 B |
| recompute | ML-KEM-768 | encaps | 1,640 B | 2,336 B | 3,976 B |
| recompute | ML-KEM-768 | decaps | 1,736 B | 3,520 B | 5,256 B |
| recompute | ML-KEM-1024 | keygen | 984 B | 4,800 B | 5,784 B |
| recompute | ML-KEM-1024 | encaps | 1,640 B | 3,200 B | 4,840 B |
| recompute | ML-KEM-1024 | decaps | 1,744 B | 4,768 B | 6,512 B |
| balanced | ML-KEM-512 | keygen | 992 B | 2,496 B | 3,488 B |
| balanced | ML-KEM-512 | encaps | 1,888 B | 1,632 B | 3,520 B |
| balanced | ML-KEM-512 | decaps | 1,992 B | 2,432 B | 4,424 B |
| balanced | ML-KEM-768 | keygen | 976 B | 3,648 B | 4,624 B |
| balanced | ML-KEM-768 | encaps | 2,272 B | 2,336 B | 4,608 B |
| balanced | ML-KEM-768 | decaps | 2,368 B | 3,520 B | 5,888 B |
| balanced | ML-KEM-1024 | keygen | 976 B | 4,800 B | 5,776 B |
| balanced | ML-KEM-1024 | encaps | 2,656 B | 3,200 B | 5,856 B |
| balanced | ML-KEM-1024 | decaps | 2,752 B | 4,768 B | 7,520 B |

Caller buffers: keygen = ek + dk + d,z; encaps = ek + ct + m + shared key; decaps = dk + ct + shared key.

## Code size

Cortex-M4, Thumb-2, clang `-Os` (`.text` including constant tables; `.data` and `.bss` are zero). One parameter set needs the shared Keccak and arithmetic objects plus its own ML-KEM object.

| Mode | Parameter set | Keccak (fips202.o) | Arithmetic (arith.o) | ML-KEM | Total flash |
| --- | --- | ---: | ---: | ---: | ---: |
| recompute | ML-KEM-512 | 1,278 B | 844 B | 4,406 B | 6,528 B |
| recompute | ML-KEM-768 | 1,278 B | 844 B | 3,982 B | 6,104 B |
| recompute | ML-KEM-1024 | 1,278 B | 844 B | 4,014 B | 6,136 B |
| balanced | ML-KEM-512 | 1,278 B | 844 B | 4,180 B | 6,302 B |
| balanced | ML-KEM-768 | 1,278 B | 844 B | 3,730 B | 5,852 B |
| balanced | ML-KEM-1024 | 1,278 B | 844 B | 3,750 B | 5,872 B |

All three parameter sets in one image (recompute): 14,524 B.

Largest functions, ML-KEM-768 object (recompute), Cortex-M4:

| Function | Size |
| --- | ---: |
| `mlkem768_decaps` | 914 B |
| `encrypt_core` | 880 B |
| `mlkem768_keypair_derand` | 710 B |
| `compress_emit` | 426 B |
| `xof_next` | 274 B |
| `cbd_stream` | 228 B |
| `mlkem768_encaps_derand` | 206 B |
| `mlkem768_check_ek` | 110 B |
| `mlkem768_check_dk` | 84 B |
| `xof_start` | 70 B |

Host (Linux x86_64), gcc 13.3.0 `-Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -fstack-usage`:

| Mode | Parameter set | Code + constants | `.data` + `.bss` |
| --- | --- | ---: | ---: |
| recompute | ML-KEM-512 | 7,742 B | 0 B |
| recompute | ML-KEM-768 | 7,416 B | 0 B |
| recompute | ML-KEM-1024 | 7,415 B | 0 B |
| balanced | ML-KEM-512 | 7,777 B | 0 B |
| balanced | ML-KEM-768 | 7,489 B | 0 B |
| balanced | ML-KEM-1024 | 7,490 B | 0 B |

## Performance

Host: Intel(R) Xeon(R) Processor @ 2.10GHz, one thread, 2000 timed calls per operation after 20 warm-up calls. Medians are the headline figure; TSC is the x86 time-stamp counter (constant rate, not core cycles). No Cortex-M timings: the build has no board or emulator to run them on. On a target, read the DWT cycle counter around each call.

| Mode | Parameter set | Operation | Median | Min | Mean | p95 | Ops/s | TSC median |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| recompute | ML-KEM-512 | keygen | 123.2 µs | 95.6 µs | 129.5 µs | 188.0 µs | 8,116 | 258,616 |
| recompute | ML-KEM-512 | encaps | 139.7 µs | 135.3 µs | 143.7 µs | 163.8 µs | 7,157 | 293,286 |
| recompute | ML-KEM-512 | decaps | 168.1 µs | 164.0 µs | 171.6 µs | 186.8 µs | 5,948 | 352,896 |
| recompute | ML-KEM-512 | check_ek | 0.5 µs | 0.4 µs | 0.5 µs | 0.5 µs | 2,192,982 | 892 |
| recompute | ML-KEM-512 | check_dk | 16.7 µs | 16.4 µs | 17.3 µs | 20.2 µs | 59,762 | 35,070 |
| recompute | ML-KEM-768 | keygen | 165.1 µs | 157.5 µs | 179.0 µs | 234.2 µs | 6,058 | 346,410 |
| recompute | ML-KEM-768 | encaps | 280.6 µs | 219.4 µs | 272.8 µs | 309.9 µs | 3,563 | 589,156 |
| recompute | ML-KEM-768 | decaps | 332.6 µs | 260.1 µs | 319.7 µs | 366.7 µs | 3,006 | 698,336 |
| recompute | ML-KEM-768 | check_ek | 0.8 µs | 0.8 µs | 0.9 µs | 0.8 µs | 1,194,743 | 1,674 |
| recompute | ML-KEM-768 | check_dk | 31.8 µs | 31.3 µs | 33.3 µs | 42.3 µs | 31,429 | 66,724 |
| recompute | ML-KEM-1024 | keygen | 327.6 µs | 251.8 µs | 324.8 µs | 398.0 µs | 3,052 | 687,708 |
| recompute | ML-KEM-1024 | encaps | 456.3 µs | 437.3 µs | 461.2 µs | 514.3 µs | 2,191 | 958,054 |
| recompute | ML-KEM-1024 | decaps | 465.2 µs | 397.2 µs | 475.4 µs | 565.7 µs | 2,149 | 976,776 |
| recompute | ML-KEM-1024 | check_ek | 0.9 µs | 0.8 µs | 1.0 µs | 1.0 µs | 1,160,092 | 1,746 |
| recompute | ML-KEM-1024 | check_dk | 33.3 µs | 32.8 µs | 35.0 µs | 42.8 µs | 30,027 | 69,864 |
| balanced | ML-KEM-512 | keygen | 120.0 µs | 95.4 µs | 129.0 µs | 148.6 µs | 8,333 | 251,882 |
| balanced | ML-KEM-512 | encaps | 137.4 µs | 128.1 µs | 144.2 µs | 165.0 µs | 7,275 | 288,536 |
| balanced | ML-KEM-512 | decaps | 174.4 µs | 135.7 µs | 181.0 µs | 232.1 µs | 5,734 | 366,140 |
| balanced | ML-KEM-512 | check_ek | 0.6 µs | 0.6 µs | 0.6 µs | 0.6 µs | 1,721,170 | 1,138 |
| balanced | ML-KEM-512 | check_dk | 21.2 µs | 20.2 µs | 22.2 µs | 27.6 µs | 47,247 | 44,354 |
| balanced | ML-KEM-768 | keygen | 198.8 µs | 157.2 µs | 200.8 µs | 253.0 µs | 5,029 | 417,374 |
| balanced | ML-KEM-768 | encaps | 224.5 µs | 181.6 µs | 220.3 µs | 264.3 µs | 4,454 | 471,342 |
| balanced | ML-KEM-768 | decaps | 291.5 µs | 223.9 µs | 294.7 µs | 330.1 µs | 3,430 | 611,884 |
| balanced | ML-KEM-768 | check_ek | 0.8 µs | 0.8 µs | 0.9 µs | 0.8 µs | 1,194,743 | 1,674 |
| balanced | ML-KEM-768 | check_dk | 31.8 µs | 30.8 µs | 32.8 µs | 40.2 µs | 31,467 | 66,652 |
| balanced | ML-KEM-1024 | keygen | 337.0 µs | 320.9 µs | 342.3 µs | 369.5 µs | 2,967 | 707,560 |
| balanced | ML-KEM-1024 | encaps | 358.3 µs | 278.3 µs | 339.4 µs | 431.1 µs | 2,791 | 752,250 |
| balanced | ML-KEM-1024 | decaps | 356.9 µs | 330.1 µs | 385.8 µs | 470.8 µs | 2,802 | 749,252 |
| balanced | ML-KEM-1024 | check_ek | 1.1 µs | 1.1 µs | 1.1 µs | 1.2 µs | 913,242 | 2,216 |
| balanced | ML-KEM-1024 | check_dk | 42.0 µs | 41.0 µs | 43.3 µs | 54.1 µs | 23,802 | 88,134 |

Speed of balanced mode relative to recompute (median time ratio):

| Parameter set | keygen | encaps | decaps |
| --- | ---: | ---: | ---: |
| ML-KEM-512 | 1.03× | 1.02× | 0.96× |
| ML-KEM-768 | 0.83× | 1.25× | 1.14× |
| ML-KEM-1024 | 0.97× | 1.27× | 1.30× |

## Cortex-M4 under QEMU (measured)

The test firmware (`target/`) runs every database vector on QEMU's `mps2-an386` machine (Cortex-M4), built with arm-none-eabi-gcc `-Os`. Stack is measured on the target by painting; instructions come from SysTick under `-icount`. Results from 2026-12-12 22:28 UTC.

| Mode | Vectors passed |
| --- | ---: |
| recompute | 10830 of 10830 |
| balanced | 10830 of 10830 |

Measured stack on the target against the static worst case of the clang build, and instructions per call (median). Instruction counts are not cycles: on a real Cortex-M4 loads, multiplies, taken branches and flash wait states add cycles.

| Mode | Parameter set | Operation | Stack, measured (gcc) | Worst case (clang) | Instructions |
| --- | --- | --- | ---: | ---: | ---: |
| recompute | ML-KEM-512 | keygen | 944 B | 984 B | 1,741,734 |
| recompute | ML-KEM-512 | encaps | 1,592 B | 1,640 B | 2,337,673 |
| recompute | ML-KEM-512 | decaps | 1,696 B | 1,744 B | 2,794,759 |
| recompute | ML-KEM-768 | keygen | 936 B | 984 B | 2,815,561 |
| recompute | ML-KEM-768 | encaps | 1,584 B | 1,640 B | 3,715,251 |
| recompute | ML-KEM-768 | decaps | 1,688 B | 1,736 B | 4,377,357 |
| recompute | ML-KEM-1024 | keygen | 936 B | 984 B | 4,501,570 |
| recompute | ML-KEM-1024 | encaps | 1,584 B | 1,640 B | 5,976,677 |
| recompute | ML-KEM-1024 | decaps | 1,688 B | 1,744 B | 6,850,685 |
| balanced | ML-KEM-512 | keygen | 952 B | 992 B | 1,733,733 |
| balanced | ML-KEM-512 | encaps | 1,872 B | 1,888 B | 1,800,660 |
| balanced | ML-KEM-512 | decaps | 1,976 B | 1,992 B | 2,257,745 |
| balanced | ML-KEM-768 | keygen | 952 B | 976 B | 2,800,040 |
| balanced | ML-KEM-768 | encaps | 2,256 B | 2,272 B | 3,014,421 |
| balanced | ML-KEM-768 | decaps | 2,360 B | 2,368 B | 3,676,487 |
| balanced | ML-KEM-1024 | keygen | 952 B | 976 B | 4,474,007 |
| balanced | ML-KEM-1024 | encaps | 2,640 B | 2,656 B | 4,724,992 |
| balanced | ML-KEM-1024 | decaps | 2,744 B | 2,752 B | 5,598,959 |

Linked flash of the library in the firmware (gcc, `--gc-sections`; Keccak and arithmetic plus one parameter set). `memcpy`, `memset` and `memcmp` from newlib-nano add 788 B for the whole firmware.

| Mode | ML-KEM-512 | ML-KEM-768 | ML-KEM-1024 |
| --- | ---: | ---: | ---: |
| recompute | 5,084 B | 4,900 B | 4,904 B |
| balanced | 5,026 B | 4,852 B | 4,854 B |

## Method

- **Builds:** host objects use gcc 13.3.0 with `-Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -fstack-usage` (CMake, Linux x86_64); the Cortex-M4 objects use clang `--target=thumbv7em-none-eabi -mcpu=cortex-m4 -Os` with a stub `string.h`. They are compiled, not linked or run.
- **Code size** is code plus read-only data (constant tables and unwind tables), read from the section headers with `llvm-objdump -h`.
- **Host stack figures** come from running the code. **Cortex-M4 figures** come from static analysis of the object code and are upper bounds.
- **Timing** varies with machine load. Compare runs on the same machine, and use the medians.
- **Cortex-M4 under QEMU:** measured, but QEMU counts instructions, not cycles. Real cycle counts need a board (DWT cycle counter); the same firmware protocol works over a board's UART with `tools/qemu_runner.py --serial`.
- **Machine-readable copy:** `report/kpi.json` has every figure, for tracking across commits.
