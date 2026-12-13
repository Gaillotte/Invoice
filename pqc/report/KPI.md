# Low-memory ML-KEM and ML-DSA: KPI report

ML-KEM sections first; ML-DSA from [ML-DSA](#ml-dsa) on.

All 21 budgets met. Generated 2026-12-13 20:47 UTC by the `kpi` build target.

## Scorecard: ML-KEM-768, default (recompute) mode

| KPI | keygen | encaps | decaps |
| --- | ---: | ---: | ---: |
| Worst-case stack, Cortex-M4 | 984 B | 1,640 B | 1,736 B |
| Peak stack, Cortex-M4 under QEMU (measured) | 976 B | 1,608 B | 1,712 B |
| Peak stack, host (measured) | 855 B | 1,543 B | 1,639 B |
| Static RAM (.data + .bss) | 0 B | 0 B | 0 B |
| Median time, host | 170 µs | 238 µs | 285 µs |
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
| Median time, host | keygen | 170 µs | 1203 µs | 7.08× |
| Median time, host | encaps | 238 µs | 483 µs | 2.03× |
| Median time, host | decaps | 285 µs | 543 µs | 1.90× |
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
| stack ML-DSA-65 recompute keygen | 3,200 B | 2,864 B | Cortex-M4 worst case | met |
| stack ML-DSA-65 recompute sign | 4,700 B | 4,256 B | Cortex-M4 worst case | met |
| stack ML-DSA-65 recompute verify | 3,300 B | 2,960 B | Cortex-M4 worst case | met |
| stack ML-DSA-65 balanced keygen | 8,800 B | 7,992 B | Cortex-M4 worst case | met |
| stack ML-DSA-65 balanced sign | 10,300 B | 9,376 B | Cortex-M4 worst case | met |
| stack ML-DSA-65 balanced verify | 8,900 B | 8,080 B | Cortex-M4 worst case | met |
| stack ML-DSA-65 secure keygen | 3,200 B | 2,880 B | Cortex-M4 worst case | met |
| stack ML-DSA-65 secure sign | 4,700 B | 4,264 B | Cortex-M4 worst case | met |
| stack ML-DSA-65 secure verify | 3,700 B | 3,304 B | Cortex-M4 worst case | met |
| stack ML-DSA-65 recompute-v2 keygen | 2,900 B | 2,592 B | Cortex-M4 worst case | met |
| stack ML-DSA-65 recompute-v2 sign | 3,450 B | 3,112 B | Cortex-M4 worst case | met |
| stack ML-DSA-65 recompute-v2 verify | 3,300 B | 2,960 B | Cortex-M4 worst case | met |
| stack ML-DSA-65 secure-v2 keygen | 2,900 B | 2,616 B | Cortex-M4 worst case | met |
| stack ML-DSA-65 secure-v2 sign | 3,700 B | 3,336 B | Cortex-M4 worst case | met |
| stack ML-DSA-65 secure-v2 verify | 3,700 B | 3,304 B | Cortex-M4 worst case | met |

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
| recompute | ML-KEM-512 | keygen | 103.7 µs | 102.0 µs | 106.8 µs | 120.3 µs | 9,644 | 238,390 |
| recompute | ML-KEM-512 | encaps | 146.4 µs | 142.2 µs | 149.4 µs | 162.8 µs | 6,832 | 336,524 |
| recompute | ML-KEM-512 | decaps | 178.7 µs | 173.1 µs | 184.1 µs | 201.0 µs | 5,596 | 410,914 |
| recompute | ML-KEM-512 | check_ek | 0.5 µs | 0.5 µs | 0.5 µs | 0.5 µs | 2,032,520 | 1,054 |
| recompute | ML-KEM-512 | check_dk | 18.1 µs | 17.7 µs | 19.1 µs | 22.2 µs | 55,349 | 41,468 |
| recompute | ML-KEM-768 | keygen | 169.8 µs | 167.2 µs | 174.2 µs | 188.3 µs | 5,890 | 390,356 |
| recompute | ML-KEM-768 | encaps | 237.5 µs | 233.6 µs | 243.5 µs | 260.3 µs | 4,209 | 546,232 |
| recompute | ML-KEM-768 | decaps | 285.2 µs | 272.2 µs | 289.8 µs | 310.7 µs | 3,506 | 655,804 |
| recompute | ML-KEM-768 | check_ek | 0.7 µs | 0.7 µs | 0.7 µs | 0.7 µs | 1,410,437 | 1,554 |
| recompute | ML-KEM-768 | check_dk | 27.0 µs | 26.5 µs | 28.2 µs | 31.4 µs | 37,087 | 61,932 |
| recompute | ML-KEM-1024 | keygen | 275.6 µs | 268.0 µs | 280.2 µs | 299.4 µs | 3,628 | 633,582 |
| recompute | ML-KEM-1024 | encaps | 385.7 µs | 371.2 µs | 386.2 µs | 406.9 µs | 2,592 | 887,032 |
| recompute | ML-KEM-1024 | decaps | 447.4 µs | 428.4 µs | 469.3 µs | 573.7 µs | 2,235 | 1,028,860 |
| recompute | ML-KEM-1024 | check_ek | 0.9 µs | 0.9 µs | 1.0 µs | 0.9 µs | 1,079,913 | 2,054 |
| recompute | ML-KEM-1024 | check_dk | 35.9 µs | 35.4 µs | 36.7 µs | 45.1 µs | 27,878 | 82,416 |
| balanced | ML-KEM-512 | keygen | 116.0 µs | 106.3 µs | 117.0 µs | 131.2 µs | 8,621 | 266,692 |
| balanced | ML-KEM-512 | encaps | 124.7 µs | 118.2 µs | 126.8 µs | 141.0 µs | 8,018 | 286,756 |
| balanced | ML-KEM-512 | decaps | 157.4 µs | 150.7 µs | 159.9 µs | 174.4 µs | 6,354 | 361,824 |
| balanced | ML-KEM-512 | check_ek | 0.5 µs | 0.5 µs | 0.5 µs | 0.5 µs | 2,032,520 | 1,054 |
| balanced | ML-KEM-512 | check_dk | 19.0 µs | 18.3 µs | 20.0 µs | 23.0 µs | 52,529 | 43,702 |
| balanced | ML-KEM-768 | keygen | 191.5 µs | 178.6 µs | 193.4 µs | 207.8 µs | 5,223 | 440,266 |
| balanced | ML-KEM-768 | encaps | 215.9 µs | 203.1 µs | 218.0 µs | 232.1 µs | 4,632 | 496,410 |
| balanced | ML-KEM-768 | decaps | 265.1 µs | 248.7 µs | 267.2 µs | 280.4 µs | 3,772 | 609,540 |
| balanced | ML-KEM-768 | check_ek | 0.7 µs | 0.7 µs | 0.7 µs | 0.7 µs | 1,412,429 | 1,552 |
| balanced | ML-KEM-768 | check_dk | 29.6 µs | 27.4 µs | 30.3 µs | 33.3 µs | 33,824 | 67,920 |
| balanced | ML-KEM-1024 | keygen | 298.2 µs | 284.3 µs | 300.7 µs | 314.5 µs | 3,353 | 685,660 |
| balanced | ML-KEM-1024 | encaps | 324.6 µs | 304.9 µs | 327.0 µs | 341.0 µs | 3,081 | 746,302 |
| balanced | ML-KEM-1024 | decaps | 389.0 µs | 370.0 µs | 389.5 µs | 403.3 µs | 2,570 | 894,552 |
| balanced | ML-KEM-1024 | check_ek | 0.9 µs | 0.9 µs | 1.0 µs | 0.9 µs | 1,079,913 | 2,052 |
| balanced | ML-KEM-1024 | check_dk | 38.3 µs | 36.5 µs | 39.7 µs | 46.5 µs | 26,115 | 87,996 |
| secure | ML-KEM-512 | keygen | 716.7 µs | 694.0 µs | 718.1 µs | 740.0 µs | 1,395 | 1,648,204 |
| secure | ML-KEM-512 | encaps | 273.5 µs | 263.3 µs | 277.6 µs | 291.7 µs | 3,656 | 629,000 |
| secure | ML-KEM-512 | decaps | 317.0 µs | 311.5 µs | 321.5 µs | 335.1 µs | 3,154 | 729,092 |
| secure | ML-KEM-512 | check_ek | 0.5 µs | 0.5 µs | 0.5 µs | 0.5 µs | 2,032,520 | 1,054 |
| secure | ML-KEM-512 | check_dk | 17.8 µs | 17.3 µs | 18.1 µs | 18.0 µs | 56,334 | 40,740 |
| secure | ML-KEM-768 | keygen | 1202.7 µs | 1127.7 µs | 1204.9 µs | 1231.9 µs | 831 | 2,765,930 |
| secure | ML-KEM-768 | encaps | 483.3 µs | 455.5 µs | 482.8 µs | 504.6 µs | 2,069 | 1,111,396 |
| secure | ML-KEM-768 | decaps | 543.3 µs | 513.5 µs | 542.2 µs | 560.8 µs | 1,840 | 1,249,476 |
| secure | ML-KEM-768 | check_ek | 0.7 µs | 0.7 µs | 0.7 µs | 0.7 µs | 1,410,437 | 1,554 |
| secure | ML-KEM-768 | check_dk | 26.7 µs | 26.0 µs | 27.2 µs | 27.3 µs | 37,510 | 61,226 |
| secure | ML-KEM-1024 | keygen | 1929.1 µs | 1883.1 µs | 1935.8 µs | 1990.0 µs | 518 | 4,436,678 |
| secure | ML-KEM-1024 | encaps | 768.5 µs | 746.7 µs | 771.2 µs | 793.5 µs | 1,301 | 1,767,366 |
| secure | ML-KEM-1024 | decaps | 846.5 µs | 821.3 µs | 850.6 µs | 874.2 µs | 1,181 | 1,946,790 |
| secure | ML-KEM-1024 | check_ek | 0.9 µs | 0.9 µs | 1.0 µs | 0.9 µs | 1,079,913 | 2,052 |
| secure | ML-KEM-1024 | check_dk | 35.3 µs | 34.6 µs | 36.1 µs | 40.4 µs | 28,341 | 81,064 |

Speed of balanced mode relative to recompute (median time ratio):

| Parameter set | keygen | encaps | decaps |
| --- | ---: | ---: | ---: |
| ML-KEM-512 | 0.89× | 1.17× | 1.14× |
| ML-KEM-768 | 0.89× | 1.10× | 1.08× |
| ML-KEM-1024 | 0.92× | 1.19× | 1.15× |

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
| Worst-case stack, Cortex-M4 | 2,864 B | 4,256 B | 2,960 B |
| Peak stack, host (measured) | 2,695 B | 4,199 B | 2,903 B |
| Static RAM (.data + .bss) | 0 B | 0 B | 0 B |
| Peak stack, Cortex-M4 under QEMU (measured) | 2,808 B | 4,160 B | 2,896 B |
| Mean time, host | 791 µs | 10319 µs | 837 µs |
| Instructions, Cortex-M4 under QEMU (median) | 12,443,115 | 142,961,863 | 14,013,758 |

Code size (flash), Cortex-M4, ML-DSA-65 alone: **8,510 B** (clang objects).
ML-KEM-768 and ML-DSA-65 together, sharing Keccak: **13,318 B**. All six parameter sets in one image: **32,632 B**.

### Stack

Worst-case stack on a Cortex-M4, same method as for ML-KEM (call graph of the object code plus `-fstack-usage` frames; an upper bound). `sign` and `verify` are the pure interface with a context, so the figure includes computing μ.

| Mode | Parameter set | keygen | sign | verify |
| --- | --- | ---: | ---: | ---: |
| recompute | ML-DSA-44 | 2,864 B | 4,192 B | 2,936 B |
| recompute | ML-DSA-65 | 2,864 B | 4,256 B | 2,960 B |
| recompute | ML-DSA-87 | 2,864 B | 4,320 B | 2,968 B |
| balanced | ML-DSA-44 | 6,968 B | 7,264 B | 7,032 B |
| balanced | ML-DSA-65 | 7,992 B | 9,376 B | 8,080 B |
| balanced | ML-DSA-87 | 10,040 B | 11,488 B | 10,144 B |
| secure | ML-DSA-44 | 2,880 B | 4,208 B | 3,280 B |
| secure | ML-DSA-65 | 2,880 B | 4,264 B | 3,304 B |
| secure | ML-DSA-87 | 2,880 B | 4,328 B | 3,320 B |
| recompute-v2 | ML-DSA-44 | 2,592 B | 3,112 B | 2,936 B |
| recompute-v2 | ML-DSA-65 | 2,592 B | 3,112 B | 2,960 B |
| recompute-v2 | ML-DSA-87 | 2,592 B | 3,112 B | 2,968 B |
| secure-v2 | ML-DSA-44 | 2,616 B | 3,312 B | 3,280 B |
| secure-v2 | ML-DSA-65 | 2,616 B | 3,336 B | 3,304 B |
| secure-v2 | ML-DSA-87 | 2,616 B | 3,352 B | 3,320 B |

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
| recompute-v2 | ML-DSA-44 | 2,423 B | 3,063 B | 2,887 B |
| recompute-v2 | ML-DSA-65 | 2,423 B | 3,063 B | 2,903 B |
| recompute-v2 | ML-DSA-87 | 2,423 B | 3,063 B | 2,919 B |
| secure-v2 | ML-DSA-44 | 2,503 B | 3,287 B | 3,159 B |
| secure-v2 | ML-DSA-65 | 2,519 B | 3,319 B | 3,175 B |
| secure-v2 | ML-DSA-87 | 2,503 B | 3,319 B | 3,191 B |

### RAM footprint

Library stack plus the buffers the caller provides. The message is streamed into μ (`mldsa_mu_*`), so it does not count. The secret key may stay in flash when signing (it is only read), and the public key when verifying; the totals below count both keys in RAM.

| Mode | Parameter set | Operation | Library stack | Caller buffers | Total |
| --- | --- | --- | ---: | ---: | ---: |
| recompute | ML-DSA-44 | keygen | 2,864 B | 3,904 B | 6,768 B |
| recompute | ML-DSA-44 | sign | 4,192 B | 5,012 B | 9,204 B |
| recompute | ML-DSA-44 | verify | 2,936 B | 3,732 B | 6,668 B |
| recompute | ML-DSA-65 | keygen | 2,864 B | 6,016 B | 8,880 B |
| recompute | ML-DSA-65 | sign | 4,256 B | 7,373 B | 11,629 B |
| recompute | ML-DSA-65 | verify | 2,960 B | 5,261 B | 8,221 B |
| recompute | ML-DSA-87 | keygen | 2,864 B | 7,520 B | 10,384 B |
| recompute | ML-DSA-87 | sign | 4,320 B | 9,555 B | 13,875 B |
| recompute | ML-DSA-87 | verify | 2,968 B | 7,219 B | 10,187 B |
| balanced | ML-DSA-44 | keygen | 6,968 B | 3,904 B | 10,872 B |
| balanced | ML-DSA-44 | sign | 7,264 B | 5,012 B | 12,276 B |
| balanced | ML-DSA-44 | verify | 7,032 B | 3,732 B | 10,764 B |
| balanced | ML-DSA-65 | keygen | 7,992 B | 6,016 B | 14,008 B |
| balanced | ML-DSA-65 | sign | 9,376 B | 7,373 B | 16,749 B |
| balanced | ML-DSA-65 | verify | 8,080 B | 5,261 B | 13,341 B |
| balanced | ML-DSA-87 | keygen | 10,040 B | 7,520 B | 17,560 B |
| balanced | ML-DSA-87 | sign | 11,488 B | 9,555 B | 21,043 B |
| balanced | ML-DSA-87 | verify | 10,144 B | 7,219 B | 17,363 B |
| secure | ML-DSA-44 | keygen | 2,880 B | 3,904 B | 6,784 B |
| secure | ML-DSA-44 | sign | 4,208 B | 5,012 B | 9,220 B |
| secure | ML-DSA-44 | verify | 3,280 B | 3,732 B | 7,012 B |
| secure | ML-DSA-65 | keygen | 2,880 B | 6,016 B | 8,896 B |
| secure | ML-DSA-65 | sign | 4,264 B | 7,373 B | 11,637 B |
| secure | ML-DSA-65 | verify | 3,304 B | 5,261 B | 8,565 B |
| secure | ML-DSA-87 | keygen | 2,880 B | 7,520 B | 10,400 B |
| secure | ML-DSA-87 | sign | 4,328 B | 9,555 B | 13,883 B |
| secure | ML-DSA-87 | verify | 3,320 B | 7,219 B | 10,539 B |
| recompute-v2 | ML-DSA-44 | keygen | 2,592 B | 3,904 B | 6,496 B |
| recompute-v2 | ML-DSA-44 | sign | 3,112 B | 5,012 B | 8,124 B |
| recompute-v2 | ML-DSA-44 | verify | 2,936 B | 3,732 B | 6,668 B |
| recompute-v2 | ML-DSA-65 | keygen | 2,592 B | 6,016 B | 8,608 B |
| recompute-v2 | ML-DSA-65 | sign | 3,112 B | 7,373 B | 10,485 B |
| recompute-v2 | ML-DSA-65 | verify | 2,960 B | 5,261 B | 8,221 B |
| recompute-v2 | ML-DSA-87 | keygen | 2,592 B | 7,520 B | 10,112 B |
| recompute-v2 | ML-DSA-87 | sign | 3,112 B | 9,555 B | 12,667 B |
| recompute-v2 | ML-DSA-87 | verify | 2,968 B | 7,219 B | 10,187 B |
| secure-v2 | ML-DSA-44 | keygen | 2,616 B | 3,904 B | 6,520 B |
| secure-v2 | ML-DSA-44 | sign | 3,312 B | 5,012 B | 8,324 B |
| secure-v2 | ML-DSA-44 | verify | 3,280 B | 3,732 B | 7,012 B |
| secure-v2 | ML-DSA-65 | keygen | 2,616 B | 6,016 B | 8,632 B |
| secure-v2 | ML-DSA-65 | sign | 3,336 B | 7,373 B | 10,709 B |
| secure-v2 | ML-DSA-65 | verify | 3,304 B | 5,261 B | 8,565 B |
| secure-v2 | ML-DSA-87 | keygen | 2,616 B | 7,520 B | 10,136 B |
| secure-v2 | ML-DSA-87 | sign | 3,352 B | 9,555 B | 12,907 B |
| secure-v2 | ML-DSA-87 | verify | 3,320 B | 7,219 B | 10,539 B |

Caller buffers: keygen = pk + sk + ξ; sign = sk + signature + rnd; verify = pk + signature.

### Code size

Cortex-M4, Thumb-2, clang `-Os`. One parameter set needs Keccak and the helpers (shared with ML-KEM), `mldsa_shared.o` (NTT, μ) and its own object.

| Mode | Parameter set | Keccak and helpers | NTT and μ (mldsa_shared.o) | ML-DSA | Total flash |
| --- | --- | ---: | ---: | ---: | ---: |
| recompute | ML-DSA-44 | 1,300 B | 1,870 B | 5,492 B | 8,662 B |
| recompute | ML-DSA-65 | 1,300 B | 1,870 B | 5,340 B | 8,510 B |
| recompute | ML-DSA-87 | 1,300 B | 1,870 B | 5,396 B | 8,566 B |
| balanced | ML-DSA-44 | 1,300 B | 1,870 B | 5,618 B | 8,788 B |
| balanced | ML-DSA-65 | 1,300 B | 1,870 B | 5,496 B | 8,666 B |
| balanced | ML-DSA-87 | 1,300 B | 1,870 B | 5,548 B | 8,718 B |
| secure | ML-DSA-44 | 1,300 B | 1,870 B | 6,622 B | 9,792 B |
| secure | ML-DSA-65 | 1,300 B | 1,870 B | 6,482 B | 9,652 B |
| secure | ML-DSA-87 | 1,300 B | 1,870 B | 6,570 B | 9,740 B |
| recompute-v2 | ML-DSA-44 | 1,300 B | 1,870 B | 5,602 B | 8,772 B |
| recompute-v2 | ML-DSA-65 | 1,300 B | 1,870 B | 5,490 B | 8,660 B |
| recompute-v2 | ML-DSA-87 | 1,300 B | 1,870 B | 5,528 B | 8,698 B |
| secure-v2 | ML-DSA-44 | 1,300 B | 1,870 B | 6,776 B | 9,946 B |
| secure-v2 | ML-DSA-65 | 1,300 B | 1,870 B | 6,638 B | 9,808 B |
| secure-v2 | ML-DSA-87 | 1,300 B | 1,870 B | 6,704 B | 9,874 B |

Largest functions, ML-DSA-65 object (recompute), Cortex-M4:

| Function | Size |
| --- | ---: |
| `sign_core` | 1,342 B |
| `keygen_core` | 830 B |
| `verify_core` | 818 B |
| `sample_in_ball` | 396 B |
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
| recompute | ML-DSA-44 | keygen | 436 µs | 433 µs | 375 µs | 479 µs | 594 µs |
| recompute | ML-DSA-44 | sign | 4532 µs | 3466 µs | 1280 µs | 11209 µs | 21649 µs |
| recompute | ML-DSA-44 | verify | 473 µs | 477 µs | 422 µs | 497 µs | 525 µs |
| recompute | ML-DSA-65 | keygen | 791 µs | 790 µs | 703 µs | 826 µs | 1151 µs |
| recompute | ML-DSA-65 | sign | 10319 µs | 7451 µs | 2240 µs | 27722 µs | 47473 µs |
| recompute | ML-DSA-65 | verify | 837 µs | 834 µs | 745 µs | 887 µs | 1278 µs |
| recompute | ML-DSA-87 | keygen | 1323 µs | 1332 µs | 1219 µs | 1374 µs | 1514 µs |
| recompute | ML-DSA-87 | sign | 13152 µs | 9039 µs | 4213 µs | 37407 µs | 69388 µs |
| recompute | ML-DSA-87 | verify | 1480 µs | 1468 µs | 1317 µs | 1568 µs | 1955 µs |
| balanced | ML-DSA-44 | keygen | 390 µs | 379 µs | 350 µs | 461 µs | 596 µs |
| balanced | ML-DSA-44 | sign | 2025 µs | 1445 µs | 486 µs | 5153 µs | 10292 µs |
| balanced | ML-DSA-44 | verify | 403 µs | 405 µs | 389 µs | 417 µs | 422 µs |
| balanced | ML-DSA-65 | keygen | 670 µs | 669 µs | 649 µs | 690 µs | 736 µs |
| balanced | ML-DSA-65 | sign | 4000 µs | 3014 µs | 764 µs | 11248 µs | 19617 µs |
| balanced | ML-DSA-65 | verify | 697 µs | 698 µs | 677 µs | 718 µs | 760 µs |
| balanced | ML-DSA-87 | keygen | 1110 µs | 1108 µs | 1088 µs | 1130 µs | 1180 µs |
| balanced | ML-DSA-87 | sign | 4530 µs | 2944 µs | 1274 µs | 12944 µs | 26566 µs |
| balanced | ML-DSA-87 | verify | 1213 µs | 1210 µs | 1151 µs | 1245 µs | 1575 µs |
| secure | ML-DSA-44 | keygen | 802 µs | 795 µs | 723 µs | 848 µs | 1092 µs |
| secure | ML-DSA-44 | sign | 5350 µs | 4322 µs | 2070 µs | 12126 µs | 22367 µs |
| secure | ML-DSA-44 | verify | 469 µs | 470 µs | 440 µs | 489 µs | 548 µs |
| secure | ML-DSA-65 | keygen | 1467 µs | 1463 µs | 1356 µs | 1547 µs | 1751 µs |
| secure | ML-DSA-65 | sign | 11930 µs | 9047 µs | 3727 µs | 29909 µs | 49239 µs |
| secure | ML-DSA-65 | verify | 828 µs | 823 µs | 769 µs | 861 µs | 1101 µs |
| secure | ML-DSA-87 | keygen | 2642 µs | 2605 µs | 2433 µs | 2824 µs | 4593 µs |
| secure | ML-DSA-87 | sign | 15914 µs | 11795 µs | 6830 µs | 39949 µs | 71790 µs |
| secure | ML-DSA-87 | verify | 1449 µs | 1449 µs | 1401 µs | 1490 µs | 1511 µs |
| recompute-v2 | ML-DSA-44 | keygen | 395 µs | 392 µs | 371 µs | 428 µs | 677 µs |
| recompute-v2 | ML-DSA-44 | sign | 5622 µs | 4409 µs | 1845 µs | 13406 µs | 25363 µs |
| recompute-v2 | ML-DSA-44 | verify | 430 µs | 432 µs | 397 µs | 449 µs | 561 µs |
| recompute-v2 | ML-DSA-65 | keygen | 722 µs | 720 µs | 689 µs | 747 µs | 787 µs |
| recompute-v2 | ML-DSA-65 | sign | 12230 µs | 9357 µs | 3061 µs | 32030 µs | 54309 µs |
| recompute-v2 | ML-DSA-65 | verify | 755 µs | 754 µs | 733 µs | 778 µs | 791 µs |
| recompute-v2 | ML-DSA-87 | keygen | 1196 µs | 1195 µs | 1170 µs | 1224 µs | 1301 µs |
| recompute-v2 | ML-DSA-87 | sign | 14762 µs | 10475 µs | 4978 µs | 41554 µs | 73097 µs |
| recompute-v2 | ML-DSA-87 | verify | 1334 µs | 1327 µs | 1267 µs | 1396 µs | 1441 µs |
| secure-v2 | ML-DSA-44 | keygen | 743 µs | 737 µs | 700 µs | 770 µs | 1064 µs |
| secure-v2 | ML-DSA-44 | sign | 6465 µs | 5265 µs | 2529 µs | 14288 µs | 25517 µs |
| secure-v2 | ML-DSA-44 | verify | 436 µs | 438 µs | 417 µs | 449 µs | 470 µs |
| secure-v2 | ML-DSA-65 | keygen | 1331 µs | 1326 µs | 1282 µs | 1357 µs | 1609 µs |
| secure-v2 | ML-DSA-65 | sign | 13950 µs | 11055 µs | 4530 µs | 34309 µs | 57394 µs |
| secure-v2 | ML-DSA-65 | verify | 766 µs | 765 µs | 731 µs | 788 µs | 802 µs |
| secure-v2 | ML-DSA-87 | keygen | 2327 µs | 2329 µs | 2227 µs | 2371 µs | 2397 µs |
| secure-v2 | ML-DSA-87 | sign | 17590 µs | 13249 µs | 7611 µs | 44885 µs | 76604 µs |
| secure-v2 | ML-DSA-87 | verify | 1374 µs | 1375 µs | 1302 µs | 1408 µs | 1723 µs |

Speed of balanced mode relative to recompute (mean time ratio):

| Parameter set | keygen | sign | verify |
| --- | ---: | ---: | ---: |
| ML-DSA-44 | 1.12× | 2.24× | 1.18× |
| ML-DSA-65 | 1.18× | 2.58× | 1.20× |
| ML-DSA-87 | 1.19× | 2.90× | 1.22× |

### Cortex-M4 under QEMU (measured)

Same firmware as for ML-KEM (both algorithms in one image), every ML-DSA vector. Signing instructions vary with the number of rejected attempts: the median is over the database's signing calls, and min and max show the spread.

| Mode | Vectors passed |
| --- | ---: |
| recompute | 4273 of 4273 |
| balanced | 4273 of 4273 |
| secure | 4273 of 4273 |
| recompute-v2 | 4273 of 4273 |
| secure-v2 | 4273 of 4273 |

| Mode | Parameter set | Operation | Stack, measured (gcc) | Worst case (clang) | Instructions (median) | Min | Max |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: |
| recompute | ML-DSA-44 | keygen | 2,808 B | 2,864 B | 6,911,148 | 6,751,364 | 7,124,127 |
| recompute | ML-DSA-44 | sign | 4,096 B | 4,192 B | 58,878,092 | 22,665,973 | 595,686,031 |
| recompute | ML-DSA-44 | verify | 2,880 B | 2,936 B | 8,004,799 | 7,320,987 | 11,463,293 |
| recompute | ML-DSA-65 | keygen | 2,808 B | 2,864 B | 12,443,115 | 12,440,115 | 12,498,990 |
| recompute | ML-DSA-65 | sign | 4,160 B | 4,256 B | 142,961,863 | 1,436,816 | 659,561,683 |
| recompute | ML-DSA-65 | verify | 2,896 B | 2,960 B | 14,013,758 | 13,047,335 | 17,471,452 |
| recompute | ML-DSA-87 | keygen | 2,808 B | 2,864 B | 21,485,731 | 21,219,078 | 21,857,414 |
| recompute | ML-DSA-87 | sign | 4,224 B | 4,320 B | 185,477,672 | 27,565,323 | 668,755,604 |
| recompute | ML-DSA-87 | verify | 2,912 B | 2,968 B | 24,382,921 | 23,132,446 | 27,842,615 |
| balanced | ML-DSA-44 | keygen | 6,904 B | 6,968 B | 6,549,960 | 6,390,160 | 6,763,000 |
| balanced | ML-DSA-44 | sign | 7,184 B | 7,264 B | 27,245,700 | 9,138,880 | 664,783,240 |
| balanced | ML-DSA-44 | verify | 6,968 B | 7,032 B | 7,531,880 | 6,848,040 | 10,990,720 |
| balanced | ML-DSA-65 | keygen | 7,928 B | 7,992 B | 11,704,640 | 11,701,680 | 11,760,560 |
| balanced | ML-DSA-65 | sign | 9,288 B | 9,376 B | 64,020,880 | 14,413,680 | 606,352,360 |
| balanced | ML-DSA-65 | verify | 8,008 B | 8,080 B | 13,028,360 | 12,061,760 | 16,486,360 |
| balanced | ML-DSA-87 | keygen | 9,976 B | 10,040 B | 19,969,600 | 19,702,920 | 20,341,320 |
| balanced | ML-DSA-87 | sign | 11,400 B | 11,488 B | 71,817,500 | 1,723,720 | 626,478,120 |
| balanced | ML-DSA-87 | verify | 10,072 B | 10,144 B | 22,449,080 | 21,198,440 | 25,909,120 |
| secure | ML-DSA-44 | keygen | 2,824 B | 2,880 B | 12,914,348 | 12,754,124 | 13,127,287 |
| secure | ML-DSA-44 | sign | 4,128 B | 4,208 B | 72,170,382 | 35,950,204 | 609,119,568 |
| secure | ML-DSA-44 | verify | 3,184 B | 3,280 B | 8,015,278 | 7,331,506 | 11,473,772 |
| secure | ML-DSA-65 | keygen | 2,824 B | 2,880 B | 23,354,064 | 23,350,864 | 23,409,979 |
| secure | ML-DSA-65 | sign | 4,192 B | 4,264 B | 166,715,008 | 4,011,318 | 662,684,211 |
| secure | ML-DSA-65 | verify | 3,200 B | 3,304 B | 14,032,476 | 13,065,973 | 17,490,130 |
| secure | ML-DSA-87 | keygen | 2,824 B | 2,880 B | 41,286,511 | 41,018,578 | 41,657,714 |
| secure | ML-DSA-87 | sign | 4,256 B | 4,328 B | 228,029,217 | 35,316 | 671,007,259 |
| secure | ML-DSA-87 | verify | 3,216 B | 3,320 B | 24,415,998 | 23,165,523 | 27,875,692 |
| recompute-v2 | ML-DSA-44 | keygen | 2,528 B | 2,592 B | 6,912,211 | 6,752,395 | 7,125,272 |
| recompute-v2 | ML-DSA-44 | sign | 3,024 B | 3,112 B | 80,989,198 | 1,694,929 | 636,678,027 |
| recompute-v2 | ML-DSA-44 | verify | 2,880 B | 2,936 B | 8,006,360 | 7,322,452 | 11,465,546 |
| recompute-v2 | ML-DSA-65 | keygen | 2,528 B | 2,592 B | 12,446,764 | 12,443,804 | 12,502,690 |
| recompute-v2 | ML-DSA-65 | sign | 3,024 B | 3,112 B | 178,892,769 | 4,349,834 | 665,928,352 |
| recompute-v2 | ML-DSA-65 | verify | 2,896 B | 2,960 B | 14,016,561 | 13,049,864 | 17,474,907 |
| recompute-v2 | ML-DSA-87 | keygen | 2,528 B | 2,592 B | 21,489,688 | 21,223,002 | 21,861,426 |
| recompute-v2 | ML-DSA-87 | sign | 3,024 B | 3,112 B | 197,360,336 | 2,713,071 | 659,447,144 |
| recompute-v2 | ML-DSA-87 | verify | 2,912 B | 2,968 B | 24,387,758 | 23,137,033 | 27,848,144 |
| secure-v2 | ML-DSA-44 | keygen | 2,576 B | 2,616 B | 12,914,048 | 12,753,844 | 13,126,967 |
| secure-v2 | ML-DSA-44 | sign | 3,256 B | 3,312 B | 96,439,276 | 29,740,745 | 664,585,581 |
| secure-v2 | ML-DSA-44 | verify | 3,184 B | 3,280 B | 8,015,278 | 7,331,506 | 11,473,772 |
| secure-v2 | ML-DSA-65 | keygen | 2,576 B | 2,616 B | 23,355,304 | 23,352,064 | 23,411,218 |
| secure-v2 | ML-DSA-65 | sign | 3,272 B | 3,336 B | 205,715,148 | 4,154,024 | 670,144,185 |
| secure-v2 | ML-DSA-65 | verify | 3,200 B | 3,304 B | 14,032,476 | 13,065,933 | 17,490,130 |
| secure-v2 | ML-DSA-87 | keygen | 2,576 B | 2,616 B | 41,286,231 | 41,018,258 | 41,657,474 |
| secure-v2 | ML-DSA-87 | sign | 3,288 B | 3,352 B | 241,370,262 | 1,567,363 | 669,708,709 |
| secure-v2 | ML-DSA-87 | verify | 3,216 B | 3,320 B | 24,415,998 | 23,165,523 | 27,875,652 |

Linked flash in the firmware (gcc, `--gc-sections`), ML-DSA parts:

| Part | Flash |
| --- | ---: |
| `fwlib_common` | 1,956 B |
| `fwlib_mldsa_common` | 1,664 B |
| `fwlib_rec_mldsa44` | 3,910 B |
| `fwlib_rec_mldsa65` | 3,848 B |
| `fwlib_rec_mldsa87` | 3,898 B |

### V1 and V2 (`MLDSA_VERSION`)

V2 (`-DMLDSA_VERSION=2`, libraries `pqc_v2` and `pqc_v2_secure`) keeps the challenge c as two 32-byte bit masks instead of its 1 KB NTT form, computes c·s2 and c·t0 one coefficient at a time, writes the hints straight into the signature buffer, and keeps the key-generation seeds out of the caller's frame. Outputs are byte-identical to V1; the price is signing time. Only the recompute and secure modes have a V2.

| Parameter set | Pair | KPI | Operation | V1 | V2 | V2 / V1 |
| --- | --- | --- | --- | ---: | ---: | ---: |
| ML-DSA-44 | recompute → recompute-v2 | Worst-case stack, Cortex-M4 | keygen | 2,864 B | 2,592 B | 0.91× |
| ML-DSA-44 | recompute → recompute-v2 | Worst-case stack, Cortex-M4 | sign | 4,192 B | 3,112 B | 0.74× |
| ML-DSA-44 | recompute → recompute-v2 | Worst-case stack, Cortex-M4 | verify | 2,936 B | 2,936 B | 1.00× |
| ML-DSA-44 | recompute → recompute-v2 | Peak stack, Cortex-M4 under QEMU | keygen | 2,808 B | 2,528 B | 0.90× |
| ML-DSA-44 | recompute → recompute-v2 | Peak stack, Cortex-M4 under QEMU | sign | 4,096 B | 3,024 B | 0.74× |
| ML-DSA-44 | recompute → recompute-v2 | Peak stack, Cortex-M4 under QEMU | verify | 2,880 B | 2,880 B | 1.00× |
| ML-DSA-44 | recompute → recompute-v2 | Instructions, Cortex-M4 under QEMU | sign | 58,878,092 | 80,989,198 | 1.38× |
| ML-DSA-44 | recompute → recompute-v2 | Mean time, host | sign | 4532 µs | 5622 µs | 1.24× |
| ML-DSA-44 | recompute → recompute-v2 | Code size, Cortex-M4 | all | 8,662 B | 8,772 B | 1.01× |
| ML-DSA-44 | secure → secure-v2 | Worst-case stack, Cortex-M4 | keygen | 2,880 B | 2,616 B | 0.91× |
| ML-DSA-44 | secure → secure-v2 | Worst-case stack, Cortex-M4 | sign | 4,208 B | 3,312 B | 0.79× |
| ML-DSA-44 | secure → secure-v2 | Worst-case stack, Cortex-M4 | verify | 3,280 B | 3,280 B | 1.00× |
| ML-DSA-44 | secure → secure-v2 | Peak stack, Cortex-M4 under QEMU | keygen | 2,824 B | 2,576 B | 0.91× |
| ML-DSA-44 | secure → secure-v2 | Peak stack, Cortex-M4 under QEMU | sign | 4,128 B | 3,256 B | 0.79× |
| ML-DSA-44 | secure → secure-v2 | Peak stack, Cortex-M4 under QEMU | verify | 3,184 B | 3,184 B | 1.00× |
| ML-DSA-44 | secure → secure-v2 | Instructions, Cortex-M4 under QEMU | sign | 72,170,382 | 96,439,276 | 1.34× |
| ML-DSA-44 | secure → secure-v2 | Mean time, host | sign | 5350 µs | 6465 µs | 1.21× |
| ML-DSA-44 | secure → secure-v2 | Code size, Cortex-M4 | all | 9,792 B | 9,946 B | 1.02× |
| ML-DSA-65 | recompute → recompute-v2 | Worst-case stack, Cortex-M4 | keygen | 2,864 B | 2,592 B | 0.91× |
| ML-DSA-65 | recompute → recompute-v2 | Worst-case stack, Cortex-M4 | sign | 4,256 B | 3,112 B | 0.73× |
| ML-DSA-65 | recompute → recompute-v2 | Worst-case stack, Cortex-M4 | verify | 2,960 B | 2,960 B | 1.00× |
| ML-DSA-65 | recompute → recompute-v2 | Peak stack, Cortex-M4 under QEMU | keygen | 2,808 B | 2,528 B | 0.90× |
| ML-DSA-65 | recompute → recompute-v2 | Peak stack, Cortex-M4 under QEMU | sign | 4,160 B | 3,024 B | 0.73× |
| ML-DSA-65 | recompute → recompute-v2 | Peak stack, Cortex-M4 under QEMU | verify | 2,896 B | 2,896 B | 1.00× |
| ML-DSA-65 | recompute → recompute-v2 | Instructions, Cortex-M4 under QEMU | sign | 142,961,863 | 178,892,769 | 1.25× |
| ML-DSA-65 | recompute → recompute-v2 | Mean time, host | sign | 10319 µs | 12230 µs | 1.19× |
| ML-DSA-65 | recompute → recompute-v2 | Code size, Cortex-M4 | all | 8,510 B | 8,660 B | 1.02× |
| ML-DSA-65 | secure → secure-v2 | Worst-case stack, Cortex-M4 | keygen | 2,880 B | 2,616 B | 0.91× |
| ML-DSA-65 | secure → secure-v2 | Worst-case stack, Cortex-M4 | sign | 4,264 B | 3,336 B | 0.78× |
| ML-DSA-65 | secure → secure-v2 | Worst-case stack, Cortex-M4 | verify | 3,304 B | 3,304 B | 1.00× |
| ML-DSA-65 | secure → secure-v2 | Peak stack, Cortex-M4 under QEMU | keygen | 2,824 B | 2,576 B | 0.91× |
| ML-DSA-65 | secure → secure-v2 | Peak stack, Cortex-M4 under QEMU | sign | 4,192 B | 3,272 B | 0.78× |
| ML-DSA-65 | secure → secure-v2 | Peak stack, Cortex-M4 under QEMU | verify | 3,200 B | 3,200 B | 1.00× |
| ML-DSA-65 | secure → secure-v2 | Instructions, Cortex-M4 under QEMU | sign | 166,715,008 | 205,715,148 | 1.23× |
| ML-DSA-65 | secure → secure-v2 | Mean time, host | sign | 11930 µs | 13950 µs | 1.17× |
| ML-DSA-65 | secure → secure-v2 | Code size, Cortex-M4 | all | 9,652 B | 9,808 B | 1.02× |
| ML-DSA-87 | recompute → recompute-v2 | Worst-case stack, Cortex-M4 | keygen | 2,864 B | 2,592 B | 0.91× |
| ML-DSA-87 | recompute → recompute-v2 | Worst-case stack, Cortex-M4 | sign | 4,320 B | 3,112 B | 0.72× |
| ML-DSA-87 | recompute → recompute-v2 | Worst-case stack, Cortex-M4 | verify | 2,968 B | 2,968 B | 1.00× |
| ML-DSA-87 | recompute → recompute-v2 | Peak stack, Cortex-M4 under QEMU | keygen | 2,808 B | 2,528 B | 0.90× |
| ML-DSA-87 | recompute → recompute-v2 | Peak stack, Cortex-M4 under QEMU | sign | 4,224 B | 3,024 B | 0.72× |
| ML-DSA-87 | recompute → recompute-v2 | Peak stack, Cortex-M4 under QEMU | verify | 2,912 B | 2,912 B | 1.00× |
| ML-DSA-87 | recompute → recompute-v2 | Instructions, Cortex-M4 under QEMU | sign | 185,477,672 | 197,360,336 | 1.06× |
| ML-DSA-87 | recompute → recompute-v2 | Mean time, host | sign | 13152 µs | 14762 µs | 1.12× |
| ML-DSA-87 | recompute → recompute-v2 | Code size, Cortex-M4 | all | 8,566 B | 8,698 B | 1.02× |
| ML-DSA-87 | secure → secure-v2 | Worst-case stack, Cortex-M4 | keygen | 2,880 B | 2,616 B | 0.91× |
| ML-DSA-87 | secure → secure-v2 | Worst-case stack, Cortex-M4 | sign | 4,328 B | 3,352 B | 0.77× |
| ML-DSA-87 | secure → secure-v2 | Worst-case stack, Cortex-M4 | verify | 3,320 B | 3,320 B | 1.00× |
| ML-DSA-87 | secure → secure-v2 | Peak stack, Cortex-M4 under QEMU | keygen | 2,824 B | 2,576 B | 0.91× |
| ML-DSA-87 | secure → secure-v2 | Peak stack, Cortex-M4 under QEMU | sign | 4,256 B | 3,288 B | 0.77× |
| ML-DSA-87 | secure → secure-v2 | Peak stack, Cortex-M4 under QEMU | verify | 3,216 B | 3,216 B | 1.00× |
| ML-DSA-87 | secure → secure-v2 | Instructions, Cortex-M4 under QEMU | sign | 228,029,217 | 241,370,262 | 1.06× |
| ML-DSA-87 | secure → secure-v2 | Mean time, host | sign | 15914 µs | 17590 µs | 1.11× |
| ML-DSA-87 | secure → secure-v2 | Code size, Cortex-M4 | all | 9,740 B | 9,874 B | 1.01× |

### Cost of the secure build (ML-DSA-65)

`MLDSA_SECURE=1` adds verify-after-sign (every signature is verified, with t1 recomputed from the secret key, before it is released), hardened verification, a key-pair consistency check after key generation, control-flow counters, shuffling and random delays (`src/mldsa/mldsa_secure.h`).

| KPI | Operation | Baseline | Secure | Ratio |
| --- | --- | ---: | ---: | ---: |
| Worst-case stack, Cortex-M4 | keygen | 2,864 B | 2,880 B | 1.01× |
| Worst-case stack, Cortex-M4 | sign | 4,256 B | 4,264 B | 1.00× |
| Worst-case stack, Cortex-M4 | verify | 2,960 B | 3,304 B | 1.12× |
| Instructions, Cortex-M4 under QEMU | keygen | 12,443,115 | 23,354,064 | 1.88× |
| Instructions, Cortex-M4 under QEMU | sign | 142,961,863 | 166,715,008 | 1.17× |
| Instructions, Cortex-M4 under QEMU | verify | 14,013,758 | 14,032,476 | 1.00× |
| Mean time, host | keygen | 791 µs | 1467 µs | 1.85× |
| Mean time, host | sign | 10319 µs | 11930 µs | 1.16× |
| Mean time, host | verify | 837 µs | 828 µs | 0.99× |
| Code size, Cortex-M4 (clang objects) | all | 8,510 B | 9,652 B | 1.13× |

## Method

- **Builds:** host objects use gcc 13.3.0 with `-Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -fstack-usage` (CMake, Linux x86_64); the Cortex-M4 objects use clang `--target=thumbv7em-none-eabi -mcpu=cortex-m4 -Os` with a stub `string.h`. They are compiled, not linked or run.
- **Code size** is code plus read-only data (constant tables and unwind tables), read from the section headers with `llvm-objdump -h`.
- **Host stack figures** come from running the code. **Cortex-M4 figures** come from static analysis of the object code and are upper bounds.
- **Timing** varies with machine load. Compare runs on the same machine, and use the medians.
- **Cortex-M4 under QEMU:** measured, but QEMU counts instructions, not cycles. Real cycle counts need a board (DWT cycle counter); the same firmware protocol works over a board's UART with `tools/qemu_runner.py --serial`.
- **Machine-readable copy:** `report/kpi.json` has every figure, for tracking across commits.
