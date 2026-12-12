# Low-memory ML-KEM: KPI report

All 6 budgets met. Generated 2026-12-12 21:00 UTC by `make kpi`.

## Scorecard: ML-KEM-768, default (recompute) mode

| KPI | keygen | encaps | decaps |
| --- | ---: | ---: | ---: |
| Worst-case stack, Cortex-M4 | 984 B | 1,640 B | 1,736 B |
| Peak stack, host x86-64 (measured) | 839 B | 1,543 B | 1,639 B |
| Static RAM (.data + .bss) | 0 B | 0 B | 0 B |
| Median time, host | 202 µs | 284 µs | 332 µs |

Code size (flash), Cortex-M4 Thumb-2, ML-KEM-768 alone: **6,096 B**.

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

Measured peak stack on the host (x86-64, -Os): stack painted, call made, deepest byte found, empty call (256 B) subtracted. "negligible" means no deeper than the empty call.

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
| recompute | ML-KEM-512 | 1,278 B | 844 B | 4,398 B | 6,520 B |
| recompute | ML-KEM-768 | 1,278 B | 844 B | 3,974 B | 6,096 B |
| recompute | ML-KEM-1024 | 1,278 B | 844 B | 4,006 B | 6,128 B |
| balanced | ML-KEM-512 | 1,278 B | 844 B | 4,172 B | 6,294 B |
| balanced | ML-KEM-768 | 1,278 B | 844 B | 3,722 B | 5,844 B |
| balanced | ML-KEM-1024 | 1,278 B | 844 B | 3,742 B | 5,864 B |

All three parameter sets in one image (recompute): 14,500 B.

Largest functions, ML-KEM-768 object (recompute), Cortex-M4:

| Function | Size |
| --- | ---: |
| `mlkem768_decaps` | 914 B |
| `encrypt_core` | 872 B |
| `mlkem768_keypair_derand` | 710 B |
| `compress_emit` | 426 B |
| `xof_next` | 274 B |
| `cbd_stream` | 228 B |
| `mlkem768_encaps_derand` | 206 B |
| `mlkem768_check_ek` | 110 B |
| `mlkem768_check_dk` | 84 B |
| `xof_start` | 70 B |

Host x86-64, gcc `-Os`:

| Mode | Parameter set | Total `.text` | `.data` + `.bss` |
| --- | --- | ---: | ---: |
| recompute | ML-KEM-512 | 7,835 B | 0 B |
| recompute | ML-KEM-768 | 7,509 B | 0 B |
| recompute | ML-KEM-1024 | 7,508 B | 0 B |
| balanced | ML-KEM-512 | 7,870 B | 0 B |
| balanced | ML-KEM-768 | 7,582 B | 0 B |
| balanced | ML-KEM-1024 | 7,583 B | 0 B |

## Performance

Host: Intel(R) Xeon(R) Processor @ 2.10GHz, one thread, 2000 timed calls per operation after 20 warm-up calls. Medians are the headline figure; TSC is the x86 time-stamp counter (constant rate, not core cycles). No Cortex-M figures: there is no board or emulator in this environment. On a target, read the DWT cycle counter around each call.

| Mode | Parameter set | Operation | Median | Min | Mean | p95 | Ops/s | TSC median |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| recompute | ML-KEM-512 | keygen | 121.2 µs | 93.2 µs | 126.7 µs | 156.6 µs | 8,250 | 254,426 |
| recompute | ML-KEM-512 | encaps | 176.4 µs | 168.5 µs | 188.5 µs | 241.3 µs | 5,667 | 370,340 |
| recompute | ML-KEM-512 | decaps | 212.1 µs | 205.2 µs | 219.7 µs | 257.8 µs | 4,714 | 445,290 |
| recompute | ML-KEM-512 | check_ek | 0.6 µs | 0.6 µs | 0.6 µs | 0.6 µs | 1,724,137 | 1,134 |
| recompute | ML-KEM-512 | check_dk | 20.9 µs | 20.5 µs | 21.5 µs | 24.7 µs | 47,796 | 43,846 |
| recompute | ML-KEM-768 | keygen | 202.4 µs | 195.6 µs | 205.6 µs | 220.5 µs | 4,939 | 424,958 |
| recompute | ML-KEM-768 | encaps | 283.6 µs | 215.6 µs | 296.5 µs | 415.3 µs | 3,526 | 595,258 |
| recompute | ML-KEM-768 | decaps | 332.2 µs | 255.7 µs | 341.8 µs | 476.3 µs | 3,010 | 697,416 |
| recompute | ML-KEM-768 | check_ek | 0.8 µs | 0.8 µs | 0.9 µs | 0.8 µs | 1,196,172 | 1,674 |
| recompute | ML-KEM-768 | check_dk | 31.2 µs | 30.7 µs | 32.4 µs | 45.1 µs | 32,047 | 65,442 |
| recompute | ML-KEM-1024 | keygen | 320.1 µs | 246.7 µs | 326.5 µs | 455.5 µs | 3,124 | 672,074 |
| recompute | ML-KEM-1024 | encaps | 433.5 µs | 338.4 µs | 410.8 µs | 486.7 µs | 2,307 | 910,154 |
| recompute | ML-KEM-1024 | decaps | 506.9 µs | 390.3 µs | 485.6 µs | 613.8 µs | 1,972 | 1,064,228 |
| recompute | ML-KEM-1024 | check_ek | 1.1 µs | 1.1 µs | 1.2 µs | 1.2 µs | 910,746 | 2,222 |
| recompute | ML-KEM-1024 | check_dk | 42.1 µs | 40.8 µs | 45.8 µs | 59.5 µs | 23,763 | 88,274 |
| balanced | ML-KEM-512 | keygen | 132.2 µs | 122.4 µs | 144.3 µs | 193.5 µs | 7,562 | 277,520 |
| balanced | ML-KEM-512 | encaps | 138.9 µs | 108.4 µs | 135.3 µs | 157.9 µs | 7,198 | 291,646 |
| balanced | ML-KEM-512 | decaps | 147.0 µs | 137.5 µs | 159.4 µs | 194.4 µs | 6,802 | 308,604 |
| balanced | ML-KEM-512 | check_ek | 0.5 µs | 0.4 µs | 0.5 µs | 0.5 µs | 2,192,982 | 894 |
| balanced | ML-KEM-512 | check_dk | 16.7 µs | 16.4 µs | 17.9 µs | 22.6 µs | 59,737 | 35,082 |
| balanced | ML-KEM-768 | keygen | 166.7 µs | 160.1 µs | 178.4 µs | 230.3 µs | 6,000 | 349,866 |
| balanced | ML-KEM-768 | encaps | 186.7 µs | 184.0 µs | 193.6 µs | 218.7 µs | 5,357 | 391,918 |
| balanced | ML-KEM-768 | decaps | 240.7 µs | 224.5 µs | 257.8 µs | 311.4 µs | 4,155 | 505,280 |
| balanced | ML-KEM-768 | check_ek | 0.7 µs | 0.6 µs | 0.7 µs | 0.7 µs | 1,522,070 | 1,316 |
| balanced | ML-KEM-768 | check_dk | 31.6 µs | 24.7 µs | 30.5 µs | 36.4 µs | 31,684 | 66,192 |
| balanced | ML-KEM-1024 | keygen | 345.9 µs | 258.1 µs | 349.0 µs | 396.7 µs | 2,891 | 726,118 |
| balanced | ML-KEM-1024 | encaps | 382.8 µs | 359.6 µs | 403.4 µs | 498.3 µs | 2,612 | 803,764 |
| balanced | ML-KEM-1024 | decaps | 447.7 µs | 427.5 µs | 462.1 µs | 541.7 µs | 2,233 | 939,954 |
| balanced | ML-KEM-1024 | check_ek | 1.1 µs | 1.1 µs | 1.2 µs | 1.1 µs | 912,408 | 2,218 |
| balanced | ML-KEM-1024 | check_dk | 42.2 µs | 40.4 µs | 47.2 µs | 62.3 µs | 23,682 | 88,582 |

Speed of balanced mode relative to recompute (median time ratio):

| Parameter set | keygen | encaps | decaps |
| --- | ---: | ---: | ---: |
| ML-KEM-512 | 0.92× | 1.27× | 1.44× |
| ML-KEM-768 | 1.21× | 1.52× | 1.38× |
| ML-KEM-1024 | 0.93× | 1.13× | 1.13× |

## Method

- **Builds:** host objects use gcc with `-Os`; the Cortex-M4 objects use clang `--target=thumbv7em-none-eabi -mcpu=cortex-m4 -Os` with a stub `string.h`. They are compiled, not linked or run.
- **Host stack figures** come from running the code. **Cortex-M4 figures** come from static analysis of the object code and are upper bounds.
- **Timing** varies with machine load. Compare runs on the same machine, and use the medians.
- **Machine-readable copy:** `report/kpi.json` has every figure, for tracking across commits.
