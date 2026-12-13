# Low-memory ML-KEM: KPI report

All 6 budgets met. Generated 2026-12-13 00:16 UTC by the `kpi` build target.

## Scorecard: ML-KEM-768, default (recompute) mode

| KPI | keygen | encaps | decaps |
| --- | ---: | ---: | ---: |
| Worst-case stack, Cortex-M4 | 984 B | 1,640 B | 1,736 B |
| Peak stack, Cortex-M4 under QEMU (measured) | 952 B | 1,584 B | 1,688 B |
| Peak stack, host (measured) | 855 B | 1,543 B | 1,639 B |
| Static RAM (.data + .bss) | 0 B | 0 B | 0 B |
| Median time, host | 202 µs | 280 µs | 265 µs |
| Instructions, Cortex-M4 under QEMU | 2,815,561 | 3,715,251 | 4,378,477 |

Code size (flash), Cortex-M4, ML-KEM-768 alone: **6,108 B** (clang objects), **4,904 B** linked with gcc in the QEMU firmware.

On the emulated Cortex-M4: 10830 of 10830 database vectors passed.

## Cost of the secure build (ML-KEM-768)

The secure build (`MLKEM_SECURE=1`, recompute mode) adds the countermeasures of `src/secure.h`: redundant decryption, re-encryption and encapsulation, hardened comparison and selection, loop and control-flow checks, a pairwise consistency test after key generation, shuffling and random delays (see `docs/countermeasures-catalog.pdf`). Baseline = default recompute build.

| KPI | Operation | Baseline | Secure | Ratio |
| --- | --- | ---: | ---: | ---: |
| Worst-case stack, Cortex-M4 | keygen | 984 B | 1,832 B | 1.86× |
| Worst-case stack, Cortex-M4 | encaps | 1,640 B | 1,664 B | 1.01× |
| Worst-case stack, Cortex-M4 | decaps | 1,736 B | 1,720 B | 0.99× |
| Instructions, Cortex-M4 under QEMU | keygen | 2,815,561 | 18,633,256 | 6.62× |
| Instructions, Cortex-M4 under QEMU | encaps | 3,715,251 | 7,372,542 | 1.98× |
| Instructions, Cortex-M4 under QEMU | decaps | 4,378,477 | 8,325,847 | 1.90× |
| Median time, host | keygen | 202 µs | 1422 µs | 7.04× |
| Median time, host | encaps | 280 µs | 563 µs | 2.01× |
| Median time, host | decaps | 265 µs | 642 µs | 2.42× |
| Code size, Cortex-M4 (clang objects) | all | 6,108 B | 7,828 B | 1.28× |
| Linked flash, QEMU firmware (gcc) | all | 4,904 B | 5,928 B | 1.21× |

The secure build's key generation includes the pairwise consistency test (an encapsulation and a decapsulation), and its stack is the larger of key generation and that decapsulation. Calls to the platform hooks (`mlkem_platform_random32`, `mlkem_platform_fault`) are counted as 32 B each in the worst case.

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

Deepest path, ML-KEM-768 decaps (recompute): mlkem768_decaps (1464 B) → encrypt_core (104 B) → cbd_stream (40 B) → mlkem_keccak_absorb (40 B) → mlkem_keccak_f1600 (88 B).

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

Cortex-M4, Thumb-2, clang `-Os` (`.text` including constant tables; `.data` and `.bss` are zero). One parameter set needs the shared Keccak and arithmetic objects plus its own ML-KEM object.

| Mode | Parameter set | Keccak (fips202.o) | Arithmetic (arith.o) | ML-KEM | Total flash |
| --- | --- | ---: | ---: | ---: | ---: |
| recompute | ML-KEM-512 | 1,278 B | 844 B | 4,404 B | 6,526 B |
| recompute | ML-KEM-768 | 1,278 B | 844 B | 3,986 B | 6,108 B |
| recompute | ML-KEM-1024 | 1,278 B | 844 B | 4,022 B | 6,144 B |
| balanced | ML-KEM-512 | 1,278 B | 844 B | 4,172 B | 6,294 B |
| balanced | ML-KEM-768 | 1,278 B | 844 B | 3,722 B | 5,844 B |
| balanced | ML-KEM-1024 | 1,278 B | 844 B | 3,762 B | 5,884 B |
| secure | ML-KEM-512 | 1,278 B | 844 B | 6,076 B | 8,198 B |
| secure | ML-KEM-768 | 1,278 B | 844 B | 5,706 B | 7,828 B |
| secure | ML-KEM-1024 | 1,278 B | 844 B | 5,736 B | 7,858 B |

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
| recompute | ML-KEM-512 | 7,765 B | 0 B |
| recompute | ML-KEM-768 | 7,447 B | 0 B |
| recompute | ML-KEM-1024 | 7,479 B | 0 B |
| balanced | ML-KEM-512 | 7,808 B | 0 B |
| balanced | ML-KEM-768 | 7,513 B | 0 B |
| balanced | ML-KEM-1024 | 7,547 B | 0 B |
| secure | ML-KEM-512 | 10,407 B | 0 B |
| secure | ML-KEM-768 | 10,132 B | 0 B |
| secure | ML-KEM-1024 | 10,150 B | 0 B |

## Performance

Host: Intel(R) Xeon(R) Processor @ 2.10GHz, one thread, 2000 timed calls per operation after 20 warm-up calls. Medians are the headline figure; TSC is the x86 time-stamp counter (constant rate, not core cycles). No Cortex-M timings: the build has no board or emulator to run them on. On a target, read the DWT cycle counter around each call.

| Mode | Parameter set | Operation | Median | Min | Mean | p95 | Ops/s | TSC median |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| recompute | ML-KEM-512 | keygen | 97.0 µs | 94.5 µs | 116.2 µs | 160.0 µs | 10,313 | 203,542 |
| recompute | ML-KEM-512 | encaps | 136.1 µs | 134.9 µs | 143.2 µs | 152.8 µs | 7,345 | 285,796 |
| recompute | ML-KEM-512 | decaps | 211.2 µs | 198.2 µs | 217.7 µs | 243.9 µs | 4,734 | 443,476 |
| recompute | ML-KEM-512 | check_ek | 0.6 µs | 0.6 µs | 0.6 µs | 0.6 µs | 1,721,170 | 1,136 |
| recompute | ML-KEM-512 | check_dk | 21.3 µs | 20.9 µs | 21.9 µs | 21.8 µs | 46,858 | 44,728 |
| recompute | ML-KEM-768 | keygen | 201.8 µs | 194.5 µs | 207.1 µs | 222.8 µs | 4,954 | 423,780 |
| recompute | ML-KEM-768 | encaps | 280.3 µs | 219.2 µs | 280.8 µs | 306.3 µs | 3,567 | 588,516 |
| recompute | ML-KEM-768 | decaps | 265.5 µs | 259.6 µs | 276.0 µs | 343.7 µs | 3,767 | 557,370 |
| recompute | ML-KEM-768 | check_ek | 0.8 µs | 0.8 µs | 0.9 µs | 0.8 µs | 1,194,743 | 1,676 |
| recompute | ML-KEM-768 | check_dk | 31.9 µs | 31.3 µs | 32.8 µs | 37.8 µs | 31,334 | 66,930 |
| recompute | ML-KEM-1024 | keygen | 261.3 µs | 251.2 µs | 275.8 µs | 337.5 µs | 3,827 | 548,550 |
| recompute | ML-KEM-1024 | encaps | 357.1 µs | 345.0 µs | 387.0 µs | 460.7 µs | 2,800 | 749,730 |
| recompute | ML-KEM-1024 | decaps | 522.1 µs | 508.8 µs | 525.5 µs | 545.9 µs | 1,915 | 1,096,200 |
| recompute | ML-KEM-1024 | check_ek | 1.1 µs | 1.1 µs | 1.1 µs | 1.1 µs | 914,076 | 2,214 |
| recompute | ML-KEM-1024 | check_dk | 42.4 µs | 41.8 µs | 43.7 µs | 55.2 µs | 23,562 | 89,032 |
| balanced | ML-KEM-512 | keygen | 139.1 µs | 127.3 µs | 143.5 µs | 165.8 µs | 7,191 | 291,916 |
| balanced | ML-KEM-512 | encaps | 150.2 µs | 141.5 µs | 153.0 µs | 165.2 µs | 6,657 | 315,350 |
| balanced | ML-KEM-512 | decaps | 190.1 µs | 179.3 µs | 192.6 µs | 204.1 µs | 5,259 | 399,174 |
| balanced | ML-KEM-512 | check_ek | 0.6 µs | 0.6 µs | 0.6 µs | 0.6 µs | 1,721,170 | 1,136 |
| balanced | ML-KEM-512 | check_dk | 23.7 µs | 21.2 µs | 23.9 µs | 27.2 µs | 42,169 | 49,716 |
| balanced | ML-KEM-768 | keygen | 228.6 µs | 210.3 µs | 229.5 µs | 242.0 µs | 4,375 | 479,850 |
| balanced | ML-KEM-768 | encaps | 258.3 µs | 239.6 µs | 267.6 µs | 282.8 µs | 3,871 | 542,282 |
| balanced | ML-KEM-768 | decaps | 314.3 µs | 293.2 µs | 316.6 µs | 332.5 µs | 3,181 | 659,958 |
| balanced | ML-KEM-768 | check_ek | 0.8 µs | 0.8 µs | 0.9 µs | 0.8 µs | 1,194,743 | 1,674 |
| balanced | ML-KEM-768 | check_dk | 36.4 µs | 32.2 µs | 36.3 µs | 42.3 µs | 27,445 | 76,434 |
| balanced | ML-KEM-1024 | keygen | 355.8 µs | 338.5 µs | 359.3 µs | 376.4 µs | 2,810 | 747,092 |
| balanced | ML-KEM-1024 | encaps | 386.5 µs | 293.0 µs | 383.6 µs | 415.5 µs | 2,587 | 811,520 |
| balanced | ML-KEM-1024 | decaps | 378.4 µs | 345.6 µs | 414.0 µs | 489.7 µs | 2,642 | 794,448 |
| balanced | ML-KEM-1024 | check_ek | 0.9 µs | 0.8 µs | 0.9 µs | 0.9 µs | 1,162,790 | 1,740 |
| balanced | ML-KEM-1024 | check_dk | 38.0 µs | 33.1 µs | 37.7 µs | 43.6 µs | 26,325 | 79,700 |
| secure | ML-KEM-512 | keygen | 844.9 µs | 650.9 µs | 792.1 µs | 897.3 µs | 1,183 | 1,773,998 |
| secure | ML-KEM-512 | encaps | 317.0 µs | 250.8 µs | 309.7 µs | 377.0 µs | 3,154 | 665,546 |
| secure | ML-KEM-512 | decaps | 382.5 µs | 360.2 µs | 386.4 µs | 416.5 µs | 2,614 | 803,122 |
| secure | ML-KEM-512 | check_ek | 0.6 µs | 0.6 µs | 0.6 µs | 0.6 µs | 1,721,170 | 1,138 |
| secure | ML-KEM-512 | check_dk | 21.1 µs | 20.5 µs | 21.7 µs | 25.3 µs | 47,391 | 44,216 |
| secure | ML-KEM-768 | keygen | 1421.8 µs | 1101.3 µs | 1356.1 µs | 1483.9 µs | 703 | 2,985,626 |
| secure | ML-KEM-768 | encaps | 562.8 µs | 433.2 µs | 535.6 µs | 593.9 µs | 1,776 | 1,181,644 |
| secure | ML-KEM-768 | decaps | 642.0 µs | 490.1 µs | 618.5 µs | 696.1 µs | 1,557 | 1,348,022 |
| secure | ML-KEM-768 | check_ek | 0.7 µs | 0.7 µs | 0.7 µs | 0.7 µs | 1,519,756 | 1,316 |
| secure | ML-KEM-768 | check_dk | 24.8 µs | 24.2 µs | 26.0 µs | 32.0 µs | 40,262 | 52,082 |
| secure | ML-KEM-1024 | keygen | 2289.1 µs | 1761.3 µs | 2283.5 µs | 2460.9 µs | 436 | 4,806,912 |
| secure | ML-KEM-1024 | encaps | 897.5 µs | 696.6 µs | 835.6 µs | 993.3 µs | 1,114 | 1,884,610 |
| secure | ML-KEM-1024 | decaps | 803.2 µs | 766.9 µs | 895.2 µs | 1046.8 µs | 1,244 | 1,686,590 |
| secure | ML-KEM-1024 | check_ek | 1.1 µs | 1.1 µs | 1.1 µs | 1.1 µs | 913,242 | 2,216 |
| secure | ML-KEM-1024 | check_dk | 42.0 µs | 41.1 µs | 43.0 µs | 53.2 µs | 23,832 | 88,018 |

Speed of balanced mode relative to recompute (median time ratio):

| Parameter set | keygen | encaps | decaps |
| --- | ---: | ---: | ---: |
| ML-KEM-512 | 0.70× | 0.91× | 1.11× |
| ML-KEM-768 | 0.88× | 1.09× | 0.84× |
| ML-KEM-1024 | 0.73× | 0.92× | 1.38× |

## Cortex-M4 under QEMU (measured)

The test firmware (`target/`) runs every database vector on QEMU's `mps2-an386` machine (Cortex-M4), built with arm-none-eabi-gcc `-Os`. Stack is measured on the target by painting; instructions come from SysTick under `-icount`. Results from 2026-12-13 00:13 UTC.

| Mode | Vectors passed |
| --- | ---: |
| recompute | 10830 of 10830 |
| balanced | 10830 of 10830 |
| secure | 10830 of 10830 |

Measured stack on the target against the static worst case of the clang build, and instructions per call (median). Instruction counts are not cycles: on a real Cortex-M4 loads, multiplies, taken branches and flash wait states add cycles.

| Mode | Parameter set | Operation | Stack, measured (gcc) | Worst case (clang) | Instructions |
| --- | --- | --- | ---: | ---: | ---: |
| recompute | ML-KEM-512 | keygen | 960 B | 984 B | 1,740,734 |
| recompute | ML-KEM-512 | encaps | 1,592 B | 1,640 B | 2,337,673 |
| recompute | ML-KEM-512 | decaps | 1,696 B | 1,736 B | 2,795,399 |
| recompute | ML-KEM-768 | keygen | 952 B | 984 B | 2,815,561 |
| recompute | ML-KEM-768 | encaps | 1,584 B | 1,640 B | 3,715,251 |
| recompute | ML-KEM-768 | decaps | 1,688 B | 1,736 B | 4,378,477 |
| recompute | ML-KEM-1024 | keygen | 952 B | 984 B | 4,501,590 |
| recompute | ML-KEM-1024 | encaps | 1,584 B | 1,640 B | 5,976,677 |
| recompute | ML-KEM-1024 | decaps | 1,688 B | 1,744 B | 6,853,165 |
| balanced | ML-KEM-512 | keygen | 960 B | 992 B | 1,733,773 |
| balanced | ML-KEM-512 | encaps | 1,872 B | 1,888 B | 1,800,620 |
| balanced | ML-KEM-512 | decaps | 1,976 B | 1,984 B | 2,258,385 |
| balanced | ML-KEM-768 | keygen | 968 B | 976 B | 2,800,040 |
| balanced | ML-KEM-768 | encaps | 2,256 B | 2,272 B | 3,014,421 |
| balanced | ML-KEM-768 | decaps | 2,360 B | 2,368 B | 3,677,647 |
| balanced | ML-KEM-1024 | keygen | 968 B | 976 B | 4,474,027 |
| balanced | ML-KEM-1024 | encaps | 2,640 B | 2,656 B | 4,724,952 |
| balanced | ML-KEM-1024 | decaps | 2,744 B | 2,760 B | 5,601,440 |
| secure | ML-KEM-512 | keygen | 1,784 B | 1,832 B | 11,584,401 |
| secure | ML-KEM-512 | encaps | 1,624 B | 1,664 B | 4,548,785 |
| secure | ML-KEM-512 | decaps | 1,680 B | 1,720 B | 5,219,958 |
| secure | ML-KEM-768 | keygen | 1,784 B | 1,832 B | 18,633,256 |
| secure | ML-KEM-768 | encaps | 1,624 B | 1,664 B | 7,372,542 |
| secure | ML-KEM-768 | decaps | 1,680 B | 1,720 B | 8,325,847 |
| secure | ML-KEM-1024 | keygen | 1,784 B | 1,832 B | 29,990,920 |
| secure | ML-KEM-1024 | encaps | 1,624 B | 1,664 B | 12,035,876 |
| secure | ML-KEM-1024 | decaps | 1,680 B | 1,720 B | 13,282,791 |

Linked flash of the library in the firmware (gcc, `--gc-sections`; Keccak and arithmetic plus one parameter set). `memcpy`, `memset` and `memcmp` from newlib-nano add 788 B for the whole firmware.

| Mode | ML-KEM-512 | ML-KEM-768 | ML-KEM-1024 |
| --- | ---: | ---: | ---: |
| recompute | 5,094 B | 4,904 B | 4,916 B |
| balanced | 5,024 B | 4,858 B | 4,868 B |
| secure | 6,088 B | 5,928 B | 5,926 B |

## Method

- **Builds:** host objects use gcc 13.3.0 with `-Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -fstack-usage` (CMake, Linux x86_64); the Cortex-M4 objects use clang `--target=thumbv7em-none-eabi -mcpu=cortex-m4 -Os` with a stub `string.h`. They are compiled, not linked or run.
- **Code size** is code plus read-only data (constant tables and unwind tables), read from the section headers with `llvm-objdump -h`.
- **Host stack figures** come from running the code. **Cortex-M4 figures** come from static analysis of the object code and are upper bounds.
- **Timing** varies with machine load. Compare runs on the same machine, and use the medians.
- **Cortex-M4 under QEMU:** measured, but QEMU counts instructions, not cycles. Real cycle counts need a board (DWT cycle counter); the same firmware protocol works over a board's UART with `tools/qemu_runner.py --serial`.
- **Machine-readable copy:** `report/kpi.json` has every figure, for tracking across commits.
