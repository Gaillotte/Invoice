# Low-memory ML-KEM: test report

**Verdict: PASS.** [recompute] 10830/10830 passed, 0 failed; [balanced] 10830/10830 passed, 0 failed. Unit tests: 18 passed, 0 failed. Constant-time check: 0 secret-dependent branches or memory indexes reported.

| Item | Value |
| --- | --- |
| Generated | 2026-12-12 20:45 UTC |
| Repository commit | `b52a557` (report generated from the working tree) |
| Compiler | cc (Ubuntu 13.3.0-6ubuntu2~24.04.1) 13.3.0 |
| Flags | `-Os -std=c99 -Wall -Wextra -Wpedantic -Wshadow -Werror` |
| Host | x86_64, Linux |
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

All vectors passed: **10830 of 10830 vectors passed, 0 failed** (4.8 s).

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

### Peak stack per operation

Measured by filling the unused stack with a pattern, making the call, and finding the deepest byte it wrote; an empty call (256 bytes) is subtracted, so "negligible" means no deeper than an empty call. Host x86-64 build with the flags above; a 32-bit microcontroller build will differ somewhat.

| Parameter set | keygen | encaps | decaps | check_ek | check_dk | Design estimate (keygen / encaps / decaps) |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| ML-KEM-512 | 903 B | 1575 B | 1655 B | negligible | 263 B | not estimated |
| ML-KEM-768 | 887 B | 1559 B | 1639 B | negligible | 263 B | ~0.8 / ~1.3 / ~1.5 KB (recompute mode) |
| ML-KEM-1024 | 887 B | 1559 B | 1639 B | negligible | 263 B | not estimated |

### Timing

Average over 200 calls on this host, one core. The design favours memory over speed.

| Parameter set | keygen | encaps | decaps |
| --- | ---: | ---: | ---: |
| ML-KEM-512 | 128 µs | 179 µs | 213 µs |
| ML-KEM-768 | 207 µs | 291 µs | 347 µs |
| ML-KEM-1024 | 349 µs | 414 µs | 476 µs |

## Mode: balanced

All vectors passed: **10830 of 10830 vectors passed, 0 failed** (3.7 s).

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

### Peak stack per operation

Measured by filling the unused stack with a pattern, making the call, and finding the deepest byte it wrote; an empty call (256 bytes) is subtracted, so "negligible" means no deeper than an empty call. Host x86-64 build with the flags above; a 32-bit microcontroller build will differ somewhat.

| Parameter set | keygen | encaps | decaps | check_ek | check_dk | Design estimate (keygen / encaps / decaps) |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| ML-KEM-512 | 951 B | 1879 B | 1959 B | negligible | 263 B | not estimated |
| ML-KEM-768 | 967 B | 2263 B | 2343 B | negligible | 263 B | ~0.8 / ~1.3 / ~1.5 KB (recompute mode) |
| ML-KEM-1024 | 967 B | 2647 B | 2727 B | negligible | 263 B | not estimated |

### Timing

Average over 200 calls on this host, one core. The design favours memory over speed.

| Parameter set | keygen | encaps | decaps |
| --- | ---: | ---: | ---: |
| ML-KEM-512 | 130 µs | 149 µs | 183 µs |
| ML-KEM-768 | 219 µs | 247 µs | 302 µs |
| ML-KEM-1024 | 348 µs | 390 µs | 489 µs |

## Constant-time check

Secret inputs (d, z, m, ŝ and z inside dk) are marked undefined under Valgrind memcheck, which then reports every branch and memory index that depends on them. All three parameter sets were run through keygen, encaps, and decaps of a valid and a modified ciphertext.

| Build | Reports |
| --- | ---: |
| Library as shipped (ρ declassified, as it is public) | 0 |
| Negative control: ρ left marked secret | 18 |

The negative control must report the rejection sampling in SampleNTT, which branches on ρ. That it does shows the check can see secret-dependent branches. Valgrind cannot see variable-time instructions; the library has no division on secrets, but Compress uses 64-bit multiplications, which are variable-time on some cores (for example Cortex-M3 long multiplies).

## Static stack frames and code size (recompute build)

From `-fstack-usage`: each entry point's own frame, excluding callees. The measured peaks above include callees.

| Function | ML-KEM-512 | ML-KEM-768 | ML-KEM-1024 |
| --- | ---: | ---: | ---: |
| `keypair_derand` | 944 B | 944 B | 944 B |
| `encaps_derand` | 1472 B | 1472 B | 1472 B |
| `decaps` | 1552 B | 1552 B | 1552 B |
| `check_ek` | 32 B | 32 B | 32 B |
| `check_dk` | 256 B | 256 B | 256 B |

Code size (`.text`, this host; a Thumb-2 build will be smaller):

| Object | Bytes |
| --- | ---: |
| `rec/mlkem512.o` | 5495 |
| `rec/mlkem768.o` | 5185 |
| `rec/mlkem1024.o` | 5184 |
| `fips202.o` | 1328 |
| `arith.o` | 1030 |

## Notes and limitations

- **Measurements are from the host.** Stack figures come from an x86-64 build. A 32-bit microcontroller build has smaller frames for pointers and saved registers, but the polynomial buffers (512 B each) and the Keccak state (208 B) dominate and stay the same.
- **Against the design estimates (ML-KEM-768, recompute mode):**
  - Key generation is close to its ~0.8 KB estimate.
  - Encapsulation is about 260 B above its ~1.3 KB estimate, and decapsulation about 140 B above its ~1.5 KB estimate. The difference is the call frames of the nested sampling, hashing and multiplication helpers, which the estimate did not count.
- **The API takes input lengths.** `encaps`, `decaps`, `check_ek` and `check_dk` take the length of ek, dk and ct, so that the library performs the FIPS 203 type (length) checks itself. This differs from the fixed-array prototypes in the design document.
- **Rejections by the test harness.** Wycheproof has 60 invalid vectors whose seed or message has the wrong length. The library takes fixed 32-byte d, z and m, so the harness rejects these and counts them as passed. The run reports them separately.
- **Draft-era CCTV vectors.** CCTV's unlucky-sampling keys were generated with the FIPS 203 draft key generation, G(d), not the final G(d‖k). The database therefore tests only their encapsulation and decapsulation, which still exercise the rare sampling path through the ρ inside ek.
- **Not implemented:**
  - Seed-only key storage (`MLKEM_SEED_KEYS`) from the design document.
  - Masking against power analysis.
  - Fault countermeasures.
