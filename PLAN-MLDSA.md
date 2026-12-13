# Plan: ML-DSA with the playbook, combined with ML-KEM in one library

This plan applies `PLAYBOOK.md` to ML-DSA (FIPS 204). The result is one embedded post-quantum library holding both ML-KEM and ML-DSA. They share one Keccak, one build, one test and report pipeline, one firmware, one CI and one set of manuals.

It is a proposal. Figures marked *target* are hypotheses for the design phase to confirm or replace. Chapter 10 lists the decisions to take before starting.

## Contents

1. [End state](#1-end-state)
2. [Why ML-DSA is harder than ML-KEM on a small device](#2-why-ml-dsa-is-harder-than-ml-kem-on-a-small-device)
3. [Combined library architecture](#3-combined-library-architecture)
4. [Phases](#4-phases)
5. [The ML-DSA design document](#5-the-ml-dsa-design-document)
6. [Low-memory design ideas for ML-DSA](#6-low-memory-design-ideas-for-ml-dsa)
7. [Test vectors](#7-test-vectors)
8. [Security for ML-DSA](#8-security-for-ml-dsa)
9. [Risks](#9-risks)
10. [Decisions to take first](#10-decisions-to-take-first)

---

## 1. End state

| Item | Today (ML-KEM only) | After the plan |
| --- | --- | --- |
| Library | `mlkem/` with `mlkem_*` symbols | `pqc/` (name to confirm) with `common/`, `mlkem/`, `mldsa/`; each algorithm and parameter set selectable at build time |
| Public headers | `mlkem.h`, `mlkem_platform.h` | `mlkem.h`, `mldsa.h`, `pqc_platform.h`, and an umbrella `pqc.h` |
| Hashing | Keccak used one-shot or squeezed byte by byte | The same Keccak, plus incremental absorb so a message never has to be in RAM |
| Vectors | `mlkem_vectors.sqlite` (10,830) | Plus `mldsa_vectors.sqlite` with the same conventions: pinned sources, file hashes, provenance check |
| Tests | ML-KEM unit, vectors, KPI, constant time, fault simulation, QEMU | The same for ML-DSA, labelled by algorithm (`ctest -L mldsa`) |
| Reports | `REPORT.md`, `KPI.md`, `kpi.json` | One report with a chapter per algorithm, and a combined-image size |
| Firmware | ML-KEM request loop | One firmware; operation codes carry the algorithm |
| CI | 6 jobs | The same 6 jobs, running both algorithms |
| Documents | Design PDF, 3 manuals, catalog, playbook | Plus an ML-DSA design PDF; manuals and catalog cover both; playbook updated |

**Rule throughout: ML-KEM must not regress.** Its 10,830 vectors keep passing, its constant-time check stays clean, and its KPI figures stay unchanged (stack 984 / 1,640 / 1,736 B for ML-KEM-768). Every phase is checked against this.

---

## 2. Why ML-DSA is harder than ML-KEM on a small device

| Topic | ML-KEM | ML-DSA |
| --- | --- | --- |
| Modulus, coefficient type | q = 3329, `int16_t`; one polynomial = 512 B | q = 8,380,417, `int32_t`; one polynomial = 1 KB |
| Matrix | k×k, up to 4×4 | k×l: 4×4, 6×5, 8×7 |
| Control flow | Fixed | **Signing is a rejection loop** (several attempts on average); each attempt must leave nothing behind |
| Object sizes (largest set) | ek 1,568 B, ct 1,568 B | pk 2,592 B, sk 4,896 B, signature 4,627 B |
| Message | 32-byte seed | Any length, plus a context string of up to 255 bytes; pre-hash (HashML-DSA) and external μ variants |
| Randomness | Inputs d, z, m | Hedged (random rnd) or deterministic signing; ξ for key generation |
| Reference stack | Several KB | Tens of KB for signing, because it keeps A, s1, s2, t0, y and w expanded |

This means:
- the low-memory techniques of ML-KEM (A sampled on the fly, packed vectors, streamed output) still apply, but are not enough on their own;
- the arithmetic (NTT, reduction, packing) cannot be shared with ML-KEM; only Keccak, the constant-time helpers, the platform layer and the tools can;
- signing speed will be the main price of low memory, because recomputation is multiplied by the number of rejection attempts.

---

## 3. Combined library architecture

### 3.1 Layout

```text
pqc/                        (today: mlkem/)
  include/
    pqc.h                   umbrella: includes the enabled algorithms
    mlkem.h                 unchanged API
    mldsa.h                 new API
    pqc_platform.h          random source and fault response (mlkem_platform.h kept as a compatibility header)
  src/
    common/                 fips202.c/.h (+ incremental absorb), ct.h (barriers, wipe), secure.h (shared switches and macros)
    mlkem/                  mlkem.c, arith.c/.h, ntt_shuffled.h
    mldsa/                  mldsa.c, arith.c/.h (32-bit NTT, Montgomery, decompose, hints), sample.c (ExpandA, ExpandS, ExpandMask, SampleInBall), pack.c
  tests/                    common test code (platform layer, hooks, bench) + per-algorithm runners
  target/                   one firmware, operation table per algorithm
  tools/                    one set of scripts, per-algorithm plug-ins where needed
  docs/                     manuals, catalog, design documents
testvectors/
  mlkem/ (today's files)    mldsa/ (new)
```

### 3.2 Rules

- **Prefixes.** Every external symbol carries its algorithm: `mlkem_`, `mldsa_`, or `pqc_` for shared code. Today's `mlkem_keccak_*` and `mlkem_wipe` become `pqc_keccak_*` and `pqc_wipe`. Compatibility macros keep the old names for one release.
- **Build options.**
  - CMake: `PQC_WITH_MLKEM`, `PQC_WITH_MLDSA`, `PQC_MLKEM_SETS="512;768;1024"`, `PQC_MLDSA_SETS="44;65;87"`.
  - Embedded: compile `common/` once, then each algorithm source once per parameter set, as today with `MLKEM_K`.
- **Memory modes and security switches.**
  - Each algorithm keeps its own memory-mode switch: `MLKEM_RECOMPUTE_R`, and `MLDSA_MODE` for ML-DSA.
  - `PQC_SECURE` sets the defaults for both algorithms; `MLKEM_SECURE` stays as an alias.
- **No shared state.** The library still has no heap and no globals. The two algorithms never run at the same time, so a product's stack budget is the larger of the two, not the sum.
- **One Keccak.** The flash saving of the combined image is reported. The incremental-absorb API is added without changing ML-KEM's code paths, and ML-KEM's KPI figures are the check.

### 3.3 API sketch for ML-DSA

Caller-owned buffers, no heap, the secret key may be in flash, and fixed-size signatures. `rnd == NULL` means deterministic signing.

```c
int mldsa65_keypair_internal(uint8_t pk[1952], uint8_t sk[4032], const uint8_t xi[32]);
int mldsa65_sign(uint8_t sig[3309], const uint8_t *msg, size_t mlen,
                 const uint8_t *ctx, size_t ctxlen, const uint8_t rnd[32], const uint8_t *sk);
int mldsa65_verify(const uint8_t *sig, size_t siglen, const uint8_t *msg, size_t mlen,
                   const uint8_t *ctx, size_t ctxlen, const uint8_t *pk);

/* Streaming: the message is absorbed piece by piece, so it never has to be in RAM. */
void mldsa65_mu_init(mldsa_mu_t *st, const uint8_t *pk_or_tr, const uint8_t *ctx, size_t ctxlen);
void mldsa65_mu_update(mldsa_mu_t *st, const uint8_t *msg, size_t n);
void mldsa65_mu_final(mldsa_mu_t *st, uint8_t mu[64]);
int  mldsa65_sign_mu(uint8_t sig[3309], const uint8_t mu[64], const uint8_t rnd[32], const uint8_t *sk);
int  mldsa65_verify_mu(const uint8_t *sig, size_t siglen, const uint8_t mu[64], const uint8_t *pk);
```

HashML-DSA (pre-hash) and input checks (`check_pk`, `check_sk`) are listed as scope decisions in chapter 10.

---

## 4. Phases

Each phase ends with a commit, all tests green, and the ML-KEM "no regression" check.

| # | Phase (playbook chapter) | Main work | Done when |
| --- | --- | --- | --- |
| 0 | **Restructure** (new) | Move the existing code into the combined layout; rename shared symbols; add the `PQC_*` build options; adapt CI, tools and manuals | Behaviour unchanged: all ML-KEM tests pass, report and KPI figures identical, CI green |
| 1 | Understand ML-DSA (ch. 2) | Operations, parameter sets, sizes, primitives, the rejection loop and its expected number of attempts | Written summary agreed |
| 2 | Survey (ch. 3) | FIPS 204 and errata; IETF and agency profiles (e.g. CNSA 2.0); implementations (reference, pqm4, mlkem-native's sister project mldsa-native, low-memory papers); attacks; vector sources | State-of-play page published |
| 3 | Low-memory design (ch. 4) | The ML-DSA design document, with the same depth as the ML-KEM one: contents in chapter 5, memory ideas in chapter 6 | `Low-memory ML-DSA in C for embedded devices.pdf` committed, and reviewed with you before any code |
| 4 | Vector database (ch. 5) | Fetch and build scripts for ML-DSA sources (chapter 7 below); provenance check: draft vs final FIPS 204 | `testvectors/mldsa/` committed with counts and hashes |
| 5 | Library and runner (ch. 6) | `src/mldsa/`; unit tests (NTT, decompose, hints, packing, samplers); runner with pass rules; Valgrind check | All vectors pass in every memory mode; constant-time check clean |
| 6 | KPI (ch. 7) | Same method; budgets for ML-DSA; combined-image section | `KPI.md` has both algorithms; budgets met |
| 7 | Embedded strategy (ch. 8) | Nothing new: reuse | — |
| 8 | Portable build and CI (ch. 9) | Add the new targets to the presets and CI | 6 jobs green with both algorithms |
| 9 | QEMU Cortex-M4 (ch. 10) | ML-DSA operation codes in the firmware; runner `plan()` for ML-DSA; field buffer sized for messages up to the largest vector (several KB) | All ML-DSA vectors pass under QEMU in both links; measured stack below the static bound |
| 10 | Manuals (ch. 11) | Install guide, user manual and CI manual cover both algorithms | PDFs regenerated |
| 11 | Security (ch. 12) | Catalog extended with ML-DSA attacks and countermeasures; secure build for ML-DSA; fault simulation (chapter 8 below) | Baseline exploited / secure detected for every ML-DSA fault point; secure vectors pass |
| 12 | Playbook | What was different for a signature scheme and for combining algorithms | `PLAYBOOK.md` updated |

**Why restructure first (phase 0).** ML-DSA then lands directly in its final place, and the risky part (moving and renaming working code) is done while there is only one algorithm to re-check. The alternative, building ML-DSA in its own folder and merging at the end, means migrating two codebases at once and duplicating Keccak in the meantime.

**Suggested commits.** About 14–18, one or more per phase, in the same style as the ML-KEM history.

---

## 5. The ML-DSA design document

Phase 3 produces `Low-memory ML-DSA in C for embedded devices.pdf`, the counterpart of `Low-memory ML-KEM in C for embedded devices.pdf`. It is made the same way and has the same depth: a reader should be able to follow, step by step, how every operation is implemented and where every byte of RAM goes, before any code exists. The library is then checked against it. Expected length: about 14 to 18 pages, more than the 11 pages of ML-KEM, because of the signing loop and the three message interfaces.

### 5.1 Contents

| # | Chapter | What it contains | ML-KEM counterpart |
| --- | --- | --- | --- |
| 1 | Summary, goals and non-goals | Bit-exact FIPS 204 for ML-DSA-44, -65 and -87; lowest peak RAM with a documented worst case; constant time; C99 with no heap, VLAs, recursion or mutable globals; target microcontrollers. Non-goals: maximum speed, assembly, full physical protection | Same chapter |
| 2 | Memory budget | Every object of a reference-style layout with its size (Â, s1, s2, t0, t1, y, w, w0, w1, z, h, c, μ, seeds) per parameter set; low-memory figures for recompute and balanced modes, per operation | Same, with the table of naive vs streamed RAM |
| 3 | Streaming rules | The ML-KEM rules that still apply (matrix sampled on use, one accumulator, packed vectors in caller buffers, write outputs at once, one Keccak state, recompute when RAM is tight), plus ML-DSA rules: sparse multiplication by c, regenerate y, hash w1 row by row, use the signature buffer as workspace, wipe on every rejection, absorb the message incrementally | The eight streaming rules |
| 4 | Data flow: key generation | ξ → (ρ, ρ′, K); t = A·s1 + s2 row by row; Power2Round; t1 packed into pk and t0 into sk as soon as each row is final; tr = H(pk) computed while pk is written. RAM held at each step | KeyGen data flow |
| 5 | Data flow: signing | μ = H(tr ‖ M′) streamed; ρ″ from K, rnd and μ; then the attempt loop: (a) w = A·y row by row, w1 absorbed into the hash for c̃; (b) c = SampleInBall(c̃); (c) z = y + c·s1 per polynomial into the signature, norm check; (d) second pass for r0 = LowBits(w − c·s2) and the hints, with c·t0; (e) accept, or wipe and restart with κ += l. RAM held at each step, for each memory mode, and the number of matrix passes per attempt | Encaps and Decaps data flows |
| 6 | The rejection loop in detail | Why each check exists; expected attempts per parameter set; what is public (the restart decision) and what is secret (the values behind it); a hard cap on attempts and what happens when it is hit; zeroization between attempts | No counterpart (ML-KEM has fixed control flow) |
| 7 | Data flow: verification | Decode the signature and check its encoding (hint order and count, z range) before any computation; μ streamed; w′ = A·z − c·t1·2^d row by row with z transformed per row (recompute) or once (balanced); UseHint; w1′ absorbed; compare c̃ | Decaps comparison without storage |
| 8 | Message interfaces | Pure ML-DSA with context (M′ = 0 ‖ len(ctx) ‖ ctx ‖ M), HashML-DSA (pre-hash OID and digest), external μ; the streaming μ API so a message never has to be in RAM | No counterpart |
| 9 | Arithmetic | q = 8,380,417; 32-bit Montgomery and reduction; 8-layer NTT and its constants; Power2Round, Decompose, HighBits, LowBits, MakeHint, UseHint; sparse c·s multiplication; rejection samplers (ExpandA, ExpandS, ExpandMask, SampleInBall); bit packing for every field width. All constant time, with the techniques used (no division by secret values, barriers) | Montgomery, Barrett, NTT, compression |
| 10 | API | Functions and buffer sizes for the three sets; caller-owned buffers; sk and pk may be in flash; `_internal` functions taking ξ and rnd as arguments for tests; deterministic and hedged signing; return codes | Same chapter |
| 11 | Stack estimates | Per operation, per parameter set and per mode, counted from buffer sizes. These become the KPI budgets in phase 6 | Same; the estimates became budgets |
| 12 | Combined library | What is shared with ML-KEM (Keccak with incremental absorb, helpers, platform hooks, `secure.h`), symbol prefixes, build options, combined flash and the fact that the stack budget is the larger of the two algorithms, not the sum | No counterpart |
| 13 | Side-channel and fault notes | Constant-time requirements per function; known attacks on signing (fault on deterministic signing, loop-abort, skipped checks, leakage of c·s1 and y); options left out (masking) and what they would cost; pointers to the countermeasures catalog | Same chapter |
| 14 | Test plan | Unit tests per arithmetic function; database vectors with pass rules per operation and interface; negative controls; constant-time check; KPI; QEMU | Same chapter |
| A | Appendix: sizes | pk, sk, signature, field widths, k, l, η, τ, β, γ1, γ2, ω per parameter set | Size table |

### 5.2 Points the document must settle

These questions decide function signatures and buffer use, so the document answers them before coding:
- **Hash order.** c̃ needs all of w1 before any z can be checked, and the hints need w0 after c is known. The document fixes how many passes over A·y each attempt makes in each mode, and their cost.
- **The signature buffer as workspace.** z is written into the caller's buffer before the attempt is accepted. The document states what the buffer holds after a rejection or an error (wiped) and that a caller must not read it unless the call succeeds.
- **Packed secrets.** It must show that s1, s2 and t0 can be read coefficient by coefficient from sk in any order the data flow needs, and give the cost of unpacking.
- **Worst case.** The stack does not depend on the number of attempts, but the time does. The document gives the expected and the capped worst-case time.
- **Bit-exactness traps.** Spots where a low-memory reordering could change the output: the order bytes are absorbed into each hash, the κ increment, the hint encoding, and the final-standard changes from the draft.

### 5.3 Review gate

The design document is reviewed with you before phase 5 starts, as the ML-KEM one was. Done when:
- every intermediate object has a place: on the stack, in a caller buffer, or recomputed;
- the peak RAM of each operation is estimated for each set and mode;
- each data flow has been checked step by step against the FIPS 204 algorithms (key generation, signing, verification, and their internal variants).

---

## 6. Low-memory design ideas for ML-DSA

To be confirmed and quantified in the design document (chapter 5). Each idea mirrors an ML-KEM technique or is specific to ML-DSA.

| Object | Reference | Low-memory approach |
| --- | --- | --- |
| Â (k×l polynomials) | Expanded, up to 56 KB | **Never stored.** Sampled from SHAKE128 coefficient by coefficient into an accumulator, as in ML-KEM |
| s1, s2, t0 | Unpacked and kept in the NTT domain | **Stay packed in sk** (3, 4 or 13 bits per coefficient), so sk can live in flash. **c·s1, c·s2, c·t0 by sparse multiplication** in the normal domain: c has only τ = 39, 49 or 60 non-zero ±1 coefficients, so no NTT copy of the secrets is needed |
| y (l polynomials) | Stored | **Regenerated** from (ρ'', κ) with ExpandMask when needed |
| w = A·y, w1 | Stored (k polynomials) | **Row by row:** compute w_i, decompose, absorb w1_i into the SHAKE256 state for c̃, then drop it |
| z = y + c·s1 | Stored, then packed | **Computed per polynomial and written straight into the caller's signature buffer**, with the norm check on the fly; on rejection the attempt restarts |
| r0 and ct0 checks, hints | Use stored w0 and t0 | **Recompute mode:** a second pass recomputes w_i row by row. **Balanced mode:** keep w0 (or NTT(y)) for more RAM and fewer recomputations. Hints are written straight into the signature |
| Message | Concatenated in RAM | **Absorbed incrementally** into μ = H(tr ‖ M′); only μ (64 B) is kept |
| Verify: NTT(z_j) | Stored (l polynomials) | **Recompute mode:** unpack and transform z_j from the signature for each row (k·l NTTs). **Balanced mode:** keep the l transformed polynomials |
| Verify: t1 | Unpacked | Stays packed in pk (pk may be in flash) |

*Targets.*
- Two 1 KB `int32_t` polynomials plus one Keccak state on the stack in recompute mode, i.e. a few KB for every operation of every parameter set.
- Balanced mode about l KB more, in exchange for speed.
- The design phase compares this with published low-memory ML-DSA results on Cortex-M4 and sets the budgets.

Constant time: the rejection decisions themselves (restart or not) are public by design. The values that drive them (norms of z, r0, the hint count) must still be computed without secret-dependent branches until the final decision. SampleInBall and the sparse multiplication must not leak positions or signs of c through timing or memory access.

---

## 7. Test vectors

Sources to check in phase 2. The final list depends on what each provides for FIPS 204 final.

| Source | Expected content |
| --- | --- |
| NIST ACVP-Server (ML-DSA) | keyGen, sigGen and sigVer; internal and external interfaces; deterministic and hedged; with context; pre-hash; external μ |
| C2SP Wycheproof (ML-DSA) | Signing and verification, including malformed signatures, invalid hints and wrong lengths |
| C2SP CCTV (ML-DSA) | Edge cases such as many rejection attempts, and accumulated tests |
| post-quantum-cryptography KAT | DRBG-generated keygen → sign → verify chains |

**Database.** A sibling database `testvectors/mldsa/mldsa_vectors.sqlite` with the same tables (`sources`, `files`, `vectors`, `build_info`) and ML-DSA columns: xi, pk, sk, msg, ctx, rnd, mu, hash_alg, sig, and the interface (internal, external, pre-hash, external μ). Keeping two files avoids changing a database that is already verified, and keeps each algorithm's provenance separate. The test runners share the reading code.

**Provenance check.** The FIPS 204 draft (2023) and the final standard differ, for example in the domain separation and context string and in details of signing. Check every source, and load only the vectors that follow the final standard, as was done for CCTV with ML-KEM.

**Negative controls.** These must fail when the code is deliberately broken:
- a corrupted signature byte;
- a changed context;
- an out-of-range z;
- a hint with the wrong count or order.

---

## 8. Security for ML-DSA

**New catalog entries.** These are specific to signatures; the existing generic entries still apply.

| Entry (proposed) | Threat | Countermeasure |
| --- | --- | --- |
| Verify after sign | A fault produces a wrong signature that reveals the key | Verify the signature before releasing it (like the ML-KEM pairwise test) |
| Hedged signing by default | Differential fault attacks on deterministic signing: two signatures of the same message with one faulted reveal s1 | Use rnd from the true random source; deterministic mode only when required |
| Nonce and y integrity | Faults on κ, ρ'' or ExpandMask giving y reuse or a low-entropy y | Redundant computation of the nonce; check that the attempt counter increases |
| Loop-abort and early-exit faults | Skipping part of the y or z computation gives a signature with leaky structure | Loop counters, control-flow counter, redundant norm checks |
| Rejection-check integrity | Skipping the norm checks releases a z that leaks s1 | Hardened, duplicated checks on ‖z‖, ‖r0‖ and the hint count |
| Side channels on c·s1 and y | DPA or single-trace on the sparse multiplication and on unpacking s1 | Constant-time sparse multiplication, shuffling of the τ positions, masking (roadmap) |
| Zeroization per attempt | A rejected attempt leaves y or z values in RAM | Wipe the work buffers and the signature buffer on rejection and on error |
| Public-key and signature input checks | Malformed hints or lengths | Strict decoding as in FIPS 204 |

**Secure build.** The same switches as ML-KEM, applied to ML-DSA: redundant computation, hardened checks, control-flow counter, verify-after-sign (the `PCT` switch), shuffling and delays. Masking stays on the roadmap and is marked not implemented, as for ML-KEM.

**Fault simulation points.** About 8 to 10, each run against both builds (the baseline must be exploited, the secure build must detect):
- skip the z norm check;
- corrupt κ (nonce reuse);
- skip the hint check;
- truncate the y loop;
- flip a coefficient of c;
- corrupt the signature after it is computed;
- skip the verification of the challenge hash in verify;
- accept a signature with too many hints.

---

## 9. Risks

| Risk | Effect | Mitigation |
| --- | --- | --- |
| Signing too slow in recompute mode | Each attempt recomputes A·y twice, and there are several attempts on average | Balanced mode; measure under QEMU; report instructions per attempt and per signature |
| Restructure breaks ML-KEM | Regression in a verified library | Phase 0 changes no behaviour; identical reports and KPI figures are the gate |
| Flash grows past small parts | Both algorithms plus three parameter sets each | Per-set build options; combined-image size in the KPI report with a budget |
| Vector sources follow the draft standard | False failures or false passes | Provenance check before loading |
| Large messages in the firmware | The field buffer has to hold the largest test message | Size it from the database; the streaming API means products never need this |
| Constant-time check of the rejection loop | Valgrind reports the restart decision as secret-dependent | Declassify only the final decision, which is public by design, and document it |
| Scope creep (HashML-DSA, external μ, input checks) | More code and vectors | Decide the scope first (chapter 10) |

---

## 10. Decisions to take first

| # | Decision | Recommendation |
| --- | --- | --- |
| 1 | Name of the combined folder and library | `pqc/`, `libpqc`; keep `mlkem.h` unchanged so existing users do not break |
| 2 | Restructure first or merge at the end | Restructure first (phase 0) |
| 3 | One database or one per algorithm | One per algorithm, same conventions, shared reading code |
| 4 | ML-DSA scope | All three parameter sets; pure ML-DSA with context; hedged and deterministic; external μ and streaming message. HashML-DSA as an option behind a switch |
| 5 | Key generation on the device | Yes, from ξ, as for ML-KEM. It also supports verify-after-sign testing |
| 6 | Memory modes | Recompute (default) and balanced, as for ML-KEM |
| 7 | Secure build for ML-DSA in the same pass or later | Same pass (phase 11), reusing `secure.h` |
| 8 | Real board | Still optional; the QEMU path stays the reference |

Once these are agreed, phase 0 can start straight away.
