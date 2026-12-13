# Low-memory ML-KEM and ML-DSA: KPI report

ML-KEM sections first; ML-DSA from [ML-DSA](#ml-dsa) on.

All 6 budgets met. Generated 2026-12-13 09:37 UTC by the `kpi` build target.

## Scorecard: ML-KEM-768, default (recompute) mode

| KPI | keygen | encaps | decaps |
| --- | ---: | ---: | ---: |
| Worst-case stack, Cortex-M4 | 984 B | 1,640 B | 1,736 B |
| Peak stack, Cortex-M4 under QEMU (measured) | 976 B | 1,608 B | 1,712 B |
| Peak stack, host (measured) | 855 B | 1,543 B | 1,639 B |
| Static RAM (.data + .bss) | 0 B | 0 B | 0 B |
| Median time, host | 169 µs | 237 µs | 282 µs |
| Instructions, Cortex-M4 under QEMU | 2,814,998 | 3,714,508 | 4,377,622 |

Code size (flash), Cortex-M4, ML-KEM-768 alone: **6,108 B** (clang objects), **4,904 B** linked with gcc in the QEMU firmware.

On the emulated Cortex-M4: 10830 of 10830 database vectors passed.

## Cost of the secure build (ML-KEM-768)

The secure build (`MLKEM_SECURE=1`, recompute mode) adds the countermeasures of `src/mlkem/secure.h`: redundant decryption, re-encryption and encapsulation, hardened comparison and selection, loop and control-flow checks, a pairwise consistency test after key generation, shuffling and random delays (see `docs/countermeasures-catalog.pdf`). Baseline = default recompute build.

| KPI | Operation | Baseline | Secure | Ratio |
| --- | --- | ---: | ---: | ---: |
| Worst-case stack, Cortex-M4 | keygen | 984 B | 1,832 B | 1.86× |
| Worst-case stack, Cortex-M4 | encaps | 1,640 B | 1,664 B | 1.01× |
| Worst-case stack, Cortex-M4 | decaps | 1,736 B | 1,720 B | 0.99× |
| Instructions, Cortex-M4 under QEMU | keygen | 2,814,998 | 18,633,256 | 6.62× |
| Instructions, Cortex-M4 under QEMU | encaps | 3,714,508 | 7,372,542 | 1.98× |
| Instructions, Cortex-M4 under QEMU | decaps | 4,377,622 | 8,325,847 | 1.90× |
| Median time, host | keygen | 169 µs | 1211 µs | 7.16× |
| Median time, host | encaps | 237 µs | 481 µs | 2.03× |
| Median time, host | decaps | 282 µs | 542 µs | 1.92× |
| Code size, Cortex-M4 (clang objects) | all | 6,108 B | 7,828 B | 1.28× |
| Linked flash, QEMU firmware (gcc) | all | 4,904 B | 5,928 B | 1.21× |

The secure build's key generation includes the pairwise consistency test (an encapsulation and a decapsulation), and its stack is the larger of key generation and that decapsulation. Calls to the platform hooks (`pqc_platform_random32`, `pqc_platform_fault`) are counted as 32 B each in the worst case.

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
| recompute | ML-KEM-512 | 984 B | 1,640 B | 1,736 B | 0 B | 416 B |
| recompute | ML-KEM-768 | 984 B | 1,640 B | 1,736 B | 0 B | 416 B |
| recompute | ML-KEM-1024 | 984 B | 1,640 B | 1,744 B | 0 B | 416 B |
| balanced | ML-KEM-512 | 992 B | 1,888 B | 1,984 B | 0 B | 416 B |
| balanced | ML-KEM-768 | 976 B | 2,272 B | 2,368 B | 0 B | 416 B |
| balanced | ML-KEM-1024 | 976 B | 2,656 B | 2,760 B | 0 B | 416 B |
| secure | ML-KEM-512 | 1,832 B | 1,664 B | 1,720 B | 0 B | 416 B |
| secure | ML-KEM-768 | 1,832 B | 1,664 B | 1,720 B | 0 B | 416 B |
| secure | ML-KEM-1024 | 1,832 B | 1,664 B | 1,720 B | 0 B | 416 B |

Deepest path, ML-KEM-768 decaps (recompute): mlkem768_decaps (1464 B) → encrypt_core (104 B) → cbd_stream (40 B) → pqc_keccak_absorb (40 B) → pqc_keccak_f1600 (88 B).

Measured peak stack on the host (Linux x86_64, gcc 13.3.0, `-Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -fstack-usage`): stack painted, call made, deepest byte found, empty call (256 B) subtracted. "negligible" means no deeper than the empty call.

| Mode | Parameter set | keygen | encaps | decaps | check_ek | check_dk |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| recompute | ML-KEM-512 | 871 B | 1,559 B | 1,655 B | negligible | 263 B |
| recompute | ML-KEM-768 | 855 B | 1,543 B | 1,639 B | negligible | 263 B |
| recompute | ML-KEM-1024 | 855 B | 1,543 B | 1,639 B | negligible | 263 B |
| balanced | ML-KEM-512 | 903 B | 1,863 B | 1,959 B | negligible | 263 B |
| balanced | ML-KEM-768 | 919 B | 2,247 B | 2,343 B | negligible | 263 B |
| balanced | ML-KEM-1024 | 919 B | 2,631 B | 2,727 B | negligible | 263 B |
| secure | ML-KEM-512 | 1,815 B | 1,591 B | 1,671 B | negligible | 263 B |
| secure | ML-KEM-768 | 1,799 B | 1,575 B | 1,655 B | negligible | 263 B |
| secure | ML-KEM-1024 | 1,799 B | 1,575 B | 1,655 B | negligible | 263 B |

## RAM footprint

Total RAM for one operation = library stack (Cortex-M4 worst-case stack) + static RAM (none) + the buffers the caller must provide. Encapsulation counts ek in RAM; it can stay in flash, which saves its size.

| Mode | Parameter set | Operation | Library stack | Caller buffers | Total |
| --- | --- | --- | ---: | ---: | ---: |
| recompute | ML-KEM-512 | keygen | 984 B | 2,496 B | 3,480 B |
| recompute | ML-KEM-512 | encaps | 1,640 B | 1,632 B | 3,272 B |
| recompute | ML-KEM-512 | decaps | 1,736 B | 2,432 B | 4,168 B |
| recompute | ML-KEM-768 | keygen | 984 B | 3,648 B | 4,632 B |
| recompute | ML-KEM-768 | encaps | 1,640 B | 2,336 B | 3,976 B |
| recompute | ML-KEM-768 | decaps | 1,736 B | 3,520 B | 5,256 B |
| recompute | ML-KEM-1024 | keygen | 984 B | 4,800 B | 5,784 B |
| recompute | ML-KEM-1024 | encaps | 1,640 B | 3,200 B | 4,840 B |
| recompute | ML-KEM-1024 | decaps | 1,744 B | 4,768 B | 6,512 B |
| balanced | ML-KEM-512 | keygen | 992 B | 2,496 B | 3,488 B |
| balanced | ML-KEM-512 | encaps | 1,888 B | 1,632 B | 3,520 B |
| balanced | ML-KEM-512 | decaps | 1,984 B | 2,432 B | 4,416 B |
| balanced | ML-KEM-768 | keygen | 976 B | 3,648 B | 4,624 B |
| balanced | ML-KEM-768 | encaps | 2,272 B | 2,336 B | 4,608 B |
| balanced | ML-KEM-768 | decaps | 2,368 B | 3,520 B | 5,888 B |
| balanced | ML-KEM-1024 | keygen | 976 B | 4,800 B | 5,776 B |
| balanced | ML-KEM-1024 | encaps | 2,656 B | 3,200 B | 5,856 B |
| balanced | ML-KEM-1024 | decaps | 2,760 B | 4,768 B | 7,528 B |
| secure | ML-KEM-512 | keygen | 1,832 B | 2,496 B | 4,328 B |
| secure | ML-KEM-512 | encaps | 1,664 B | 1,632 B | 3,296 B |
| secure | ML-KEM-512 | decaps | 1,720 B | 2,432 B | 4,152 B |
| secure | ML-KEM-768 | keygen | 1,832 B | 3,648 B | 5,480 B |
| secure | ML-KEM-768 | encaps | 1,664 B | 2,336 B | 4,000 B |
| secure | ML-KEM-768 | decaps | 1,720 B | 3,520 B | 5,240 B |
| secure | ML-KEM-1024 | keygen | 1,832 B | 4,800 B | 6,632 B |
| secure | ML-KEM-1024 | encaps | 1,664 B | 3,200 B | 4,864 B |
| secure | ML-KEM-1024 | decaps | 1,720 B | 4,768 B | 6,488 B |

Caller buffers: keygen = ek + dk + d,z; encaps = ek + ct + m + shared key; decaps = dk + ct + shared key.

## Code size

Cortex-M4, Thumb-2, clang `-Os` (`.text` including constant tables; `.data` and `.bss` are zero). One parameter set needs the shared Keccak and helper objects, the ML-KEM arithmetic object, and its own ML-KEM object.

| Mode | Parameter set | Keccak and helpers (fips202.o, pqc_common.o) | Arithmetic (arith.o) | ML-KEM | Total flash |
| --- | --- | ---: | ---: | ---: | ---: |
| recompute | ML-KEM-512 | 1,300 B | 822 B | 4,404 B | 6,526 B |
| recompute | ML-KEM-768 | 1,300 B | 822 B | 3,986 B | 6,108 B |
| recompute | ML-KEM-1024 | 1,300 B | 822 B | 4,022 B | 6,144 B |
| balanced | ML-KEM-512 | 1,300 B | 822 B | 4,172 B | 6,294 B |
| balanced | ML-KEM-768 | 1,300 B | 822 B | 3,722 B | 5,844 B |
| balanced | ML-KEM-1024 | 1,300 B | 822 B | 3,762 B | 5,884 B |
| secure | ML-KEM-512 | 1,300 B | 822 B | 6,076 B | 8,198 B |
| secure | ML-KEM-768 | 1,300 B | 822 B | 5,706 B | 7,828 B |
| secure | ML-KEM-1024 | 1,300 B | 822 B | 5,736 B | 7,858 B |

All three parameter sets in one image (recompute): 14,534 B.

Largest functions, ML-KEM-768 object (recompute), Cortex-M4:

| Function | Size |
| --- | ---: |
| `mlkem768_decaps` | 918 B |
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
| recompute | ML-KEM-512 | 7,789 B | 0 B |
| recompute | ML-KEM-768 | 7,471 B | 0 B |
| recompute | ML-KEM-1024 | 7,503 B | 0 B |
| balanced | ML-KEM-512 | 7,832 B | 0 B |
| balanced | ML-KEM-768 | 7,537 B | 0 B |
| balanced | ML-KEM-1024 | 7,571 B | 0 B |
| secure | ML-KEM-512 | 10,431 B | 0 B |
| secure | ML-KEM-768 | 10,156 B | 0 B |
| secure | ML-KEM-1024 | 10,174 B | 0 B |

## Performance

Host: Intel(R) Xeon(R) Processor @ 2.30GHz, one thread, 2000 timed calls per operation after 20 warm-up calls. Medians are the headline figure; TSC is the x86 time-stamp counter (constant rate, not core cycles). No Cortex-M timings: the build has no board or emulator to run them on. On a target, read the DWT cycle counter around each call.

| Mode | Parameter set | Operation | Median | Min | Mean | p95 | Ops/s | TSC median |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| recompute | ML-KEM-512 | keygen | 103.6 µs | 99.6 µs | 108.7 µs | 129.5 µs | 9,655 | 238,114 |
| recompute | ML-KEM-512 | encaps | 146.2 µs | 138.6 µs | 150.2 µs | 166.7 µs | 6,838 | 336,214 |
| recompute | ML-KEM-512 | decaps | 177.8 µs | 168.1 µs | 181.3 µs | 197.7 µs | 5,625 | 408,770 |
| recompute | ML-KEM-512 | check_ek | 0.5 µs | 0.5 µs | 0.5 µs | 0.5 µs | 2,032,520 | 1,054 |
| recompute | ML-KEM-512 | check_dk | 18.0 µs | 17.3 µs | 18.4 µs | 18.5 µs | 55,447 | 41,398 |
| recompute | ML-KEM-768 | keygen | 169.1 µs | 159.6 µs | 172.9 µs | 186.0 µs | 5,912 | 388,912 |
| recompute | ML-KEM-768 | encaps | 236.5 µs | 229.4 µs | 240.7 µs | 254.0 µs | 4,227 | 543,928 |
| recompute | ML-KEM-768 | decaps | 281.6 µs | 272.7 µs | 287.2 µs | 300.1 µs | 3,550 | 647,706 |
| recompute | ML-KEM-768 | check_ek | 0.7 µs | 0.7 µs | 0.7 µs | 0.7 µs | 1,410,437 | 1,554 |
| recompute | ML-KEM-768 | check_dk | 27.0 µs | 26.1 µs | 27.6 µs | 27.5 µs | 36,990 | 62,100 |
| recompute | ML-KEM-1024 | keygen | 273.3 µs | 264.4 µs | 278.2 µs | 291.2 µs | 3,659 | 628,472 |
| recompute | ML-KEM-1024 | encaps | 376.2 µs | 353.1 µs | 380.1 µs | 393.9 µs | 2,658 | 865,052 |
| recompute | ML-KEM-1024 | decaps | 442.0 µs | 418.1 µs | 440.2 µs | 457.8 µs | 2,262 | 1,016,334 |
| recompute | ML-KEM-1024 | check_ek | 0.9 µs | 0.9 µs | 1.0 µs | 0.9 µs | 1,079,913 | 2,052 |
| recompute | ML-KEM-1024 | check_dk | 36.0 µs | 35.5 µs | 37.7 µs | 47.0 µs | 27,774 | 82,728 |
| balanced | ML-KEM-512 | keygen | 115.6 µs | 106.1 µs | 120.4 µs | 151.0 µs | 8,651 | 265,734 |
| balanced | ML-KEM-512 | encaps | 124.8 µs | 118.8 µs | 127.7 µs | 141.7 µs | 8,015 | 286,846 |
| balanced | ML-KEM-512 | decaps | 159.2 µs | 150.5 µs | 163.2 µs | 178.2 µs | 6,281 | 366,090 |
| balanced | ML-KEM-512 | check_ek | 0.5 µs | 0.5 µs | 0.5 µs | 0.5 µs | 2,032,520 | 1,054 |
| balanced | ML-KEM-512 | check_dk | 19.7 µs | 18.4 µs | 20.2 µs | 22.3 µs | 50,717 | 45,270 |
| balanced | ML-KEM-768 | keygen | 192.0 µs | 175.4 µs | 194.5 µs | 209.2 µs | 5,208 | 441,494 |
| balanced | ML-KEM-768 | encaps | 215.8 µs | 199.0 µs | 223.1 µs | 262.8 µs | 4,633 | 496,270 |
| balanced | ML-KEM-768 | decaps | 265.3 µs | 247.9 µs | 267.6 µs | 280.4 µs | 3,768 | 610,174 |
| balanced | ML-KEM-768 | check_ek | 0.7 µs | 0.7 µs | 0.7 µs | 0.7 µs | 1,412,429 | 1,552 |
| balanced | ML-KEM-768 | check_dk | 30.9 µs | 27.7 µs | 30.9 µs | 31.5 µs | 32,327 | 71,062 |
| balanced | ML-KEM-1024 | keygen | 298.6 µs | 285.1 µs | 302.7 µs | 316.2 µs | 3,349 | 686,672 |
| balanced | ML-KEM-1024 | encaps | 326.9 µs | 307.1 µs | 329.7 µs | 343.9 µs | 3,059 | 751,674 |
| balanced | ML-KEM-1024 | decaps | 392.3 µs | 367.8 µs | 399.0 µs | 438.1 µs | 2,549 | 902,022 |
| balanced | ML-KEM-1024 | check_ek | 0.9 µs | 0.9 µs | 1.0 µs | 0.9 µs | 1,079,913 | 2,052 |
| balanced | ML-KEM-1024 | check_dk | 39.4 µs | 35.8 µs | 40.3 µs | 49.9 µs | 25,373 | 90,566 |
| secure | ML-KEM-512 | keygen | 716.0 µs | 682.5 µs | 722.7 µs | 745.5 µs | 1,396 | 1,646,504 |
| secure | ML-KEM-512 | encaps | 274.3 µs | 264.6 µs | 278.9 µs | 292.2 µs | 3,646 | 630,726 |
| secure | ML-KEM-512 | decaps | 316.3 µs | 305.7 µs | 323.4 µs | 336.2 µs | 3,161 | 727,396 |
| secure | ML-KEM-512 | check_ek | 0.5 µs | 0.5 µs | 0.5 µs | 0.5 µs | 2,032,520 | 1,054 |
| secure | ML-KEM-512 | check_dk | 17.9 µs | 17.5 µs | 18.4 µs | 18.1 µs | 55,944 | 41,030 |
| secure | ML-KEM-768 | keygen | 1211.2 µs | 1163.9 µs | 1239.2 µs | 1363.8 µs | 825 | 2,785,528 |
| secure | ML-KEM-768 | encaps | 480.8 µs | 443.6 µs | 485.9 µs | 517.4 µs | 2,079 | 1,105,634 |
| secure | ML-KEM-768 | decaps | 541.6 µs | 499.9 µs | 542.9 µs | 567.6 µs | 1,846 | 1,245,612 |
| secure | ML-KEM-768 | check_ek | 0.7 µs | 0.7 µs | 0.7 µs | 0.7 µs | 1,410,437 | 1,554 |
| secure | ML-KEM-768 | check_dk | 26.7 µs | 25.6 µs | 27.3 µs | 27.7 µs | 37,433 | 61,360 |
| secure | ML-KEM-1024 | keygen | 1924.5 µs | 1854.3 µs | 1936.3 µs | 1973.0 µs | 519 | 4,426,014 |
| secure | ML-KEM-1024 | encaps | 769.6 µs | 747.1 µs | 784.6 µs | 808.2 µs | 1,299 | 1,769,810 |
| secure | ML-KEM-1024 | decaps | 846.5 µs | 822.9 µs | 858.2 µs | 898.3 µs | 1,181 | 1,946,760 |
| secure | ML-KEM-1024 | check_ek | 0.9 µs | 0.9 µs | 1.0 µs | 0.9 µs | 1,078,748 | 2,054 |
| secure | ML-KEM-1024 | check_dk | 35.6 µs | 34.8 µs | 41.9 µs | 55.1 µs | 28,116 | 81,716 |

Speed of balanced mode relative to recompute (median time ratio):

| Parameter set | keygen | encaps | decaps |
| --- | ---: | ---: | ---: |
| ML-KEM-512 | 0.90× | 1.17× | 1.12× |
| ML-KEM-768 | 0.88× | 1.10× | 1.06× |
| ML-KEM-1024 | 0.92× | 1.15× | 1.13× |

## Cortex-M4 under QEMU (measured)

The test firmware (`target/`) runs every database vector on QEMU's `mps2-an386` machine (Cortex-M4), built with arm-none-eabi-gcc `-Os`. Stack is measured on the target by painting; instructions come from SysTick under `-icount`. Results from 2026-12-13 09:31 UTC.

| Mode | Vectors passed |
| --- | ---: |
| recompute | 10830 of 10830 |
| balanced | 10830 of 10830 |
| secure | 10830 of 10830 |

Measured stack on the target against the static worst case of the clang build, and instructions per call (median). Instruction counts are not cycles: on a real Cortex-M4 loads, multiplies, taken branches and flash wait states add cycles.

| Mode | Parameter set | Operation | Stack, measured (gcc) | Worst case (clang) | Instructions |
| --- | --- | --- | ---: | ---: | ---: |
| recompute | ML-KEM-512 | keygen | 984 B | 984 B | 1,740,365 |
| recompute | ML-KEM-512 | encaps | 1,616 B | 1,640 B | 2,337,206 |
| recompute | ML-KEM-512 | decaps | 1,720 B | 1,736 B | 2,794,840 |
| recompute | ML-KEM-768 | keygen | 976 B | 984 B | 2,814,998 |
| recompute | ML-KEM-768 | encaps | 1,608 B | 1,640 B | 3,714,508 |
| recompute | ML-KEM-768 | decaps | 1,712 B | 1,736 B | 4,377,622 |
| recompute | ML-KEM-1024 | keygen | 976 B | 984 B | 4,500,709 |
| recompute | ML-KEM-1024 | encaps | 1,608 B | 1,640 B | 5,975,482 |
| recompute | ML-KEM-1024 | decaps | 1,712 B | 1,744 B | 6,851,794 |
| balanced | ML-KEM-512 | keygen | 984 B | 992 B | 1,733,560 |
| balanced | ML-KEM-512 | encaps | 1,896 B | 1,888 B | 1,800,440 |
| balanced | ML-KEM-512 | decaps | 2,000 B | 1,984 B | 2,258,080 |
| balanced | ML-KEM-768 | keygen | 992 B | 976 B | 2,799,720 |
| balanced | ML-KEM-768 | encaps | 2,280 B | 2,272 B | 3,014,080 |
| balanced | ML-KEM-768 | decaps | 2,384 B | 2,368 B | 3,677,240 |
| balanced | ML-KEM-1024 | keygen | 992 B | 976 B | 4,473,560 |
| balanced | ML-KEM-1024 | encaps | 2,664 B | 2,656 B | 4,724,460 |
| balanced | ML-KEM-1024 | decaps | 2,768 B | 2,760 B | 5,600,840 |
| secure | ML-KEM-512 | keygen | 1,808 B | 1,832 B | 11,584,401 |
| secure | ML-KEM-512 | encaps | 1,648 B | 1,664 B | 4,548,785 |
| secure | ML-KEM-512 | decaps | 1,704 B | 1,720 B | 5,219,958 |
| secure | ML-KEM-768 | keygen | 1,808 B | 1,832 B | 18,633,256 |
| secure | ML-KEM-768 | encaps | 1,648 B | 1,664 B | 7,372,542 |
| secure | ML-KEM-768 | decaps | 1,704 B | 1,720 B | 8,325,847 |
| secure | ML-KEM-1024 | keygen | 1,808 B | 1,832 B | 29,990,920 |
| secure | ML-KEM-1024 | encaps | 1,648 B | 1,664 B | 12,035,876 |
| secure | ML-KEM-1024 | decaps | 1,704 B | 1,720 B | 13,282,791 |

Linked flash of the library in the firmware (gcc, `--gc-sections`; Keccak and arithmetic plus one parameter set). `memcpy`, `memset` and `memcmp` from newlib-nano add 788 B for the whole firmware.

| Mode | ML-KEM-512 | ML-KEM-768 | ML-KEM-1024 |
| --- | ---: | ---: | ---: |
| recompute | 5,094 B | 4,904 B | 4,916 B |
| balanced | 5,024 B | 4,858 B | 4,868 B |
| secure | 6,088 B | 5,928 B | 5,926 B |

## ML-DSA

### Scorecard: ML-DSA-65, default (recompute) mode

| KPI | keygen | sign | verify |
| --- | ---: | ---: | ---: |
| Worst-case stack, Cortex-M4 | 2,864 B | 4,256 B | 2,952 B |
| Peak stack, host (measured) | 2,695 B | 4,199 B | 2,903 B |
| Static RAM (.data + .bss) | 0 B | 0 B | 0 B |
| Peak stack, Cortex-M4 under QEMU (measured) | 2,808 B | 4,160 B | 2,896 B |
| Mean time, host | 751 µs | 9545 µs | 764 µs |
| Instructions, Cortex-M4 under QEMU (median) | 12,443,115 | 142,714,568 | 13,671,232 |

Code size (flash), Cortex-M4, ML-DSA-65 alone: **8,476 B** (clang objects).
ML-KEM-768 and ML-DSA-65 together, sharing Keccak: **13,284 B**. All six parameter sets in one image: **32,474 B**.

### Stack

Worst-case stack on a Cortex-M4, same method as for ML-KEM (call graph of the object code plus `-fstack-usage` frames; an upper bound). `sign` and `verify` are the pure interface with a context, so the figure includes computing μ.

| Mode | Parameter set | keygen | sign | verify |
| --- | --- | ---: | ---: | ---: |
| recompute | ML-DSA-44 | 2,864 B | 4,192 B | 2,936 B |
| recompute | ML-DSA-65 | 2,864 B | 4,256 B | 2,952 B |
| recompute | ML-DSA-87 | 2,864 B | 4,320 B | 2,968 B |
| balanced | ML-DSA-44 | 6,968 B | 7,256 B | 7,032 B |
| balanced | ML-DSA-65 | 7,992 B | 9,368 B | 8,072 B |
| balanced | ML-DSA-87 | 10,040 B | 11,488 B | 10,136 B |
| secure | ML-DSA-44 | 2,880 B | 4,200 B | 3,280 B |
| secure | ML-DSA-65 | 2,880 B | 4,264 B | 3,304 B |
| secure | ML-DSA-87 | 2,880 B | 4,328 B | 3,320 B |

Deepest path, ML-DSA-65 sign (recompute): mldsa65_sign (56 B) → sign_any (112 B) → mldsa65_sign_mu (32 B) → sign_core (3648 B) → expand_mask (256 B) → shake256_seed (24 B) → pqc_keccak_absorb (40 B) → pqc_keccak_f1600 (88 B).

Measured peak stack on the host:

| Mode | Parameter set | keygen | sign | verify |
| --- | --- | ---: | ---: | ---: |
| recompute | ML-DSA-44 | 2,695 B | 4,135 B | 2,887 B |
| recompute | ML-DSA-65 | 2,695 B | 4,199 B | 2,903 B |
| recompute | ML-DSA-87 | 2,695 B | 4,263 B | 2,919 B |
| balanced | ML-DSA-44 | 6,791 B | 7,191 B | 6,967 B |
| balanced | ML-DSA-65 | 7,815 B | 9,303 B | 8,007 B |
| balanced | ML-DSA-87 | 9,863 B | 11,415 B | 10,071 B |
| secure | ML-DSA-44 | 2,727 B | 4,215 B | 3,159 B |
| secure | ML-DSA-65 | 2,727 B | 4,279 B | 3,175 B |
| secure | ML-DSA-87 | 2,727 B | 4,343 B | 3,191 B |

### RAM footprint

Library stack plus the buffers the caller provides. The message is streamed into μ (`mldsa_mu_*`), so it does not count. The secret key may stay in flash when signing (it is only read), and the public key when verifying; the totals below count both keys in RAM.

| Mode | Parameter set | Operation | Library stack | Caller buffers | Total |
| --- | --- | --- | ---: | ---: | ---: |
| recompute | ML-DSA-44 | keygen | 2,864 B | 3,904 B | 6,768 B |
| recompute | ML-DSA-44 | sign | 4,192 B | 5,012 B | 9,204 B |
| recompute | ML-DSA-44 | verify | 2,936 B | 3,732 B | 6,668 B |
| recompute | ML-DSA-65 | keygen | 2,864 B | 6,016 B | 8,880 B |
| recompute | ML-DSA-65 | sign | 4,256 B | 7,373 B | 11,629 B |
| recompute | ML-DSA-65 | verify | 2,952 B | 5,261 B | 8,213 B |
| recompute | ML-DSA-87 | keygen | 2,864 B | 7,520 B | 10,384 B |
| recompute | ML-DSA-87 | sign | 4,320 B | 9,555 B | 13,875 B |
| recompute | ML-DSA-87 | verify | 2,968 B | 7,219 B | 10,187 B |
| balanced | ML-DSA-44 | keygen | 6,968 B | 3,904 B | 10,872 B |
| balanced | ML-DSA-44 | sign | 7,256 B | 5,012 B | 12,268 B |
| balanced | ML-DSA-44 | verify | 7,032 B | 3,732 B | 10,764 B |
| balanced | ML-DSA-65 | keygen | 7,992 B | 6,016 B | 14,008 B |
| balanced | ML-DSA-65 | sign | 9,368 B | 7,373 B | 16,741 B |
| balanced | ML-DSA-65 | verify | 8,072 B | 5,261 B | 13,333 B |
| balanced | ML-DSA-87 | keygen | 10,040 B | 7,520 B | 17,560 B |
| balanced | ML-DSA-87 | sign | 11,488 B | 9,555 B | 21,043 B |
| balanced | ML-DSA-87 | verify | 10,136 B | 7,219 B | 17,355 B |
| secure | ML-DSA-44 | keygen | 2,880 B | 3,904 B | 6,784 B |
| secure | ML-DSA-44 | sign | 4,200 B | 5,012 B | 9,212 B |
| secure | ML-DSA-44 | verify | 3,280 B | 3,732 B | 7,012 B |
| secure | ML-DSA-65 | keygen | 2,880 B | 6,016 B | 8,896 B |
| secure | ML-DSA-65 | sign | 4,264 B | 7,373 B | 11,637 B |
| secure | ML-DSA-65 | verify | 3,304 B | 5,261 B | 8,565 B |
| secure | ML-DSA-87 | keygen | 2,880 B | 7,520 B | 10,400 B |
| secure | ML-DSA-87 | sign | 4,328 B | 9,555 B | 13,883 B |
| secure | ML-DSA-87 | verify | 3,320 B | 7,219 B | 10,539 B |

Caller buffers: keygen = pk + sk + ξ; sign = sk + signature + rnd; verify = pk + signature.

### Code size

Cortex-M4, Thumb-2, clang `-Os`. One parameter set needs Keccak and the helpers (shared with ML-KEM), `mldsa_shared.o` (NTT, μ) and its own object.

| Mode | Parameter set | Keccak and helpers | NTT and μ (mldsa_shared.o) | ML-DSA | Total flash |
| --- | --- | ---: | ---: | ---: | ---: |
| recompute | ML-DSA-44 | 1,300 B | 1,870 B | 5,402 B | 8,572 B |
| recompute | ML-DSA-65 | 1,300 B | 1,870 B | 5,306 B | 8,476 B |
| recompute | ML-DSA-87 | 1,300 B | 1,870 B | 5,362 B | 8,532 B |
| balanced | ML-DSA-44 | 1,300 B | 1,870 B | 5,510 B | 8,680 B |
| balanced | ML-DSA-65 | 1,300 B | 1,870 B | 5,450 B | 8,620 B |
| balanced | ML-DSA-87 | 1,300 B | 1,870 B | 5,470 B | 8,640 B |
| secure | ML-DSA-44 | 1,300 B | 1,870 B | 6,532 B | 9,702 B |
| secure | ML-DSA-65 | 1,300 B | 1,870 B | 6,442 B | 9,612 B |
| secure | ML-DSA-87 | 1,300 B | 1,870 B | 6,524 B | 9,694 B |

Largest functions, ML-DSA-65 object (recompute), Cortex-M4:

| Function | Size |
| --- | ---: |
| `sign_core` | 1,346 B |
| `keygen_core` | 830 B |
| `verify_core` | 804 B |
| `sample_in_ball` | 372 B |
| `mat_acc` | 364 B |
| `expand_mask` | 204 B |
| `mldsa65_check_sk` | 130 B |
| `sign_any` | 126 B |
| `verify_any` | 106 B |
| `make_mu` | 100 B |

### Performance

Host: Intel(R) Xeon(R) Processor @ 2.30GHz, one thread, 200 timed calls per operation after 5 warm-up calls. Each signing call signs a different message, so its time includes a varying number of rejected attempts: the **mean** is the expected signing time, min and p95 show the spread. Key generation and verification do not vary much.

| Mode | Parameter set | Operation | Mean | Median | Min | p95 | Max |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: |
| recompute | ML-DSA-44 | keygen | 416 µs | 403 µs | 375 µs | 518 µs | 650 µs |
| recompute | ML-DSA-44 | sign | 4302 µs | 3188 µs | 1240 µs | 10443 µs | 22698 µs |
| recompute | ML-DSA-44 | verify | 437 µs | 437 µs | 420 µs | 461 µs | 505 µs |
| recompute | ML-DSA-65 | keygen | 751 µs | 727 µs | 699 µs | 924 µs | 1080 µs |
| recompute | ML-DSA-65 | sign | 9545 µs | 6868 µs | 2164 µs | 25997 µs | 42814 µs |
| recompute | ML-DSA-65 | verify | 764 µs | 757 µs | 736 µs | 784 µs | 1466 µs |
| recompute | ML-DSA-87 | keygen | 1220 µs | 1218 µs | 1171 µs | 1250 µs | 1511 µs |
| recompute | ML-DSA-87 | sign | 12069 µs | 8261 µs | 3961 µs | 34405 µs | 61642 µs |
| recompute | ML-DSA-87 | verify | 1336 µs | 1332 µs | 1281 µs | 1376 µs | 1587 µs |
| balanced | ML-DSA-44 | keygen | 380 µs | 379 µs | 351 µs | 407 µs | 430 µs |
| balanced | ML-DSA-44 | sign | 2085 µs | 1496 µs | 493 µs | 5331 µs | 10670 µs |
| balanced | ML-DSA-44 | verify | 414 µs | 411 µs | 393 µs | 431 µs | 737 µs |
| balanced | ML-DSA-65 | keygen | 708 µs | 696 µs | 648 µs | 836 µs | 905 µs |
| balanced | ML-DSA-65 | sign | 4097 µs | 3118 µs | 772 µs | 11675 µs | 19254 µs |
| balanced | ML-DSA-65 | verify | 714 µs | 714 µs | 673 µs | 745 µs | 780 µs |
| balanced | ML-DSA-87 | keygen | 1150 µs | 1150 µs | 1093 µs | 1190 µs | 1237 µs |
| balanced | ML-DSA-87 | sign | 4717 µs | 2802 µs | 1313 µs | 13415 µs | 27639 µs |
| balanced | ML-DSA-87 | verify | 1252 µs | 1250 µs | 1198 µs | 1277 µs | 1379 µs |
| secure | ML-DSA-44 | keygen | 760 µs | 748 µs | 703 µs | 824 µs | 1351 µs |
| secure | ML-DSA-44 | sign | 5036 µs | 3933 µs | 1962 µs | 11222 µs | 21736 µs |
| secure | ML-DSA-44 | verify | 434 µs | 433 µs | 411 µs | 470 µs | 491 µs |
| secure | ML-DSA-65 | keygen | 1415 µs | 1365 µs | 1306 µs | 1613 µs | 2920 µs |
| secure | ML-DSA-65 | sign | 11597 µs | 9327 µs | 3533 µs | 28571 µs | 47770 µs |
| secure | ML-DSA-65 | verify | 797 µs | 778 µs | 730 µs | 939 µs | 1885 µs |
| secure | ML-DSA-87 | keygen | 2513 µs | 2412 µs | 2266 µs | 3273 µs | 8005 µs |
| secure | ML-DSA-87 | sign | 14920 µs | 11252 µs | 6217 µs | 37200 µs | 64748 µs |
| secure | ML-DSA-87 | verify | 1354 µs | 1343 µs | 1272 µs | 1452 µs | 1491 µs |

Speed of balanced mode relative to recompute (mean time ratio):

| Parameter set | keygen | sign | verify |
| --- | ---: | ---: | ---: |
| ML-DSA-44 | 1.10× | 2.06× | 1.06× |
| ML-DSA-65 | 1.06× | 2.33× | 1.07× |
| ML-DSA-87 | 1.06× | 2.56× | 1.07× |

### Cortex-M4 under QEMU (measured)

Same firmware as for ML-KEM (both algorithms in one image), every ML-DSA vector. Signing instructions vary with the number of rejected attempts: the median is over the database's signing calls, and min and max show the spread.

| Mode | Vectors passed |
| --- | ---: |
| recompute | 4273 of 4273 |
| balanced | 4273 of 4273 |
| secure | 4273 of 4273 |

| Mode | Parameter set | Operation | Stack, measured (gcc) | Worst case (clang) | Instructions (median) | Min | Max |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: |
| recompute | ML-DSA-44 | keygen | 2,808 B | 2,864 B | 6,911,148 | 6,751,364 | 7,124,167 |
| recompute | ML-DSA-44 | sign | 4,096 B | 4,192 B | 58,686,091 | 22,615,658 | 593,807,019 |
| recompute | ML-DSA-44 | verify | 2,880 B | 2,936 B | 7,818,938 | 7,135,126 | 11,277,432 |
| recompute | ML-DSA-65 | keygen | 2,808 B | 2,864 B | 12,443,115 | 12,440,115 | 12,498,990 |
| recompute | ML-DSA-65 | sign | 4,160 B | 4,256 B | 142,714,568 | 263,253 | 658,177,662 |
| recompute | ML-DSA-65 | verify | 2,896 B | 2,952 B | 13,671,232 | 12,704,769 | 17,128,927 |
| recompute | ML-DSA-87 | keygen | 2,808 B | 2,864 B | 21,485,731 | 21,219,078 | 21,857,454 |
| recompute | ML-DSA-87 | sign | 4,224 B | 4,320 B | 185,255,414 | 25,869,493 | 667,878,852 |
| recompute | ML-DSA-87 | verify | 2,912 B | 2,968 B | 23,837,336 | 22,586,821 | 27,297,030 |
| balanced | ML-DSA-44 | keygen | 6,904 B | 6,968 B | 6,549,960 | 6,390,160 | 6,762,960 |
| balanced | ML-DSA-44 | sign | 7,184 B | 7,256 B | 27,094,740 | 9,088,560 | 661,021,800 |
| balanced | ML-DSA-44 | verify | 6,968 B | 7,032 B | 7,346,000 | 6,662,160 | 10,804,840 |
| balanced | ML-DSA-65 | keygen | 7,928 B | 7,992 B | 11,704,680 | 11,701,640 | 11,760,520 |
| balanced | ML-DSA-65 | sign | 9,288 B | 9,368 B | 63,746,660 | 14,350,680 | 603,673,240 |
| balanced | ML-DSA-65 | verify | 8,008 B | 8,072 B | 12,685,760 | 11,719,200 | 16,143,800 |
| balanced | ML-DSA-87 | keygen | 9,976 B | 10,040 B | 19,969,600 | 19,702,920 | 20,341,320 |
| balanced | ML-DSA-87 | sign | 11,400 B | 11,488 B | 71,616,520 | 24,000,440 | 670,690,280 |
| balanced | ML-DSA-87 | verify | 10,072 B | 10,136 B | 21,903,440 | 20,652,800 | 25,363,440 |
| secure | ML-DSA-44 | keygen | 2,824 B | 2,880 B | 12,914,348 | 12,754,124 | 13,127,287 |
| secure | ML-DSA-44 | sign | 4,128 B | 4,200 B | 71,792,500 | 35,714,028 | 607,054,694 |
| secure | ML-DSA-44 | verify | 3,184 B | 3,280 B | 7,829,417 | 7,145,645 | 11,287,911 |
| secure | ML-DSA-65 | keygen | 2,824 B | 2,880 B | 23,354,064 | 23,350,864 | 23,410,018 |
| secure | ML-DSA-65 | sign | 4,192 B | 4,264 B | 166,125,167 | 2,553,624 | 661,016,018 |
| secure | ML-DSA-65 | verify | 3,200 B | 3,304 B | 13,689,911 | 12,723,447 | 17,147,605 |
| secure | ML-DSA-87 | keygen | 2,824 B | 2,880 B | 41,286,511 | 41,018,578 | 41,657,714 |
| secure | ML-DSA-87 | sign | 4,256 B | 4,328 B | 227,262,033 | 988,901 | 669,842,415 |
| secure | ML-DSA-87 | verify | 3,216 B | 3,320 B | 23,870,412 | 22,619,898 | 27,330,106 |

Linked flash in the firmware (gcc, `--gc-sections`), ML-DSA parts:

| Part | Flash |
| --- | ---: |
| `fwlib_common` | 1,956 B |
| `fwlib_mldsa_common` | 1,664 B |
| `fwlib_rec_mldsa44` | 3,906 B |
| `fwlib_rec_mldsa65` | 3,844 B |
| `fwlib_rec_mldsa87` | 3,894 B |

### Cost of the secure build (ML-DSA-65)

`MLDSA_SECURE=1` adds verify-after-sign (every signature is verified, with t1 recomputed from the secret key, before it is released), hardened verification, a key-pair consistency check after key generation, control-flow counters, shuffling and random delays (`src/mldsa/mldsa_secure.h`).

| KPI | Operation | Baseline | Secure | Ratio |
| --- | --- | ---: | ---: | ---: |
| Worst-case stack, Cortex-M4 | keygen | 2,864 B | 2,880 B | 1.01× |
| Worst-case stack, Cortex-M4 | sign | 4,256 B | 4,264 B | 1.00× |
| Worst-case stack, Cortex-M4 | verify | 2,952 B | 3,304 B | 1.12× |
| Instructions, Cortex-M4 under QEMU | keygen | 12,443,115 | 23,354,064 | 1.88× |
| Instructions, Cortex-M4 under QEMU | sign | 142,714,568 | 166,125,167 | 1.16× |
| Instructions, Cortex-M4 under QEMU | verify | 13,671,232 | 13,689,911 | 1.00× |
| Mean time, host | keygen | 751 µs | 1415 µs | 1.88× |
| Mean time, host | sign | 9545 µs | 11597 µs | 1.21× |
| Mean time, host | verify | 764 µs | 797 µs | 1.04× |
| Code size, Cortex-M4 (clang objects) | all | 8,476 B | 9,612 B | 1.13× |

## Method

- **Builds:** host objects use gcc 13.3.0 with `-Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -fstack-usage` (CMake, Linux x86_64); the Cortex-M4 objects use clang `--target=thumbv7em-none-eabi -mcpu=cortex-m4 -Os` with a stub `string.h`. They are compiled, not linked or run.
- **Code size** is code plus read-only data (constant tables and unwind tables), read from the section headers with `llvm-objdump -h`.
- **Host stack figures** come from running the code. **Cortex-M4 figures** come from static analysis of the object code and are upper bounds.
- **Timing** varies with machine load. Compare runs on the same machine, and use the medians.
- **Cortex-M4 under QEMU:** measured, but QEMU counts instructions, not cycles. Real cycle counts need a board (DWT cycle counter); the same firmware protocol works over a board's UART with `tools/qemu_runner.py --serial`.
- **Machine-readable copy:** `report/kpi.json` has every figure, for tracking across commits.
