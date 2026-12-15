# Playbook: from a standard to a tested low-memory embedded C library

This file records every step that took this repository from an empty folder to its current state: a low-memory library in C (`pqc/`, `libpqc`) for ML-KEM (FIPS 203) and, added by a second pass through the same phases, ML-DSA (FIPS 204), with these parts:
- a test-vector database;
- automatic reports;
- KPI tracking: stack, RAM, code size and speed;
- builds on Windows and Linux;
- CI on both;
- tests on an emulated Cortex-M4;
- PDF manuals;
- a catalog of security countermeasures, and a secure build that can be switched on at compile time.

The steps are written so the same reasoning can be applied to another algorithm, such as ML-DSA, SLH-DSA, HQC, Falcon, or a classical primitive. Each phase gives:
- **Goal**: what the phase is for.
- **Request**: what was asked, so it can be reused as a prompt.
- **What was done**: the work and the files it produced.
- **Decisions and why**: the reasoning to keep.
- **Done when**: the acceptance criteria.
- **For another algorithm**: what changes.

Chapter 14 is a ready-to-use checklist, and chapter 15 a sequence of prompts. Chapter 17 reports the second pass, ML-DSA: what was reused unchanged, what was different, and what it taught.

## Contents

1. [The end state](#1-the-end-state)
2. [Phase 1: Understand the algorithm](#2-phase-1-understand-the-algorithm)
3. [Phase 2: Survey the sources (state of play)](#3-phase-2-survey-the-sources-state-of-play)
4. [Phase 3: Low-memory design document](#4-phase-3-low-memory-design-document)
5. [Phase 4: Test-vector database](#5-phase-4-test-vector-database)
6. [Phase 5: Library, vector test application and report](#6-phase-5-library-vector-test-application-and-report)
7. [Phase 6: KPI report](#7-phase-6-kpi-report)
8. [Phase 7: Embedded test strategy](#8-phase-7-embedded-test-strategy)
9. [Phase 8: Portable build (Windows and Linux) and CI](#9-phase-8-portable-build-windows-and-linux-and-ci)
10. [Phase 9: Cortex-M4 tests under QEMU](#10-phase-9-cortex-m4-tests-under-qemu)
11. [Phase 10: Manuals](#11-phase-10-manuals)
12. [Phase 11: Security countermeasures and secure build](#12-phase-11-security-countermeasures-and-secure-build)
13. [Principles and lessons learned](#13-principles-and-lessons-learned)
14. [Checklist for a new algorithm](#14-checklist-for-a-new-algorithm)
15. [Prompt sequence](#15-prompt-sequence)
16. [Appendix: adapting to common algorithms](#16-appendix-adapting-to-common-algorithms)
17. [Second pass: ML-DSA in the same library](#17-second-pass-ml-dsa-in-the-same-library)

---

## 1. The end state

| Item | Where | What it gives |
| --- | --- | --- |
| State-of-play page | claude.ai artifact (published page) | Sources, status of the standard, implementations, attacks, open questions |
| Design documents | `Low-memory ML-KEM in C for embedded devices.pdf`, `Low-memory ML-DSA in C for embedded devices.pdf` | How to implement each algorithm with minimum RAM: memory budget, data flows, streaming rules, API, test plan |
| Test-vector database | `testvectors/mlkem`, `testvectors/mldsa` | One database per algorithm: 10,830 ML-KEM and 4,273 ML-DSA vectors from 4 public sources each, rebuilt from pinned commits |
| Library | `pqc/src/{common,mlkem,mldsa}`, `pqc/include` | C99, no heap, no writable globals, recompute, balanced and secure builds of both algorithms |
| Test programs | `pqc/tests` | Unit tests, vector runner, KPI benchmark, constant-time check |
| Reports | `pqc/report` | `REPORT.md` (pass/fail by source and operation), `KPI.md` and `kpi.json` (stack, RAM, code size, speed, budgets) |
| Portable build | `pqc/CMakeLists.txt`, `CMakePresets.json`, `tools/*.py` | Same commands on Windows 10/11 and Linux |
| CI | `.github/workflows/ci.yml` | 6 jobs: Linux gcc and clang, Windows clang and MSVC, QEMU on Linux and Windows |
| Cortex-M4 firmware | `pqc/target`, `tools/qemu_runner.py` | Every vector on an emulated Cortex-M4, with measured stack and instruction counts. Ready for a real board |
| Manuals | `pqc/docs/*.pdf` | Installation guide, user manual, CI manual, generated from Markdown |
| Countermeasures catalog | `pqc/docs/countermeasures-catalog.pdf` | About 45 recognised countermeasures against a high-potential attacker, with their status in the library and the evidence |
| Secure build | `MLKEM_SECURE=1`, `pqc/src/mlkem/secure.h`, `pqc/include/pqc_platform.h` | Fault detection and side-channel hiding switched on at compile time; the default build is unchanged |
| Fault simulation | `pqc/tests/fault_sim.c` | 8 simulated faults: all succeed against the baseline, all detected by the secure build |

Commit history, one commit or more per phase:

```text
2e9189c  Add low-memory ML-KEM embedded design document (PDF)
b52a557  Add ML-KEM test-vector database and build scripts
3bae868  Add low-memory ML-KEM C library, vector test app and report
4d8057e  Add KPI report (stack, RAM, code size, performance) to the test suite
d1864ea  Portable build: CMake presets for Windows and Linux, CI on both
0e220dc  CMake: default to MinSizeRel; treat vendored sqlite3.h as a system header
894f1db  run_vectors: keep vector ids 64-bit (MSVC C4244)
ed5fb90  Add Cortex-M4 test firmware and QEMU test setup
f41c3d2  Add installation guide, user manual and CI manual (PDF and Markdown)
767387f  Add PLAYBOOK.md: the steps behind this project, reusable for another algorithm
44ed5b4  Add secure build and countermeasures catalog
3ed7d58  Add PLAN-MLDSA.md: applying the playbook to ML-DSA in a combined library
d3e7985  Restructure into the combined pqc/ library (no behaviour change)
608f0fc  Add low-memory ML-DSA library sources and ML-DSA test-vector database
2bcaa4f  ML-DSA: secure build, tests, CMake, firmware and CI integration
c4f4489  ML-DSA: design document, KPI budgets, report sections, catalog cost
c7d0004  ML-DSA: value barriers in Decompose and SampleInBall
```

Paths are given in the current layout under `pqc/`; the first pass used `mlkem/` with a flat `src/`.

---

## 2. Phase 1: Understand the algorithm

**Goal.** Share one mental model of the algorithm before any research or code.

**Request.** "ML-KEM"

**What was done.** A plain explanation of:
- the problem the algorithm solves: post-quantum key encapsulation;
- its mathematical basis: Module-LWE, the ring Z_q[X]/(X^256+1) with q = 3329;
- its three operations (KeyGen, Encaps, Decaps), its parameter sets (512/768/1024) and its key and ciphertext sizes;
- the Fujisaki-Okamoto transform with implicit rejection;
- where it is used.

**Decisions and why.** Start with the shape of the algorithm, not its proofs. The later phases need the following, so the explanation names them early:
- the data objects and their sizes;
- the hash and XOF calls;
- the operations a caller sees.

**For another algorithm.** Explain:
- the operations, for example KeyGen, Sign and Verify;
- every intermediate object, with its size per parameter set;
- the primitives used (hash, XOF, PRF);
- any loop whose number of iterations is not fixed, such as rejection sampling in ML-DSA signing or the hypertree in SLH-DSA.

These decide the memory design.

---

## 3. Phase 2: Survey the sources (state of play)

**Goal.** Know the authoritative references before designing anything.

**Requests.**
- "Can you search and analyse any source of information about ML-KEM"
- "Yes write it up as a page"

**What was done.** A web search, written up as a published page (claude.ai artifact, "ML-KEM state of play") with seven sections and a source list:
- **Standard:** FIPS 203, published 13 August 2024; the three parameter sets and their sizes; NIST's choice of ML-KEM-768 as the default; HQC selected as a backup KEM.
- **Adoption:** browser and server figures (Cloudflare Radar); library support (OpenSSL 3.5, BoringSSL, liboqs, Go, RustCrypto).
- **Deadlines:** NIST IR 8547 (RSA and ECC deprecated after 2030, disallowed after 2035), NSA CNSA 2.0, FIPS 140-3 validation.
- **Implementation attacks:**
  - KyberSlash: secret-dependent division timing, key recovery on a Cortex-M4;
  - power analysis of patched code on a Cortex-M4;
  - residual timing leaks in pqm4 builds;
  - single-trace attacks on key generation.
- **Cryptanalysis:** updated dual-attack estimates; nothing practical.
- **Verdict:** adopt as a hybrid, through a vetted library.

**Decisions and why.**
- **The implementation attacks drove the design.** Every one of them targets the code, and most target microcontrollers. So the design (phase 3) made constant-time a requirement, and the tests (phase 5) added a constant-time check.
- **Be honest about sources.** The page states that most sources were vendor blogs, preprints and news, and that figures are provisional. Keep that warning on any survey.

**What to do better next time.** The ML-KEM page did not cover three topics that later phases needed. They had to be researched again at the start of those phases:
- **Test-vector sources:** NIST ACVP-Server, C2SP CCTV and Wycheproof, reference KATs. Phase 4 needs them.
- **Embedded implementations and benchmarks:** pqm4, mlkem-native, PQClean. Phase 6 compares against them.
- **Standard versions:** draft and final, and errata. A difference between them later mattered for the CCTV vectors.

Primary sources (the standard, NIST, IETF, national agencies) should come first, with blogs only for context.

**Done when.** The survey answers five questions:
- What exactly is standardised, and in which version?
- Which implementations are trusted?
- Which attacks matter for an implementer?
- Where are the test vectors?
- Which embedded figures should the result be compared with?

**For another algorithm.** Use the same structure:
- standard and errata;
- profiles and protocols;
- agency positions;
- implementations, including those for microcontrollers;
- side-channel literature;
- test-vector sources.

Record the version of the standard precisely. For ML-KEM, the draft and the final standard differ in key generation, and this later mattered for the CCTV vectors.

---

## 4. Phase 3: Low-memory design document

**Goal.** Decide how to implement the algorithm with the least RAM before writing code, and write it down so the code can be checked against it.

**Requests.**
- "Can you explain in a design document how the algorithm has to be implemented in an embedded device with the goal to use as less as possible memory in C language"
- "Can you generate the design document in pdf"
- "Commit the pdf"

**What was done.** An 11-page document:

1. **Goals and non-goals, then the memory budget.**
   - **Goals:** bit-exact FIPS 203 output; lowest peak RAM with a documented worst case; constant time; portable C99 with no heap, no VLAs, no recursion and no mutable globals; 32-bit microcontrollers with 8–64 KB of RAM.
   - **Non-goals:** maximum speed, hand-written assembly, full protection against physical attackers.
   - **Budget:** a reference-style layout of ML-KEM-768 needs about 9–13 KB of working RAM; the streamed design needs about 0.8–2 KB. The document lists every object of the naive layout with its size, to show where the RAM goes.
2. **Eight streaming rules:**
   - never materialise the matrix: sample each entry when it is used;
   - accumulate in one polynomial;
   - keep vectors packed (12-bit) in the caller's buffers;
   - write outputs as soon as they exist;
   - add noise straight from the PRF stream;
   - compare instead of storing (decapsulation re-encryption);
   - use one Keccak state in sequence;
   - recompute instead of storing when RAM is the constraint, with a compile-time switch.
3. **Step-by-step data flows** for KeyGen, Encaps and Decaps under these rules, with the RAM held at each step.
4. **Arithmetic:** Montgomery and Barrett reduction, NTT, compression, all constant-time.
5. **API:** the caller owns buffers, keys may sit in flash, there is no heap and no global state, and `_derand` functions take randomness as arguments.
6. **Stack estimates per operation** (ML-KEM-768: about 0.8 KB, 1.3 KB and 1.5 KB). These became the KPI budgets.
7. **Side-channel and fault notes**, and options left out: seed-only keys, masking.
8. **Test plan.**

The PDF is committed at the repository root.

**Decisions and why.**
- **Design before code.** The streaming rules decide the function signatures and the API, which are hard to change later.
- **Numbers in the design.** The stack estimates turn into automatic pass/fail budgets in phase 6. Without them, "low memory" cannot be checked.
- **Two modes from the start** (recompute or balanced). The RAM/speed trade-off is a product decision, so the library offers both and the reports measure both.
- **Deterministic `_derand` API.** The same code runs the test vectors and production; randomness is the caller's job.

**Done when.**
- Every intermediate object has a place: on the stack, in a caller buffer, or recomputed.
- The peak RAM of each operation is estimated.

**For another algorithm.**
- List every intermediate and find the largest ones. For ML-DSA these are:
  - the matrix A (k×l polynomials);
  - the vectors y, w, z and the hint h;
  - the signing loop, which restarts until the rejection checks pass.
- For each large object, decide whether to stream it, recompute it or keep it packed.
- Watch three things:
  - loops with an unbounded number of iterations, where you must recompute without storing;
  - hashes that must absorb data in a different order than it is produced, where you need two passes or a different data flow;
  - outputs that are only valid after a final check, such as an ML-DSA signature after rejection, which may need a second pass or an output buffer.
- Write down the target stack budget per operation.

---

## 5. Phase 4: Test-vector database

**Goal.** Get every public test vector into one queryable place, independent of any implementation, and reproducible.

**Request.** "Can you collect all the available test vectors for the algorithm and build a database with them"

**What was done.** `testvectors/`:
- `fetch_sources.sh`: sparse, shallow git checkouts of four sources **pinned to exact commits**:
  - NIST ACVP-Server (`gen-val/json-files/ML-KEM*`);
  - C2SP CCTV (`ML-KEM/`);
  - C2SP Wycheproof (`testvectors_v1/mlkem_*`);
  - post-quantum-cryptography KAT (`MLKEM/`).
- `build_db.py`: Python standard library only. It parses each format into one schema and **checks every byte length**, failing on any mismatch. It records each source file with its SHA-256.
- Schema:
  - `sources` and `files`;
  - `vectors`, with these columns:
    - context: parameter set, operation, key format, expected result (valid, invalid or acceptable);
    - source references: group, test, reason, flags;
    - byte fields stored as BLOBs: d, z, seed, m, ek, dk, c, k;
    - `extra` JSON;
    - `fingerprint`;
  - views `vectors_hex` and `summary`;
  - `intermediate_values`, `accumulated_hashes` and `build_info`.
- `mlkem_vectors.sqlite.xz` is committed: 49 MB uncompressed, compressed with xz.
- Result: 10,830 vectors.
  - Operations: `full` chains, `keygen`, `encaps`, `decaps`, `ek_check` and `dk_check`.
  - Results: valid and invalid cases.

**Decisions and why.**
- **SQLite.** One file, readable from C, Python and any language, and queryable for reports by source, parameter set and operation.
- **Pinned commits and file hashes.** Anyone can rebuild the same database, and an upstream change cannot alter the results silently.
- **Normalise operations.** Every source maps onto the same operations, so one runner checks them all.
- **Keep the source's meaning.** `reason` and `flags` let a failure be explained using the source's own words.
- **Check the provenance of the data.** CCTV's intermediate values and "unlucky" keys were generated with the *draft* key generation. Checking ρ against SHA3-512 proved it, so those vectors were loaded only for the steps that did not change. Always check which version of the standard a source follows.

**Done when.** The database rebuilds from scratch with two commands, its counts match the sources, and every field has the expected length.

**For another algorithm.**
- **Sources:**
  - ACVP-Server JSON (NIST has files for ML-DSA, SLH-DSA, AES, SHA-3 and others);
  - Wycheproof;
  - C2SP CCTV, where it covers the algorithm;
  - the KAT files of the reference submission;
  - the RFC or standard appendices.
- **Schema:** the same, with byte fields renamed. For signatures, for example: seed, pk, sk, msg, ctx, sig, rnd.
- **Operations:** for signatures, something like `keygen`, `sign` (deterministic and hedged), `verify` (valid and invalid), and pre-hash variants.

---

## 6. Phase 5: Library, vector test application and report

**Goal.** Implement the design, prove it against every vector, and produce a report automatically.

**Request.** "Can you implement the algorithm as a library following the proposed design with minimum RAM usage, then on top of the library develop a test app which run all the test vector from the database and generate a report accordingly"

**What was done.**
- **Library.** Three source files:
  - `fips202.c`: compact Keccak-f[1600], SHA3-256 and -512, SHAKE128 and 256, with bytes read straight from the state;
  - `arith.c`: Montgomery and Barrett reduction, NTT, compression, packing;
  - `mlkem.c`: streamed key generation, encapsulation, decapsulation and input checks.
- **Configuration.** One source compiled per parameter set with `-DMLKEM_K=2|3|4`, which gives the prefixes `mlkem512_` and so on. `-DMLKEM_RECOMPUTE_R=0|1` selects the memory mode.
- **Unit tests** (`tests/unit_tests.c`): hash known answers, exhaustive compression and decompression for every input, NTT round trip.
- **Vector runner** (`tests/run_vectors.c`):
  - reads the database with SQLite;
  - evaluates each operation with explicit rules, for example "invalid encaps must return an error" and "decaps of a wrong ciphertext must give the implicit-rejection key";
  - writes a Markdown table by source × parameter set × operation × result;
  - lists failures with their source reason;
  - exits non-zero on any failure.
- **Constant-time check** (`tests/ct_check.c`):
  - Valgrind memcheck with secrets marked as uninitialised, so any branch or memory index that depends on them is reported;
  - a **negative control** (`ct_sanity`): a deliberately leaky program that must be caught.
- **Report** (`report/REPORT.md`), with an overall PASS or FAIL:
  - unit tests;
  - both memory modes;
  - the constant-time check.
- Result: 10,830/10,830 in both modes.

**Decisions and why.**
- **Explicit pass rules for each operation and expected result.** "Acceptable" and invalid vectors are the ones that catch real bugs. Each needs a written rule, not a byte comparison.
- **Negative controls everywhere.** A test that cannot fail proves nothing. This runs through the whole project:
  - `ct_sanity` must be reported as leaky;
  - later, a deliberately broken hash must make the QEMU runner fail.
- **Run all modes.** Both memory modes run the full database, because the two code paths differ.
- **Generated reports, never handwritten.** The report is a build output and can be regenerated at any time.

**Done when.**
- Every vector passes in every mode.
- The constant-time check is clean, and its negative control is caught.
- The report says PASS.

**For another algorithm.**
- Keep the same structure: primitive library, unit tests for exhaustive or edge cases, runner with per-operation rules, constant-time check with a negative control.
- Extra rules for signatures:
  - deterministic signing must match byte for byte;
  - hedged signing can only be checked by verifying the result, unless the vector gives `rnd`;
  - verify must reject every invalid vector.

---

## 7. Phase 6: KPI report

**Goal.** Measure the properties the design promised, and make them fail the build when they regress.

**Request.** "When executing the test suite can you generate a report on the KPI of the algorithm (stack / RAM / code size / performances)"

**What was done.**
- **Benchmark** (`tests/kpi_bench.c`): every operation, parameter set and mode.
  - **Stack**: paint the stack with a pattern, call the function, find the deepest byte changed, then subtract an empty call.
  - **Time**: median of N calls, plus cycle counts where available.
- **Report script** (`tools/kpi_report.py`). It builds the library for Cortex-M4 with clang (`--target=thumbv7em-none-eabi -mcpu=cortex-m4`), then:
  - **Worst-case stack:** reads `-fstack-usage` frames and the call graph from `llvm-objdump -dr`, and sums frames along the deepest path, with tail calls and libc calls counted;
  - **Code size:** reads section sizes with `llvm-objdump -h` and per-function sizes with `-t`;
  - **Static RAM:** sums `.data` and `.bss`, which come to 0;
  - writes `report/KPI.md`: scorecard, budgets, stack, RAM, code size, performance, method;
  - writes `report/kpi.json` for tracking over time.
- **Budgets** (`kpi_budgets.json`): the design's stack estimates plus 25%. The `kpi_budgets` test fails when any budget is exceeded.

**Decisions and why.**
- **Measured and static figures together.**
  - The measured figure shows what really happened.
  - The static call-graph figure is an upper bound that does not depend on the test inputs.
  - The measured value must always be at or below the static one, which checks both.
- **Cross-compile for the real target.** Host stack and size figures do not represent a microcontroller.
- **Budgets in a file, checked by a test.** Memory regressions fail CI like a wrong result does.
- **The test writes into the build folder, not into `report/`.** Running tests never changes tracked files; only the explicit `kpi` and `report` targets refresh `report/`.

**Done when.** `KPI.md` shows every figure for every mode and parameter set, and the budget test passes.

**For another algorithm.** Keep the same KPIs. Add any figure specific to the algorithm, for example:
- for ML-DSA: signing iterations (rejection rate), and time per attempt versus total;
- for SLH-DSA: hash calls per signature.

Set budgets from the design document.

---

## 8. Phase 7: Embedded test strategy

**Goal.** Choose how to run the same tests on a microcontroller.

**Request.** "Can you propose a way to test this in an environment for an embedded device also?"

**What was proposed** (and later built in phase 9):
- **Levels:**
  - host;
  - an emulator (QEMU Cortex-M4 `mps2-an386`; also Renode, or Unicorn-based tools for cycle estimates);
  - a real board (an STM32 with a DWT cycle counter, as in pqm4).
- **Design:**
  - firmware **without test data**: a small request loop where the host sends operations and inputs, and the firmware answers with results, stack and ticks;
  - the same host runner for the emulator and the board;
  - stack painting on the target;
  - code size from the linker map.

**Decisions and why.**
- **Keep the database on the host.** It is 49 MB, which does not fit on a microcontroller. A protocol keeps the firmware small and the test suite identical.
- **Emulator first.** It is free, runs in CI and is deterministic. A board is then only a different link: serial instead of emulated.
- **Instruction counts, not cycles.** QEMU counts instructions. Say so clearly, and keep cycle counts for the board.

**For another algorithm.** No change.

---

## 9. Phase 8: Portable build (Windows and Linux) and CI

**Goal.** Rebuild and test everything on a Windows 10 PC as well as in the cloud, with one build description.

**Requests.**
- "In fact I want to be able to rebuild everything on my pc which is under windows 10 can you propose a way to keep it working on the cloud but also under windows?"
- "Go"

**What was done.**
- **CMake with presets** (`CMakePresets.json`, version 3, CMake 3.21 or later, Ninja):
  - presets `linux-gcc`, `linux-clang`, `windows-clang`, `windows-msvc`;
  - build type `MinSizeRel` by default;
  - per-target warning flags with `-Werror`.
- **Python only for scripts:**
  - `unpack_db.py` uses `lzma`, so no `xz` is needed;
  - `make_report.py` replaced a shell script;
  - `kpi_report.py` reads a manifest that CMake writes, so no paths are hard-coded.
- **SQLite vendored** (`third_party/sqlite`, the official 3.52.0 amalgamation, with its SHA-256 recorded):
  - included as a **SYSTEM** header so its warnings are ignored;
  - optional system SQLite via `MLKEM_SYSTEM_SQLITE`.
- **Platform layer** (`tests/platform.c`):
  - clock, tick counter and stack meter for Windows (CreateThread with a fixed stack, QueryPerformanceCounter, `__rdtsc`) and for POSIX;
  - `open_memstream` replaced by a small string buffer.
- **`tools/setup-windows.ps1`:** installs Git, VS Build Tools, LLVM, CMake, Ninja and Python with winget.
- **`.gitattributes`:** LF everywhere, so outputs are byte-identical across systems.
- **CI** (`.github/workflows/ci.yml`):
  - Linux gcc and clang, with Valgrind;
  - Windows clang and MSVC;
  - reports uploaded as artifacts;
  - `fail-fast: false`.
- **Makefile:** kept as a thin wrapper for Linux habits.

**Decisions and why.**
- **One build description.** Two builds, such as a Makefile and a Visual Studio project, drift apart. CMake presets give identical commands on every system.
- **No shell, no Unix tools.** Python is installed everywhere and behaves the same.
- **Vendor small C dependencies.** Nothing to install, and the same version everywhere.
- **Four compilers in CI.** Each one found real problems:

| Compiler | Problem it found |
| --- | --- |
| MSVC | `/RTC1` is incompatible with `/O1` in the Debug default, hence `MinSizeRel` by default |
| MSVC | C4244 on a 64-bit id stored in a `long`, which is 32 bits on Windows |
| clang on Windows | `__int64` extension warnings in `sqlite3.h`, hence the SYSTEM include |
| clang (Valgrind check) | A **secret-dependent branch**: clang compiled the message-bit expansion into `bt`/`jae` (the "Clangover" pattern), which gcc did not. Fixed with a value barrier (`ct_barrier_u8`), checked on x86 and Thumb |

- **Constant-time check at the shipped optimisation (`-Os`) with both compilers.** The clang finding shows why.

**Done when.**
- The same three commands (`cmake --preset`, `cmake --build --preset`, `ctest --preset`) pass on Windows and Linux.
- CI is green on every job, with no warnings in the logs.

**For another algorithm.** Copy the build files and rename the targets. Keep:
- MinSizeRel by default;
- the SYSTEM include for vendored code;
- the 64-bit-safe integer types;
- the constant-time job on both gcc and clang.

---

## 10. Phase 9: Cortex-M4 tests under QEMU

**Goal.** Run every vector on an emulated Cortex-M4 and measure the real on-target stack and work, locally and in CI.

**Request.** "Now build the QEMU Cortex-M4 test setup"

**What was done.**
- **Toolchain and preset:** `cmake/arm-none-eabi.cmake` toolchain file and the `m4-qemu` preset, using arm-none-eabi-gcc and newlib-nano.
- **Firmware** (`pqc/target`):
  - startup code, linker script for `mps2-an386` (4 MB code at 0, 4 MB RAM at 0x20000000, 64 KB stack);
  - board support: CMSDK UART0, SysTick, and exit through semihosting;
  - request loop `fw_main.c`:
    - protocol `'M''K' op ps nfields {len, bytes}` → `'R''S' status stack ticks nfields {...}`;
    - kept values (ek, dk, ct) so operations can chain without sending keys back;
    - long outputs returned as SHA3-256 hashes;
    - stack painting around each call.
- **Two links:**

| Link | How it works | Speed | Used for |
| --- | --- | --- | --- |
| Batch | Requests preloaded into PSRAM with `-device loader`; answers through `-serial file:`; parallel QEMU processes | All 10,830 vectors in about 20 s per mode | Full runs |
| UART | Interactive over TCP, exactly like a board | About 17 KB/s, the speed of QEMU's UART model | Smoke test on every 100th vector |

- **Timing:** `-icount shift=0`, so ticks are proportional to instructions. The runner calibrates them with a loop of known length.
- **Runner** (`tools/qemu_runner.py`):
  - turns each vector into requests with the same rules as `run_vectors.c`;
  - writes `qemu_<mode>.md` and `.json`;
  - reads code size from the linker map;
  - `--serial COM5` drives a real board.
- **CTest:** `qemu_recompute`, `qemu_balanced`, `qemu_*_uart`.
- **CI:** a QEMU job on Ubuntu and on Windows.
- **Reports:** the KPI report and `REPORT.md` include the measured Cortex-M4 figures.
- **Negative control:** a deliberately broken hash made 75 of 109 vectors fail, and the runner exited with an error.

**Results.**
- 10,830/10,830 in both modes.
- Measured stack at or below the static bound everywhere: ML-KEM-768 recompute 936, 1,584 and 1,688 B, against 984, 1,640 and 1,736 B.
- Instruction counts and linked flash: 4.9 KB for ML-KEM-768.

**Decisions and why.**
- **Batch link for speed, UART link for realism.** The UART link alone would take hours.
- **The semihosting console was abandoned.** Its chardev deadlocked QEMU 8.2's main loop. Preloading memory with `-device loader` is simpler and faster.
- **The same runner for QEMU and the board.** Moving to hardware means writing a UART driver and switching on the DWT cycle counter, nothing more.

**Done when.**
- `ctest --preset m4-qemu` passes on Linux and Windows.
- The KPI report shows the measured figures next to the static ones.

**For another algorithm.**
- Keep the firmware and runner as they are.
- Change the operation codes and fields in `fw_main.c`, and the `plan()` function in the runner.
- Size `FIELD_CAP` for the largest input. Signatures can be large, for example SLH-DSA signatures of 7–50 KB, so check the memory map.

---

## 11. Phase 10: Manuals

**Goal.** Let someone else install, use and maintain the project without the conversation history.

**Request.** "Can you generate installation guide and user manual in pdf format and also a manual on how the CI works"

**What was done.**
- `pqc/docs/`: Markdown sources plus PDFs:
  - `install-guide`: requirements, Windows and Linux installation, first run, troubleshooting;
  - `user-manual`: API, example (compiled and run before publishing), building for a microcontroller, tests, reports, QEMU, real board, database, limits;
  - `ci-manual`: jobs, steps, failure causes, artifacts, reading and reproducing results, maintenance.
- `tools/make_docs.py` renders them with reportlab: cover, contents with PDF bookmarks, tables, code blocks.

**Decisions and why.**
- **Markdown is the source; PDFs are generated.** Text changes show up in diffs, and the PDFs are rebuilt with one command.
- **Every figure comes from a real run** (KPI report, CI job timings), and the code example was compiled and run before publishing.

**For another algorithm.** Reuse `make_docs.py` as it is, and rewrite the three Markdown files.

---

## 12. Phase 11: Security countermeasures and secure build

**Goal.** Know which countermeasures a high-security product needs against an attacker with high attack potential, implement the ones that belong in software, prove they work, and keep the plain build unchanged. The library must compile either unsecure or secure.

**Request.** "Can you collect all recognised security countermeasures for high security embedded code against high potential attacker and generate a catalog in pdf of countermeasures ? It shall be possible to compile the code unsecure or secure"

**What was done.**
- **Research.** Sources in four groups:
  - the attacker model: Common Criteria `AVA_VAN.5`, the JIL *Application of Attack Potential to Smartcards* v3.2.1, ISO/IEC 17825:2024, FIPS 140-3 (self-tests and pairwise consistency test);
  - general countermeasure literature: masking, shuffling, random delays, redundancy, hardened comparisons, control-flow integrity;
  - attacks on the algorithm: KyberSlash and Clangover (timing), single-trace attacks on the NTT, plaintext-checking and decryption-failure oracles on the FO transform, fault attacks on the re-encryption comparison and on decoding (Pessl-Prokop), attacks on masked comparisons;
  - published masked implementations, which give the cost of masking.
- **Catalog** `pqc/docs/countermeasures-catalog.md` and `.pdf`, 24 pages:
  - about 45 entries with stable identifiers: side channel `CM-S01..S12`, fault `CM-F01..F13`, physical `CM-P01..P04`, logical `CM-L01..L06`, key management `CM-K01..K04`, assurance `CM-A01..A05`;
  - each entry gives the threat, the principle, strengths and limits, the cost, references, and its status in this library: implemented in all builds, implemented in the secure build, partial, platform, or not implemented;
  - chapters on the threat model, build switches, platform hooks, verification evidence, the cost table, and a frank "what the secure build achieves" table.
- **Secure build** (`pqc/src/mlkem/secure.h`):
  - `MLKEM_SECURE=0|1` sets the defaults of individual switches: `MLKEM_CM_REDUNDANT`, `_HARDENED`, `_CFI`, `_PCT`, `_SHUFFLE`, `_DELAY` (with `_DELAY_MAX`);
  - `MLKEM_CM_MASKING=1` is an `#error`, so nobody can believe it is on;
  - fault side: decryption, re-encryption and encapsulation run twice and are compared; the ciphertext comparison keeps two independent accumulators (OR of XORs and a sum of differences); loop counters (`off` must equal the ciphertext length); a control-flow step counter checked against a constant; a pairwise consistency test after key generation; alarms kept in `volatile` words and tested twice;
  - side-channel side: shuffled NTT and inverse NTT (random rotation of each layer, in `src/ntt_shuffled.h`, compiled only in the secure build), shuffled loops in encryption and decryption, random delays;
  - on a detected fault: outputs wiped, `mlkem_platform_fault(where)` called, `MLKEM_ERR_FAULT` returned.
- **Platform hooks** `pqc/include/pqc_platform.h`: `mlkem_platform_random32` (a true random source) and `mlkem_platform_fault` (count, wipe, lock). The test versions in `tests/hooks.c` use a fixed-seed generator and are linked only into test programs, never into the library target.
- **Fault simulation** (`tests/fault_sim.c`, with `-DMLKEM_FAULT_SIM`): 8 one-shot injection points (comparison cleared, re-encryption loop cut, selection mask zeroed, hash check skipped, decoded bit flipped, key-generation output corrupted, ciphertext byte corrupted, re-encryption skipped). Each run is classified as EXPLOITED, DETECTED, NO EFFECT or NOT REACHED.
- **Tests added:** `vectors_secure`, `fault_sim_baseline`, `fault_sim_secure`, `ct_check_secure`, `qemu_secure`, `qemu_secure_uart`. Every countermeasure switch was also run alone against all vectors.
- **Reports:** a "Cost of the secure build" section in `KPI.md`, and fault-simulation and secure-vector sections in `REPORT.md`. CI uploads the fault-simulation tables.

**Results (ML-KEM-768).**
- 10,830/10,830 vectors in the secure build, on the host and on the emulated Cortex-M4.
- Fault simulation: baseline 8/8 EXPLOITED, secure build 8/8 DETECTED with the hook called; no false alarm on fault-free runs.
- Valgrind constant-time check: 0 reports in both builds.
- Cost, baseline → secure, Cortex-M4:

| | keygen | encaps | decaps |
| --- | ---: | ---: | ---: |
| Worst-case stack | 984 → 1,832 B | 1,640 → 1,664 B | 1,736 → 1,720 B |
| Instructions | 6.6× | 2.0× | 1.9× |

- Code: 6.1 → 7.8 KB (clang objects), 4.9 → 5.9 KB linked.
- The baseline kept its worst-case stack exactly (984 / 1,640 / 1,736 B).

**Decisions and why.**
- **Catalog first, code second.** The catalog sets the scope. Implementing what software alone can do, and saying clearly what needs hardware or a laboratory, avoids a false sense of security.
- **Honest status per entry.** "Not implemented" and "Platform" are statuses like any other. Masking, the main defence against DPA, is not implemented, and the catalog says so on the first pages and gives a roadmap.
- **One switch for the product, one per countermeasure for analysis.** `MLKEM_SECURE=1` is what a product sets; the individual switches let you measure the cost of each countermeasure and test them one at a time.
- **The baseline must not pay.** All secure code is behind preprocessor switches; shuffled functions live in a header included only by the secure build; struct fields and inlining choices are conditional. The KPI report is the check.
- **The fault simulation is a negative-control pair.** A fault that does nothing against the baseline proves nothing about the secure build, so `fault_sim_baseline` must show every fault succeeding, and `fault_sim_secure` must show every one detected.
- **Declassify only what is public.** The constant-time check of the secure build needed `MLKEM_DECLASSIFY` on values that are public by definition (the encapsulation key and its hash, used in the pairwise test) and on alarm words, which are constant in fault-free runs.
- **Hooks are the product's job.** The library cannot know the chip's random source or its fault policy; a predictable test generator must never end up in a product, so the library target does not link it.

**Done when.**
- The catalog PDF exists and every entry has a status and references.
- All vectors pass in the secure build on the host and on QEMU, and with each switch alone.
- The baseline fault simulation shows every fault EXPLOITED and the secure one every fault DETECTED.
- The constant-time check passes for both builds.
- The KPI report shows the cost, and the baseline figures have not moved.
- CI is green on all jobs, including MSVC.

**For another algorithm.**
- Keep the catalog's structure, identifiers, threat model and generic entries; rewrite the "attacks on this algorithm" table and the library-specific parts.
- Find the algorithm's sensitive points: for KEMs, the FO re-encryption comparison and decoding; for signatures (ML-DSA), the rejection loop, nonce and `y` generation, and a verify-after-sign check against faults; for hash-based signatures (SLH-DSA), faults on tree computations that produce a reusable one-time signature (protect with redundant computation and verify-after-sign).
- Reuse `secure.h`, the platform hooks, the alarm and control-flow macros, and the fault-simulation runner; change only the injection points.
- The pairwise consistency test becomes sign-then-verify for signature schemes.

---

## 13. Principles and lessons learned

### 13.1 Principles

| Principle | How it was applied |
| --- | --- |
| Design with numbers before code | Stack estimates in the design became budgets checked by a test |
| Pin and hash every input | Vector sources pinned to commits, file SHA-256s recorded, SQLite amalgamation hashed |
| One database, many runners | Host runner, QEMU runner and board runner read the same SQLite file with the same rules |
| Every test has a negative control | `ct_sanity` must leak; a broken hash must make the QEMU run fail |
| Reports are build outputs | `REPORT.md`, `KPI.md` and `kpi.json` are regenerated by targets, never edited by hand |
| Tests never change tracked files | `ctest` writes only into `build/` |
| Measure and bound | Measured stack is checked against the static call-graph bound |
| Test what ships | `-Os` (MinSizeRel) everywhere, constant-time check on the shipped code with two compilers |
| One build, every platform | CMake presets plus Python; same commands on Windows, Linux and CI |
| Small commits per phase | Each phase is reviewable and can be reverted alone |
| Security has a cost the baseline must not pay | Countermeasures behind compile-time switches; the KPI report compares baseline and secure, and the baseline figures must not move |
| Claim only what was shown | Each catalog entry has a status; masking is marked not implemented; the fault simulation is described as a software model |

### 13.2 Pitfalls met

| Pitfall | Symptom | Fix |
| --- | --- | --- |
| Draft and final standard mixed in a vector source | CCTV key-generation intermediates did not match | Check ρ = G(d) vs G(d‖k); load only the steps that did not change |
| Compiler adds a secret-dependent branch | Valgrind check failed under clang only | Value barrier on the secret bit; check both compilers at `-Os` |
| MSVC Debug flags | `/RTC1` vs `/O1` error | Default build type MinSizeRel |
| `long` is 32 bits on Windows | C4244, truncated ids | `long long` and `%lld` |
| Vendored header warnings | `-Werror` failure on clang/Windows | SYSTEM include |
| POSIX-only functions | `open_memstream` missing on Windows and in strict C99 | Own string buffer |
| QEMU UART too slow for 10k vectors | About 17 KB/s whatever the options | Batch preload with `-device loader`, parallel processes |
| QEMU semihosting console deadlock | QEMU 8.2 main loop hung | Abandoned in favour of memory preload |
| Bytecode cache committed | `__pycache__` in git | `.gitignore` |
| Tool paths on Windows CI | Chocolatey does not add QEMU and arm-gcc to PATH | Append to `GITHUB_PATH` explicitly |
| Secure code grew the baseline | Baseline code +600 B, then stack +8 B | Shuffled NTT moved to a header used only by the secure build; extra struct field and `noinline` made conditional |
| Constant-time check flagged the pairwise test | Valgrind reported branches on the encapsulation key, derived from secret seeds | Declassify the encapsulation key and its hash, which are public outputs |
| Test hooks linked into the library | A predictable random source would reach any user of the secure library | Link `tests/hooks.c` only into test programs |
| Fault simulation that proves nothing | A secure result alone does not show the fault mattered | Run every fault against the baseline too; it must be exploited |

---

## 14. Checklist for a new algorithm

Copy this list into an issue and tick it off.

**Understand and research**
- [ ] Operations, parameter sets, object sizes, primitives, variable-length loops listed
- [ ] Standard version and errata pinned; agency and IETF profiles noted
- [ ] Reference, optimised and microcontroller implementations listed (with benchmarks)
- [ ] Known side-channel and implementation attacks listed
- [ ] Test-vector sources listed
- [ ] State-of-play page published

**Design**
- [ ] Naive memory budget per operation
- [ ] Each large object streamed, recomputed or packed, with justification
- [ ] Data flow per operation with RAM at each step
- [ ] API: caller-owned buffers, `_derand` style, no heap, no globals, keys in flash allowed
- [ ] Stack target per operation (becomes the budget)
- [ ] Constant-time requirements and left-out countermeasures
- [ ] Design PDF committed

**Vectors**
- [ ] Fetch script with pinned commits and sparse checkouts
- [ ] Build script: one schema, length checks, file hashes, source reasons kept
- [ ] Provenance check: every source follows the final standard (or is restricted)
- [ ] Compressed database committed; README with counts

**Library and tests**
- [ ] Primitives with known-answer unit tests and exhaustive tests where feasible
- [ ] Library following the design; memory modes behind compile-time switches
- [ ] Runner with explicit rules per operation and expected result; Markdown report; non-zero exit on failure
- [ ] Valgrind constant-time check plus leaky negative control
- [ ] All vectors pass in all modes

**KPIs**
- [ ] Stack measured (paint) and bounded (call graph on the target build)
- [ ] Code size and static RAM on the target build
- [ ] Time (host median; target instructions or cycles)
- [ ] Budgets file and budget test
- [ ] `KPI.md` and `kpi.json`

**Portability and CI**
- [ ] CMake presets for each platform; MinSizeRel; `-Werror`
- [ ] Python-only tools; vendored C dependencies as SYSTEM includes
- [ ] Platform layer for timing and stack on Windows and POSIX
- [ ] Windows setup script; `.gitattributes` with LF
- [ ] CI: Linux gcc and clang (with Valgrind), Windows clang and MSVC, artifacts, `fail-fast: false`

**Embedded**
- [ ] Firmware request loop, kept values, hashed long outputs, stack painting
- [ ] Batch link (memory preload) and UART link
- [ ] Runner shared between QEMU and board; code size from the linker map
- [ ] Broken-implementation negative control
- [ ] QEMU job in CI on Linux and Windows
- [ ] Real-board porting notes (UART, DWT, memory map)

**Security**
- [ ] Attacker model stated (for example CC `AVA_VAN.5`, JIL attack potential)
- [ ] Published attacks on the algorithm and its implementations listed
- [ ] Countermeasure catalog with identifiers, status per entry and references
- [ ] Secure build behind one switch, plus one switch per countermeasure
- [ ] Platform hooks for the random source and the fault response; test versions kept out of the library
- [ ] All vectors pass in the secure build and with each switch alone
- [ ] Fault simulation: every fault exploited against the baseline, detected by the secure build
- [ ] Constant-time check of the secure build
- [ ] Cost of the secure build in the KPI report; baseline figures unchanged
- [ ] What is not covered (masking, hardware, laboratory tests) stated plainly

**Documentation**
- [ ] Installation guide, user manual, CI manual (Markdown sources, generated PDFs)
- [ ] Example code compiled and run
- [ ] This playbook updated with what was different

---

## 15. Prompt sequence

The requests below reproduce this project for another algorithm. Replace `<ALG>` with its name, and `<STANDARD>` with its standard. Run them in order and check each phase's "Done when" before the next.

1. `Explain <ALG>: operations, parameter sets, object sizes, primitives, and any loops whose length is not fixed.`
2. `Search and analyse every source of information about <ALG> (<STANDARD>, errata, NIST/IETF/agency guidance, implementations including microcontroller ones, side-channel results, test-vector sources) and write it up as a page.`
3. `Write a design document explaining how <ALG> must be implemented in C on an embedded device using as little memory as possible: naive memory budget, streaming rules, data flow per operation with RAM at each step, API, stack targets, constant-time requirements, test plan. Generate it as a PDF and commit it.`
4. `Collect all available test vectors for <ALG> and build a SQLite database with them: pinned sources, one schema, length checks, file hashes, and a provenance check against the final standard.`
5. `Implement <ALG> as a library following the design with minimum RAM (compile-time memory modes if the design has them), with unit tests, a test app that runs every vector from the database with explicit pass rules per operation and writes a report, and a Valgrind constant-time check with a negative control.`
6. `When running the test suite, generate a KPI report (stack measured and worst case on Cortex-M4, static RAM, code size, performance), with budgets from the design checked by a test.`
7. `Make everything build and test on Windows 10 and Linux with the same commands (CMake presets, Python scripts, vendored dependencies, platform layer, Windows setup script) and add GitHub Actions CI for Linux gcc/clang and Windows clang/MSVC.`
8. `Build a Cortex-M4 test setup under QEMU: firmware with a request/response protocol, a batch link and a UART link, a runner shared with real boards, measured stack and instruction counts in the reports, and a QEMU job in CI on Linux and Windows.`
9. `Generate an installation guide, a user manual and a CI manual as PDFs, from Markdown sources.`
10. `Collect all recognised security countermeasures for high-security embedded code against a high-potential attacker and generate a catalog in PDF. It shall be possible to compile the code unsecure or secure: implement the software countermeasures behind compile-time switches, add a fault-injection simulation with the baseline as negative control, and report the cost.`
11. `Update the playbook with what was different for <ALG>.`

---

## 16. Appendix: adapting to common algorithms

Starting points to check in phase 2. They are not conclusions.

| Algorithm | Operations to test | Main memory issue | Vector sources to look for |
| --- | --- | --- | --- |
| ML-DSA (FIPS 204) | keygen, sign (deterministic and hedged, with context and pre-hash), verify | Matrix A (k×l), vectors y, w, z, hint; signing restarts on rejection, so recompute y from the seed and counter instead of storing it; the signature is only final after all checks pass | ACVP-Server ML-DSA JSON, Wycheproof, reference KATs |
| SLH-DSA (FIPS 205) | keygen, sign, verify (each parameter set, pure and pre-hash) | Small state but very large signatures (7–50 KB): stream the signature out and verify while reading it; many hash calls, so speed dominates | ACVP-Server SLH-DSA JSON, reference KATs |
| HQC, Classic McEliece | keygen, encaps, decaps | McEliece public keys of 0.26–1.3 MB need streaming from flash; HQC needs large polynomial multiplications in limited RAM | Submission KATs, NIST round packages |
| Falcon (FN-DSA, when standardised) | keygen, sign, verify | Floating-point or emulated FFT; keygen is very heavy for a microcontroller (sign/verify only on device is common) | Submission KATs, draft standard vectors |
| AES-GCM, ChaCha20-Poly1305 | encrypt, decrypt (valid and tag failure) | Streaming AAD and plaintext; constant-time AES without tables | ACVP-Server, Wycheproof, NIST CAVP |
| SHA-3, SHAKE | hash, XOF of every length | One Keccak state; incremental API | ACVP-Server, NIST CAVP, CCTV |

The parts that change per algorithm are:
- the design document;
- the database schema's byte fields and operation names;
- the library;
- the runner's pass rules and the firmware's operation table;
- the catalog's algorithm-specific attacks, the countermeasures in the library, and the fault-injection points.

Everything else is copied as it is:
- build, CI and platform layer;
- KPI method, budgets and reports;
- QEMU setup and board path;
- manual generator;
- the catalog's structure and generic entries, `secure.h`, the platform hooks and the fault-simulation runner.

---

## 17. Second pass: ML-DSA in the same library

The plan for this pass is `PLAN-MLDSA.md`. Its recommendations were all taken: one folder and library (`pqc/`, `libpqc`), one database per algorithm, all three parameter sets with every FIPS 204 interface (pure with context, HashML-DSA, internal, external μ, streamed μ; deterministic and hedged), key generation from ξ, recompute and balanced modes, and the secure build.

### 17.1 What was reused unchanged

- Keccak (with an incremental absorb added for streaming μ), wiping and value barriers, the platform hooks of the secure build.
- CMake presets, the Windows setup script, the Makefile wrapper, the SQLite runner skeleton, the platform layer of the test programs.
- The KPI method (call-graph worst case, measured stack, QEMU instruction counts, budgets), the report generator, the PDF generator.
- The firmware and its protocol: three new operation codes and larger fields; one image now holds both algorithms. The QEMU runner gained `--alg mldsa`.
- The CI workflow: only test names, artifact paths and the long accumulated test changed.

### 17.2 What was different

| Topic | ML-KEM | ML-DSA |
| --- | --- | --- |
| Restructure first | — | `mlkem/` became `pqc/` with `src/common`, `src/mlkem`, `src/mldsa`, in its own commit with no behaviour change, checked by the full test suite before any ML-DSA code |
| Loops | Fixed length | Signing rejection loop: expected 4 to 5 attempts, a cap (`MLDSA_MAX_ATTEMPTS`), timing reported as mean, median, p95 and max |
| Memory trick | Never store Â | Also: regenerate y, hash w1 row by row, write z into the signature buffer, hints as a bitmap, a second pass for r0, c·t0 and hints |
| Interfaces | One | Five message interfaces; the database records the interface of every vector and the runner dispatches on it |
| Vector sources | ACVP, CCTV, Wycheproof, KAT | The same four; CCTV gives accumulated tests (hashes of 100 and 10,000 iterations) instead of vectors, stored in their own table; the field test hashes Decompose and the hint functions over all of ℤq |
| Pre-hash | — | The library takes PH(M) and the OID; it does not include SHA-2. The vectors give the digests |
| Main fault target | FO re-encryption comparison | The signature: verify-after-sign, done without the public key by recomputing t1 from the secret key and comparing H(ρ‖t1) with tr |
| Constant time | Clang made one branch in message encoding | Clang made conditional moves in Decompose and SampleInBall; the masked rejection decisions are declassified only once public |

### 17.3 Lessons

- **Restructure before adding.** Moving files in a separate commit, green on every platform, made the ML-DSA commits pure additions.
- **Accumulated tests catch what vectors miss.** The 10,000-iteration CCTV hash exercises rare rejection and hint paths no vector file covers; it takes 6 minutes, so it runs on one CI job and the local default is 100.
- **A fault that does nothing is still a finding.** Flipping bit 13 of t in key generation produced a key pair that still signs and verifies (the hints absorb it): a sign-and-verify self test would not see it, an exact t1 comparison does. The scenario now flips bit 20, and the catalog documents why.
- **Check the constant-time result on every compiler, every time.** gcc was clean; the clang CI job found conditional moves on secrets in two functions that had passed before the last edit.
- **Write the design document from the plan, then correct it from measurements.** Here, because the whole plan was implemented in one pass, the document was written after the code: every figure in it is measured, but its estimates did not drive the code as they did for ML-KEM. Keep the design-first order when there is time for a review.
- **Stack does not grow with the parameter set in recompute mode.** All three ML-DSA sets sign in 4.2 to 4.3 KB: only the hint bitmap scales with k. Balanced mode grows by k−1 or l KB.

### 17.4 Deviations from the plan

| Plan | Done | Why |
| --- | --- | --- |
| Sparse c·s products in the normal domain | ĉ = NTT(c) kept, products in the NTT domain | Constant time without hiding c's positions, faster; costs 1 KB |
| Signature buffer wiped after each rejected attempt | z is overwritten by the next attempt; the buffer is wiped on any error | Same protection for released data, less code |
| Pairwise consistency test = sign and verify | Key-pair consistency check: recompute t1, compare tr | A sign-and-verify test needs a second signature-sized buffer |
| κ/nonce redundancy countermeasure | Not implemented | Verify-after-sign detects the faulty signature that a κ fault produces |
| KPI on the CCTV benchmark messages | Messages stored in the database; the KPI signs varying generated messages | Same purpose (varying attempt counts), simpler benchmark |
| Design review before code | Skipped | The request was to implement the whole plan in one go |


### 17.5 A second implementation behind a compile-time switch (ML-DSA V2)

After the first release, the RAM of signing was reduced further without touching the default: `MLDSA_VERSION=2` selects a second implementation in the same source file, and V1 stays the default, unchanged.

- **Keep the old version as the reference.** Both versions must give byte-identical outputs, so V1 is the oracle for V2: every vector, the 10,000-iteration accumulated hash and the QEMU run pass on both.
- **Make every version a first-class build.** V2 got its own libraries (`pqc_v2`, `pqc_v2_secure`), vector, fault, constant-time and QEMU tests, KPI modes (`recompute-v2`, `secure-v2`), budgets and a V1-against-V2 table in the KPI report. A version that is not in CI rots.
- **Refuse combinations that make no sense.** V2 with balanced mode (which spends RAM to save time) is an `#error`, not a silent fallback.
- **Re-check every countermeasure the change touches.** Replacing the NTT products with coefficient-wise products silently dropped the shuffling of those products in the secure build; it was found while writing the catalog section and restored. Masked stores replaced a bitmap, so the constant-time check had to cover the new write pattern.
- **Measure the price on the target, not only on the host.** On the host V2 signs 10 to 25% slower; on the Cortex-M4 the median ranges from +6% (ML-DSA-87) to +38% (ML-DSA-44). Report both and let the user choose.
- **Order of work:** code under `#if` → host tests on gcc and clang → CMake targets and tests → firmware and QEMU → KPI and report scripts → budgets → design-document chapter, manuals, catalog, slides → CI.

### 17.6 A quick-check application (TESTAPP)

Besides the full vector runner, add a small application on top of the library that needs no database: a few official vectors per algorithm and interface, embedded in its source, plus negative tests (implicit rejection, invalid keys, modified signatures). Build it once per library variant and run it in CTest.

- Embed only seeds, small inputs and short outputs; store keys, ciphertexts and signatures as SHA3-256 digests.
- Check the digests with the application's own small SHA3, not the library's, so a library bug cannot confirm itself. Self-test that SHA3 first.
- Generate the embedded header from the database with a script, commit the header, and keep the choice of vectors fixed in the script.
- Use only the public header and provide the platform hooks as an application would: TESTAPP doubles as the integration example.
- Prove it can fail: corrupt one expected digest and check that it reports the failure with exit code 1.
