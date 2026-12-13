# Low-memory ML-KEM: test report

**Verdict: PASS.** [recompute] 10830/10830 passed, 0 failed; [balanced] 10830/10830 passed, 0 failed; [secure] 10830/10830 passed, 0 failed. Unit tests: 18 passed, 0 failed. Fault simulation: as expected in both builds. Constant-time check: 0 secret-dependent branches or memory indexes reported (0 in the secure build).

| Item | Value |
| --- | --- |
| Generated | 2026-12-13 08:59 UTC |
| Repository commit | `8adef8a` (report generated from the working tree) |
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

All vectors passed: **10830 of 10830 vectors passed, 0 failed** (3.9 s).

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

All vectors passed: **10830 of 10830 vectors passed, 0 failed** (11.8 s).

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
| ML-KEM-512 | keygen | 960 B | 1,740,734 | 1,738,533 | 1,797,699 | 1320 |
| ML-KEM-512 | encaps | 1,592 B | 2,337,673 | 2,335,513 | 2,394,679 | 1184 |
| ML-KEM-512 | decaps | 1,696 B | 2,795,399 | 2,793,199 | 2,852,405 | 2217 |
| ML-KEM-512 | check_ek | 0 B | 5,400 | 5,400 | 5,440 | 10 |
| ML-KEM-512 | check_dk | 368 B | 341,794 | 341,754 | 341,794 | 10 |
| ML-KEM-768 | keygen | 952 B | 2,815,561 | 2,811,681 | 2,925,332 | 1321 |
| ML-KEM-768 | encaps | 1,584 B | 3,715,251 | 3,711,371 | 3,826,182 | 1184 |
| ML-KEM-768 | decaps | 1,688 B | 4,378,477 | 4,374,597 | 4,489,448 | 2218 |
| ML-KEM-768 | check_ek | 0 B | 8,080 | 8,080 | 8,120 | 10 |
| ML-KEM-768 | check_dk | 368 B | 511,251 | 511,251 | 511,291 | 10 |
| ML-KEM-1024 | keygen | 952 B | 4,501,590 | 4,495,889 | 4,612,021 | 1322 |
| ML-KEM-1024 | encaps | 1,584 B | 5,976,677 | 5,970,997 | 6,087,448 | 1184 |
| ML-KEM-1024 | decaps | 1,688 B | 6,853,165 | 6,847,484 | 6,963,776 | 2219 |
| ML-KEM-1024 | check_ek | 0 B | 10,801 | 10,761 | 10,801 | 10 |
| ML-KEM-1024 | check_dk | 368 B | 680,748 | 680,708 | 680,748 | 10 |

Linked code size (linker map, `--gc-sections`). `firmware` is the test harness, not part of the library:

| Part | Flash | Static RAM |
| --- | ---: | ---: |
| `firmware` | 1,858 B | 21,104 B |
| `fwlib_common` | 1,956 B | 0 B |
| `fwlib_rec_1024` | 2,960 B | 0 B |
| `fwlib_rec_512` | 3,138 B | 0 B |
| `fwlib_rec_768` | 2,948 B | 0 B |
| `libc` | 788 B | 0 B |

## Cortex-M4 (QEMU mps2-an386), mode: balanced

All vectors passed: **10830 of 10830 vectors passed, 0 failed** (17 s).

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
| ML-KEM-512 | keygen | 960 B | 1,733,773 | 1,731,333 | 1,791,139 | 1320 |
| ML-KEM-512 | encaps | 1,872 B | 1,800,620 | 1,798,219 | 1,858,025 | 1184 |
| ML-KEM-512 | decaps | 1,976 B | 2,258,385 | 2,255,945 | 2,315,751 | 2217 |
| ML-KEM-512 | check_ek | 0 B | 5,400 | 5,400 | 5,440 | 10 |
| ML-KEM-512 | check_dk | 368 B | 341,794 | 341,754 | 341,794 | 10 |
| ML-KEM-768 | keygen | 968 B | 2,800,040 | 2,795,799 | 2,909,930 | 1321 |
| ML-KEM-768 | encaps | 2,256 B | 3,014,421 | 3,010,141 | 3,125,832 | 1184 |
| ML-KEM-768 | decaps | 2,360 B | 3,677,647 | 3,673,407 | 3,789,098 | 2218 |
| ML-KEM-768 | check_ek | 0 B | 8,080 | 8,080 | 8,120 | 10 |
| ML-KEM-768 | check_dk | 368 B | 511,251 | 511,251 | 511,291 | 10 |
| ML-KEM-1024 | keygen | 968 B | 4,474,027 | 4,467,766 | 4,584,858 | 1322 |
| ML-KEM-1024 | encaps | 2,640 B | 4,724,952 | 4,718,751 | 4,836,163 | 1184 |
| ML-KEM-1024 | decaps | 2,744 B | 5,601,440 | 5,595,239 | 5,712,531 | 2219 |
| ML-KEM-1024 | check_ek | 0 B | 10,801 | 10,761 | 10,801 | 10 |
| ML-KEM-1024 | check_dk | 368 B | 680,748 | 680,748 | 680,748 | 10 |

Linked code size (linker map, `--gc-sections`). `firmware` is the test harness, not part of the library:

| Part | Flash | Static RAM |
| --- | ---: | ---: |
| `firmware` | 1,857 B | 21,104 B |
| `fwlib_bal_1024` | 2,912 B | 0 B |
| `fwlib_bal_512` | 3,068 B | 0 B |
| `fwlib_bal_768` | 2,902 B | 0 B |
| `fwlib_common` | 1,956 B | 0 B |
| `libc` | 788 B | 0 B |

## Cortex-M4 (QEMU mps2-an386), mode: secure

All vectors passed: **10830 of 10830 vectors passed, 0 failed** (39 s).

Firmware: `mlkem-fw; mode=secure; link=batch; compiler=gcc 13.2.1 20231009; cflags=-mcpu=cortex-m4 -mthumb -mfloat-abi=soft -Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror -ffunction-sections -fdata-sections -fstack-usage; ticks=SysTick at 25 MHz under QEMU -icount (instruction count)`.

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
| ML-KEM-512 | keygen | 1,784 B | 11,584,401 | 11,573,642 | 11,869,213 | 1320 |
| ML-KEM-512 | encaps | 1,624 B | 4,548,785 | 4,544,425 | 4,662,693 | 1184 |
| ML-KEM-512 | decaps | 1,680 B | 5,219,958 | 5,215,518 | 5,333,866 | 2217 |
| ML-KEM-512 | check_ek | 0 B | 5,399 | 5,399 | 5,439 | 10 |
| ML-KEM-512 | check_dk | 368 B | 341,725 | 341,685 | 341,725 | 10 |
| ML-KEM-768 | keygen | 1,784 B | 18,633,256 | 18,613,858 | 19,181,841 | 1321 |
| ML-KEM-768 | encaps | 1,624 B | 7,372,542 | 7,364,823 | 7,594,320 | 1184 |
| ML-KEM-768 | decaps | 1,680 B | 8,325,847 | 8,318,088 | 8,547,705 | 2218 |
| ML-KEM-768 | check_ek | 0 B | 8,119 | 8,079 | 8,119 | 10 |
| ML-KEM-768 | check_dk | 368 B | 511,148 | 511,148 | 511,188 | 10 |
| ML-KEM-1024 | keygen | 1,784 B | 29,990,920 | 29,962,083 | 30,542,945 | 1322 |
| ML-KEM-1024 | encaps | 1,624 B | 12,035,876 | 12,024,557 | 12,257,334 | 1184 |
| ML-KEM-1024 | decaps | 1,680 B | 13,282,791 | 13,271,312 | 13,503,889 | 2219 |
| ML-KEM-1024 | check_ek | 0 B | 10,778 | 10,758 | 10,798 | 10 |
| ML-KEM-1024 | check_dk | 368 B | 680,611 | 680,571 | 680,611 | 10 |

Linked code size (linker map, `--gc-sections`). `firmware` is the test harness, not part of the library:

| Part | Flash | Static RAM |
| --- | ---: | ---: |
| `firmware` | 1,899 B | 21,112 B |
| `fwlib_common` | 1,580 B | 0 B |
| `fwlib_sec_1024` | 4,346 B | 0 B |
| `fwlib_sec_512` | 4,508 B | 0 B |
| `fwlib_sec_768` | 4,348 B | 0 B |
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
| Peak stack, Cortex-M4 under QEMU (measured) | 952 B | 1,584 B | 1,688 B |
| Peak stack, host (measured) | 855 B | 1,543 B | 1,639 B |
| Static RAM (.data + .bss) | 0 B | 0 B | 0 B |
| Median time, host | 170 µs | 238 µs | 283 µs |
| Instructions, Cortex-M4 under QEMU | 2,815,561 | 3,715,251 | 4,378,477 |

Code size (flash), Cortex-M4, ML-KEM-768 alone: **6,108 B** (clang objects), **4,904 B** linked with gcc in the QEMU firmware.

On the emulated Cortex-M4: 10830 of 10830 database vectors passed.

All 6 budgets met. Generated 2026-12-13 08:59 UTC by the `kpi` build target.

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
