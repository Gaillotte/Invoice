# Low-memory ML-KEM: KPI report

All 6 budgets met. Generated 2026-12-12 21:50 UTC by the `kpi` build target.

## Scorecard: ML-KEM-768, default (recompute) mode

| KPI | keygen | encaps | decaps |
| --- | ---: | ---: | ---: |
| Worst-case stack, Cortex-M4 | 984 B | 1,640 B | 1,736 B |
| Peak stack, host (measured) | 839 B | 1,543 B | 1,639 B |
| Static RAM (.data + .bss) | 0 B | 0 B | 0 B |
| Median time, host | 206 µs | 288 µs | 342 µs |

Code size (flash), Cortex-M4 Thumb-2, ML-KEM-768 alone: **6,104 B**.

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

Host: Intel(R) Xeon(R) Processor @ 2.10GHz, one thread, 200 timed calls per operation after 20 warm-up calls. Medians are the headline figure; TSC is the x86 time-stamp counter (constant rate, not core cycles). No Cortex-M timings: the build has no board or emulator to run them on. On a target, read the DWT cycle counter around each call.

| Mode | Parameter set | Operation | Median | Min | Mean | p95 | Ops/s | TSC median |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| recompute | ML-KEM-512 | keygen | 124.0 µs | 122.2 µs | 130.5 µs | 157.7 µs | 8,065 | 260,270 |
| recompute | ML-KEM-512 | encaps | 174.0 µs | 172.8 µs | 181.3 µs | 199.9 µs | 5,745 | 365,384 |
| recompute | ML-KEM-512 | decaps | 214.7 µs | 209.4 µs | 220.2 µs | 246.2 µs | 4,658 | 450,660 |
| recompute | ML-KEM-512 | check_ek | 0.6 µs | 0.6 µs | 0.6 µs | 0.6 µs | 1,721,170 | 1,136 |
| recompute | ML-KEM-512 | check_dk | 21.3 µs | 20.9 µs | 22.3 µs | 27.2 µs | 46,994 | 44,604 |
| recompute | ML-KEM-768 | keygen | 206.1 µs | 201.0 µs | 209.5 µs | 228.6 µs | 4,852 | 432,608 |
| recompute | ML-KEM-768 | encaps | 288.3 µs | 280.6 µs | 311.4 µs | 370.2 µs | 3,469 | 605,202 |
| recompute | ML-KEM-768 | decaps | 341.7 µs | 331.5 µs | 352.5 µs | 401.7 µs | 2,926 | 717,412 |
| recompute | ML-KEM-768 | check_ek | 0.8 µs | 0.8 µs | 0.8 µs | 0.8 µs | 1,194,743 | 1,676 |
| recompute | ML-KEM-768 | check_dk | 31.6 µs | 31.3 µs | 32.6 µs | 37.8 µs | 31,605 | 66,364 |
| recompute | ML-KEM-1024 | keygen | 274.7 µs | 253.0 µs | 294.0 µs | 363.1 µs | 3,640 | 576,498 |
| recompute | ML-KEM-1024 | encaps | 358.4 µs | 344.2 µs | 363.7 µs | 407.2 µs | 2,790 | 752,392 |
| recompute | ML-KEM-1024 | decaps | 412.7 µs | 397.2 µs | 420.2 µs | 476.3 µs | 2,423 | 866,414 |
| recompute | ML-KEM-1024 | check_ek | 1.1 µs | 1.1 µs | 1.2 µs | 1.1 µs | 913,242 | 2,218 |
| recompute | ML-KEM-1024 | check_dk | 42.5 µs | 42.0 µs | 44.7 µs | 56.1 µs | 23,556 | 89,064 |
| balanced | ML-KEM-512 | keygen | 122.8 µs | 120.5 µs | 129.4 µs | 154.0 µs | 8,140 | 257,886 |
| balanced | ML-KEM-512 | encaps | 139.4 µs | 135.7 µs | 154.9 µs | 205.6 µs | 7,171 | 292,718 |
| balanced | ML-KEM-512 | decaps | 174.9 µs | 172.6 µs | 178.5 µs | 192.5 µs | 5,718 | 367,116 |
| balanced | ML-KEM-512 | check_ek | 0.6 µs | 0.6 µs | 0.6 µs | 0.6 µs | 1,721,170 | 1,138 |
| balanced | ML-KEM-512 | check_dk | 20.9 µs | 20.6 µs | 21.4 µs | 21.3 µs | 47,892 | 43,766 |
| balanced | ML-KEM-768 | keygen | 203.3 µs | 199.3 µs | 207.6 µs | 223.1 µs | 4,919 | 426,784 |
| balanced | ML-KEM-768 | encaps | 234.1 µs | 231.1 µs | 239.7 µs | 260.3 µs | 4,272 | 491,450 |
| balanced | ML-KEM-768 | decaps | 286.3 µs | 282.4 µs | 295.5 µs | 325.5 µs | 3,493 | 601,076 |
| balanced | ML-KEM-768 | check_ek | 0.8 µs | 0.8 µs | 0.9 µs | 0.8 µs | 1,194,743 | 1,674 |
| balanced | ML-KEM-768 | check_dk | 31.3 µs | 30.6 µs | 32.1 µs | 38.8 µs | 31,925 | 65,696 |
| balanced | ML-KEM-1024 | keygen | 328.5 µs | 320.1 µs | 335.3 µs | 362.6 µs | 3,043 | 689,848 |
| balanced | ML-KEM-1024 | encaps | 284.8 µs | 278.7 µs | 292.8 µs | 320.3 µs | 3,511 | 597,902 |
| balanced | ML-KEM-1024 | decaps | 337.1 µs | 330.4 µs | 341.8 µs | 363.6 µs | 2,966 | 707,796 |
| balanced | ML-KEM-1024 | check_ek | 0.9 µs | 0.8 µs | 0.9 µs | 0.9 µs | 1,164,144 | 1,740 |
| balanced | ML-KEM-1024 | check_dk | 32.7 µs | 32.0 µs | 33.6 µs | 41.9 µs | 30,608 | 68,522 |

Speed of balanced mode relative to recompute (median time ratio):

| Parameter set | keygen | encaps | decaps |
| --- | ---: | ---: | ---: |
| ML-KEM-512 | 1.01× | 1.25× | 1.23× |
| ML-KEM-768 | 1.01× | 1.23× | 1.19× |
| ML-KEM-1024 | 0.84× | 1.26× | 1.22× |

## Method

- **Builds:** host objects use gcc 13.3.0 with `-Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -fstack-usage` (CMake, Linux x86_64); the Cortex-M4 objects use clang `--target=thumbv7em-none-eabi -mcpu=cortex-m4 -Os` with a stub `string.h`. They are compiled, not linked or run.
- **Code size** is code plus read-only data (constant tables and unwind tables), read from the section headers with `llvm-objdump -h`.
- **Host stack figures** come from running the code. **Cortex-M4 figures** come from static analysis of the object code and are upper bounds.
- **Timing** varies with machine load. Compare runs on the same machine, and use the medians.
- **Machine-readable copy:** `report/kpi.json` has every figure, for tracking across commits.
