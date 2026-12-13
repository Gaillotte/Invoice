# Low-memory ML-KEM and ML-DSA: test report

**ML-DSA: PASS.** [ML-DSA recompute] 4273/4273 passed, 0 failed; accumulated 3/3; [ML-DSA balanced] 4273/4273 passed, 0 failed; accumulated 3/3; [ML-DSA secure] 4273/4273 passed, 0 failed; accumulated 3/3; [ML-DSA recompute-v2] 4273/4273 passed, 0 failed; accumulated 3/3; [ML-DSA secure-v2] 4273/4273 passed, 0 failed; accumulated 3/3. Unit tests: unit tests: 11 passed, 0 failed. See [ML-DSA](#ml-dsa).

**ML-KEM: PASS.** [recompute] 10830/10830 passed, 0 failed; [balanced] 10830/10830 passed, 0 failed; [secure] 10830/10830 passed, 0 failed. Unit tests: 18 passed, 0 failed. Fault simulation: as expected in both builds. Constant-time check: 0 secret-dependent branches or memory indexes reported (0 in the secure build).

| Item | Value |
| --- | --- |
| Generated | 2026-12-13 21:03 UTC |
| Repository commit | `cfc81ab` (report generated from the working tree) |
| Compiler | GNU 13.3.0 |
| Flags | `-Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -fstack-usage` |
| Host | Linux x86_64 |
| Test vectors | 10830 vectors from `mlkem_vectors.sqlite` (SHA-256 `943bdde69e88b22b…`) |

The library implements the streamed design of the design document "Low-memory ML-KEM in C for embedded devices". Three builds were tested:

- **recompute** (default, `MLKEM_RECOMPUTE_R=1`): r̂ is regenerated for every output polynomial; two polynomial buffers.
- **balanced** (`MLKEM_RECOMPUTE_R=0`): r̂ is stored once, 12-bit packed; one polynomial buffer plus 384·k bytes.
- **secure** (`MLKEM_SECURE=1`): recompute mode plus the countermeasures of `src/mlkem/secure.h` (fault detection, shuffling, random delays; see `docs/countermeasures-catalog.pdf`).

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

All vectors passed: **10830 of 10830 vectors passed, 0 failed** (4.7 s).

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

All vectors passed: **10830 of 10830 vectors passed, 0 failed** (3.4 s).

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

## Mode: secure

All vectors passed: **10830 of 10830 vectors passed, 0 failed** (11.0 s).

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

## Fault-injection simulation

Eight faults are simulated in ML-KEM-768 (`tests/fault_sim.c`): the library is compiled with `MLKEM_FAULT_SIM`, and each scenario makes one point behave as if a fault had hit it. In the baseline build every fault must be exploitable, which shows the scenarios matter; in the secure build every fault must be detected.

### Baseline build

Build: baseline (MLKEM_SECURE=0). Expected result for every scenario: EXPLOITED.

| # | Simulated fault | What the attacker gains if undetected | Countermeasure | Result |
| ---: | --- | --- | --- | --- |
| 1 | Comparison result cleared after re-encryption | Modified ciphertext accepted: decapsulation returns the real key (CCA key-recovery oracle) | CM-F03 second accumulator; CM-F01 second re-encryption | EXPLOITED |
| 2 | Re-encryption loop left before v is compared | Modification in v not seen: real key returned | CM-F04 loop-completion check; CM-F01 | EXPLOITED |
| 3 | Selection mask forced to accept | Real key returned for a modified ciphertext | CM-F03 verified selection | EXPLOITED |
| 4 | dk hash check skipped | Corrupted decapsulation key used (FIPS 203 input check bypassed) | CM-F06 control-flow counter | EXPLOITED |
| 5 | One decoded message bit flipped (Pessl-Prokop) | Valid ciphertext rejected only when the fault is effective: secret-dependent oracle | CM-F01 redundant decryption; CM-F08 fault counter | EXPLOITED |
| 6 | t-hat corrupted during key generation | Broken key pair accepted and published | CM-F05 pairwise consistency test | EXPLOITED |
| 7 | Ciphertext byte corrupted during encapsulation | Wrong ciphertext sent: peers disagree on the key | CM-F01 redundant encapsulation | EXPLOITED |
| 8 | Whole re-encryption skipped | Any ciphertext accepted: real key returned | CM-F06 control-flow counter; CM-F04 | EXPLOITED |

PASS: 8 of 8 scenarios as expected.

### Secure build

Build: secure (MLKEM_SECURE=1). Expected result for every scenario: DETECTED.

| # | Simulated fault | What the attacker gains if undetected | Countermeasure | Result |
| ---: | --- | --- | --- | --- |
| 1 | Comparison result cleared after re-encryption | Modified ciphertext accepted: decapsulation returns the real key (CCA key-recovery oracle) | CM-F03 second accumulator; CM-F01 second re-encryption | DETECTED (hook called) |
| 2 | Re-encryption loop left before v is compared | Modification in v not seen: real key returned | CM-F04 loop-completion check; CM-F01 | DETECTED (hook called) |
| 3 | Selection mask forced to accept | Real key returned for a modified ciphertext | CM-F03 verified selection | DETECTED (hook called) |
| 4 | dk hash check skipped | Corrupted decapsulation key used (FIPS 203 input check bypassed) | CM-F06 control-flow counter | DETECTED (hook called) |
| 5 | One decoded message bit flipped (Pessl-Prokop) | Valid ciphertext rejected only when the fault is effective: secret-dependent oracle | CM-F01 redundant decryption; CM-F08 fault counter | DETECTED (hook called) |
| 6 | t-hat corrupted during key generation | Broken key pair accepted and published | CM-F05 pairwise consistency test | DETECTED (hook called) |
| 7 | Ciphertext byte corrupted during encapsulation | Wrong ciphertext sent: peers disagree on the key | CM-F01 redundant encapsulation | DETECTED (hook called) |
| 8 | Whole re-encryption skipped | Any ciphertext accepted: real key returned | CM-F06 control-flow counter; CM-F04 | DETECTED (hook called) |

PASS: 8 of 8 scenarios as expected.

## Cortex-M4 (QEMU mps2-an386), ML-KEM, mode: recompute

All vectors passed: **10830 of 10830 vectors passed, 0 failed** (24 s).

Firmware: `pqc-fw (ML-KEM, ML-DSA); mode=recompute; link=batch; compiler=gcc 13.2.1 20231009; cflags=-mcpu=cortex-m4 -mthumb -mfloat-abi=soft -Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -ffunction-sections -fdata-sections -fstack-usage; ticks=SysTick at 25 MHz under QEMU -icount (instruction count)`.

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
| ML-KEM-512 | keygen | 984 B | 1,740,365 | 1,738,186 | 1,797,340 | 1320 |
| ML-KEM-512 | encaps | 1,616 B | 2,337,206 | 2,335,006 | 2,394,160 | 1184 |
| ML-KEM-512 | decaps | 1,720 B | 2,794,840 | 2,792,680 | 2,851,794 | 2217 |
| ML-KEM-512 | check_ek | 0 B | 5,399 | 5,399 | 5,439 | 10 |
| ML-KEM-512 | check_dk | 392 B | 341,725 | 341,685 | 341,725 | 10 |
| ML-KEM-768 | keygen | 976 B | 2,814,998 | 2,811,118 | 2,924,707 | 1321 |
| ML-KEM-768 | encaps | 1,608 B | 3,714,508 | 3,710,628 | 3,825,457 | 1184 |
| ML-KEM-768 | decaps | 1,712 B | 4,377,622 | 4,373,722 | 4,488,551 | 2218 |
| ML-KEM-768 | check_ek | 0 B | 8,099 | 8,079 | 8,119 | 10 |
| ML-KEM-768 | check_dk | 392 B | 511,168 | 511,148 | 511,188 | 10 |
| ML-KEM-1024 | keygen | 976 B | 4,500,709 | 4,494,990 | 4,611,138 | 1322 |
| ML-KEM-1024 | encaps | 1,608 B | 5,975,482 | 5,969,843 | 6,086,271 | 1184 |
| ML-KEM-1024 | decaps | 1,712 B | 6,851,794 | 6,846,115 | 6,962,383 | 2219 |
| ML-KEM-1024 | check_ek | 0 B | 10,798 | 10,758 | 10,798 | 10 |
| ML-KEM-1024 | check_dk | 392 B | 680,611 | 680,571 | 680,611 | 10 |

Linked code size (linker map, `--gc-sections`). `firmware` is the test harness, not part of the library:

| Part | Flash | Static RAM |
| --- | ---: | ---: |
| `firmware` | 2,801 B | 86,362 B |
| `fwlib_common` | 1,956 B | 0 B |
| `fwlib_mldsa_common` | 1,664 B | 0 B |
| `fwlib_rec_1024` | 2,960 B | 0 B |
| `fwlib_rec_512` | 3,138 B | 0 B |
| `fwlib_rec_768` | 2,948 B | 0 B |
| `fwlib_rec_mldsa44` | 3,906 B | 0 B |
| `fwlib_rec_mldsa65` | 3,844 B | 0 B |
| `fwlib_rec_mldsa87` | 3,894 B | 0 B |
| `libc` | 788 B | 0 B |

## Cortex-M4 (QEMU mps2-an386), ML-KEM, mode: balanced

All vectors passed: **10830 of 10830 vectors passed, 0 failed** (32 s).

Firmware: `pqc-fw (ML-KEM, ML-DSA); mode=balanced; link=batch; compiler=gcc 13.2.1 20231009; cflags=-mcpu=cortex-m4 -mthumb -mfloat-abi=soft -Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -ffunction-sections -fdata-sections -fstack-usage; ticks=SysTick at 25 MHz under QEMU -icount (instruction count)`.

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
| ML-KEM-512 | keygen | 984 B | 1,733,560 | 1,731,120 | 1,790,920 | 1320 |
| ML-KEM-512 | encaps | 1,896 B | 1,800,440 | 1,798,040 | 1,857,800 | 1184 |
| ML-KEM-512 | decaps | 2,000 B | 2,258,080 | 2,255,680 | 2,315,520 | 2217 |
| ML-KEM-512 | check_ek | 0 B | 5,400 | 5,360 | 5,400 | 10 |
| ML-KEM-512 | check_dk | 392 B | 341,720 | 341,680 | 341,720 | 10 |
| ML-KEM-768 | keygen | 992 B | 2,799,720 | 2,795,480 | 2,909,600 | 1321 |
| ML-KEM-768 | encaps | 2,280 B | 3,014,080 | 3,009,800 | 3,125,480 | 1184 |
| ML-KEM-768 | decaps | 2,384 B | 3,677,240 | 3,673,000 | 3,788,680 | 2218 |
| ML-KEM-768 | check_ek | 0 B | 8,080 | 8,040 | 8,080 | 10 |
| ML-KEM-768 | check_dk | 392 B | 511,180 | 511,160 | 511,200 | 10 |
| ML-KEM-1024 | keygen | 992 B | 4,473,560 | 4,467,280 | 4,584,360 | 1322 |
| ML-KEM-1024 | encaps | 2,664 B | 4,724,460 | 4,718,280 | 4,835,640 | 1184 |
| ML-KEM-1024 | decaps | 2,768 B | 5,600,840 | 5,594,680 | 5,711,960 | 2219 |
| ML-KEM-1024 | check_ek | 0 B | 10,760 | 10,720 | 10,760 | 10 |
| ML-KEM-1024 | check_dk | 392 B | 680,640 | 680,640 | 680,640 | 10 |

Linked code size (linker map, `--gc-sections`). `firmware` is the test harness, not part of the library:

| Part | Flash | Static RAM |
| --- | ---: | ---: |
| `firmware` | 2,800 B | 86,362 B |
| `fwlib_bal_1024` | 2,912 B | 0 B |
| `fwlib_bal_512` | 3,068 B | 0 B |
| `fwlib_bal_768` | 2,902 B | 0 B |
| `fwlib_bal_mldsa44` | 3,930 B | 0 B |
| `fwlib_bal_mldsa65` | 3,870 B | 0 B |
| `fwlib_bal_mldsa87` | 3,938 B | 0 B |
| `fwlib_common` | 1,956 B | 0 B |
| `fwlib_mldsa_common` | 1,664 B | 0 B |
| `libc` | 788 B | 0 B |

## Cortex-M4 (QEMU mps2-an386), ML-KEM, mode: secure

All vectors passed: **10830 of 10830 vectors passed, 0 failed** (48 s).

Firmware: `pqc-fw (ML-KEM, ML-DSA); mode=secure; link=batch; compiler=gcc 13.2.1 20231009; cflags=-mcpu=cortex-m4 -mthumb -mfloat-abi=soft -Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -ffunction-sections -fdata-sections -fstack-usage; ticks=SysTick at 25 MHz under QEMU -icount (instruction count)`.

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
| ML-KEM-512 | keygen | 1,808 B | 11,584,401 | 11,573,642 | 11,869,213 | 1320 |
| ML-KEM-512 | encaps | 1,648 B | 4,548,785 | 4,544,425 | 4,662,733 | 1184 |
| ML-KEM-512 | decaps | 1,704 B | 5,219,958 | 5,215,518 | 5,333,866 | 2217 |
| ML-KEM-512 | check_ek | 0 B | 5,399 | 5,399 | 5,439 | 10 |
| ML-KEM-512 | check_dk | 392 B | 341,725 | 341,685 | 341,725 | 10 |
| ML-KEM-768 | keygen | 1,808 B | 18,633,256 | 18,613,858 | 19,181,801 | 1321 |
| ML-KEM-768 | encaps | 1,648 B | 7,372,542 | 7,364,863 | 7,594,320 | 1184 |
| ML-KEM-768 | decaps | 1,704 B | 8,325,847 | 8,318,088 | 8,547,705 | 2218 |
| ML-KEM-768 | check_ek | 0 B | 8,119 | 8,079 | 8,119 | 10 |
| ML-KEM-768 | check_dk | 392 B | 511,148 | 511,148 | 511,188 | 10 |
| ML-KEM-1024 | keygen | 1,808 B | 29,990,920 | 29,962,083 | 30,542,945 | 1322 |
| ML-KEM-1024 | encaps | 1,648 B | 12,035,876 | 12,024,517 | 12,257,334 | 1184 |
| ML-KEM-1024 | decaps | 1,704 B | 13,282,791 | 13,271,312 | 13,503,929 | 2219 |
| ML-KEM-1024 | check_ek | 0 B | 10,798 | 10,758 | 10,798 | 10 |
| ML-KEM-1024 | check_dk | 392 B | 680,611 | 680,571 | 680,611 | 10 |

Linked code size (linker map, `--gc-sections`). `firmware` is the test harness, not part of the library:

| Part | Flash | Static RAM |
| --- | ---: | ---: |
| `firmware` | 2,842 B | 86,370 B |
| `fwlib_common` | 1,580 B | 0 B |
| `fwlib_mldsa_common` | 1,664 B | 0 B |
| `fwlib_sec_1024` | 4,346 B | 0 B |
| `fwlib_sec_512` | 4,508 B | 0 B |
| `fwlib_sec_768` | 4,348 B | 0 B |
| `fwlib_sec_mldsa44` | 4,880 B | 0 B |
| `fwlib_sec_mldsa65` | 4,820 B | 0 B |
| `fwlib_sec_mldsa87` | 4,856 B | 0 B |
| `libc` | 788 B | 0 B |

## Constant-time check

Secret inputs (d, z, m, ŝ and z inside dk) are marked undefined under Valgrind memcheck, which then reports every branch and memory index that depends on them. All three parameter sets were run through keygen, encaps, and decaps of a valid and a modified ciphertext.

| Build | Reports |
| --- | ---: |
| Library as shipped (ρ declassified, as it is public) | 0 |
| Negative control: ρ left marked secret | 18 |
| Secure build (`MLKEM_SECURE=1`) | 0 |

The negative control must report the rejection sampling in SampleNTT, which branches on ρ. That it does shows the check can see secret-dependent branches. Valgrind cannot see variable-time instructions; the library has no division on secrets, but Compress uses 64-bit multiplications, which are variable-time on some cores (for example Cortex-M3 long multiplies).

## KPI: stack, RAM, code size, speed

The full KPI report is [`KPI.md`](KPI.md) (machine-readable: [`kpi.json`](kpi.json)), written by the `kpi` build target. Its summary:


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

ML-KEM sections first; ML-DSA from [ML-DSA](#ml-dsa) on.

## ML-DSA

The ML-DSA part implements the design document "Low-memory ML-DSA in C for embedded devices" (`docs/mldsa-design.md`), in the same three builds (`MLDSA_RECOMPUTE`, `MLDSA_SECURE`), plus the two V2 builds (`MLDSA_VERSION=2`: recompute-v2 and secure-v2, lower signing RAM, same outputs). Database: 4273 vectors from `mldsa_vectors.sqlite`. The recompute and recompute-v2 runs also check 10000 CCTV accumulated iterations per parameter set (100 for the other builds).

### ML-DSA unit tests

```
zetas[k] = 1753^brv8(k) * 2^32 mod q (centred), k = 1..255     PASS
1753 is a primitive 512th root of unity                        PASS
mont(a) = a * 2^-32 mod q, in (-q, q), 200,000 random a        PASS
reduce32 range and value over its input range (step 7919)      PASS
freeze(a) = a mod q in [0, q)                                  PASS
ge(a, b) branch-free comparison                                PASS
invntt_tomont(ntt(a)) = a * 2^32 mod q, 20 random polynomials  PASS
NTT product = schoolbook product in Z_q[X]/(X^256 + 1)         PASS
streamed mu (13-byte chunks) = one-shot H(tr || 0 || len || ctx || M) PASS
context of 256 bytes refused                                   PASS
CCTV field test: Power2Round, Decompose, UseHint, all r in Z_q PASS
unit tests: 11 passed, 0 failed
```

#### Mode: recompute

All vectors passed: **4273 of 4273 vectors passed, 0 failed** (46.0 s).

##### Results by source, parameter set, operation and interface

| Source | Parameter set | Operation | Interface | Expected | Tests | Passed | Failed |
| --- | --- | --- | --- | --- | ---: | ---: | ---: |
| acvp-server | ML-DSA-44 | keygen | - | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-65 | keygen | - | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-87 | keygen | - | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-44 | sign | pure | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | sign | prehash | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | pure | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | prehash | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | pure | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | prehash | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | sign | mu | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | sign | internal | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | mu | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | internal | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | mu | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | internal | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | verify | pure | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | pure | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | prehash | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | prehash | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | pure | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | pure | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | prehash | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | prehash | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-87 | verify | pure | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | pure | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-87 | verify | prehash | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | prehash | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | mu | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | mu | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | internal | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | internal | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | mu | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | mu | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | internal | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | internal | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | mu | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | mu | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-87 | verify | internal | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | internal | valid | 3 | 3 | 0 |
| wycheproof | ML-DSA-44 | sign | pure | valid | 135 | 135 | 0 |
| wycheproof | ML-DSA-44 | sign | pure | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-44 | sign | mu | valid | 15 | 15 | 0 |
| wycheproof | ML-DSA-44 | verify | pure | valid | 77 | 77 | 0 |
| wycheproof | ML-DSA-44 | verify | pure | invalid | 103 | 103 | 0 |
| wycheproof | ML-DSA-65 | sign | pure | valid | 147 | 147 | 0 |
| wycheproof | ML-DSA-65 | sign | pure | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-65 | sign | mu | valid | 27 | 27 | 0 |
| wycheproof | ML-DSA-65 | verify | pure | valid | 79 | 79 | 0 |
| wycheproof | ML-DSA-65 | verify | pure | invalid | 131 | 131 | 0 |
| wycheproof | ML-DSA-87 | sign | pure | valid | 129 | 129 | 0 |
| wycheproof | ML-DSA-87 | sign | pure | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-87 | sign | mu | valid | 27 | 27 | 0 |
| wycheproof | ML-DSA-87 | verify | pure | valid | 71 | 71 | 0 |
| wycheproof | ML-DSA-87 | verify | pure | invalid | 170 | 170 | 0 |
| pqc-kat | ML-DSA-44 | full | prehash | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-44 | full | pure | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-44 | full | internal | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-65 | full | prehash | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-65 | full | pure | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-65 | full | internal | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-87 | full | prehash | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-87 | full | pure | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-87 | full | internal | valid | 200 | 200 | 0 |
| **Total** | | | | | **4273** | **4273** | **0** |

9 invalid vectors were rejected by the test harness rather than the library: their seed has the wrong length, and the library API takes a fixed 32-byte xi, so such inputs cannot be passed to it.

##### CCTV accumulated tests

Key generation from 10000 SHAKE128-derived seeds per parameter set, each followed by a deterministic signature of the empty message; pk and signature are hashed into one SHAKE128 value, compared with CCTV's.

| Parameter set | Iterations | Result (first 8 bytes) | Expected | Time |
| --- | ---: | --- | --- | ---: |
| ML-DSA-44 | 10000 | `e7fd21f6a59bcba6…` | match | 49.4 s |
| ML-DSA-65 | 10000 | `5ff5e196f0b830c3…` | match | 105.7 s |
| ML-DSA-87 | 10000 | `80a8cf39317f7d0b…` | match | 147.0 s |

##### Failures

None.

#### Mode: balanced

All vectors passed: **4273 of 4273 vectors passed, 0 failed** (22.0 s).

##### Results by source, parameter set, operation and interface

| Source | Parameter set | Operation | Interface | Expected | Tests | Passed | Failed |
| --- | --- | --- | --- | --- | ---: | ---: | ---: |
| acvp-server | ML-DSA-44 | keygen | - | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-65 | keygen | - | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-87 | keygen | - | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-44 | sign | pure | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | sign | prehash | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | pure | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | prehash | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | pure | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | prehash | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | sign | mu | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | sign | internal | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | mu | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | internal | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | mu | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | internal | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | verify | pure | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | pure | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | prehash | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | prehash | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | pure | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | pure | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | prehash | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | prehash | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-87 | verify | pure | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | pure | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-87 | verify | prehash | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | prehash | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | mu | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | mu | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | internal | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | internal | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | mu | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | mu | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | internal | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | internal | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | mu | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | mu | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-87 | verify | internal | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | internal | valid | 3 | 3 | 0 |
| wycheproof | ML-DSA-44 | sign | pure | valid | 135 | 135 | 0 |
| wycheproof | ML-DSA-44 | sign | pure | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-44 | sign | mu | valid | 15 | 15 | 0 |
| wycheproof | ML-DSA-44 | verify | pure | valid | 77 | 77 | 0 |
| wycheproof | ML-DSA-44 | verify | pure | invalid | 103 | 103 | 0 |
| wycheproof | ML-DSA-65 | sign | pure | valid | 147 | 147 | 0 |
| wycheproof | ML-DSA-65 | sign | pure | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-65 | sign | mu | valid | 27 | 27 | 0 |
| wycheproof | ML-DSA-65 | verify | pure | valid | 79 | 79 | 0 |
| wycheproof | ML-DSA-65 | verify | pure | invalid | 131 | 131 | 0 |
| wycheproof | ML-DSA-87 | sign | pure | valid | 129 | 129 | 0 |
| wycheproof | ML-DSA-87 | sign | pure | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-87 | sign | mu | valid | 27 | 27 | 0 |
| wycheproof | ML-DSA-87 | verify | pure | valid | 71 | 71 | 0 |
| wycheproof | ML-DSA-87 | verify | pure | invalid | 170 | 170 | 0 |
| pqc-kat | ML-DSA-44 | full | prehash | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-44 | full | pure | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-44 | full | internal | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-65 | full | prehash | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-65 | full | pure | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-65 | full | internal | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-87 | full | prehash | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-87 | full | pure | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-87 | full | internal | valid | 200 | 200 | 0 |
| **Total** | | | | | **4273** | **4273** | **0** |

9 invalid vectors were rejected by the test harness rather than the library: their seed has the wrong length, and the library API takes a fixed 32-byte xi, so such inputs cannot be passed to it.

##### CCTV accumulated tests

Key generation from 100 SHAKE128-derived seeds per parameter set, each followed by a deterministic signature of the empty message; pk and signature are hashed into one SHAKE128 value, compared with CCTV's.

| Parameter set | Iterations | Result (first 8 bytes) | Expected | Time |
| --- | ---: | --- | --- | ---: |
| ML-DSA-44 | 100 | `d51148e1f9f4fa1a…` | match | 0.3 s |
| ML-DSA-65 | 100 | `8358a18432201944…` | match | 0.5 s |
| ML-DSA-87 | 100 | `8c3ad714777622b8…` | match | 0.6 s |

##### Failures

None.

#### Mode: secure

All vectors passed: **4273 of 4273 vectors passed, 0 failed** (52.2 s).

##### Results by source, parameter set, operation and interface

| Source | Parameter set | Operation | Interface | Expected | Tests | Passed | Failed |
| --- | --- | --- | --- | --- | ---: | ---: | ---: |
| acvp-server | ML-DSA-44 | keygen | - | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-65 | keygen | - | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-87 | keygen | - | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-44 | sign | pure | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | sign | prehash | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | pure | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | prehash | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | pure | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | prehash | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | sign | mu | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | sign | internal | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | mu | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | internal | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | mu | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | internal | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | verify | pure | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | pure | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | prehash | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | prehash | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | pure | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | pure | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | prehash | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | prehash | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-87 | verify | pure | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | pure | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-87 | verify | prehash | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | prehash | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | mu | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | mu | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | internal | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | internal | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | mu | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | mu | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | internal | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | internal | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | mu | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | mu | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-87 | verify | internal | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | internal | valid | 3 | 3 | 0 |
| wycheproof | ML-DSA-44 | sign | pure | valid | 135 | 135 | 0 |
| wycheproof | ML-DSA-44 | sign | pure | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-44 | sign | mu | valid | 15 | 15 | 0 |
| wycheproof | ML-DSA-44 | verify | pure | valid | 77 | 77 | 0 |
| wycheproof | ML-DSA-44 | verify | pure | invalid | 103 | 103 | 0 |
| wycheproof | ML-DSA-65 | sign | pure | valid | 147 | 147 | 0 |
| wycheproof | ML-DSA-65 | sign | pure | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-65 | sign | mu | valid | 27 | 27 | 0 |
| wycheproof | ML-DSA-65 | verify | pure | valid | 79 | 79 | 0 |
| wycheproof | ML-DSA-65 | verify | pure | invalid | 131 | 131 | 0 |
| wycheproof | ML-DSA-87 | sign | pure | valid | 129 | 129 | 0 |
| wycheproof | ML-DSA-87 | sign | pure | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-87 | sign | mu | valid | 27 | 27 | 0 |
| wycheproof | ML-DSA-87 | verify | pure | valid | 71 | 71 | 0 |
| wycheproof | ML-DSA-87 | verify | pure | invalid | 170 | 170 | 0 |
| pqc-kat | ML-DSA-44 | full | prehash | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-44 | full | pure | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-44 | full | internal | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-65 | full | prehash | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-65 | full | pure | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-65 | full | internal | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-87 | full | prehash | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-87 | full | pure | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-87 | full | internal | valid | 200 | 200 | 0 |
| **Total** | | | | | **4273** | **4273** | **0** |

9 invalid vectors were rejected by the test harness rather than the library: their seed has the wrong length, and the library API takes a fixed 32-byte xi, so such inputs cannot be passed to it.

##### CCTV accumulated tests

Key generation from 100 SHAKE128-derived seeds per parameter set, each followed by a deterministic signature of the empty message; pk and signature are hashed into one SHAKE128 value, compared with CCTV's.

| Parameter set | Iterations | Result (first 8 bytes) | Expected | Time |
| --- | ---: | --- | --- | ---: |
| ML-DSA-44 | 100 | `d51148e1f9f4fa1a…` | match | 0.7 s |
| ML-DSA-65 | 100 | `8358a18432201944…` | match | 1.2 s |
| ML-DSA-87 | 100 | `8c3ad714777622b8…` | match | 1.8 s |

##### Failures

None.

#### Mode: recompute-v2

All vectors passed: **4273 of 4273 vectors passed, 0 failed** (56.4 s).

##### Results by source, parameter set, operation and interface

| Source | Parameter set | Operation | Interface | Expected | Tests | Passed | Failed |
| --- | --- | --- | --- | --- | ---: | ---: | ---: |
| acvp-server | ML-DSA-44 | keygen | - | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-65 | keygen | - | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-87 | keygen | - | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-44 | sign | pure | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | sign | prehash | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | pure | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | prehash | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | pure | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | prehash | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | sign | mu | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | sign | internal | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | mu | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | internal | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | mu | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | internal | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | verify | pure | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | pure | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | prehash | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | prehash | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | pure | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | pure | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | prehash | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | prehash | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-87 | verify | pure | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | pure | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-87 | verify | prehash | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | prehash | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | mu | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | mu | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | internal | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | internal | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | mu | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | mu | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | internal | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | internal | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | mu | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | mu | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-87 | verify | internal | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | internal | valid | 3 | 3 | 0 |
| wycheproof | ML-DSA-44 | sign | pure | valid | 135 | 135 | 0 |
| wycheproof | ML-DSA-44 | sign | pure | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-44 | sign | mu | valid | 15 | 15 | 0 |
| wycheproof | ML-DSA-44 | verify | pure | valid | 77 | 77 | 0 |
| wycheproof | ML-DSA-44 | verify | pure | invalid | 103 | 103 | 0 |
| wycheproof | ML-DSA-65 | sign | pure | valid | 147 | 147 | 0 |
| wycheproof | ML-DSA-65 | sign | pure | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-65 | sign | mu | valid | 27 | 27 | 0 |
| wycheproof | ML-DSA-65 | verify | pure | valid | 79 | 79 | 0 |
| wycheproof | ML-DSA-65 | verify | pure | invalid | 131 | 131 | 0 |
| wycheproof | ML-DSA-87 | sign | pure | valid | 129 | 129 | 0 |
| wycheproof | ML-DSA-87 | sign | pure | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-87 | sign | mu | valid | 27 | 27 | 0 |
| wycheproof | ML-DSA-87 | verify | pure | valid | 71 | 71 | 0 |
| wycheproof | ML-DSA-87 | verify | pure | invalid | 170 | 170 | 0 |
| pqc-kat | ML-DSA-44 | full | prehash | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-44 | full | pure | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-44 | full | internal | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-65 | full | prehash | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-65 | full | pure | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-65 | full | internal | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-87 | full | prehash | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-87 | full | pure | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-87 | full | internal | valid | 200 | 200 | 0 |
| **Total** | | | | | **4273** | **4273** | **0** |

9 invalid vectors were rejected by the test harness rather than the library: their seed has the wrong length, and the library API takes a fixed 32-byte xi, so such inputs cannot be passed to it.

##### CCTV accumulated tests

Key generation from 10000 SHAKE128-derived seeds per parameter set, each followed by a deterministic signature of the empty message; pk and signature are hashed into one SHAKE128 value, compared with CCTV's.

| Parameter set | Iterations | Result (first 8 bytes) | Expected | Time |
| --- | ---: | --- | --- | ---: |
| ML-DSA-44 | 10000 | `e7fd21f6a59bcba6…` | match | 63.3 s |
| ML-DSA-65 | 10000 | `5ff5e196f0b830c3…` | match | 135.7 s |
| ML-DSA-87 | 10000 | `80a8cf39317f7d0b…` | match | 180.0 s |

##### Failures

None.

#### Mode: secure-v2

All vectors passed: **4273 of 4273 vectors passed, 0 failed** (64.3 s).

##### Results by source, parameter set, operation and interface

| Source | Parameter set | Operation | Interface | Expected | Tests | Passed | Failed |
| --- | --- | --- | --- | --- | ---: | ---: | ---: |
| acvp-server | ML-DSA-44 | keygen | - | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-65 | keygen | - | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-87 | keygen | - | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-44 | sign | pure | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | sign | prehash | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | pure | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | prehash | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | pure | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | prehash | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | sign | mu | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | sign | internal | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | mu | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-65 | sign | internal | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | mu | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-87 | sign | internal | valid | 90 | 90 | 0 |
| acvp-server | ML-DSA-44 | verify | pure | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | pure | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | prehash | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | prehash | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | pure | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | pure | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | prehash | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | prehash | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-87 | verify | pure | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | pure | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-87 | verify | prehash | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | prehash | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | mu | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | mu | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-44 | verify | internal | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | internal | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | mu | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-65 | verify | mu | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | internal | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-65 | verify | internal | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | mu | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | mu | valid | 3 | 3 | 0 |
| acvp-server | ML-DSA-87 | verify | internal | invalid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | internal | valid | 3 | 3 | 0 |
| wycheproof | ML-DSA-44 | sign | pure | valid | 135 | 135 | 0 |
| wycheproof | ML-DSA-44 | sign | pure | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-44 | sign | mu | valid | 15 | 15 | 0 |
| wycheproof | ML-DSA-44 | verify | pure | valid | 77 | 77 | 0 |
| wycheproof | ML-DSA-44 | verify | pure | invalid | 103 | 103 | 0 |
| wycheproof | ML-DSA-65 | sign | pure | valid | 147 | 147 | 0 |
| wycheproof | ML-DSA-65 | sign | pure | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-65 | sign | mu | valid | 27 | 27 | 0 |
| wycheproof | ML-DSA-65 | verify | pure | valid | 79 | 79 | 0 |
| wycheproof | ML-DSA-65 | verify | pure | invalid | 131 | 131 | 0 |
| wycheproof | ML-DSA-87 | sign | pure | valid | 129 | 129 | 0 |
| wycheproof | ML-DSA-87 | sign | pure | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-87 | sign | mu | valid | 27 | 27 | 0 |
| wycheproof | ML-DSA-87 | verify | pure | valid | 71 | 71 | 0 |
| wycheproof | ML-DSA-87 | verify | pure | invalid | 170 | 170 | 0 |
| pqc-kat | ML-DSA-44 | full | prehash | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-44 | full | pure | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-44 | full | internal | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-65 | full | prehash | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-65 | full | pure | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-65 | full | internal | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-87 | full | prehash | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-87 | full | pure | valid | 200 | 200 | 0 |
| pqc-kat | ML-DSA-87 | full | internal | valid | 200 | 200 | 0 |
| **Total** | | | | | **4273** | **4273** | **0** |

9 invalid vectors were rejected by the test harness rather than the library: their seed has the wrong length, and the library API takes a fixed 32-byte xi, so such inputs cannot be passed to it.

##### CCTV accumulated tests

Key generation from 100 SHAKE128-derived seeds per parameter set, each followed by a deterministic signature of the empty message; pk and signature are hashed into one SHAKE128 value, compared with CCTV's.

| Parameter set | Iterations | Result (first 8 bytes) | Expected | Time |
| --- | ---: | --- | --- | ---: |
| ML-DSA-44 | 100 | `d51148e1f9f4fa1a…` | match | 0.8 s |
| ML-DSA-65 | 100 | `8358a18432201944…` | match | 1.5 s |
| ML-DSA-87 | 100 | `8c3ad714777622b8…` | match | 2.2 s |

##### Failures

None.

### ML-DSA fault-injection simulation

Eight faults in ML-DSA-65 (`tests/fault_sim_mldsa.c`): exploited in the baseline build, detected in the secure build, for V1 and V2.

#### Baseline build

Build: baseline (MLDSA_SECURE=0). Expected result for every scenario: EXPLOITED.

| # | Simulated fault | What the attacker gains if undetected | Countermeasure | Result |
| ---: | --- | --- | --- | --- |
| 1 | One coefficient of c changed after c-tilde is computed | Faulty deterministic signature released: with the correct one it gives s1 (Bruinderink-Pessl DFA) | CM-F01 verify-after-sign | EXPLOITED |
| 2 | z computed with the wrong mask y | Faulty signature released: z - z' reveals c s1 relations (DFA on the mask) | CM-F01 verify-after-sign | EXPLOITED |
| 3 | The ||z|| rejection skipped once | Signature with ||z|| >= gamma1 - beta released: its distribution leaks s1 | CM-F01 verify-after-sign (norm check) | EXPLOITED |
| 4 | SampleInBall loop aborted early (loop-abort) | Sparse or zero c used for z: z close to y + few s1 terms leaks s1 (Espitau et al.) | CM-F01 verify-after-sign | EXPLOITED |
| 5 | One hint bit flipped before encoding | Invalid signature released (denial of service; fault confirmation oracle) | CM-F01 verify-after-sign | EXPLOITED |
| 6 | t corrupted during key generation | Broken key pair published; the faulty t1 relation can leak s1 and s2 | CM-F05 key-pair consistency check | EXPLOITED |
| 7 | Verification comparison result cleared | Forged signature accepted | CM-F03 second accumulator | EXPLOITED |
| 8 | Hint-encoding checks skipped in verification | Modified (non-canonical) signature accepted: strong unforgeability broken | CM-F06 control-flow counter | EXPLOITED |

PASS: 8 of 8 scenarios as expected.

#### Secure build

Build: secure (MLDSA_SECURE=1). Expected result for every scenario: DETECTED.

| # | Simulated fault | What the attacker gains if undetected | Countermeasure | Result |
| ---: | --- | --- | --- | --- |
| 1 | One coefficient of c changed after c-tilde is computed | Faulty deterministic signature released: with the correct one it gives s1 (Bruinderink-Pessl DFA) | CM-F01 verify-after-sign | DETECTED (hook called) |
| 2 | z computed with the wrong mask y | Faulty signature released: z - z' reveals c s1 relations (DFA on the mask) | CM-F01 verify-after-sign | DETECTED (hook called) |
| 3 | The ||z|| rejection skipped once | Signature with ||z|| >= gamma1 - beta released: its distribution leaks s1 | CM-F01 verify-after-sign (norm check) | DETECTED (hook called) |
| 4 | SampleInBall loop aborted early (loop-abort) | Sparse or zero c used for z: z close to y + few s1 terms leaks s1 (Espitau et al.) | CM-F01 verify-after-sign | DETECTED (hook called) |
| 5 | One hint bit flipped before encoding | Invalid signature released (denial of service; fault confirmation oracle) | CM-F01 verify-after-sign | DETECTED (hook called) |
| 6 | t corrupted during key generation | Broken key pair published; the faulty t1 relation can leak s1 and s2 | CM-F05 key-pair consistency check | DETECTED (hook called) |
| 7 | Verification comparison result cleared | Forged signature accepted | CM-F03 second accumulator | DETECTED (hook called) |
| 8 | Hint-encoding checks skipped in verification | Modified (non-canonical) signature accepted: strong unforgeability broken | CM-F06 control-flow counter | DETECTED (hook called) |

PASS: 8 of 8 scenarios as expected.

#### Baseline-v2 build

Build: baseline (MLDSA_SECURE=0). Expected result for every scenario: EXPLOITED.

| # | Simulated fault | What the attacker gains if undetected | Countermeasure | Result |
| ---: | --- | --- | --- | --- |
| 1 | One coefficient of c changed after c-tilde is computed | Faulty deterministic signature released: with the correct one it gives s1 (Bruinderink-Pessl DFA) | CM-F01 verify-after-sign | EXPLOITED |
| 2 | z computed with the wrong mask y | Faulty signature released: z - z' reveals c s1 relations (DFA on the mask) | CM-F01 verify-after-sign | EXPLOITED |
| 3 | The ||z|| rejection skipped once | Signature with ||z|| >= gamma1 - beta released: its distribution leaks s1 | CM-F01 verify-after-sign (norm check) | EXPLOITED |
| 4 | SampleInBall loop aborted early (loop-abort) | Sparse or zero c used for z: z close to y + few s1 terms leaks s1 (Espitau et al.) | CM-F01 verify-after-sign | EXPLOITED |
| 5 | One hint bit flipped before encoding | Invalid signature released (denial of service; fault confirmation oracle) | CM-F01 verify-after-sign | EXPLOITED |
| 6 | t corrupted during key generation | Broken key pair published; the faulty t1 relation can leak s1 and s2 | CM-F05 key-pair consistency check | EXPLOITED |
| 7 | Verification comparison result cleared | Forged signature accepted | CM-F03 second accumulator | EXPLOITED |
| 8 | Hint-encoding checks skipped in verification | Modified (non-canonical) signature accepted: strong unforgeability broken | CM-F06 control-flow counter | EXPLOITED |

PASS: 8 of 8 scenarios as expected.

#### Secure-v2 build

Build: secure (MLDSA_SECURE=1). Expected result for every scenario: DETECTED.

| # | Simulated fault | What the attacker gains if undetected | Countermeasure | Result |
| ---: | --- | --- | --- | --- |
| 1 | One coefficient of c changed after c-tilde is computed | Faulty deterministic signature released: with the correct one it gives s1 (Bruinderink-Pessl DFA) | CM-F01 verify-after-sign | DETECTED (hook called) |
| 2 | z computed with the wrong mask y | Faulty signature released: z - z' reveals c s1 relations (DFA on the mask) | CM-F01 verify-after-sign | DETECTED (hook called) |
| 3 | The ||z|| rejection skipped once | Signature with ||z|| >= gamma1 - beta released: its distribution leaks s1 | CM-F01 verify-after-sign (norm check) | DETECTED (hook called) |
| 4 | SampleInBall loop aborted early (loop-abort) | Sparse or zero c used for z: z close to y + few s1 terms leaks s1 (Espitau et al.) | CM-F01 verify-after-sign | DETECTED (hook called) |
| 5 | One hint bit flipped before encoding | Invalid signature released (denial of service; fault confirmation oracle) | CM-F01 verify-after-sign | DETECTED (hook called) |
| 6 | t corrupted during key generation | Broken key pair published; the faulty t1 relation can leak s1 and s2 | CM-F05 key-pair consistency check | DETECTED (hook called) |
| 7 | Verification comparison result cleared | Forged signature accepted | CM-F03 second accumulator | DETECTED (hook called) |
| 8 | Hint-encoding checks skipped in verification | Modified (non-canonical) signature accepted: strong unforgeability broken | CM-F06 control-flow counter | DETECTED (hook called) |

PASS: 8 of 8 scenarios as expected.

#### Cortex-M4 (QEMU mps2-an386), ML-DSA, mode: recompute

All vectors passed: **4273 of 4273 vectors passed, 0 failed** (348 s).

Firmware: `pqc-fw (ML-KEM, ML-DSA); mode=recompute; link=batch; compiler=gcc 13.2.1 20231009; cflags=-mcpu=cortex-m4 -mthumb -mfloat-abi=soft -Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -ffunction-sections -fdata-sections -fstack-usage; ticks=SysTick at 25 MHz under QEMU -icount (instruction count)`.

| Source | Parameter set | Operation | Expected | Tests | Passed | Failed |
| --- | --- | --- | --- | ---: | ---: | ---: |
| acvp-server | ML-DSA-44 | keygen | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-65 | keygen | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-87 | keygen | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-44 | sign | valid | 360 | 360 | 0 |
| acvp-server | ML-DSA-65 | sign | valid | 360 | 360 | 0 |
| acvp-server | ML-DSA-87 | sign | valid | 360 | 360 | 0 |
| acvp-server | ML-DSA-44 | verify | valid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | invalid | 48 | 48 | 0 |
| acvp-server | ML-DSA-65 | verify | invalid | 48 | 48 | 0 |
| acvp-server | ML-DSA-65 | verify | valid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | invalid | 48 | 48 | 0 |
| acvp-server | ML-DSA-87 | verify | valid | 12 | 12 | 0 |
| wycheproof | ML-DSA-44 | sign | valid | 150 | 150 | 0 |
| wycheproof | ML-DSA-44 | sign | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-44 | verify | valid | 77 | 77 | 0 |
| wycheproof | ML-DSA-44 | verify | invalid | 103 | 103 | 0 |
| wycheproof | ML-DSA-65 | sign | valid | 174 | 174 | 0 |
| wycheproof | ML-DSA-65 | sign | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-65 | verify | valid | 79 | 79 | 0 |
| wycheproof | ML-DSA-65 | verify | invalid | 131 | 131 | 0 |
| wycheproof | ML-DSA-87 | sign | valid | 156 | 156 | 0 |
| wycheproof | ML-DSA-87 | sign | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-87 | verify | valid | 71 | 71 | 0 |
| wycheproof | ML-DSA-87 | verify | invalid | 170 | 170 | 0 |
| pqc-kat | ML-DSA-44 | full | valid | 600 | 600 | 0 |
| pqc-kat | ML-DSA-65 | full | valid | 600 | 600 | 0 |
| pqc-kat | ML-DSA-87 | full | valid | 600 | 600 | 0 |
| **Total** | | | | **4273** | **4273** | **0** |

9 invalid vectors were rejected by the runner rather than the library (seed or message of the wrong length; the API takes fixed 32-byte inputs).

##### Failures

None.

##### On-target KPIs

Peak stack measured on the target: stack painted before each call, measurement overhead (64 B) subtracted. Instructions per call: SysTick under QEMU `-icount`, calibrated at 0.0250 ticks per instruction. Instruction counts are not cycle counts: on a real Cortex-M4, loads, multiplies, taken branches and flash wait states add cycles.

| Parameter set | Operation | Stack | Instructions (median) | Min | Max | Calls |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| ML-DSA-44 | keygen | 2,808 B | 6,911,148 | 6,751,364 | 7,124,127 | 708 |
| ML-DSA-44 | sign | 4,096 B | 58,878,092 | 22,665,973 | 595,686,031 | 1110 |
| ML-DSA-44 | verify | 2,880 B | 8,004,799 | 7,320,987 | 11,463,293 | 1199 |
| ML-DSA-65 | keygen | 2,808 B | 12,443,115 | 12,440,115 | 12,498,990 | 727 |
| ML-DSA-65 | sign | 4,160 B | 142,961,863 | 1,436,816 | 659,561,683 | 1134 |
| ML-DSA-65 | verify | 2,896 B | 14,013,758 | 13,047,335 | 17,471,452 | 1225 |
| ML-DSA-87 | keygen | 2,808 B | 21,485,731 | 21,219,078 | 21,857,414 | 718 |
| ML-DSA-87 | sign | 4,224 B | 185,477,672 | 27,565,323 | 668,755,604 | 1116 |
| ML-DSA-87 | verify | 2,912 B | 24,382,921 | 23,132,446 | 27,842,615 | 1199 |

Linked code size (linker map, `--gc-sections`). `firmware` is the test harness, not part of the library:

| Part | Flash | Static RAM |
| --- | ---: | ---: |
| `firmware` | 2,801 B | 86,362 B |
| `fwlib_common` | 1,956 B | 0 B |
| `fwlib_mldsa_common` | 1,664 B | 0 B |
| `fwlib_rec_1024` | 2,960 B | 0 B |
| `fwlib_rec_512` | 3,138 B | 0 B |
| `fwlib_rec_768` | 2,948 B | 0 B |
| `fwlib_rec_mldsa44` | 3,910 B | 0 B |
| `fwlib_rec_mldsa65` | 3,848 B | 0 B |
| `fwlib_rec_mldsa87` | 3,898 B | 0 B |
| `libc` | 788 B | 0 B |

#### Cortex-M4 (QEMU mps2-an386), ML-DSA, mode: balanced

All vectors passed: **4273 of 4273 vectors passed, 0 failed** (193 s).

Firmware: `pqc-fw (ML-KEM, ML-DSA); mode=balanced; link=batch; compiler=gcc 13.2.1 20231009; cflags=-mcpu=cortex-m4 -mthumb -mfloat-abi=soft -Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -ffunction-sections -fdata-sections -fstack-usage; ticks=SysTick at 25 MHz under QEMU -icount (instruction count)`.

| Source | Parameter set | Operation | Expected | Tests | Passed | Failed |
| --- | --- | --- | --- | ---: | ---: | ---: |
| acvp-server | ML-DSA-44 | keygen | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-65 | keygen | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-87 | keygen | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-44 | sign | valid | 360 | 360 | 0 |
| acvp-server | ML-DSA-65 | sign | valid | 360 | 360 | 0 |
| acvp-server | ML-DSA-87 | sign | valid | 360 | 360 | 0 |
| acvp-server | ML-DSA-44 | verify | valid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | invalid | 48 | 48 | 0 |
| acvp-server | ML-DSA-65 | verify | invalid | 48 | 48 | 0 |
| acvp-server | ML-DSA-65 | verify | valid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | invalid | 48 | 48 | 0 |
| acvp-server | ML-DSA-87 | verify | valid | 12 | 12 | 0 |
| wycheproof | ML-DSA-44 | sign | valid | 150 | 150 | 0 |
| wycheproof | ML-DSA-44 | sign | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-44 | verify | valid | 77 | 77 | 0 |
| wycheproof | ML-DSA-44 | verify | invalid | 103 | 103 | 0 |
| wycheproof | ML-DSA-65 | sign | valid | 174 | 174 | 0 |
| wycheproof | ML-DSA-65 | sign | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-65 | verify | valid | 79 | 79 | 0 |
| wycheproof | ML-DSA-65 | verify | invalid | 131 | 131 | 0 |
| wycheproof | ML-DSA-87 | sign | valid | 156 | 156 | 0 |
| wycheproof | ML-DSA-87 | sign | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-87 | verify | valid | 71 | 71 | 0 |
| wycheproof | ML-DSA-87 | verify | invalid | 170 | 170 | 0 |
| pqc-kat | ML-DSA-44 | full | valid | 600 | 600 | 0 |
| pqc-kat | ML-DSA-65 | full | valid | 600 | 600 | 0 |
| pqc-kat | ML-DSA-87 | full | valid | 600 | 600 | 0 |
| **Total** | | | | **4273** | **4273** | **0** |

9 invalid vectors were rejected by the runner rather than the library (seed or message of the wrong length; the API takes fixed 32-byte inputs).

##### Failures

None.

##### On-target KPIs

Peak stack measured on the target: stack painted before each call, measurement overhead (64 B) subtracted. Instructions per call: SysTick under QEMU `-icount`, calibrated at 0.0250 ticks per instruction. Instruction counts are not cycle counts: on a real Cortex-M4, loads, multiplies, taken branches and flash wait states add cycles.

| Parameter set | Operation | Stack | Instructions (median) | Min | Max | Calls |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| ML-DSA-44 | keygen | 6,904 B | 6,549,960 | 6,390,160 | 6,763,000 | 708 |
| ML-DSA-44 | sign | 7,184 B | 27,245,700 | 9,138,880 | 664,783,240 | 1110 |
| ML-DSA-44 | verify | 6,968 B | 7,531,880 | 6,848,040 | 10,990,720 | 1199 |
| ML-DSA-65 | keygen | 7,928 B | 11,704,640 | 11,701,680 | 11,760,560 | 727 |
| ML-DSA-65 | sign | 9,288 B | 64,020,880 | 14,413,680 | 606,352,360 | 1134 |
| ML-DSA-65 | verify | 8,008 B | 13,028,360 | 12,061,760 | 16,486,360 | 1225 |
| ML-DSA-87 | keygen | 9,976 B | 19,969,600 | 19,702,920 | 20,341,320 | 718 |
| ML-DSA-87 | sign | 11,400 B | 71,817,500 | 1,723,720 | 626,478,120 | 1116 |
| ML-DSA-87 | verify | 10,072 B | 22,449,080 | 21,198,440 | 25,909,120 | 1199 |

Linked code size (linker map, `--gc-sections`). `firmware` is the test harness, not part of the library:

| Part | Flash | Static RAM |
| --- | ---: | ---: |
| `firmware` | 2,800 B | 86,362 B |
| `fwlib_bal_1024` | 2,912 B | 0 B |
| `fwlib_bal_512` | 3,068 B | 0 B |
| `fwlib_bal_768` | 2,902 B | 0 B |
| `fwlib_bal_mldsa44` | 3,934 B | 0 B |
| `fwlib_bal_mldsa65` | 3,874 B | 0 B |
| `fwlib_bal_mldsa87` | 3,942 B | 0 B |
| `fwlib_common` | 1,956 B | 0 B |
| `fwlib_mldsa_common` | 1,664 B | 0 B |
| `libc` | 788 B | 0 B |

#### Cortex-M4 (QEMU mps2-an386), ML-DSA, mode: secure

All vectors passed: **4273 of 4273 vectors passed, 0 failed** (385 s).

Firmware: `pqc-fw (ML-KEM, ML-DSA); mode=secure; link=batch; compiler=gcc 13.2.1 20231009; cflags=-mcpu=cortex-m4 -mthumb -mfloat-abi=soft -Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -ffunction-sections -fdata-sections -fstack-usage; ticks=SysTick at 25 MHz under QEMU -icount (instruction count)`.

| Source | Parameter set | Operation | Expected | Tests | Passed | Failed |
| --- | --- | --- | --- | ---: | ---: | ---: |
| acvp-server | ML-DSA-44 | keygen | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-65 | keygen | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-87 | keygen | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-44 | sign | valid | 360 | 360 | 0 |
| acvp-server | ML-DSA-65 | sign | valid | 360 | 360 | 0 |
| acvp-server | ML-DSA-87 | sign | valid | 360 | 360 | 0 |
| acvp-server | ML-DSA-44 | verify | valid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | invalid | 48 | 48 | 0 |
| acvp-server | ML-DSA-65 | verify | invalid | 48 | 48 | 0 |
| acvp-server | ML-DSA-65 | verify | valid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | invalid | 48 | 48 | 0 |
| acvp-server | ML-DSA-87 | verify | valid | 12 | 12 | 0 |
| wycheproof | ML-DSA-44 | sign | valid | 150 | 150 | 0 |
| wycheproof | ML-DSA-44 | sign | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-44 | verify | valid | 77 | 77 | 0 |
| wycheproof | ML-DSA-44 | verify | invalid | 103 | 103 | 0 |
| wycheproof | ML-DSA-65 | sign | valid | 174 | 174 | 0 |
| wycheproof | ML-DSA-65 | sign | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-65 | verify | valid | 79 | 79 | 0 |
| wycheproof | ML-DSA-65 | verify | invalid | 131 | 131 | 0 |
| wycheproof | ML-DSA-87 | sign | valid | 156 | 156 | 0 |
| wycheproof | ML-DSA-87 | sign | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-87 | verify | valid | 71 | 71 | 0 |
| wycheproof | ML-DSA-87 | verify | invalid | 170 | 170 | 0 |
| pqc-kat | ML-DSA-44 | full | valid | 600 | 600 | 0 |
| pqc-kat | ML-DSA-65 | full | valid | 600 | 600 | 0 |
| pqc-kat | ML-DSA-87 | full | valid | 600 | 600 | 0 |
| **Total** | | | | **4273** | **4273** | **0** |

9 invalid vectors were rejected by the runner rather than the library (seed or message of the wrong length; the API takes fixed 32-byte inputs).

##### Failures

None.

##### On-target KPIs

Peak stack measured on the target: stack painted before each call, measurement overhead (64 B) subtracted. Instructions per call: SysTick under QEMU `-icount`, calibrated at 0.0250 ticks per instruction. Instruction counts are not cycle counts: on a real Cortex-M4, loads, multiplies, taken branches and flash wait states add cycles.

| Parameter set | Operation | Stack | Instructions (median) | Min | Max | Calls |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| ML-DSA-44 | keygen | 2,824 B | 12,914,348 | 12,754,124 | 13,127,287 | 708 |
| ML-DSA-44 | sign | 4,128 B | 72,170,382 | 35,950,204 | 609,119,568 | 1110 |
| ML-DSA-44 | verify | 3,184 B | 8,015,278 | 7,331,506 | 11,473,772 | 1199 |
| ML-DSA-65 | keygen | 2,824 B | 23,354,064 | 23,350,864 | 23,409,979 | 727 |
| ML-DSA-65 | sign | 4,192 B | 166,715,008 | 4,011,318 | 662,684,211 | 1134 |
| ML-DSA-65 | verify | 3,200 B | 14,032,476 | 13,065,973 | 17,490,130 | 1225 |
| ML-DSA-87 | keygen | 2,824 B | 41,286,511 | 41,018,578 | 41,657,714 | 718 |
| ML-DSA-87 | sign | 4,256 B | 228,029,217 | 35,316 | 671,007,259 | 1116 |
| ML-DSA-87 | verify | 3,216 B | 24,415,998 | 23,165,523 | 27,875,692 | 1199 |

Linked code size (linker map, `--gc-sections`). `firmware` is the test harness, not part of the library:

| Part | Flash | Static RAM |
| --- | ---: | ---: |
| `firmware` | 2,842 B | 86,370 B |
| `fwlib_common` | 1,580 B | 0 B |
| `fwlib_mldsa_common` | 1,664 B | 0 B |
| `fwlib_sec_1024` | 4,346 B | 0 B |
| `fwlib_sec_512` | 4,508 B | 0 B |
| `fwlib_sec_768` | 4,348 B | 0 B |
| `fwlib_sec_mldsa44` | 4,884 B | 0 B |
| `fwlib_sec_mldsa65` | 4,824 B | 0 B |
| `fwlib_sec_mldsa87` | 4,860 B | 0 B |
| `libc` | 788 B | 0 B |

#### Cortex-M4 (QEMU mps2-an386), ML-DSA, mode: recompute-v2

All vectors passed: **4273 of 4273 vectors passed, 0 failed** (260 s).

Firmware: `pqc-fw (ML-KEM, ML-DSA); mode=recompute-v2; link=batch; compiler=gcc 13.2.1 20231009; cflags=-mcpu=cortex-m4 -mthumb -mfloat-abi=soft -Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -ffunction-sections -fdata-sections -fstack-usage; ticks=SysTick at 25 MHz under QEMU -icount (instruction count)`.

| Source | Parameter set | Operation | Expected | Tests | Passed | Failed |
| --- | --- | --- | --- | ---: | ---: | ---: |
| acvp-server | ML-DSA-44 | keygen | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-65 | keygen | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-87 | keygen | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-44 | sign | valid | 360 | 360 | 0 |
| acvp-server | ML-DSA-65 | sign | valid | 360 | 360 | 0 |
| acvp-server | ML-DSA-87 | sign | valid | 360 | 360 | 0 |
| acvp-server | ML-DSA-44 | verify | valid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | invalid | 48 | 48 | 0 |
| acvp-server | ML-DSA-65 | verify | invalid | 48 | 48 | 0 |
| acvp-server | ML-DSA-65 | verify | valid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | invalid | 48 | 48 | 0 |
| acvp-server | ML-DSA-87 | verify | valid | 12 | 12 | 0 |
| wycheproof | ML-DSA-44 | sign | valid | 150 | 150 | 0 |
| wycheproof | ML-DSA-44 | sign | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-44 | verify | valid | 77 | 77 | 0 |
| wycheproof | ML-DSA-44 | verify | invalid | 103 | 103 | 0 |
| wycheproof | ML-DSA-65 | sign | valid | 174 | 174 | 0 |
| wycheproof | ML-DSA-65 | sign | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-65 | verify | valid | 79 | 79 | 0 |
| wycheproof | ML-DSA-65 | verify | invalid | 131 | 131 | 0 |
| wycheproof | ML-DSA-87 | sign | valid | 156 | 156 | 0 |
| wycheproof | ML-DSA-87 | sign | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-87 | verify | valid | 71 | 71 | 0 |
| wycheproof | ML-DSA-87 | verify | invalid | 170 | 170 | 0 |
| pqc-kat | ML-DSA-44 | full | valid | 600 | 600 | 0 |
| pqc-kat | ML-DSA-65 | full | valid | 600 | 600 | 0 |
| pqc-kat | ML-DSA-87 | full | valid | 600 | 600 | 0 |
| **Total** | | | | **4273** | **4273** | **0** |

9 invalid vectors were rejected by the runner rather than the library (seed or message of the wrong length; the API takes fixed 32-byte inputs).

##### Failures

None.

##### On-target KPIs

Peak stack measured on the target: stack painted before each call, measurement overhead (64 B) subtracted. Instructions per call: SysTick under QEMU `-icount`, calibrated at 0.0250 ticks per instruction. Instruction counts are not cycle counts: on a real Cortex-M4, loads, multiplies, taken branches and flash wait states add cycles.

| Parameter set | Operation | Stack | Instructions (median) | Min | Max | Calls |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| ML-DSA-44 | keygen | 2,528 B | 6,912,211 | 6,752,395 | 7,125,272 | 708 |
| ML-DSA-44 | sign | 3,024 B | 80,989,198 | 1,694,929 | 636,678,027 | 1110 |
| ML-DSA-44 | verify | 2,880 B | 8,006,360 | 7,322,452 | 11,465,546 | 1199 |
| ML-DSA-65 | keygen | 2,528 B | 12,446,764 | 12,443,804 | 12,502,690 | 727 |
| ML-DSA-65 | sign | 3,024 B | 178,892,769 | 4,349,834 | 665,928,352 | 1134 |
| ML-DSA-65 | verify | 2,896 B | 14,016,561 | 13,049,864 | 17,474,907 | 1225 |
| ML-DSA-87 | keygen | 2,528 B | 21,489,688 | 21,223,002 | 21,861,426 | 718 |
| ML-DSA-87 | sign | 3,024 B | 197,360,336 | 2,713,071 | 659,447,144 | 1116 |
| ML-DSA-87 | verify | 2,912 B | 24,387,758 | 23,137,033 | 27,848,144 | 1199 |

Linked code size (linker map, `--gc-sections`). `firmware` is the test harness, not part of the library:

| Part | Flash | Static RAM |
| --- | ---: | ---: |
| `firmware` | 2,804 B | 86,362 B |
| `fwlib_common` | 1,956 B | 0 B |
| `fwlib_mldsa_common` | 1,664 B | 0 B |
| `fwlib_rec2_mldsa44` | 3,952 B | 0 B |
| `fwlib_rec2_mldsa65` | 3,882 B | 0 B |
| `fwlib_rec2_mldsa87` | 3,944 B | 0 B |
| `fwlib_rec_1024` | 2,960 B | 0 B |
| `fwlib_rec_512` | 3,138 B | 0 B |
| `fwlib_rec_768` | 2,948 B | 0 B |
| `libc` | 788 B | 0 B |

#### Cortex-M4 (QEMU mps2-an386), ML-DSA, mode: secure-v2

All vectors passed: **4273 of 4273 vectors passed, 0 failed** (273 s).

Firmware: `pqc-fw (ML-KEM, ML-DSA); mode=secure-v2; link=batch; compiler=gcc 13.2.1 20231009; cflags=-mcpu=cortex-m4 -mthumb -mfloat-abi=soft -Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -ffunction-sections -fdata-sections -fstack-usage; ticks=SysTick at 25 MHz under QEMU -icount (instruction count)`.

| Source | Parameter set | Operation | Expected | Tests | Passed | Failed |
| --- | --- | --- | --- | ---: | ---: | ---: |
| acvp-server | ML-DSA-44 | keygen | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-65 | keygen | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-87 | keygen | valid | 25 | 25 | 0 |
| acvp-server | ML-DSA-44 | sign | valid | 360 | 360 | 0 |
| acvp-server | ML-DSA-65 | sign | valid | 360 | 360 | 0 |
| acvp-server | ML-DSA-87 | sign | valid | 360 | 360 | 0 |
| acvp-server | ML-DSA-44 | verify | valid | 12 | 12 | 0 |
| acvp-server | ML-DSA-44 | verify | invalid | 48 | 48 | 0 |
| acvp-server | ML-DSA-65 | verify | invalid | 48 | 48 | 0 |
| acvp-server | ML-DSA-65 | verify | valid | 12 | 12 | 0 |
| acvp-server | ML-DSA-87 | verify | invalid | 48 | 48 | 0 |
| acvp-server | ML-DSA-87 | verify | valid | 12 | 12 | 0 |
| wycheproof | ML-DSA-44 | sign | valid | 150 | 150 | 0 |
| wycheproof | ML-DSA-44 | sign | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-44 | verify | valid | 77 | 77 | 0 |
| wycheproof | ML-DSA-44 | verify | invalid | 103 | 103 | 0 |
| wycheproof | ML-DSA-65 | sign | valid | 174 | 174 | 0 |
| wycheproof | ML-DSA-65 | sign | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-65 | verify | valid | 79 | 79 | 0 |
| wycheproof | ML-DSA-65 | verify | invalid | 131 | 131 | 0 |
| wycheproof | ML-DSA-87 | sign | valid | 156 | 156 | 0 |
| wycheproof | ML-DSA-87 | sign | invalid | 9 | 9 | 0 |
| wycheproof | ML-DSA-87 | verify | valid | 71 | 71 | 0 |
| wycheproof | ML-DSA-87 | verify | invalid | 170 | 170 | 0 |
| pqc-kat | ML-DSA-44 | full | valid | 600 | 600 | 0 |
| pqc-kat | ML-DSA-65 | full | valid | 600 | 600 | 0 |
| pqc-kat | ML-DSA-87 | full | valid | 600 | 600 | 0 |
| **Total** | | | | **4273** | **4273** | **0** |

9 invalid vectors were rejected by the runner rather than the library (seed or message of the wrong length; the API takes fixed 32-byte inputs).

##### Failures

None.

##### On-target KPIs

Peak stack measured on the target: stack painted before each call, measurement overhead (64 B) subtracted. Instructions per call: SysTick under QEMU `-icount`, calibrated at 0.0250 ticks per instruction. Instruction counts are not cycle counts: on a real Cortex-M4, loads, multiplies, taken branches and flash wait states add cycles.

| Parameter set | Operation | Stack | Instructions (median) | Min | Max | Calls |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| ML-DSA-44 | keygen | 2,576 B | 12,914,048 | 12,753,844 | 13,126,967 | 708 |
| ML-DSA-44 | sign | 3,256 B | 96,439,276 | 29,740,745 | 664,585,581 | 1110 |
| ML-DSA-44 | verify | 3,184 B | 8,015,278 | 7,331,506 | 11,473,772 | 1199 |
| ML-DSA-65 | keygen | 2,576 B | 23,355,304 | 23,352,064 | 23,411,218 | 727 |
| ML-DSA-65 | sign | 3,272 B | 205,715,148 | 4,154,024 | 670,144,185 | 1134 |
| ML-DSA-65 | verify | 3,200 B | 14,032,476 | 13,065,933 | 17,490,130 | 1225 |
| ML-DSA-87 | keygen | 2,576 B | 41,286,231 | 41,018,258 | 41,657,474 | 718 |
| ML-DSA-87 | sign | 3,288 B | 241,370,262 | 1,567,363 | 669,708,709 | 1116 |
| ML-DSA-87 | verify | 3,216 B | 24,415,998 | 23,165,523 | 27,875,652 | 1199 |

Linked code size (linker map, `--gc-sections`). `firmware` is the test harness, not part of the library:

| Part | Flash | Static RAM |
| --- | ---: | ---: |
| `firmware` | 2,845 B | 86,370 B |
| `fwlib_common` | 1,580 B | 0 B |
| `fwlib_mldsa_common` | 1,664 B | 0 B |
| `fwlib_sec2_mldsa44` | 4,952 B | 0 B |
| `fwlib_sec2_mldsa65` | 4,884 B | 0 B |
| `fwlib_sec2_mldsa87` | 4,928 B | 0 B |
| `fwlib_sec_1024` | 4,346 B | 0 B |
| `fwlib_sec_512` | 4,508 B | 0 B |
| `fwlib_sec_768` | 4,348 B | 0 B |
| `libc` | 788 B | 0 B |

### ML-DSA constant-time check

ξ, K, s1, s2, t0 and rnd are marked secret; key generation, deterministic and hedged signing are run for all three sets (`tests/ct_check_mldsa.c`).

| Build | Reports |
| --- | ---: |
| Library as shipped | 0 |
| Negative control: no declassification | 48 |
| Secure build (`MLDSA_SECURE=1`) | 0 |
| V2 build (`MLDSA_VERSION=2`) | 0 |
| V2 secure build | 0 |

The negative control must report errors (the public rejection decisions depend on secrets until declassified). ML-DSA KPIs are in the ML-DSA section of [`KPI.md`](KPI.md#ml-dsa).

## Notes and limitations

- **Where the figures come from.** Host stack and timing are measured on the machine that ran the report. Cortex-M4 figures come from two sources: static analysis of a clang Thumb-2 build (worst-case stack, code size) and the gcc-built test firmware run under QEMU (all vectors, measured stack, instruction counts, linked size). There are no Cortex-M cycle counts: QEMU counts instructions, and cycles need a board.
- **Against the design estimates (ML-KEM-768, Cortex-M4 worst case):** every operation is within the budgets in `kpi_budgets.json`, which are the estimates plus 25%. The extra over the raw estimates is the call frames of the nested sampling, hashing and multiplication helpers, which the estimates did not count.
- **The API takes input lengths.** `encaps`, `decaps`, `check_ek` and `check_dk` take the length of ek, dk and ct, so that the library performs the FIPS 203 type (length) checks itself. This differs from the fixed-array prototypes in the design document.
- **Rejections by the test harness.** Wycheproof has 60 invalid vectors whose seed or message has the wrong length. The library takes fixed 32-byte d, z and m, so the harness rejects these and counts them as passed. The run reports them separately.
- **Draft-era CCTV vectors.** CCTV's unlucky-sampling keys were generated with the FIPS 203 draft key generation, G(d), not the final G(d‖k). The database therefore tests only their encapsulation and decapsulation, which still exercise the rare sampling path through the ρ inside ek.
- **Not implemented:**
  - Seed-only key storage (`MLKEM_SEED_KEYS`) from the design document.
  - Masking against power analysis (CM-S04 in `docs/countermeasures-catalog.pdf`). The secure build adds fault detection, shuffling and random delays, which raise the cost of attacks but do not replace masking against a high-potential attacker.
- **Fault simulation is a software model.** It shows that each countermeasure catches the fault it is designed for. It does not replace a fault-injection campaign on the real chip (glitch, EM, laser), which can produce faults the model does not cover, such as multiple faults or faults in the countermeasure itself.
