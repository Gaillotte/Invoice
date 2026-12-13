---
title: Countermeasures Catalog
subtitle: Security countermeasures for high-security embedded code against attackers with high attack potential, and how the ML-KEM and ML-DSA library applies them
---

# 1. Purpose and scope

This catalog lists the countermeasures recognised in the evaluation of high-security embedded products against an attacker with **high attack potential**:
- smart cards, secure elements and secure microcontrollers;
- Common Criteria `AVA_VAN.5` / EUCC assurance level "high";
- FIPS 140-3 levels 3 and 4.

For each countermeasure it gives:
- the threat it counters and its principle;
- its strength and limits;
- its cost;
- references;
- its **status in this ML-KEM library**.

The library can be compiled in two ways:

| Build | Switch | What it contains |
| --- | --- | --- |
| Baseline ("unsecure") | `MLKEM_SECURE=0` (default) | Constant-time code, FIPS 203 input checks, wiping of secrets. No platform hooks needed |
| Secure | `MLKEM_SECURE=1` | Baseline plus fault detection (redundancy, hardened comparisons, loop and control-flow checks, pairwise consistency test), shuffling and random delays. Needs two platform hooks: a random source and a fault handler |

Each countermeasure of the secure build can also be switched on or off on its own (chapter 9).

Chapters 2 to 11 were written for ML-KEM. ML-DSA (FIPS 204), in the same library, has its own threats and its own secure build (`MLDSA_SECURE`, or `PQC_SECURE` for both algorithms): chapter 12 maps the catalog onto it.

**What this catalog is not.** Software countermeasures alone do not make a product resistant to a high-potential attacker. That resistance comes from four things together:
- a certified secure hardware platform (sensors, shields, memory encryption, hardware noise);
- software countermeasures, including **masking**, which this library does not implement yet (CM-S04);
- secure key management;
- a security evaluation with real side-channel and fault-injection testing.

The secure build is one necessary layer of that stack, not the whole stack. Chapter 11 states exactly what is and is not covered.

## 1.1 How to read an entry

Each entry has an identifier `CM-<class><number>`:

| Class | Meaning |
| --- | --- |
| `S` | Side-channel analysis: timing, cache, power, electromagnetic (passive attacks) |
| `F` | Fault injection: voltage and clock glitches, electromagnetic pulses, laser, body bias (active attacks) |
| `P` | Physical and invasive attacks: probing, reverse engineering, tampering |
| `L` | Logical and software attacks |
| `K` | Key management and protocol level |
| `A` | Assurance: development, verification and evaluation activities |

Each entry has one of these statuses:

| Status | Meaning |
| --- | --- |
| **Implemented (all builds)** | Present in the baseline and secure builds |
| **Implemented (secure build)** | Present when `MLKEM_SECURE=1`, or when its own switch is set |
| **Partial** | Some of the measure is implemented; the entry says which part |
| **Platform** | Must be provided by the chip, the operating system or the application, not by a portable C library |
| **Not implemented** | Applicable to the library but not done; the entry gives the roadmap |

# 2. Threat model

## 2.1 Attack potential

Common Criteria rates an attack by the effort needed to identify and exploit it:
- elapsed time;
- expertise;
- knowledge of the target;
- access to the target (number of samples, opportunity);
- equipment.

The JIL document *Application of Attack Potential to Smartcards and Similar Devices* (version 3.2.1, February 2024) gives the scale used for chips. ENISA's EUCC state-of-the-art document is based on it. A product claiming `AVA_VAN.5` must resist every attack rated below "beyond high".

## 2.2 Attacker capabilities assumed

| Capability | Examples |
| --- | --- |
| Physical possession of several samples | Can open, decap, and destroy devices to prepare an attack on another one |
| Power and electromagnetic measurement | Oscilloscopes, near-field probes, millions of traces, profiling on an open sample (template and deep-learning attacks) |
| Fault injection | Voltage and clock glitches, electromagnetic fault injection, laser on front or back side, single and multiple faults, precise timing |
| Invasive access | Microprobing, focused ion beam edits, reading memories |
| Chosen inputs | Sending chosen or malformed ciphertexts and keys, many times, observing results and errors |
| Knowledge | Public specification, the source code (assumed known), published attacks |

## 2.3 Attacks on ML-KEM implementations

| Attack family | What it exploits | Main countermeasures |
| --- | --- | --- |
| Timing, including KyberSlash | Secret-dependent division and branches | CM-S01, CM-S02, CM-S03 |
| Compiler-introduced branches ("Clangover") | The compiler turns constant-time C into a branch on a secret | CM-S03, CM-A03 |
| Single-trace (horizontal) attacks | Leakage of the NTT, of noise sampling (CBD) and of message encoding in one trace | CM-S05, CM-S04, CM-S12 |
| Differential and correlation power or EM analysis | Repeated use of the long-term secret s-hat in decryption | CM-S04, CM-S05, CM-S06, CM-K01 |
| Plaintext-checking and decryption-failure oracles | Re-encryption and comparison reveal whether the decrypted message changed | CM-S04, CM-S09 |
| Fault on the comparison or selection | Skipping the equality test turns the CCA-secure KEM into a CPA-secure one; chosen ciphertexts then recover the key | CM-F01, CM-F03, CM-F04, CM-F06 |
| Fault on decoding before re-encryption | An instruction skip in message decoding; whether the fault is effective reveals key information | CM-F01, CM-F08, CM-S04 |
| Faults on key generation or encapsulation | Weak or wrong keys and ciphertexts | CM-F05, CM-F01 |
| Faults on masked implementations | Fault attacks that bypass masking, such as "Roulette", or target the conversion from arithmetic to Boolean shares in the comparison | CM-F01, CM-F02, integrity-checked conversions |
| Probing | Reading intermediate values on internal wires | CM-S04, CM-P01 |

# 3. Summary of all countermeasures

| ID | Countermeasure | Threat | Status in this library |
| --- | --- | --- | --- |
| CM-S01 | Constant-time control flow | Timing, SPA | Implemented (all builds) |
| CM-S02 | No secret-dependent memory addresses | Cache, timing | Implemented (all builds) |
| CM-S03 | No variable-time instructions; compiler-proof constant time | Timing | Implemented (all builds), with one noted limit |
| CM-S04 | Masking (Boolean and arithmetic, first and higher order) | DPA, CPA, probing | Not implemented |
| CM-S05 | Shuffling (random order of independent operations) | DPA, single-trace | Implemented (secure build), partial coverage |
| CM-S06 | Random delays and dummy operations | DPA, fault timing | Implemented (secure build) |
| CM-S07 | Hardware hiding (noise, filtering, dual-rail logic, jitter) | Power, EM | Platform |
| CM-S08 | Secret re-randomisation between uses | DPA | Not implemented (needs CM-S04) |
| CM-S09 | Oracle-free decapsulation (implicit rejection, no failure signal) | Plaintext-checking oracles | Implemented (all builds) |
| CM-S10 | Microarchitectural isolation (caches, speculation) | Cache, speculative attacks | Not applicable on Cortex-M4; Platform elsewhere |
| CM-S11 | Minimal secret lifetime and wiping | Memory remanence, later leakage | Implemented (all builds) |
| CM-S12 | Word-level processing of secret bits | Single-trace on bit manipulations | Partial |
| CM-F01 | Temporal redundancy (compute twice and compare) | Transient faults | Implemented (secure build) |
| CM-F02 | Spatial redundancy and complementary encodings | Faults on data | Partial |
| CM-F03 | Hardened comparisons and decisions | Faults on tests | Implemented (secure build) |
| CM-F04 | Loop and iteration integrity | Instruction skip, loop abort | Implemented (secure build) |
| CM-F05 | Consistency tests after computation (PCT) | Faults on key generation | Implemented (secure build) |
| CM-F06 | Control-flow integrity | Instruction skip, jumps | Implemented (secure build), decapsulation |
| CM-F07 | Double-checked alarms and fail-safe defaults | Skipped checks | Implemented (secure build) |
| CM-F08 | Fault response: wipe, count, lock | Repeated fault attacks | Implemented (hook); policy is Platform |
| CM-F09 | Infective computation | Faults (alternative to detection) | Not implemented (by choice) |
| CM-F10 | Integrity of stored keys and code | Persistent faults, tampering | Partial |
| CM-F11 | Input validation (FIPS 203 checks) | Malformed and fault-induced inputs | Implemented (all builds) |
| CM-F12 | Random-source health monitoring | Faults on the RNG | Platform |
| CM-F13 | Hardware fault sensors and detectors | Glitch, EM, laser | Platform |
| CM-P01 | Probing security through masking | Microprobing | Not implemented (needs CM-S04) |
| CM-P02 | Bus and memory encryption and scrambling | Probing, memory readout | Platform |
| CM-P03 | Active shield and tamper response | Invasive attacks | Platform |
| CM-P04 | Debug interface lock | Debug access | Platform |
| CM-L01 | Memory safety by design | Software exploitation | Implemented (all builds) |
| CM-L02 | Isolation (MPU, TrustZone-M, secure element) | Software attacks from other code | Platform |
| CM-L03 | Compiler hardening | Software exploitation, uninitialised data | Recommended build options |
| CM-L04 | Uniform, minimal error reporting | Error oracles | Implemented (all builds) |
| CM-L05 | Secure boot and firmware integrity | Malicious firmware | Platform |
| CM-L06 | Test and debug code removed from products | Backdoors, leaks | Implemented (all builds) |
| CM-K01 | Ephemeral keys and usage limits | DPA on long-term keys, fault campaigns | Protocol / Platform |
| CM-K02 | Seed-only key storage with integrity | Key tampering, storage size | Not implemented |
| CM-K03 | Hybrid key exchange | Undiscovered weaknesses | Protocol |
| CM-K04 | Approved random source for d, z, m | Weak keys | Caller |
| CM-A01 | Leakage assessment (TVLA, ISO/IEC 17825) | Side channels | Not done (needs board and probe) |
| CM-A02 | Fault-injection testing | Faults | Partial: software simulation done |
| CM-A03 | Binary-level verification of countermeasures | Compiler effects | Partial |
| CM-A04 | Power-up self-tests (known-answer tests) | Faulty implementation | Not implemented (application) |
| CM-A05 | Independent security evaluation | All | Product |

# 4. Side-channel countermeasures

### CM-S01 Constant-time control flow

**Status: Implemented (all builds).**

- **Threat:** timing attacks and simple power analysis. A branch on a secret changes execution time and the shape of the power trace.
- **Principle:** no branch, loop bound or early exit depends on secret data. Conditional operations use masks: `r = a ^ (mask & (a ^ b))`.
- **Strength and limits:** removes timing leakage completely, and the gross SPA patterns. Data-dependent power consumption remains, so it does not stop DPA (that needs CM-S04).
- **Cost:** none to small.
- **In this library:** sampling, noise generation, compression, the decapsulation comparison and the key selection are branch-free on secrets. Rejection sampling branches only on public rho. Checked under Valgrind (CM-A03), with a negative control.
- **References:** Kocher 1996; Witteman and Oostdijk 2008; BearSSL constant-time notes.

### CM-S02 No secret-dependent memory addresses

**Status: Implemented (all builds).**

- **Threat:** cache-timing and access-pattern attacks; address-bus leakage in power traces.
- **Principle:** no table lookup or array index computed from a secret.
- **Strength and limits:** complete against cache attacks if respected everywhere. It also reduces address leakage on cacheless microcontrollers.
- **Cost:** none for ML-KEM.
- **In this library:** the zeta tables are indexed by loop counters only; packing and unpacking use fixed positions. In the secure build, shuffled indexes depend on public random values, never on secrets.

### CM-S03 No variable-time instructions; compiler-proof constant time

**Status: Implemented (all builds), with one noted limit.**

- **Threat:**
  - instructions whose duration depends on their operands: division on most cores, early-terminating multipliers on some;
  - compilers that turn constant-time C into branches.
- **Principle:**
  - replace division by multiply-and-shift;
  - put *value barriers* (an empty asm that hides a value from the optimiser) on secret masks;
  - verify the compiled code, not the source.
- **Strength and limits:** KyberSlash recovered keys in minutes to hours from a secret-dependent division in the reference code. "Clangover" showed clang turning a masked message expansion into a branch.
- **Cost:** none.
- **In this library:**
  - `compress_d` uses multiply-and-shift only;
  - `ct_barrier_u8` protects the message-bit mask and the selection mask;
  - the Valgrind check runs on the shipped `-Os` code with gcc and clang.
  - **Limit:** `compress_d` uses a 64-bit multiplication, which is variable-time on some cores, for example the Cortex-M3 `UMULL`. Check the target's instruction timing before using those cores.
- **References:** Bernstein et al., KyberSlash, TCHES 2025; Purnal, "Clangover", 2024.

### CM-S04 Masking

**Status: Not implemented.** Setting `MLKEM_CM_MASKING=1` stops the build with an error, so nobody can believe it is there.

- **Threat:** differential and correlation power or EM analysis, template and deep-learning attacks, and probing, all against the long-term secret s-hat and the decrypted message.
- **Principle:** split every secret into *d* + 1 random shares (arithmetic shares modulo q for polynomials, Boolean shares for bits and hashes) and compute on the shares, so that any *d* observations are independent of the secret. The parts needed for ML-KEM:
  - arithmetic masking of s-hat and of the decryption;
  - masked message decoding, which needs an arithmetic-to-Boolean conversion;
  - masked Keccak (G and the PRF);
  - masked noise sampling (CBD, which needs a Boolean-to-arithmetic conversion);
  - masked compression;
  - a **masked ciphertext comparison**.
- **Strength and limits:** the main recognised countermeasure against DPA by a high-potential attacker; it gives provable security in the probing model. Its limits:
  - First-order masking is broken by second-order and horizontal attacks given enough traces. A 2026 preprint recovers the key of a first-order masked Kyber768 on a Cortex-M4 from about 2,200 traces.
  - Several published masked comparisons were broken: hash-based comparison from 6,000 traces.
  - Masking must be combined with CM-S05 and hardware noise, and checked by leakage assessment.
- **Cost:** large. First-order masked decapsulation costs about 3.0 to 3.1 million cycles on a Cortex-M4, about 3.5× the unprotected pqm4 code, and needs fresh randomness for every call. Higher orders cost much more. Memory doubles at least for every masked value; with the streamed design that is about one more polynomial per share.
- **Roadmap:**
  1. Arithmetic masking of s-hat and of the decryption accumulator.
  2. Masked decoding (A2B).
  3. Masked SHA3-512 and SHAKE256 (Keccak with a masked chi).
  4. Masked CBD (B2A).
  5. Masked compression and the masked comparison of D'Anvers et al.
  6. Key re-randomisation (CM-S08).
  7. TVLA on a board (CM-A01).
- **References:** Chari et al. 1999; Ishai, Sahai and Wagner 2003; Bos et al., "Masking Kyber", TCHES 2021; Heinz et al., "First-Order Masked Kyber on ARM Cortex-M4", ePrint 2022/058; D'Anvers et al., "Higher-Order Masked Ciphertext Comparison", TCHES 2022; Jahandideh and Batina, ePrint 2026/2448.

### CM-S05 Shuffling

**Status: Implemented (secure build), partial coverage.** Switch: `MLKEM_CM_SHUFFLE`.

- **Threat:** DPA and single-trace attacks that need to know *when* a given coefficient is processed.
- **Principle:** run independent operations in a random order. The attacker must then guess the position, which divides the signal and multiplies the number of traces needed.
- **Strength and limits:** cheap and composable with masking. Alone it is not sufficient against high attack potential: belief-propagation and template attacks have defeated shuffling, and coarse shuffling leaves the permutation guessable. Use a full random permutation where memory allows, and combine with masking.
- **Cost:** a few random words per polynomial and a small loop overhead.
- **In this library:**
  - **NTT and inverse NTT:** each of the 7 layers starts at a random one of its 128 butterflies and wraps around (`mlkem_ntt_shuffled`, `mlkem_invntt_shuffled`).
  - **Inner products:** the decryption inner product s-hat^T · u-hat and the products t-hat · r-hat run in a random order of their K terms and start at a random coefficient pair.
  - **Message bits:** message decoding and encoding start at a random coefficient.
  - **Not shuffled:** noise sampling (CBD) and matrix sampling follow the Keccak output stream, so they keep their order. Shuffling them needs the stream buffered or a masked CBD.
  - **Limit:** rotation (a random start) is weaker than a full permutation. A full Fisher-Yates permutation of 128 pairs costs 128 bytes of RAM, a trade-off left to the product.
- **References:** Veyrat-Charvillon et al., "Shuffling against side-channel attacks: a comprehensive study", ASIACRYPT 2012; Ravi et al., ePrint 2020/1038; Primas et al., CHES 2017.

### CM-S06 Random delays and dummy operations

**Status: Implemented (secure build).** Switch: `MLKEM_CM_DELAY`; length mask `MLKEM_CM_DELAY_MAX` (default 31).

- **Threat:** trace alignment for DPA, and precise timing of fault injection.
- **Principle:** insert random-length idle loops between phases, so the same operation happens at a different time in every run.
- **Strength and limits:** weak alone, because traces can be realigned by pattern matching. A uniform delay distribution is easier to remove than Coron and Kizhvatov's "floating mean" method. It makes single-shot fault injection harder to aim.
- **Cost:** the average delay per insertion point (about 16 iterations by default).
- **In this library:** delays are placed before:
  - decryption, re-encryption and key selection;
  - the redundant runs;
  - key-generation phases;
  - encryption.
- **References:** Clavier, Coron and Dabbous 2000; Coron and Kizhvatov, CHES 2009.

### CM-S07 Hardware hiding

**Status: Platform.**

- **Threat:** power and EM analysis.
- **Principle:**
  - noise generators;
  - on-chip power filtering and regulation;
  - dual-rail or precharge logic;
  - random clock jitter and frequency changes;
  - cryptographic coprocessors with constant power.
- **Strength and limits:** raises the noise level, multiplying the traces needed. A certified secure element is the normal base for high attack potential.
- **In this library:** none (portable C). Choose a certified secure microcontroller or secure element and enable its noise and jitter options.

### CM-S08 Secret re-randomisation between uses

**Status: Not implemented** (needs CM-S04).

- **Threat:** DPA on a long-term key used many times.
- **Principle:** store the key masked and refresh the shares after each use, so that no two executions see the same shares.
- **In this library:** step 6 of the CM-S04 roadmap.

### CM-S09 Oracle-free decapsulation

**Status: Implemented (all builds).**

- **Threat:** plaintext-checking and decryption-failure oracles. Telling an attacker whether a modified ciphertext was "accepted" leaks the key.
- **Principle:** FIPS 203 implicit rejection:
  - always return a 32-byte key;
  - derive a pseudo-random key from z when the re-encryption differs;
  - no error code, no early exit and no timing difference between the two cases.
- **Strength and limits:** complete at the interface. Power and EM side channels on the re-encryption and comparison can still build an oracle (the "curse of re-encryption"). Against that, mask the re-encryption and comparison (CM-S04).
- **In this library:** comparison on the fly, with a constant-time selection behind a value barrier. In the secure build the selection is verified (CM-F03).
- **References:** FIPS 203; Ueno et al., "Curse of Re-encryption", TCHES 2022; Hermelink et al., ACM CCS 2024 (ePrint 2024/060).

### CM-S10 Microarchitectural isolation

**Status: Not applicable** on the Cortex-M4, which has no data cache and no speculation. **Platform** on application processors.

- **Principle:** on cores with caches, branch predictors and speculation:
  - respect CM-S01 and CM-S02;
  - flush or partition caches;
  - run cryptography on a dedicated core or in a secure element.

### CM-S11 Minimal secret lifetime and wiping

**Status: Implemented (all builds).**

- **Threat:**
  - secrets left in RAM and read later through a software bug, a debug port or memory remanence;
  - leakage when stale data is overwritten.
- **Principle:** keep secrets in as few places as possible for as short a time as possible, and erase them with a write the compiler cannot remove.
- **In this library:**
  - the streamed design keeps at most two polynomials;
  - every function wipes its Keccak state, polynomials, seeds and intermediate keys with `mlkem_wipe` (volatile writes) before returning;
  - on a detected fault the outputs are wiped too (CM-F08).
  - **The caller** must wipe d, z, m and the shared key.

### CM-S12 Word-level processing of secret bits

**Status: Partial.**

- **Threat:** single-trace attacks on operations that handle one secret bit at a time. Message encoding and decoding leak the message bit by bit.
- **Principle:** process secret bits in full words (bitslicing), mask them, and shuffle the order.
- **In this library:**
  - message encoding uses a value barrier and a branch-free mask, shuffled in the secure build;
  - decoding writes bits into bytes, shuffled in the secure build.
  - Masking these steps is part of CM-S04.
- **References:** analysis of message encoding in single-trace attacks: arXiv 2304.02102.

# 5. Fault-injection countermeasures

### CM-F01 Temporal redundancy

**Status: Implemented (secure build).** Switch: `MLKEM_CM_REDUNDANT`.

- **Threat:** a transient fault (glitch, EM pulse, laser) that changes one execution.
- **Principle:** compute a sensitive step twice and compare. A single transient fault makes the results differ.
- **Strength and limits:** detects any single transient fault in the duplicated step. It does not detect:
  - a fault repeated identically in both runs; reduced here by shuffling and delays, so the runs differ in time and order;
  - a permanent fault;
  - a fault in the comparison itself; reduced by CM-F03 and CM-F07.
- **Cost:** one more execution of the protected step (see chapter 10).
- **In this library:**
  - **Decapsulation:** the decryption runs twice and the two messages are compared, which catches the Pessl-Prokop decoding fault. The re-encryption also runs twice, and the two comparison results must agree.
  - **Encapsulation:** the ciphertext is computed again and compared with the one written.
  - **Shuffling:** each run uses a different random order.
- **References:** Bar-El et al., "The Sorcerer's Apprentice Guide to Fault Attacks", Proc. IEEE 2006; Pessl and Prokop, "Fault Attacks on CCA-secure Lattice KEMs", TCHES 2021.

### CM-F02 Spatial redundancy and complementary encodings

**Status: Partial.**

- **Threat:** a fault on one register or memory word.
- **Principle:**
  - keep critical values twice, or as a value and its complement, and check consistency;
  - in hardware, lockstep cores and error-detecting codes.
- **In this library:** the comparison is accumulated twice with different operations, an OR of XORs and a sum of differences (see CM-F03). Lockstep cores and memory error-detecting codes are Platform features.

### CM-F03 Hardened comparisons and decisions

**Status: Implemented (secure build).** Switch: `MLKEM_CM_HARDENED`.

- **Threat:** forcing a security decision by faulting one value. Examples:
  - clearing the comparison result;
  - forcing the selection mask;
  - corrupting the selection loop.
- **Principle:**
  - never base a decision on one bit or register;
  - compute it twice, independently;
  - verify the result after acting on it;
  - use multi-bit "magic" values for states.
- **In this library:**
  - two comparison accumulators with different arithmetic: the byte XOR OR-ed (`diff`) and the sum of byte differences (`sum`). They must agree.
  - after the constant-time selection, the shared key is recomputed from the second accumulator and compared, so a forced mask or a corrupted select loop is detected.
  - each alarm is a separate bit in a 32-bit alarm word.
- **References:** Witteman and Oostdijk 2008 (fault-detect patterns); Yuce, Schaumont and Witteman, J. Hardware and Systems Security 2018.

### CM-F04 Loop and iteration integrity

**Status: Implemented (secure build).** Part of `MLKEM_CM_HARDENED`.

- **Threat:** an instruction skip or glitch that leaves a loop early. Examples:
  - comparing only part of the ciphertext;
  - generating only part of a key.
- **Principle:** count the iterations actually executed, in a variable the compiler cannot fold away, and check the count after the loop.
- **In this library:**
  - the comparison sink counts every byte compared and must reach the ciphertext length;
  - key generation counts the rows of t-hat written.

### CM-F05 Consistency tests after computation

**Status: Implemented (secure build).** Switch: `MLKEM_CM_PCT`.

- **Threat:** a fault during key generation that produces a broken or weak key pair, which would then be used or published.
- **Principle:** check the result with an independent operation before releasing it. For a KEM key pair, this is the **pairwise consistency test** (PCT): encapsulate to the new ek, decapsulate with the new dk, and compare the keys. FIPS 140-3 Implementation Guidance 10.3.A requires a PCT for ML-KEM key generation.
- **In this library:**
  - after key generation, an encapsulation with message H(ek) and a decapsulation are run, and the two keys must match.
  - the test ciphertext is written into the caller's ek buffer, which is always large enough, so the test needs no extra RAM; ek is written afterwards.
  - on failure ek and dk are wiped.
- **References:** NIST FIPS 140-3 IG 10.3.A; NIST CMVP presentation on KEMs, 2025.

### CM-F06 Control-flow integrity

**Status: Implemented (secure build)** for decapsulation. Switch: `MLKEM_CM_CFI`.

- **Threat:** skipping a whole step, such as the key-hash check or the re-encryption, or jumping into the middle of a function.
- **Principle:** each protected step adds its own constant to a step counter, and the total is checked against the expected sum at the end. More complete schemes check every basic block; they are generated by compiler tools.
- **In this library:**
  - decapsulation counts its steps: hash check, decryption, second decryption, re-encryption, second re-encryption, selection;
  - the counter is `volatile`, and the expected total is a compile-time constant;
  - a skipped step changes the total.
  - Basic-block CFI across the whole firmware is a toolchain matter (CM-L03).
- **References:** NCC Group, "Alternative approaches for fault injection countermeasures", 2021; Moro et al., J. Cryptographic Engineering 2014.

### CM-F07 Double-checked alarms and fail-safe defaults

**Status: Implemented (secure build).**

- **Threat:** skipping the branch that reacts to a detected fault.
- **Principle:**
  - test the alarm twice, from a `volatile` variable;
  - make the safe outcome the default;
  - write outputs only after the checks have passed, or wipe them on failure.
- **In this library:**
  - every function collects its checks in a `volatile` alarm word and tests it twice before returning success;
  - key generation copies ek to the caller only after the PCT has passed.

### CM-F08 Fault response: wipe, count, lock

**Status: Implemented (hook); policy is Platform.**

- **Threat:** fault attacks that need many faulty runs. The Pessl-Prokop attack needs about 6,500 faulty decapsulations for Kyber512, and every run can be an attempt. Detection alone still tells the attacker that the fault was effective, which can be an oracle. Limiting the number of runs is what stops the attack.
- **Principle:** on detection:
  - wipe the outputs;
  - count the event in non-volatile memory;
  - past a small threshold, erase the keys and stop working permanently ("kill card").
- **In this library:**
  - every detected fault wipes the outputs and calls `pqc_platform_fault(where)`;
  - the call returns `MLKEM_ERR_FAULT`;
  - the counter, the threshold and the response belong to the product, in non-volatile memory, protected against tearing.
- **References:** JIL attack potential (number of samples); Bar-El et al. 2006.

### CM-F09 Infective computation

**Status: Not implemented** (by choice).

- **Principle:** instead of detecting a fault and branching, make any fault randomise the output, so that faulty results carry no information.
- **Why not here:** ML-KEM's implicit rejection already outputs a pseudo-random key for wrong ciphertexts. Detection with an explicit, counted response (CM-F08) is easier to verify and to evaluate.

### CM-F10 Integrity of stored keys and code

**Status: Partial.**

- **Threat:**
  - persistent faults or tampering on the stored key, such as bit flips in s-hat;
  - modified code.
- **Principle:** protect stored secrets and code with an integrity check (MAC, CRC, hash) verified before use. Error-correcting memory. Secure boot (CM-L05).
- **In this library:**
  - FIPS 203's decapsulation-key check verifies H(ek) inside dk, which covers ek but **not s-hat or z**;
  - for full coverage, store dk with a MAC, or store only the 64-byte seed (d, z) with a MAC and regenerate the key (CM-K02).

### CM-F11 Input validation

**Status: Implemented (all builds).**

- **Principle:** reject malformed inputs before using them:
  - the FIPS 203 length checks;
  - the encapsulation-key modulus check (every coefficient below q);
  - the decapsulation-key hash check.
- **In this library:** all three, tested with 2,625 invalid encapsulation keys and the malformed-length and corrupted-key vectors of the database.

### CM-F12 Random-source health monitoring

**Status: Platform.**

- **Threat:** a fault that freezes or biases the random generator. This silently disables shuffling, delays and masking, or weakens the keys if it hits d, z or m.
- **Principle:** continuous health tests on the entropy source (repetition count and adaptive proportion tests, NIST SP 800-90B), and a DRBG per SP 800-90A.
- **In this library:** the randomness comes from `pqc_platform_random32` and from the caller's d, z and m; the product must monitor the source.

### CM-F13 Hardware fault sensors and detectors

**Status: Platform.**

- **Principle:** sensors in the chip react to tampering by resetting it or erasing secrets. They cover:
  - voltage, frequency, temperature and light;
  - laser and EM pulses (glitch detectors);
  - shields.
- **In this library:** none. This is what secure microcontrollers provide and what an evaluation tests.

# 6. Physical and invasive countermeasures

### CM-P01 Probing security through masking

**Status: Not implemented** (needs CM-S04).

- **Principle:** with *d*-order masking, an attacker probing *d* wires learns nothing (the probing model of Ishai, Sahai and Wagner). This is the software part of probing resistance.

### CM-P02 Bus and memory encryption and scrambling

**Status: Platform.**

- **Principle:** encrypt or scramble buses, RAM and non-volatile memory, so that probing or reading memory gives no plaintext keys.

### CM-P03 Active shield and tamper response

**Status: Platform.**

- **Principle:** metal meshes over the circuit, monitored continuously; cutting or bridging them triggers erasure.

### CM-P04 Debug interface lock

**Status: Platform.**

- **Principle:** permanently disable JTAG and SWD (for example readout protection level 2 on many microcontrollers), or protect them with authenticated debug.

# 7. Logical and software countermeasures

### CM-L01 Memory safety by design

**Status: Implemented (all builds).**

- **Principle:** no heap, no recursion, no variable-length arrays, fixed buffer sizes, explicit input lengths checked before use, and no undefined behaviour.
- **In this library:** every public function takes the input lengths and rejects wrong ones; the database includes malformed-length vectors; builds use `-Wall -Wextra -Wpedantic -Werror` with four compilers.

### CM-L02 Isolation

**Status: Platform.**

- **Principle:** run cryptography and keys in an isolated domain: an MPU region, the TrustZone-M secure world, a separate secure element. A bug elsewhere then cannot read the keys.

### CM-L03 Compiler hardening

**Status: Recommended build options** (not in the default build, because they need runtime support).

| Option | Effect | Needs |
| --- | --- | --- |
| `-fstack-protector-strong` | Canary on stack frames with arrays | `__stack_chk_guard` (random) and `__stack_chk_fail` (fault response) |
| `-ftrivial-auto-var-init=zero` | Zero-initialises stack variables (gcc 12+, clang) | — |
| `-fcf-protection` / Armv8.1-M PAC and BTI | Hardware-assisted return and branch protection | Cortex-M85-class cores |
| Fault-hardening passes | Automatic instruction duplication or CFI insertion | Research or commercial tools |

Check the cost on the target and re-run the vectors and the constant-time check after enabling them.

### CM-L04 Uniform, minimal error reporting

**Status: Implemented (all builds).**

- **Principle:** report only what is public, and never say why a secret-dependent check failed.
- **In this library:**
  - errors are returned only for public conditions: lengths, the ek modulus, the dk hash, and detected faults;
  - a wrong ciphertext gives no error at all (CM-S09).

### CM-L05 Secure boot and firmware integrity

**Status: Platform.**

- **Principle:** verify the firmware signature at boot, prevent rollback to older versions, and authenticate updates.

### CM-L06 Test and debug code removed from products

**Status: Implemented (all builds).**

- **Principle:** test hooks, fault-simulation points and debug output must not exist in product binaries.
- **In this library:**
  - the fault-simulation points (`MLKEM_FAULT_SIM`) and the Valgrind marks (`MLKEM_CT_TEST`) compile to nothing unless a test sets them;
  - the library prints nothing.

# 8. Key management, protocol and assurance

### CM-K01 Ephemeral keys and usage limits

**Status: Protocol / Platform.**

- **Principle:** a key used once cannot be attacked with many traces or many faults. TLS 1.3 hybrid key exchange uses ephemeral ML-KEM keys. A device with a static key should limit the number of decapsulations.

### CM-K02 Seed-only key storage with integrity

**Status: Not implemented.**

- **Principle:** store the 64-byte seed (d, z) with a MAC instead of the 2,400-byte expanded key, and regenerate the key when needed. It reduces the storage to protect and gives full-key integrity (CM-F10). The design document describes it as an option.

### CM-K03 Hybrid key exchange

**Status: Protocol.**

- **Principle:** combine ML-KEM with a classical key exchange (for example X25519MLKEM768), so a break of either alone does not reveal the key.

### CM-K04 Approved random source for d, z, m

**Status: Caller.**

- **Principle:** d, z and m must come from an approved DRBG (NIST SP 800-90A/B/C or equivalent) seeded from a monitored entropy source (CM-F12).

### CM-A01 Leakage assessment

**Status: Not done.** It needs a real board and a measurement setup.

- **Principle:** fixed-versus-random Welch t-test (TVLA) on power or EM traces, as standardised for FIPS 140-3 levels 3 and 4 by ISO/IEC 17825:2024. Test tools follow ISO/IEC 20085. Germany's AIS 46 and the JIL documents define evaluation practice.
- **Next step:**
  - port the firmware to a board (`target/README.md`);
  - capture traces of decapsulation with fixed and random keys;
  - compare the baseline and secure builds.

### CM-A02 Fault-injection testing

**Status: Partial.** The software simulation is done and runs on every CI build.

- **Principle:** inject faults (simulated, then real glitch, EM and laser campaigns) and check that every effective fault is detected or harmless.
- **In this library:** `tests/fault_sim.c` simulates eight faults (chapter 10.2):
  - **baseline build:** every one is exploitable;
  - **secure build:** every one is detected.
  - **Next step:** instruction-skip campaigns on the emulated Cortex-M4 (QEMU with gdb, or an emulator-based fault simulator), then glitch or EM campaigns on a board.

### CM-A03 Binary-level verification of countermeasures

**Status: Partial.**

- **Principle:** compilers can remove redundancy (common subexpressions), merge duplicated checks, or introduce branches. Verify the binary, not the source.
- **In this library:**
  - redundant values and alarms are `volatile` or hidden behind value barriers;
  - the Valgrind constant-time check runs on the baseline and secure builds at `-Os` with gcc and clang (x86-64);
  - the fault simulation runs the compiled code.
  - **Next step:** review the Cortex-M4 disassembly of the secure build.

### CM-A04 Power-up self-tests

**Status: Not implemented** (application).

- **Principle:** run a known-answer test of key generation, encapsulation and decapsulation at power-up, before first use (the FIPS 140-3 cryptographic algorithm self-test). The test-vector database provides the answers.

### CM-A05 Independent security evaluation

**Status: Product.**

- **Principle:** evaluation of the final product by an accredited laboratory:
  - Common Criteria `AVA_VAN.5` or EUCC "high";
  - FIPS 140-3 level 3 or 4;
  - SESIP / EN 17927;
  - PSA Certified level 3.
- **In this library:** the catalog, the fault simulation, the test reports and the KPI reports are inputs to such an evaluation; they do not replace it.

# 9. Building the baseline and the secure library

## 9.1 Switches

The switches are defined in `src/mlkem/secure.h`. `MLKEM_SECURE` sets the default of all the others.

| Switch | Catalog entry | Default with `MLKEM_SECURE=0` | Default with `MLKEM_SECURE=1` | Needs |
| --- | --- | :---: | :---: | --- |
| `MLKEM_CM_REDUNDANT` | CM-F01 | 0 | 1 | `pqc_platform_fault` |
| `MLKEM_CM_HARDENED` | CM-F03, CM-F04, CM-F07 | 0 | 1 | `pqc_platform_fault` |
| `MLKEM_CM_CFI` | CM-F06 | 0 | 1 | `pqc_platform_fault` |
| `MLKEM_CM_PCT` | CM-F05 | 0 | 1 | `pqc_platform_fault` |
| `MLKEM_CM_SHUFFLE` | CM-S05 | 0 | 1 | `pqc_platform_random32` |
| `MLKEM_CM_DELAY` | CM-S06 | 0 | 1 | `pqc_platform_random32` |
| `MLKEM_CM_DELAY_MAX` | CM-S06 | 31 | 31 | Mask for the delay length |
| `MLKEM_CM_MASKING` | CM-S04 | 0 | 0 | Not implemented: setting it to 1 is a build error |

Any switch can be set alone, for example `-DMLKEM_CM_SHUFFLE=1`, or turned off in the secure build, for example `-DMLKEM_SECURE=1 -DMLKEM_CM_REDUNDANT=0`. Each switch on its own passes all 10,830 vectors.

## 9.2 Commands

| Use | Command |
| --- | --- |
| Baseline library (default) | `cmake --preset linux-gcc` (target `mlkem`) |
| Secure library | Target `mlkem_secure` in the same build: `cmake --build --preset linux-gcc --target mlkem_secure` |
| Your own build, baseline | `cc -Os -std=c99 -Iinclude -Isrc -DMLKEM_K=3 -c src/mlkem/mlkem.c src/mlkem/arith.c src/common/fips202.c` |
| Your own build, secure | Same with `-DMLKEM_SECURE=1`, plus your implementation of the two hooks |
| Cortex-M4 firmware | `cmake --preset m4-qemu` builds `fw_recompute.elf`, `fw_balanced.elf` and `fw_secure.elf` |

## 9.3 Platform hooks

A secure build needs the application to provide two functions, declared in `include/pqc_platform.h`:

```c
uint32_t pqc_platform_random32(void);   /* TRNG or DRBG output; shuffling and delays */
void     pqc_platform_fault(int where); /* count, erase keys past a threshold, or reset */
```

- **`pqc_platform_random32`** must be unpredictable to the attacker. If it is predictable, shuffling and delays no longer help. Use the chip's TRNG or a DRBG seeded from it, with health tests (CM-F12).
- **`pqc_platform_fault`** is called once per detected fault, with the reason (`MLKEM_FAULT_COMPARE`, `_LOOP`, `_SELECT`, `_REDUNDANCY`, `_FLOW`, `_PCT`). The product should:
  - count faults in non-volatile memory;
  - past a small threshold, erase its keys and stop working;
  - optionally reset at once.

  If the function returns, the library wipes its outputs and returns `MLKEM_ERR_FAULT` (-3).

The test programs use `tests/hooks.c`: a fixed-seed generator, and a fault counter only. **It is not suitable for products.**

# 10. Verification evidence

## 10.1 Functional tests

| Test | Baseline | Secure |
| --- | --- | --- |
| All 10,830 vectors, host (gcc and clang, Linux; clang and MSVC, Windows) | Pass | Pass |
| All 10,830 vectors, emulated Cortex-M4 (QEMU `mps2-an386`) | Pass | Pass |
| Each switch alone, all vectors | — | Pass (6 builds) |
| Constant-time check (Valgrind, `-Os`, gcc and clang) | 0 reports | 0 reports |
| Constant-time negative control | Detected | — |

## 10.2 Fault-injection simulation

`tests/fault_sim.c` compiles the library with `MLKEM_FAULT_SIM`. Each scenario makes one point behave as if a fault had hit it. CTest runs it against both builds on every CI run (`fault_sim_baseline`, `fault_sim_secure`).

| # | Simulated fault | What the attacker gains if undetected | Countermeasure | Baseline | Secure |
| ---: | --- | --- | --- | --- | --- |
| 1 | Comparison result cleared after re-encryption | Modified ciphertext accepted: decapsulation returns the real key (CCA key-recovery oracle) | CM-F03 second accumulator; CM-F01 second re-encryption | **Exploited** | Detected, hook called |
| 2 | Re-encryption loop left before v is compared | Modification in v not seen: real key returned | CM-F04 loop-completion check; CM-F01 | **Exploited** | Detected, hook called |
| 3 | Selection mask forced to accept | Real key returned for a modified ciphertext | CM-F03 verified selection | **Exploited** | Detected, hook called |
| 4 | dk hash check skipped | Corrupted decapsulation key used (FIPS 203 input check bypassed) | CM-F06 control-flow counter | **Exploited** | Detected, hook called |
| 5 | One decoded message bit flipped (Pessl-Prokop) | Valid ciphertext rejected only when the fault is effective: secret-dependent oracle | CM-F01 redundant decryption; CM-F08 fault counter | **Exploited** | Detected, hook called |
| 6 | t-hat corrupted during key generation | Broken key pair accepted and published | CM-F05 pairwise consistency test | **Exploited** | Detected, hook called |
| 7 | Ciphertext byte corrupted during encapsulation | Wrong ciphertext sent: peers disagree on the key | CM-F01 redundant encapsulation | **Exploited** | Detected, hook called |
| 8 | Whole re-encryption skipped | Any ciphertext accepted: real key returned | CM-F06 control-flow counter; CM-F04 | **Exploited** | Detected, hook called |

The baseline results are the negative control: every simulated fault gives the attacker a real gain, which shows that the scenarios are meaningful. The secure build detects all of them and calls the fault hook.

**Limits of the simulation.** It models one fault per run at chosen points. Real campaigns can produce:
- multiple faults;
- faults in the countermeasure code itself;
- faults with effects the model does not cover, such as corrupted instructions instead of skipped ones, or changed registers.

Hardware fault-injection testing (CM-A02) is still required.

## 10.3 Cost of the secure build

ML-KEM-768, from `report/KPI.md`. Baseline is the default recompute build.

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

- **Key generation** is the most expensive operation in the secure build. It includes the pairwise consistency test, which is a full encapsulation and decapsulation, each with its own redundancy. Stack rises to the larger of key generation and that decapsulation.
- **Encapsulation and decapsulation** take about twice as many instructions because of the redundant runs. Their stack barely changes: the redundant runs reuse the same buffers, and only 32 bytes (the second message) are added.
- **Code size** grows by about 1.7 KB (clang objects) or 1.0 KB (linked with gcc).
- **The baseline pays nothing.** With `MLKEM_SECURE=0` the countermeasure code is not compiled. Compared with the library before the secure build was added, the worst-case Cortex-M4 stack is unchanged (984 / 1,640 / 1,736 B), the code grows by 4 bytes and decapsulation runs 0.03% more instructions (from restructuring the decryption).
- **Host times** are noisy (shared cloud machines); the instruction counts are the reliable measure.
- **Switches:** to reduce the cost, turn off `MLKEM_CM_REDUNDANT` (redundancy) or `MLKEM_CM_PCT` (the key-generation test), which removes the matching protection.

# 11. What the secure build achieves

| Against | Baseline | Secure build | Still needed for high attack potential |
| --- | --- | --- | --- |
| Timing and cache attacks | Protected (CM-S01 to S03) | Protected | Disassembly review for each target compiler (CM-A03) |
| Simple power analysis | Mostly (constant-time) | Better (shuffling, delays) | Masking, hardware noise, leakage tests |
| DPA and CPA on s-hat | **Not protected** | Harder (shuffling, delays), **not protected** | **Masking (CM-S04)**, key refresh, hardware hiding, TVLA |
| Single-trace attacks (NTT, message) | Not protected | Harder (shuffled NTT and message) | Masking, shuffled or masked CBD, full permutations |
| Faults on comparison, selection, re-encryption | **Not protected** | Detected (simulated) | Hardware sensors, fault counter policy, real campaigns |
| Faults on decoding (Pessl-Prokop) | Not protected | Detected; effectiveness still visible | Fault counter and lock (CM-F08), masking |
| Faults on key generation and encapsulation | Not protected | Detected (PCT, redundancy) | Hardware sensors, RNG health tests |
| Persistent faults on the stored key | Partly (H(ek) check) | Partly | MAC over dk or seed-only storage (CM-F10, CM-K02) |
| Probing and invasive attacks | Not protected | Not protected | Secure hardware (shields, encryption), masking |

**In short:**
- **Baseline:** a correct, constant-time, input-validating implementation, suitable where physical attacks are out of scope.
- **Secure build:** adds a layer of fault detection and desynchronisation that defeats the published single-fault attacks on the decapsulation comparison and the decoding, in simulation.
- **Remaining work:** resistance to a high-potential attacker additionally requires masking, a certified secure hardware platform and a laboratory evaluation.

# 12. ML-DSA

The countermeasures of chapters 4 to 8 are generic; this chapter says which ones matter for ML-DSA signing, how the library applies them, and what the evidence is.

## 12.1 Attacks on ML-DSA implementations

Signing differs from decapsulation in three ways that shape the attacks:
- the secret (s1, s2, t0, K) is used in every signing attempt, and an attempt is repeated until z and the hints pass the rejection checks, so one signature involves several secret-dependent computations;
- the output (the signature) is public and contains z = y + c·s1, so any fault that changes y, c or the rejection decision without being noticed can leak s1 directly;
- deterministic signing (rnd = 0) gives the same y for the same message, so two signatures of one message, one faulty, are enough for a differential fault attack.

| Attack family | What it exploits | Main countermeasures |
| --- | --- | --- |
| Timing | Secret-dependent branches in rejection sampling, SampleInBall, the norm checks or the hint computation | CM-S01, CM-S02, CM-S03 (constant-time code; only public decisions are branches) |
| Leakage of rejected attempts ("rejected challenges") | c of a rejected attempt is never published; side-channel recovery of c and of c·s1 for rejected attempts gives linear equations in s1 (Zhou et al.; Liu et al., IEEE TIFS 2025; ePrint 2026/056, 2026/472) | CM-S05 shuffling, CM-S06 delays, CM-S04 masking (not implemented) |
| Single-trace and profiled attacks on y, c·s1, the NTT, unpacking of s1/s2 | Horizontal leakage of secret coefficients | CM-S04, CM-S05, CM-S12 |
| Differential fault attack on deterministic signing | One faulty and one correct signature of the same message reveal s1 (Bruinderink and Pessl, TCHES 2018) | CM-F01 verify-after-sign; hedged signing (CM-K04: random rnd) |
| Loop-abort faults | SampleInBall or the computation of c·s1 cut short: z then contains few s1 terms (Espitau, Fouque, Gérard, Tibouchi, SAC 2016) | CM-F01, CM-F04 |
| Skipping the rejection checks | A released z outside the bound, or hints computed from the wrong w, leak s1 statistically | CM-F01 (verification checks the norm), CM-F03 |
| Faults on the verification decision | A forged or malleable signature accepted | CM-F03, CM-F04, CM-F06 |
| Faults on key generation | Wrong t1 published, or s1, s2 corrupted: a broken key, or one whose relation to t leaks the secret | CM-F05 |
| Persistent faults on the stored key | A changed s1 or s2 coefficient gives signatures that leak it | CM-F01 (verify-after-sign recomputes t1 from s1, s2 and compares H(pk) with tr) |
| Attacks on masked implementations | Fault attacks and multi-trace attacks on masked ML-DSA (Hermelink et al., CRYPTO 2025) | CM-F01 with masking; out of scope here |

## 12.2 The ML-DSA secure build

The switches are in `src/mldsa/mldsa_secure.h`. `MLDSA_SECURE` sets the default of all the others; `PQC_SECURE` sets `MLDSA_SECURE` and `MLKEM_SECURE` together. The library target `pqc_secure` has both; `pqc_v2_secure` has both with ML-DSA V2 (section 12.6).

| Switch | Catalog entry | What it does in ML-DSA |
| --- | --- | --- |
| `MLDSA_CM_VERIFY` | CM-F01, CM-F05, CM-F10 | **Verify-after-sign.** Every new signature is verified before it is returned. The public key is not an input of signing, so the verification recomputes t1 from s1 and s2 row by row (no extra buffer) and also checks H(ρ ‖ t1) against the tr stored in the secret key. A fault in c, y, z, the rejection checks, the hints, or the stored key gives a signature that does not verify, or a key that does not hash to tr. |
| `MLDSA_CM_HARDENED` | CM-F03, CM-F04, CM-F07 | Verification compares c̃ with two independent accumulators (XOR and sum of differences); the z-norm loop and the comparison loop are checked for completion; signing checks that all L rows of z and all K rows of hints were computed; every alarm is checked twice. |
| `MLDSA_CM_CFI` | CM-F06 | Step counters in signing (key check, signing core, verify-after-sign) and in verification (hint checks, norm check, each row, comparison). |
| `MLDSA_CM_PCT` | CM-F05 | **Key-pair consistency check** after key generation: t1 recomputed from s1 and s2 must equal the t1 in pk, and H(pk) must equal tr. A FIPS 140-3 sign-then-verify self-test needs a second signature-sized buffer (2.4–4.6 KB); the application can add it with its own buffer. |
| `MLDSA_CM_SHUFFLE` | CM-S05 | Random order of the L rows of z = y + c·s1 and a random start offset for every coefficient-wise product with c. |
| `MLDSA_CM_DELAY` | CM-S06 | Random delays before each attempt, before z, before the second pass, before verify-after-sign. |
| `MLDSA_CM_MASKING` | CM-S04 | Not implemented: setting it is a build error. |

Fault response, as for ML-KEM: wipe the signature (or the key pair), call `pqc_platform_fault(where)` with `PQC_FAULT_VERIFY` (7) for a failed verify-after-sign, or `_COMPARE`, `_LOOP`, `_FLOW`, `_PCT`, then return `MLDSA_ERR_FAULT` (-3).

**What the baseline already does.** Constant-time code (only public decisions are declassified for the Valgrind check: the rejection-sampling decisions, each attempt's restart decision, the accepted hints, ρ and t1); the secret key range check (`check_sk`) before signing; the signature wiped on every error; all buffers wiped. Hedged signing is supported (pass a fresh 32-byte rnd): use it unless deterministic signatures are required, because it removes the precondition of differential fault attacks.

## 12.3 Verification evidence

| Test | Baseline | Secure |
| --- | --- | --- |
| All 4,273 vectors and CCTV accumulated tests, host (gcc, clang) | Pass | Pass |
| Balanced mode, all vectors | Pass | Pass |
| Each switch alone compiles without warnings (gcc, clang `-Wconversion`) | — | Pass |
| Constant-time check (Valgrind, `-Os`) | 0 reports | 0 reports |
| Constant-time negative control (no declassification) | Detected | — |

`tests/fault_sim_mldsa.c` simulates eight faults on ML-DSA-65. Signing faults only matter in the accepted attempt, so each signing scenario tries messages until the armed fault fires in the attempt that is returned. CTest runs both builds (`fault_sim_mldsa_baseline`, `fault_sim_mldsa_secure`).

| # | Simulated fault | What the attacker gains if undetected | Countermeasure | Baseline | Secure |
| ---: | --- | --- | --- | --- | --- |
| 1 | One coefficient of c changed after c̃ is computed | Faulty deterministic signature released: with the correct one it gives s1 (Bruinderink-Pessl DFA) | CM-F01 verify-after-sign | **Exploited** | Detected, hook called |
| 2 | z computed with the wrong mask y | Faulty signature released: z − z′ reveals relations in s1 | CM-F01 | **Exploited** | Detected, hook called |
| 3 | The ‖z‖ rejection skipped once | Signature with ‖z‖ ≥ γ1 − β released: its distribution leaks s1 | CM-F01 (the norm check in verification) | **Exploited** | Detected, hook called |
| 4 | SampleInBall loop aborted early (loop-abort) | Sparse or zero c: z is close to y and leaks s1 | CM-F01 | **Exploited** | Detected, hook called |
| 5 | One hint bit flipped before encoding | Invalid signature released (denial of service, fault-confirmation oracle) | CM-F01 | **Exploited** | Detected, hook called |
| 6 | t corrupted during key generation | Broken key pair published | CM-F05 key-pair consistency check | **Exploited** | Detected, hook called |
| 7 | Verification comparison result cleared | Forged signature accepted | CM-F03 second accumulator | **Exploited** | Detected, hook called |
| 8 | Hint-encoding checks skipped in verification | Modified (non-canonical) signature accepted: strong unforgeability broken | CM-F06 control-flow counter | **Exploited** | Detected, hook called |

**A finding from the simulation.** The first version of scenario 6 flipped bit 13 of one coefficient of t (t1 + 1 in one coefficient). The resulting key pair still produced valid signatures: c·2^13 changes each of the 49 affected coefficients of w by 8,192, well below γ2 = 261,888, and the hints absorb it. Such a fault is harmless to correctness but means a test that only signs and verifies would not see every key-generation fault; the key-pair consistency check compares t1 exactly and sees it. The scenario now flips bit 20.

**Limits.** Same as for ML-KEM (section 10.2): one fault per run at chosen points; faults in the countermeasure code, multiple faults, and real hardware campaigns are not covered. Verify-after-sign is itself a single check: an attacker who can fault both the signing and the verification in the same run defeats it, which the fault counter (CM-F08) and hardware sensors (CM-F13) must make impractical.

## 12.4 Cost of the ML-DSA secure build

Measured by the KPI report for ML-DSA-65 (`report/KPI.md`, section "Cost of the secure build").

| KPI | Operation | Baseline | Secure | Ratio |
| --- | --- | ---: | ---: | ---: |
| Worst-case stack, Cortex-M4 | keygen | 2,864 B | 2,880 B | 1.01× |
| Worst-case stack, Cortex-M4 | sign | 4,256 B | 4,264 B | 1.00× |
| Worst-case stack, Cortex-M4 | verify | 2,952 B | 3,304 B | 1.12× |
| Instructions, Cortex-M4 under QEMU (median) | keygen | 12.4 M | 23.4 M | 1.88× |
| Instructions, Cortex-M4 under QEMU (median) | sign | 142.7 M | 166.1 M | 1.16× |
| Instructions, Cortex-M4 under QEMU (median) | verify | 13.7 M | 13.7 M | 1.00× |
| Mean time, host | sign | 9.5 ms | 11.6 ms | 1.21× |
| Code size, Cortex-M4 (clang `-Os`) | all | 8,476 B | 9,612 B | 1.13× |

- **Key generation** almost doubles: the key-pair check recomputes t1 = Power2Round(A·s1 + s2) and H(pk).
- **Signing** costs one verification plus one t1 recomputation more, about 25 M instructions, which is small against the 4 to 5 attempts of an average signature. The verification runs after the signing core has returned, in its own frame, so the stack barely changes.
- **Verification** keeps its speed; the second accumulator and the counters add 350 bytes of stack.
- The cost is far smaller than for ML-KEM's re-encryption check relative to the operation, because signing is already dominated by the rejection loop.

## 12.5 What the ML-DSA secure build achieves

| Against | Baseline | Secure build | Still needed for high attack potential |
| --- | --- | --- | --- |
| Timing attacks | Protected (CM-S01 to S03) | Protected | Disassembly review per compiler (CM-A03) |
| Leakage of rejected challenges, DPA on s1 and s2 | **Not protected** | Harder (shuffled z rows and products, delays), **not protected** | **Masking (CM-S04)**, hardware hiding, leakage tests |
| Differential fault attacks on deterministic signing | **Not protected** | Detected (verify-after-sign) | Hedged signing, fault counter and lock, sensors |
| Loop-abort and rejection-skip faults | Not protected | Detected | Same |
| Faults on verification | Not protected | Detected (simulated) | Same |
| Faults on key generation | Not protected | Detected (key-pair check) | RNG health tests (ξ) |
| Persistent faults on the stored key | Range check of s1, s2 only | Detected at the next signature (t1 recomputed, tr compared) | MAC over the key or seed-only storage (CM-K02) |
| Probing and invasive attacks | Not protected | Not protected | Secure hardware, masking |

## 12.6 ML-DSA V2 (`MLDSA_VERSION=2`)

V2 (design document, chapter 15) lowers the signing RAM by 1.1 KB and is available with the secure build (`pqc_v2_secure`). It changes how secrets are handled in the second pass of signing, so each change was checked against the countermeasures above:

| V2 change | Side-channel treatment | Fault treatment |
| --- | --- | --- |
| c kept as two bit masks; c·s2 and c·t0 computed one coefficient at a time (`c_mul_coef`) | Loops over all 256 positions of c whatever their value; c_i read with shifts and multiplies, never as an index or a branch; wrap-around sign chosen by public indices only (CM-S01, CM-S02). With `MLDSA_CM_SHUFFLE` each row's products start at a random coefficient (CM-S05), as V1's NTT products do | Covered by verify-after-sign: a faulty product gives a signature that does not verify |
| Hints written straight into the signature buffer (`hint_put`) | The slot index (the running hint count) and the hint bit are secret until the attempt is accepted: every one of the ω slots is written with a mask built through a value barrier, so the address pattern is fixed (CM-S02, CM-S12) | Hint-bit fault (scenario 5) detected by verify-after-sign, as in V1 |
| h field cleared at the start of each second pass | Nothing of a rejected attempt remains in the buffer; the whole signature is still wiped on any error | — |
| Key-generation seeds derived in a separate, non-inlined function | Its Keccak state is wiped before the matrix work, as in V1 | Key-pair consistency check unchanged |

**Evidence.** The V2 builds run the same tests as V1: all 4,273 vectors and the 10,000-iteration CCTV hash (`mldsa_vectors_recompute_v2`), the secure build's vectors (`mldsa_vectors_secure_v2`), the eight simulated faults (`fault_sim_mldsa_v2_baseline`: all exploited; `fault_sim_mldsa_v2_secure`: all detected), the Valgrind constant-time check with gcc and clang (`ct_check_mldsa_v2`, `ct_check_mldsa_v2_secure`: 0 reports), and all vectors on the emulated Cortex-M4 (`qemu_mldsa_recompute_v2`, `qemu_mldsa_secure_v2`).

**Cost of the secure build with V2** (ML-DSA-65, Cortex-M4): signing stack 3,336 B against 3,112 B without countermeasures; the peak is now the verify-after-sign pass, not the signing core. What the secure build achieves (section 12.5) is the same for V1 and V2.

# 13. References

## 13.1 Standards and evaluation methodology

- Common Criteria for Information Technology Security Evaluation, CC:2022 Revision 1, Part 3 (`AVA_VAN.5`), and the Common Evaluation Methodology.
- Joint Interpretation Library, *Application of Attack Potential to Smartcards and Similar Devices*, version 3.2.1, February 2024 (Common Criteria Portal).
- ENISA, EUCC state-of-the-art document *Application of Attack Potential to Smartcards and Similar Devices*, based on JIL v3.2.1.
- JIL Hardware Attacks Subgroup, *Attack Methods for Smartcards and Similar Devices*: restricted distribution, not consulted.
- ISO/IEC 17825:2024, *Testing methods for the mitigation of non-invasive attack classes against cryptographic modules*.
- ISO/IEC 19790 and NIST FIPS 140-3; NIST, *FIPS 140-3 Implementation Guidance*, section 10.3.A (pairwise consistency test for ML-KEM).
- ISO/IEC 20085-1 and -2, test tool requirements and calibration for non-invasive attacks.
- BSI, AIS 46, guidelines for evaluating side-channel attack resistance.
- NIST FIPS 203, *Module-Lattice-Based Key-Encapsulation Mechanism Standard*, 2024.
- NIST FIPS 204, *Module-Lattice-Based Digital Signature Standard*, 2024.
- NIST SP 800-90A/B/C, random bit generation.
- GlobalPlatform SESIP / EN 17927; PSA Certified.

## 13.2 General countermeasure literature

- P. Kocher, *Timing Attacks on Implementations of Diffie-Hellman, RSA, DSS, and Other Systems*, CRYPTO 1996.
- P. Kocher, J. Jaffe, B. Jun, *Differential Power Analysis*, CRYPTO 1999.
- S. Chari, C. Jutla, J. Rao, P. Rohatgi, *Towards Sound Approaches to Counteract Power-Analysis Attacks*, CRYPTO 1999.
- Y. Ishai, A. Sahai, D. Wagner, *Private Circuits: Securing Hardware against Probing Attacks*, CRYPTO 2003.
- H. Bar-El, H. Choukri, D. Naccache, M. Tunstall, C. Whelan, *The Sorcerer's Apprentice Guide to Fault Attacks*, Proceedings of the IEEE 94(2), 2006.
- M. Witteman, M. Oostdijk, *Secure Application Programming in the Presence of Side Channel Attacks*, RSA Conference 2008.
- J.-S. Coron, I. Kizhvatov, *An Efficient Method for Random Delay Generation in Embedded Software*, CHES 2009.
- N. Veyrat-Charvillon, M. Medwed, S. Kerckhof, F.-X. Standaert, *Shuffling against Side-Channel Attacks: A Comprehensive Study*, ASIACRYPT 2012.
- N. Moro, K. Heydemann, E. Encrenaz, B. Robisson, *Formal Verification of a Software Countermeasure against Instruction Skip Attacks*, Journal of Cryptographic Engineering, 2014.
- B. Yuce, P. Schaumont, M. Witteman, *Fault Attacks on Secure Embedded Software: Threats, Design, and Evaluation*, Journal of Hardware and Systems Security, 2018.
- G. Goodwill, B. Jun, J. Jaffe, P. Rohatgi, *A Testing Methodology for Side-Channel Resistance Validation* (TVLA), NIST NIAT 2011.
- NCC Group, *Alternative Approaches for Fault Injection Countermeasures*, 2021.

## 13.3 ML-KEM and Kyber implementation security

- D. J. Bernstein et al., *KyberSlash: Exploiting Secret-Dependent Division Timings in Kyber Implementations*, TCHES 2025.
- A. Purnal, *Clangover* (compiler-introduced secret-dependent branch in ML-KEM), 2024.
- R. Primas, P. Pessl, S. Mangard, *Single-Trace Side-Channel Attacks on Masked Lattice-Based Encryption*, CHES 2017.
- P. Ravi et al., *On Configurable SCA Countermeasures Against Single Trace Attacks for the NTT*, ePrint 2020/1038.
- J. W. Bos, M. Gourjon, J. Renes, T. Schneider, C. van Vredendaal, *Masking Kyber: First- and Higher-Order Implementations*, TCHES 2021(4).
- D. Heinz, M. J. Kannwischer, G. Land, T. Pöppelmann, P. Schwabe, A. Sprenkels, *First-Order Masked Kyber on ARM Cortex-M4*, ePrint 2022/058.
- J.-P. D'Anvers, D. Heinz, P. Pessl, M. Van Beirendonck, I. Verbauwhede, *Higher-Order Masked Ciphertext Comparison for Lattice-Based Cryptography*, TCHES 2022.
- S. Bhasin, J.-P. D'Anvers, D. Heinz, T. Pöppelmann, M. Van Beirendonck, *Attacking and Defending Masked Polynomial Comparison for Lattice-Based Cryptography*, TCHES 2021.
- R. Ueno, K. Xagawa, Y. Tanaka, A. Ito, J. Takahashi, N. Homma, *Curse of Re-encryption: A Generic Power/EM Analysis on Post-Quantum KEMs*, TCHES 2022.
- J. Hermelink, K. Ning, R. Petri, E. Strieder, *The Insecurity of Masked Comparisons: SCAs on ML-KEM's FO-Transform*, ACM CCS 2024 (ePrint 2024/060).
- P. Pessl, L. Prokop, *Fault Attacks on CCA-secure Lattice KEMs*, TCHES 2021(2).
- K. Xagawa, A. Ito, R. Ueno, J. Takahashi, N. Homma, *Fault-Injection Attacks against NIST's Post-Quantum Cryptography Round 3 KEM Candidates*, ASIACRYPT 2021.
- J. Delvaux, *Roulette: A Diverse Family of Feasible Fault Attacks on Masked Kyber*, TCHES 2022.
- Jahandideh and Batina, key recovery on first-order masked Kyber768 on Cortex-M4, ePrint 2026/2448 (preprint).

## 13.4 ML-DSA and Dilithium implementation security

- L. Groot Bruinderink, P. Pessl, *Differential Fault Attacks on Deterministic Lattice Signatures*, TCHES 2018(3) (ePrint 2018/355).
- T. Espitau, P.-A. Fouque, B. Gérard, M. Tibouchi, *Loop-Abort Faults on Lattice-Based Signature Schemes and Key Exchange Protocols*, SAC 2016 and IEEE Transactions on Computers 2018.
- S. Ravi, M. P. Jhanwar, J. Howe, A. Chattopadhyay, S. Bhasin, *Exploiting Determinism in Lattice-based Signatures: Practical Fault Attacks on pqm4 Implementations of NIST Candidates*, AsiaCCS 2019.
- A. ElGhamrawy et al., fault attacks on hedged and deterministic Dilithium, TCHES 2023 (ePrint 2023/1074).
- V. Migliore, B. Gérard, M. Tibouchi, P.-A. Fouque, *Masking Dilithium: Efficient Implementation and Side-Channel Evaluation*, ACNS 2019.
- Z. Zhou et al., side-channel attacks exploiting rejected signatures of Dilithium; Y. Liu et al., IEEE TIFS 2025; ePrint 2026/056 and 2026/472 (rejected-challenge attacks).
- J. Hermelink et al., attacks on masked ML-DSA implementations, CRYPTO 2025.
- J. W. Bos, J. Renes, A. Sprenkels, *Dilithium for Memory Constrained Devices*, AFRICACRYPT 2022 (ePrint 2022/323).
- pq-code-package, *mldsa-native* (constant-time, CBMC-proved ML-DSA in C).
