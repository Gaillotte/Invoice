# Low-memory ML-KEM: KPI report

All 6 budgets met. Generated 2026-12-13 08:59 UTC by the `kpi` build target.

## Scorecard: ML-KEM-768, default (recompute) mode

| KPI | keygen | encaps | decaps |
| --- | ---: | ---: | ---: |
| Worst-case stack, Cortex-M4 | 984 B | 1,640 B | 1,736 B |
| Peak stack, Cortex-M4 under QEMU (measured) | 952 B | 1,584 B | 1,688 B |
| Peak stack, host (measured) | 855 B | 1,543 B | 1,639 B |
| Static RAM (.data + .bss) | 0 B | 0 B | 0 B |
| Median time, host | 170 µs | 238 µs | 283 µs |
| Instructions, Cortex-M4 under QEMU | 2,815,561 | 3,715,251 | 4,378,477 |

Code size (flash), Cortex-M4, ML-KEM-768 alone: **6,108 B** (clang objects), **4,904 B** linked with gcc in the QEMU firmware.

On the emulated Cortex-M4: 10830 of 10830 database vectors passed.

## Cost of the secure build (ML-KEM-768)

The secure build (`MLKEM_SECURE=1`, recompute mode) adds the countermeasures of `src/mlkem/secure.h`: redundant decryption, re-encryption and encapsulation, hardened comparison and selection, loop and control-flow checks, a pairwise consistency test after key generation, shuffling and random delays (see `docs/countermeasures-catalog.pdf`). Baseline = default recompute build.

| KPI | Operation | Baseline | Secure | Ratio |
| --- | --- | ---: | ---: | ---: |
| Worst-case stack, Cortex-M4 | keygen | 984 B | 1,832 B | 1.86× |
| Worst-case stack, Cortex-M4 | encaps | 1,640 B | 1,664 B | 1.01× |
| Worst-case stack, Cortex-M4 | decaps | 1,736 B | 1,720 B | 0.99× |
| Instructions, Cortex-M4 under QEMU | keygen | 2,815,561 | 18,633,256 | 6.62× |
| Instructions, Cortex-M4 under QEMU | encaps | 3,715,251 | 7,372,542 | 1.98× |
| Instructions, Cortex-M4 under QEMU | decaps | 4,378,477 | 8,325,847 | 1.90× |
| Median time, host | keygen | 170 µs | 1208 µs | 7.09× |
| Median time, host | encaps | 238 µs | 482 µs | 2.03× |
| Median time, host | decaps | 283 µs | 542 µs | 1.92× |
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
| recompute | ML-KEM-512 | keygen | 103.5 µs | 97.7 µs | 106.9 µs | 120.5 µs | 9,659 | 238,022 |
| recompute | ML-KEM-512 | encaps | 146.4 µs | 145.4 µs | 149.7 µs | 163.4 µs | 6,829 | 336,706 |
| recompute | ML-KEM-512 | decaps | 178.0 µs | 176.7 µs | 184.9 µs | 197.9 µs | 5,617 | 409,304 |
| recompute | ML-KEM-512 | check_ek | 0.5 µs | 0.5 µs | 0.5 µs | 0.5 µs | 2,032,520 | 1,054 |
| recompute | ML-KEM-512 | check_dk | 18.1 µs | 17.8 µs | 22.0 µs | 33.4 µs | 55,193 | 41,590 |
| recompute | ML-KEM-768 | keygen | 170.4 µs | 165.2 µs | 183.1 µs | 224.0 µs | 5,867 | 391,926 |
| recompute | ML-KEM-768 | encaps | 237.9 µs | 235.1 µs | 246.8 µs | 275.9 µs | 4,203 | 547,066 |
| recompute | ML-KEM-768 | decaps | 282.6 µs | 279.1 µs | 290.8 µs | 311.6 µs | 3,538 | 649,776 |
| recompute | ML-KEM-768 | check_ek | 0.7 µs | 0.7 µs | 0.7 µs | 0.7 µs | 1,412,429 | 1,552 |
| recompute | ML-KEM-768 | check_dk | 27.0 µs | 26.6 µs | 27.9 µs | 33.5 µs | 36,990 | 62,090 |
| recompute | ML-KEM-1024 | keygen | 274.5 µs | 268.8 µs | 279.8 µs | 300.1 µs | 3,643 | 631,198 |
| recompute | ML-KEM-1024 | encaps | 375.3 µs | 362.4 µs | 380.6 µs | 396.6 µs | 2,664 | 863,070 |
| recompute | ML-KEM-1024 | decaps | 442.1 µs | 408.9 µs | 443.4 µs | 471.4 µs | 2,262 | 1,016,580 |
| recompute | ML-KEM-1024 | check_ek | 0.9 µs | 0.9 µs | 0.9 µs | 0.9 µs | 1,079,913 | 2,052 |
| recompute | ML-KEM-1024 | check_dk | 35.9 µs | 35.5 µs | 36.8 µs | 47.7 µs | 27,830 | 82,560 |
| balanced | ML-KEM-512 | keygen | 114.6 µs | 105.8 µs | 117.4 µs | 129.4 µs | 8,727 | 263,430 |
| balanced | ML-KEM-512 | encaps | 124.5 µs | 118.8 µs | 126.4 µs | 140.1 µs | 8,029 | 286,354 |
| balanced | ML-KEM-512 | decaps | 157.7 µs | 150.5 µs | 159.9 µs | 174.2 µs | 6,340 | 362,652 |
| balanced | ML-KEM-512 | check_ek | 0.5 µs | 0.5 µs | 0.5 µs | 0.5 µs | 2,036,659 | 1,054 |
| balanced | ML-KEM-512 | check_dk | 19.0 µs | 18.3 µs | 19.9 µs | 20.9 µs | 52,759 | 43,516 |
| balanced | ML-KEM-768 | keygen | 190.7 µs | 176.1 µs | 191.7 µs | 205.2 µs | 5,243 | 438,506 |
| balanced | ML-KEM-768 | encaps | 216.3 µs | 202.9 µs | 218.4 µs | 232.3 µs | 4,622 | 497,466 |
| balanced | ML-KEM-768 | decaps | 265.4 µs | 247.1 µs | 276.1 µs | 353.7 µs | 3,767 | 610,322 |
| balanced | ML-KEM-768 | check_ek | 0.7 µs | 0.7 µs | 0.7 µs | 0.7 µs | 1,412,429 | 1,552 |
| balanced | ML-KEM-768 | check_dk | 30.8 µs | 27.5 µs | 30.3 µs | 31.5 µs | 32,443 | 70,812 |
| balanced | ML-KEM-1024 | keygen | 298.5 µs | 286.0 µs | 302.1 µs | 319.6 µs | 3,350 | 686,384 |
| balanced | ML-KEM-1024 | encaps | 327.0 µs | 307.2 µs | 332.0 µs | 358.8 µs | 3,058 | 751,910 |
| balanced | ML-KEM-1024 | decaps | 389.7 µs | 368.4 µs | 392.6 µs | 417.0 µs | 2,566 | 896,144 |
| balanced | ML-KEM-1024 | check_ek | 0.9 µs | 0.9 µs | 1.0 µs | 0.9 µs | 1,079,913 | 2,052 |
| balanced | ML-KEM-1024 | check_dk | 41.2 µs | 36.7 µs | 40.8 µs | 50.9 µs | 24,270 | 94,684 |
| secure | ML-KEM-512 | keygen | 715.8 µs | 679.0 µs | 718.3 µs | 741.8 µs | 1,397 | 1,646,150 |
| secure | ML-KEM-512 | encaps | 274.6 µs | 264.2 µs | 282.4 µs | 304.0 µs | 3,641 | 631,438 |
| secure | ML-KEM-512 | decaps | 318.4 µs | 312.0 µs | 332.6 µs | 379.6 µs | 3,140 | 732,212 |
| secure | ML-KEM-512 | check_ek | 0.5 µs | 0.5 µs | 0.5 µs | 0.5 µs | 2,032,520 | 1,054 |
| secure | ML-KEM-512 | check_dk | 17.8 µs | 17.4 µs | 18.2 µs | 18.1 µs | 56,063 | 40,946 |
| secure | ML-KEM-768 | keygen | 1208.4 µs | 1179.5 µs | 1226.4 µs | 1317.1 µs | 827 | 2,779,228 |
| secure | ML-KEM-768 | encaps | 481.7 µs | 464.9 µs | 482.7 µs | 508.8 µs | 2,075 | 1,107,798 |
| secure | ML-KEM-768 | decaps | 542.0 µs | 524.2 µs | 544.9 µs | 573.5 µs | 1,845 | 1,246,380 |
| secure | ML-KEM-768 | check_ek | 0.7 µs | 0.7 µs | 0.7 µs | 0.7 µs | 1,410,437 | 1,554 |
| secure | ML-KEM-768 | check_dk | 26.6 µs | 26.1 µs | 27.2 µs | 27.0 µs | 37,606 | 61,076 |
| secure | ML-KEM-1024 | keygen | 1930.3 µs | 1840.4 µs | 1958.6 µs | 2091.3 µs | 518 | 4,439,508 |
| secure | ML-KEM-1024 | encaps | 768.1 µs | 747.6 µs | 778.2 µs | 804.1 µs | 1,301 | 1,766,420 |
| secure | ML-KEM-1024 | decaps | 846.5 µs | 794.8 µs | 856.1 µs | 892.4 µs | 1,181 | 1,946,732 |
| secure | ML-KEM-1024 | check_ek | 0.9 µs | 0.9 µs | 0.9 µs | 0.9 µs | 1,079,913 | 2,054 |
| secure | ML-KEM-1024 | check_dk | 35.5 µs | 34.7 µs | 36.6 µs | 47.2 µs | 28,188 | 81,508 |

Speed of balanced mode relative to recompute (median time ratio):

| Parameter set | keygen | encaps | decaps |
| --- | ---: | ---: | ---: |
| ML-KEM-512 | 0.90× | 1.18× | 1.13× |
| ML-KEM-768 | 0.89× | 1.10× | 1.06× |
| ML-KEM-1024 | 0.92× | 1.15× | 1.13× |

## Cortex-M4 under QEMU (measured)

The test firmware (`target/`) runs every database vector on QEMU's `mps2-an386` machine (Cortex-M4), built with arm-none-eabi-gcc `-Os`. Stack is measured on the target by painting; instructions come from SysTick under `-icount`. Results from 2026-12-13 08:56 UTC.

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
