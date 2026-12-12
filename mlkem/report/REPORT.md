# Low-memory ML-KEM: test report

**Verdict: PASS.** [recompute] 10830/10830 passed, 0 failed; [balanced] 10830/10830 passed, 0 failed. Unit tests: 18 passed, 0 failed. Constant-time check: 0 secret-dependent branches or memory indexes reported.

| Item | Value |
| --- | --- |
| Generated | 2026-12-12 22:29 UTC |
| Repository commit | `894f1db` (report generated from the working tree) |
| Compiler | GNU 13.3.0 |
| Flags | `-Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -fstack-usage` |
| Host | Linux x86_64 |
| Test vectors | 10830 vectors from `mlkem_vectors.sqlite` (SHA-256 `943bdde69e88b22b…`) |

The library implements the streamed design of the design document "Low-memory ML-KEM in C for embedded devices". Two builds were tested:

- **recompute** (default, `MLKEM_RECOMPUTE_R=1`): r̂ is regenerated for every output polynomial; two polynomial buffers.
- **balanced** (`MLKEM_RECOMPUTE_R=0`): r̂ is stored once, 12-bit packed; one polynomial buffer plus 384·k bytes.

## Unit tests

```
SHA3-256(empty)                                            PASS
SHAKE128(empty) first 16 bytes                             PASS
SHA3-256(512 B), absorbed in 512-byte chunks               PASS
SHA3-256(512 B), absorbed in 1-byte chunks                 PASS
SHA3-256(512 B), absorbed in 37-byte chunks                PASS
SHA3-512(512 B)                                            PASS
SHAKE128(512 B), 200 bytes (crosses a block)               PASS
SHAKE256(512 B), 300 bytes (crosses two blocks)            PASS
zetas[i] = 17^BitRev7(i) * 2^16 mod q, centered            PASS
barrett_reduce: all int16 inputs, centered and correct     PASS
montgomery_reduce: sampled over (-q*2^15, q*2^15)          PASS
Compress/Decompress d=1, all inputs exhaustively           PASS
Compress/Decompress d=4, all inputs exhaustively           PASS
Compress/Decompress d=5, all inputs exhaustively           PASS
Compress/Decompress d=10, all inputs exhaustively          PASS
Compress/Decompress d=11, all inputs exhaustively          PASS
NTT then inverse NTT = x * R (200 random polynomials)      PASS
NTT-domain product = negacyclic schoolbook product (200)   PASS
unit tests: 18 passed, 0 failed
```

## Mode: recompute

All vectors passed: **10830 of 10830 vectors passed, 0 failed** (4.3 s).

### Results by source, parameter set and operation

| Source | Parameter set | Operation | Expected | Tests | Passed | Failed |
| --- | --- | --- | --- | ---: | ---: | ---: |
| NIST ACVP-Server | ML-KEM-512 | encaps | valid | 50 | 50 | 0 |
| NIST ACVP-Server | ML-KEM-768 | encaps | valid | 50 | 50 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | encaps | valid | 50 | 50 | 0 |
| NIST ACVP-Server | ML-KEM-512 | decaps | valid | 52 | 52 | 0 |
| NIST ACVP-Server | ML-KEM-768 | decaps | valid | 52 | 52 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | decaps | valid | 52 | 52 | 0 |
| NIST ACVP-Server | ML-KEM-512 | dk_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-512 | dk_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-512 | ek_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-512 | ek_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-768 | dk_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-768 | dk_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-768 | ek_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-768 | ek_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | dk_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | dk_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | ek_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | ek_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-512 | keygen | valid | 25 | 25 | 0 |
| NIST ACVP-Server | ML-KEM-768 | keygen | valid | 25 | 25 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | keygen | valid | 25 | 25 | 0 |
| C2SP CCTV | ML-KEM-512 | decaps | valid | 2 | 2 | 0 |
| C2SP CCTV | ML-KEM-512 | encaps | valid | 1 | 1 | 0 |
| C2SP CCTV | ML-KEM-512 | ek_check | invalid | 775 | 775 | 0 |
| C2SP CCTV | ML-KEM-768 | decaps | valid | 2 | 2 | 0 |
| C2SP CCTV | ML-KEM-768 | encaps | valid | 1 | 1 | 0 |
| C2SP CCTV | ML-KEM-768 | ek_check | invalid | 780 | 780 | 0 |
| C2SP CCTV | ML-KEM-1024 | decaps | valid | 2 | 2 | 0 |
| C2SP CCTV | ML-KEM-1024 | encaps | valid | 1 | 1 | 0 |
| C2SP CCTV | ML-KEM-1024 | ek_check | invalid | 1040 | 1040 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | encaps | invalid | 136 | 136 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | encaps | valid | 133 | 133 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | keygen | valid | 100 | 100 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | decaps | valid | 165 | 165 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | decaps | invalid | 46 | 46 | 0 |
| C2SP Wycheproof | ML-KEM-512 | encaps | invalid | 128 | 128 | 0 |
| C2SP Wycheproof | ML-KEM-512 | encaps | valid | 133 | 133 | 0 |
| C2SP Wycheproof | ML-KEM-512 | keygen | valid | 100 | 100 | 0 |
| C2SP Wycheproof | ML-KEM-512 | decaps | valid | 163 | 163 | 0 |
| C2SP Wycheproof | ML-KEM-512 | decaps | invalid | 46 | 46 | 0 |
| C2SP Wycheproof | ML-KEM-768 | encaps | invalid | 132 | 132 | 0 |
| C2SP Wycheproof | ML-KEM-768 | encaps | valid | 133 | 133 | 0 |
| C2SP Wycheproof | ML-KEM-768 | keygen | valid | 100 | 100 | 0 |
| C2SP Wycheproof | ML-KEM-768 | decaps | valid | 164 | 164 | 0 |
| C2SP Wycheproof | ML-KEM-768 | decaps | invalid | 46 | 46 | 0 |
| post-quantum-cryptography KAT | ML-KEM-512 | full | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-512 | decaps | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-768 | full | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-768 | decaps | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-1024 | full | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-1024 | decaps | valid | 1000 | 1000 | 0 |
| **Total** | | | | **10830** | **10830** | **0** |

60 invalid vectors were rejected by the test harness rather than the library: their seed or message has the wrong length, and the library API takes fixed 32-byte d, z and m, so such inputs cannot be passed to it.

### Failures

None.

Stack, RAM, code size and speed are in the KPI report (KPI.md).

## Mode: balanced

All vectors passed: **10830 of 10830 vectors passed, 0 failed** (4.0 s).

### Results by source, parameter set and operation

| Source | Parameter set | Operation | Expected | Tests | Passed | Failed |
| --- | --- | --- | --- | ---: | ---: | ---: |
| NIST ACVP-Server | ML-KEM-512 | encaps | valid | 50 | 50 | 0 |
| NIST ACVP-Server | ML-KEM-768 | encaps | valid | 50 | 50 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | encaps | valid | 50 | 50 | 0 |
| NIST ACVP-Server | ML-KEM-512 | decaps | valid | 52 | 52 | 0 |
| NIST ACVP-Server | ML-KEM-768 | decaps | valid | 52 | 52 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | decaps | valid | 52 | 52 | 0 |
| NIST ACVP-Server | ML-KEM-512 | dk_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-512 | dk_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-512 | ek_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-512 | ek_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-768 | dk_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-768 | dk_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-768 | ek_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-768 | ek_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | dk_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | dk_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | ek_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | ek_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-512 | keygen | valid | 25 | 25 | 0 |
| NIST ACVP-Server | ML-KEM-768 | keygen | valid | 25 | 25 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | keygen | valid | 25 | 25 | 0 |
| C2SP CCTV | ML-KEM-512 | decaps | valid | 2 | 2 | 0 |
| C2SP CCTV | ML-KEM-512 | encaps | valid | 1 | 1 | 0 |
| C2SP CCTV | ML-KEM-512 | ek_check | invalid | 775 | 775 | 0 |
| C2SP CCTV | ML-KEM-768 | decaps | valid | 2 | 2 | 0 |
| C2SP CCTV | ML-KEM-768 | encaps | valid | 1 | 1 | 0 |
| C2SP CCTV | ML-KEM-768 | ek_check | invalid | 780 | 780 | 0 |
| C2SP CCTV | ML-KEM-1024 | decaps | valid | 2 | 2 | 0 |
| C2SP CCTV | ML-KEM-1024 | encaps | valid | 1 | 1 | 0 |
| C2SP CCTV | ML-KEM-1024 | ek_check | invalid | 1040 | 1040 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | encaps | invalid | 136 | 136 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | encaps | valid | 133 | 133 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | keygen | valid | 100 | 100 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | decaps | valid | 165 | 165 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | decaps | invalid | 46 | 46 | 0 |
| C2SP Wycheproof | ML-KEM-512 | encaps | invalid | 128 | 128 | 0 |
| C2SP Wycheproof | ML-KEM-512 | encaps | valid | 133 | 133 | 0 |
| C2SP Wycheproof | ML-KEM-512 | keygen | valid | 100 | 100 | 0 |
| C2SP Wycheproof | ML-KEM-512 | decaps | valid | 163 | 163 | 0 |
| C2SP Wycheproof | ML-KEM-512 | decaps | invalid | 46 | 46 | 0 |
| C2SP Wycheproof | ML-KEM-768 | encaps | invalid | 132 | 132 | 0 |
| C2SP Wycheproof | ML-KEM-768 | encaps | valid | 133 | 133 | 0 |
| C2SP Wycheproof | ML-KEM-768 | keygen | valid | 100 | 100 | 0 |
| C2SP Wycheproof | ML-KEM-768 | decaps | valid | 164 | 164 | 0 |
| C2SP Wycheproof | ML-KEM-768 | decaps | invalid | 46 | 46 | 0 |
| post-quantum-cryptography KAT | ML-KEM-512 | full | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-512 | decaps | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-768 | full | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-768 | decaps | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-1024 | full | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-1024 | decaps | valid | 1000 | 1000 | 0 |
| **Total** | | | | **10830** | **10830** | **0** |

60 invalid vectors were rejected by the test harness rather than the library: their seed or message has the wrong length, and the library API takes fixed 32-byte d, z and m, so such inputs cannot be passed to it.

### Failures

None.

Stack, RAM, code size and speed are in the KPI report (KPI.md).

## Cortex-M4 (QEMU mps2-an386), mode: recompute

All vectors passed: **10830 of 10830 vectors passed, 0 failed** (20 s).

Firmware: `mlkem-fw; mode=recompute; link=batch; compiler=gcc 13.2.1 20231009; cflags=-mcpu=cortex-m4 -mthumb -mfloat-abi=soft -Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -ffunction-sections -fdata-sections -fstack-usage; ticks=SysTick at 25 MHz under QEMU -icount (instruction count)`.

| Source | Parameter set | Operation | Expected | Tests | Passed | Failed |
| --- | --- | --- | --- | ---: | ---: | ---: |
| NIST ACVP-Server | ML-KEM-512 | encaps | valid | 50 | 50 | 0 |
| NIST ACVP-Server | ML-KEM-768 | encaps | valid | 50 | 50 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | encaps | valid | 50 | 50 | 0 |
| NIST ACVP-Server | ML-KEM-512 | decaps | valid | 52 | 52 | 0 |
| NIST ACVP-Server | ML-KEM-768 | decaps | valid | 52 | 52 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | decaps | valid | 52 | 52 | 0 |
| NIST ACVP-Server | ML-KEM-512 | dk_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-512 | dk_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-512 | ek_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-512 | ek_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-768 | dk_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-768 | dk_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-768 | ek_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-768 | ek_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | dk_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | dk_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | ek_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | ek_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-512 | keygen | valid | 25 | 25 | 0 |
| NIST ACVP-Server | ML-KEM-768 | keygen | valid | 25 | 25 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | keygen | valid | 25 | 25 | 0 |
| C2SP CCTV | ML-KEM-512 | decaps | valid | 2 | 2 | 0 |
| C2SP CCTV | ML-KEM-512 | encaps | valid | 1 | 1 | 0 |
| C2SP CCTV | ML-KEM-512 | ek_check | invalid | 775 | 775 | 0 |
| C2SP CCTV | ML-KEM-768 | decaps | valid | 2 | 2 | 0 |
| C2SP CCTV | ML-KEM-768 | encaps | valid | 1 | 1 | 0 |
| C2SP CCTV | ML-KEM-768 | ek_check | invalid | 780 | 780 | 0 |
| C2SP CCTV | ML-KEM-1024 | decaps | valid | 2 | 2 | 0 |
| C2SP CCTV | ML-KEM-1024 | encaps | valid | 1 | 1 | 0 |
| C2SP CCTV | ML-KEM-1024 | ek_check | invalid | 1040 | 1040 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | encaps | invalid | 136 | 136 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | encaps | valid | 133 | 133 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | keygen | valid | 100 | 100 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | decaps | valid | 165 | 165 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | decaps | invalid | 46 | 46 | 0 |
| C2SP Wycheproof | ML-KEM-512 | encaps | invalid | 128 | 128 | 0 |
| C2SP Wycheproof | ML-KEM-512 | encaps | valid | 133 | 133 | 0 |
| C2SP Wycheproof | ML-KEM-512 | keygen | valid | 100 | 100 | 0 |
| C2SP Wycheproof | ML-KEM-512 | decaps | valid | 163 | 163 | 0 |
| C2SP Wycheproof | ML-KEM-512 | decaps | invalid | 46 | 46 | 0 |
| C2SP Wycheproof | ML-KEM-768 | encaps | invalid | 132 | 132 | 0 |
| C2SP Wycheproof | ML-KEM-768 | encaps | valid | 133 | 133 | 0 |
| C2SP Wycheproof | ML-KEM-768 | keygen | valid | 100 | 100 | 0 |
| C2SP Wycheproof | ML-KEM-768 | decaps | valid | 164 | 164 | 0 |
| C2SP Wycheproof | ML-KEM-768 | decaps | invalid | 46 | 46 | 0 |
| post-quantum-cryptography KAT | ML-KEM-512 | full | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-512 | decaps | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-768 | full | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-768 | decaps | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-1024 | full | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-1024 | decaps | valid | 1000 | 1000 | 0 |
| **Total** | | | | **10830** | **10830** | **0** |

60 invalid vectors were rejected by the runner rather than the library (seed or message of the wrong length; the API takes fixed 32-byte inputs).

### Failures

None.

### On-target KPIs

Peak stack measured on the target: stack painted before each call, measurement overhead (64 B) subtracted. Instructions per call: SysTick under QEMU `-icount`, calibrated at 0.0250 ticks per instruction. Instruction counts are not cycle counts: on a real Cortex-M4, loads, multiplies, taken branches and flash wait states add cycles.

| Parameter set | Operation | Stack | Instructions (median) | Min | Max | Calls |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| ML-KEM-512 | keygen | 944 B | 1,741,734 | 1,739,533 | 1,798,699 | 1320 |
| ML-KEM-512 | encaps | 1,592 B | 2,337,673 | 2,335,513 | 2,394,639 | 1184 |
| ML-KEM-512 | decaps | 1,696 B | 2,794,759 | 2,792,599 | 2,851,765 | 2217 |
| ML-KEM-512 | check_ek | 0 B | 5,400 | 5,400 | 5,440 | 10 |
| ML-KEM-512 | check_dk | 368 B | 341,794 | 341,754 | 341,794 | 10 |
| ML-KEM-768 | keygen | 936 B | 2,815,561 | 2,811,681 | 2,925,292 | 1321 |
| ML-KEM-768 | encaps | 1,584 B | 3,715,251 | 3,711,371 | 3,826,222 | 1184 |
| ML-KEM-768 | decaps | 1,688 B | 4,377,357 | 4,373,437 | 4,488,288 | 2218 |
| ML-KEM-768 | check_ek | 0 B | 8,120 | 8,080 | 8,120 | 10 |
| ML-KEM-768 | check_dk | 368 B | 511,251 | 511,251 | 511,291 | 10 |
| ML-KEM-1024 | keygen | 936 B | 4,501,570 | 4,495,889 | 4,612,021 | 1322 |
| ML-KEM-1024 | encaps | 1,584 B | 5,976,677 | 5,971,037 | 6,087,448 | 1184 |
| ML-KEM-1024 | decaps | 1,688 B | 6,850,685 | 6,845,044 | 6,961,296 | 2219 |
| ML-KEM-1024 | check_ek | 0 B | 10,801 | 10,761 | 10,801 | 10 |
| ML-KEM-1024 | check_dk | 368 B | 680,748 | 680,708 | 680,748 | 10 |

Linked code size (linker map, `--gc-sections`). `firmware` is the test harness, not part of the library:

| Part | Flash | Static RAM |
| --- | ---: | ---: |
| `firmware` | 1,858 B | 21,104 B |
| `fwlib_common` | 1,956 B | 0 B |
| `fwlib_rec_1024` | 2,948 B | 0 B |
| `fwlib_rec_512` | 3,128 B | 0 B |
| `fwlib_rec_768` | 2,944 B | 0 B |
| `libc` | 788 B | 0 B |

## Cortex-M4 (QEMU mps2-an386), mode: balanced

All vectors passed: **10830 of 10830 vectors passed, 0 failed** (19 s).

Firmware: `mlkem-fw; mode=balanced; link=batch; compiler=gcc 13.2.1 20231009; cflags=-mcpu=cortex-m4 -mthumb -mfloat-abi=soft -Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -ffunction-sections -fdata-sections -fstack-usage; ticks=SysTick at 25 MHz under QEMU -icount (instruction count)`.

| Source | Parameter set | Operation | Expected | Tests | Passed | Failed |
| --- | --- | --- | --- | ---: | ---: | ---: |
| NIST ACVP-Server | ML-KEM-512 | encaps | valid | 50 | 50 | 0 |
| NIST ACVP-Server | ML-KEM-768 | encaps | valid | 50 | 50 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | encaps | valid | 50 | 50 | 0 |
| NIST ACVP-Server | ML-KEM-512 | decaps | valid | 52 | 52 | 0 |
| NIST ACVP-Server | ML-KEM-768 | decaps | valid | 52 | 52 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | decaps | valid | 52 | 52 | 0 |
| NIST ACVP-Server | ML-KEM-512 | dk_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-512 | dk_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-512 | ek_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-512 | ek_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-768 | dk_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-768 | dk_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-768 | ek_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-768 | ek_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | dk_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | dk_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | ek_check | invalid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | ek_check | valid | 10 | 10 | 0 |
| NIST ACVP-Server | ML-KEM-512 | keygen | valid | 25 | 25 | 0 |
| NIST ACVP-Server | ML-KEM-768 | keygen | valid | 25 | 25 | 0 |
| NIST ACVP-Server | ML-KEM-1024 | keygen | valid | 25 | 25 | 0 |
| C2SP CCTV | ML-KEM-512 | decaps | valid | 2 | 2 | 0 |
| C2SP CCTV | ML-KEM-512 | encaps | valid | 1 | 1 | 0 |
| C2SP CCTV | ML-KEM-512 | ek_check | invalid | 775 | 775 | 0 |
| C2SP CCTV | ML-KEM-768 | decaps | valid | 2 | 2 | 0 |
| C2SP CCTV | ML-KEM-768 | encaps | valid | 1 | 1 | 0 |
| C2SP CCTV | ML-KEM-768 | ek_check | invalid | 780 | 780 | 0 |
| C2SP CCTV | ML-KEM-1024 | decaps | valid | 2 | 2 | 0 |
| C2SP CCTV | ML-KEM-1024 | encaps | valid | 1 | 1 | 0 |
| C2SP CCTV | ML-KEM-1024 | ek_check | invalid | 1040 | 1040 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | encaps | invalid | 136 | 136 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | encaps | valid | 133 | 133 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | keygen | valid | 100 | 100 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | decaps | valid | 165 | 165 | 0 |
| C2SP Wycheproof | ML-KEM-1024 | decaps | invalid | 46 | 46 | 0 |
| C2SP Wycheproof | ML-KEM-512 | encaps | invalid | 128 | 128 | 0 |
| C2SP Wycheproof | ML-KEM-512 | encaps | valid | 133 | 133 | 0 |
| C2SP Wycheproof | ML-KEM-512 | keygen | valid | 100 | 100 | 0 |
| C2SP Wycheproof | ML-KEM-512 | decaps | valid | 163 | 163 | 0 |
| C2SP Wycheproof | ML-KEM-512 | decaps | invalid | 46 | 46 | 0 |
| C2SP Wycheproof | ML-KEM-768 | encaps | invalid | 132 | 132 | 0 |
| C2SP Wycheproof | ML-KEM-768 | encaps | valid | 133 | 133 | 0 |
| C2SP Wycheproof | ML-KEM-768 | keygen | valid | 100 | 100 | 0 |
| C2SP Wycheproof | ML-KEM-768 | decaps | valid | 164 | 164 | 0 |
| C2SP Wycheproof | ML-KEM-768 | decaps | invalid | 46 | 46 | 0 |
| post-quantum-cryptography KAT | ML-KEM-512 | full | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-512 | decaps | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-768 | full | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-768 | decaps | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-1024 | full | valid | 1000 | 1000 | 0 |
| post-quantum-cryptography KAT | ML-KEM-1024 | decaps | valid | 1000 | 1000 | 0 |
| **Total** | | | | **10830** | **10830** | **0** |

60 invalid vectors were rejected by the runner rather than the library (seed or message of the wrong length; the API takes fixed 32-byte inputs).

### Failures

None.

### On-target KPIs

Peak stack measured on the target: stack painted before each call, measurement overhead (64 B) subtracted. Instructions per call: SysTick under QEMU `-icount`, calibrated at 0.0250 ticks per instruction. Instruction counts are not cycle counts: on a real Cortex-M4, loads, multiplies, taken branches and flash wait states add cycles.

| Parameter set | Operation | Stack | Instructions (median) | Min | Max | Calls |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| ML-KEM-512 | keygen | 952 B | 1,733,733 | 1,731,333 | 1,791,139 | 1320 |
| ML-KEM-512 | encaps | 1,872 B | 1,800,660 | 1,798,219 | 1,858,025 | 1184 |
| ML-KEM-512 | decaps | 1,976 B | 2,257,745 | 2,255,345 | 2,315,111 | 2217 |
| ML-KEM-512 | check_ek | 0 B | 5,400 | 5,400 | 5,440 | 10 |
| ML-KEM-512 | check_dk | 368 B | 341,794 | 341,754 | 341,794 | 10 |
| ML-KEM-768 | keygen | 952 B | 2,800,040 | 2,795,799 | 2,909,930 | 1321 |
| ML-KEM-768 | encaps | 2,256 B | 3,014,421 | 3,010,181 | 3,125,832 | 1184 |
| ML-KEM-768 | decaps | 2,360 B | 3,676,487 | 3,672,247 | 3,787,938 | 2218 |
| ML-KEM-768 | check_ek | 0 B | 8,080 | 8,080 | 8,120 | 10 |
| ML-KEM-768 | check_dk | 368 B | 511,251 | 511,251 | 511,291 | 10 |
| ML-KEM-1024 | keygen | 952 B | 4,474,007 | 4,467,766 | 4,584,858 | 1322 |
| ML-KEM-1024 | encaps | 2,640 B | 4,724,992 | 4,718,791 | 4,836,163 | 1184 |
| ML-KEM-1024 | decaps | 2,744 B | 5,598,959 | 5,592,759 | 5,710,091 | 2219 |
| ML-KEM-1024 | check_ek | 0 B | 10,801 | 10,761 | 10,801 | 10 |
| ML-KEM-1024 | check_dk | 368 B | 680,748 | 680,708 | 680,748 | 10 |

Linked code size (linker map, `--gc-sections`). `firmware` is the test harness, not part of the library:

| Part | Flash | Static RAM |
| --- | ---: | ---: |
| `firmware` | 1,857 B | 21,104 B |
| `fwlib_bal_1024` | 2,898 B | 0 B |
| `fwlib_bal_512` | 3,070 B | 0 B |
| `fwlib_bal_768` | 2,896 B | 0 B |
| `fwlib_common` | 1,956 B | 0 B |
| `libc` | 788 B | 0 B |

## Constant-time check

Secret inputs (d, z, m, ŝ and z inside dk) are marked undefined under Valgrind memcheck, which then reports every branch and memory index that depends on them. All three parameter sets were run through keygen, encaps, and decaps of a valid and a modified ciphertext.

| Build | Reports |
| --- | ---: |
| Library as shipped (ρ declassified, as it is public) | 0 |
| Negative control: ρ left marked secret | 18 |

The negative control must report the rejection sampling in SampleNTT, which branches on ρ. That it does shows the check can see secret-dependent branches. Valgrind cannot see variable-time instructions; the library has no division on secrets, but Compress uses 64-bit multiplications, which are variable-time on some cores (for example Cortex-M3 long multiplies).

## KPI: stack, RAM, code size, speed

The full KPI report is [`KPI.md`](KPI.md) (machine-readable: [`kpi.json`](kpi.json)), written by the `kpi` build target. Its summary:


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

All 6 budgets met. Generated 2026-12-12 22:29 UTC by the `kpi` build target.

## Notes and limitations

- **Where the figures come from.** Host stack and timing are measured on the machine that ran the report. Cortex-M4 figures come from two sources: static analysis of a clang Thumb-2 build (worst-case stack, code size) and the gcc-built test firmware run under QEMU (all vectors, measured stack, instruction counts, linked size). There are no Cortex-M cycle counts: QEMU counts instructions, and cycles need a board.
- **Against the design estimates (ML-KEM-768, Cortex-M4 worst case):** every operation is within the budgets in `kpi_budgets.json`, which are the estimates plus 25%. The extra over the raw estimates is the call frames of the nested sampling, hashing and multiplication helpers, which the estimates did not count.
- **The API takes input lengths.** `encaps`, `decaps`, `check_ek` and `check_dk` take the length of ek, dk and ct, so that the library performs the FIPS 203 type (length) checks itself. This differs from the fixed-array prototypes in the design document.
- **Rejections by the test harness.** Wycheproof has 60 invalid vectors whose seed or message has the wrong length. The library takes fixed 32-byte d, z and m, so the harness rejects these and counts them as passed. The run reports them separately.
- **Draft-era CCTV vectors.** CCTV's unlucky-sampling keys were generated with the FIPS 203 draft key generation, G(d), not the final G(d‖k). The database therefore tests only their encapsulation and decapsulation, which still exercise the rare sampling path through the ρ inside ek.
- **Not implemented:**
  - Seed-only key storage (`MLKEM_SEED_KEYS`) from the design document.
  - Masking against power analysis.
  - Fault countermeasures.
