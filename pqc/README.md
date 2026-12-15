# libpqc: low-memory ML-KEM and ML-DSA in C

Two FIPS post-quantum algorithms for small embedded devices, in one C99 library with shared Keccak code:

- **ML-KEM** (FIPS 203), following "Low-memory ML-KEM in C for embedded devices": at most two 512-byte polynomials and one Keccak state on the stack.
- **ML-DSA** (FIPS 204), following "Low-memory ML-DSA in C for embedded devices" ([`docs/mldsa-design.pdf`](docs/mldsa-design.pdf)): signing in 4.3 KB (3.1 KB with V2, `-DMLDSA_VERSION=2`) and verification in 3.0 KB of stack (ML-DSA-65, Cortex-M4 worst case), for all three parameter sets, with pure, HashML-DSA, internal, external-μ and streamed-message interfaces, deterministic or hedged.

All 10,830 ML-KEM vectors and all 4,273 ML-DSA vectors in `../testvectors` pass in the recompute, balanced and secure builds (and, for ML-DSA, the two V2 builds), on the host and on an emulated Cortex-M4; the ML-DSA CCTV accumulated hashes match after 10,000 iterations, and the constant-time check reports nothing. See [`report/REPORT.md`](report/REPORT.md).

## Documentation

| Manual | Contents |
| --- | --- |
| [`docs/install-guide.pdf`](docs/install-guide.pdf) | Installing the tools on Windows 10/11 and Linux, first build and test, troubleshooting |
| [`docs/user-manual.pdf`](docs/user-manual.pdf) | Using the API, compiling for a microcontroller, build options, tests, reports, QEMU, real boards |
| [`docs/ci-manual.pdf`](docs/ci-manual.pdf) | How the GitHub Actions pipeline works, reading its results, reproducing and maintaining it |
| [`docs/mldsa-design.pdf`](docs/mldsa-design.pdf) | How ML-DSA is implemented with the least RAM: data flows, rejection loop, memory budget, measured figures |
| [`docs/slides/pqc-intro-slides.pdf`](docs/slides/pqc-intro-slides.pdf) | Introduction to ML-KEM and ML-DSA: how the algorithms work, keys, operations (source: `pqc-intro-slides.html`; rebuild with `node tools/render_slides.js`) |
| [`docs/slides/pqc-slides.pdf`](docs/slides/pqc-slides.pdf) | Design and KPI slides for both algorithms (source: `pqc-slides.html`) |
| [`docs/survey/mldsa-survey.html`](docs/survey/mldsa-survey.html) | ML-DSA state of play: standard, implementations, low-memory techniques, vectors, attacks, sources |
| [`testapp/README.md`](testapp/README.md) | TESTAPP: a small application that checks both algorithms with a few embedded vectors, without the database |
| [`docs/countermeasures-catalog.pdf`](docs/countermeasures-catalog.pdf) | Recognised countermeasures for high-security embedded code against a high-potential attacker; which ones the secure build implements and how they are verified |

The PDFs are generated from the Markdown files next to them with `python tools/make_docs.py` (needs `pip install reportlab`).

## Memory

**ML-DSA** (Cortex-M4 worst case, recompute mode; balanced mode in brackets; V2 in the last two columns):

| Set | Key generation | Signing | Verification | Flash with Keccak | V2 key generation | V2 signing |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| ML-DSA-44 | 2,864 B (6,968) | 4,192 B (7,264) | 2,936 B (7,032) | 8.7 KB | 2,592 B | 3,112 B |
| ML-DSA-65 | 2,864 B (7,992) | 4,256 B (9,376) | 2,960 B (8,080) | 8.5 KB | 2,592 B | 3,112 B |
| ML-DSA-87 | 2,864 B (10,040) | 4,320 B (11,488) | 2,968 B (10,144) | 8.6 KB | 2,592 B | 3,112 B |

**ML-DSA V1 and V2.** `MLDSA_VERSION` chooses the implementation at compile time. V1 (default) is the design document's chapters 2 to 14. V2 (`-DMLDSA_VERSION=2`, libraries `pqc_v2` and `pqc_v2_secure`) keeps c as 64 bytes of bit masks instead of its 1 KB NTT form, computes c·s2 and c·t0 coefficient by coefficient, and writes the hints straight into the signature: signing needs 1.1 KB less stack (−27%) for more signing time (Cortex-M4 median: +25% for ML-DSA-65, +6% to +38% across the sets). Keys and signatures are byte-identical, verification is the same code, and V2 exists in recompute and secure mode only (design document, chapter 15).

The ML-DSA secure build (`-DMLDSA_SECURE=1`) adds verify-after-sign, hardened verification, a key-pair consistency check, control-flow counters, shuffling and random delays, for 16% more signing instructions; it detects all eight simulated faults.

**ML-KEM:** stack for ML-KEM-768, including every callee. Cortex-M4 figures are worst cases from the call graph of a clang Thumb-2 build; host figures are measured on x86-64 with `-Os`:

| Operation | Recompute (default), Cortex-M4 | Recompute, host | Balanced, Cortex-M4 | Balanced, host |
| --- | ---: | ---: | ---: | ---: |
| Key generation | 984 B | 855 B | 976 B | 919 B |
| Encapsulation | 1,640 B | 1,543 B | 2,272 B | 2,247 B |
| Decapsulation | 1,736 B | 1,639 B | 2,368 B | 2,343 B |

Code size on a Cortex-M4 is about 6.1 KB of flash for one parameter set. Full figures, including RAM totals and timing, are in [`report/KPI.md`](report/KPI.md).

There is no heap, no writable global state and no recursion. Key and ciphertext buffers belong to the caller, and the encapsulation key may sit in flash.

## Baseline and secure builds

The same sources compile two ways:

| Build | How | What you get |
| --- | --- | --- |
| Baseline (default) | nothing to set, or `-DMLKEM_SECURE=0` | Constant-time code; smallest and fastest |
| Secure | `-DMLKEM_SECURE=1` | Adds fault countermeasures (redundant computation, hardened comparisons, control-flow counter, pairwise consistency test in key generation, double-checked alarms) and side-channel hiding (shuffled NTT and loops, random delays) |

Each countermeasure also has its own switch (`MLKEM_CM_REDUNDANT`, `MLKEM_CM_HARDENED`, `MLKEM_CM_CFI`, `MLKEM_CM_PCT`, `MLKEM_CM_SHUFFLE`, `MLKEM_CM_DELAY`). The secure build needs two functions from the product, declared in `include/pqc_platform.h`: `pqc_platform_random32` (a true random source) and `pqc_platform_fault` (the fault response). When a fault is detected, the outputs are wiped and the call returns `MLKEM_ERR_FAULT`.

Masking is not implemented. On its own, the secure build does not resist a high-potential attacker doing side-channel analysis. The catalog explains what is covered and what is not.

## How the memory is kept down

- **The matrix Â is never stored.** Its coefficients are sampled two at a time from SHAKE128 and multiplied straight into an accumulator.
- **Packed vectors stay where they are.** ŝ, t̂ and, in balanced mode, r̂ stay 12-bit packed and are unpacked one coefficient pair at a time.
- **Noise needs no buffer.** Noise added in the normal domain (e1, e2) is sampled straight from the SHAKE256 stream into the accumulator.
- **Output is written immediately.** Each ciphertext polynomial is compressed and written as soon as it is final.
- **Decapsulation stores no second ciphertext.** It compares the re-encrypted ciphertext with the received one in groups of at most 11 bytes.
- **One Keccak state serves every hash.** Bytes are read straight from the state, so there is no squeeze buffer.

## API

```c
#include "mlkem.h"   /* mlkem512_*, mlkem768_*, mlkem1024_* */

int mlkem768_keypair_derand(uint8_t ek[1184], uint8_t dk[2400],
                            const uint8_t d[32], const uint8_t z[32]);
int mlkem768_encaps_derand(uint8_t ct[1088], uint8_t ss[32],
                           const uint8_t *ek, size_t ek_len, const uint8_t m[32]);
int mlkem768_decaps(uint8_t ss[32], const uint8_t *ct, size_t ct_len,
                    const uint8_t *dk, size_t dk_len);
int mlkem768_check_ek(const uint8_t *ek, size_t ek_len);   /* modulus check */
int mlkem768_check_dk(const uint8_t *dk, size_t dk_len);   /* hash check */
```

- Each function returns 0 on success, `MLKEM_ERR_LENGTH` for a wrong input length, and `MLKEM_ERR_INPUT` for a failed FIPS 203 input check.
- Decapsulating a wrong ciphertext returns 0 with the implicit-rejection key, as FIPS 203 requires.
- d, z and m must come from an approved random source; the library has no random-number hook.

```c
#include "mldsa.h"   /* mldsa44_*, mldsa65_*, mldsa87_*, and mldsa_mu_* for streaming */

int mldsa65_keypair_internal(uint8_t pk[1952], uint8_t sk[4032], const uint8_t xi[32]);
int mldsa65_sign(uint8_t sig[3309], const uint8_t *m, size_t m_len, const uint8_t *ctx,
                 size_t ctx_len, const uint8_t *rnd /* NULL = deterministic */,
                 const uint8_t *sk, size_t sk_len);
int mldsa65_verify(const uint8_t *sig, size_t sig_len, const uint8_t *m, size_t m_len,
                   const uint8_t *ctx, size_t ctx_len, const uint8_t *pk, size_t pk_len);
/* also _sign_prehash, _sign_internal, _sign_mu and their _verify_ counterparts */
```

- ML-DSA returns 0 on success, or `MLDSA_ERR_LENGTH`, `MLDSA_ERR_INPUT`, `MLDSA_ERR_VERIFY`, `MLDSA_ERR_ATTEMPTS`, `MLDSA_ERR_FAULT`; the signature buffer is wiped on any error. The user manual, chapter 10, has the details.

## Build

The build is CMake with presets, and every script is Python, so the same commands work on Windows 10/11, on Linux and in the cloud. GitHub Actions runs it on both systems on every push (`.github/workflows/ci.yml`).

### Windows 10/11

1. Install the tools once, from PowerShell in this folder:
   ```powershell
   powershell -ExecutionPolicy Bypass -File tools\setup-windows.ps1
   ```
   This installs Git, the Visual Studio 2022 Build Tools (Windows SDK and linker), LLVM clang, CMake, Ninja and Python with `winget`. Add `-Embedded` to also install the Arm GNU Toolchain and QEMU.
2. Open a new PowerShell window, then:
   ```powershell
   cmake --preset windows-clang
   cmake --build --preset windows-clang
   ctest --preset windows-clang
   cmake --build --preset windows-clang --target report
   ```

The `windows-msvc` preset builds with Microsoft's `cl` instead. Run it from a "Developer PowerShell for VS 2022". It gives the same test results, but no stack-usage files.

### Linux and the cloud

```sh
make                       # configure and build (preset linux-gcc)
make test                  # = ctest: unit tests, all vectors, KPI budgets, constant-time check
make report                # writes report/REPORT.md and report/KPI.md
make qemu                  # Cortex-M4 firmware: every vector under QEMU (preset m4-qemu)
make PRESET=linux-clang test
```

`make` is only a shortcut: `cmake --preset linux-gcc`, `cmake --build --preset linux-gcc` and `ctest --preset linux-gcc` do the same.

### Cortex-M4 under QEMU

```sh
cmake --preset m4-qemu
cmake --build --preset m4-qemu
ctest --preset m4-qemu
```

This builds the test firmware in `target/` (both algorithms in one image) with arm-none-eabi-gcc and runs all 10,830 ML-KEM and 4,273 ML-DSA vectors on QEMU's `mps2-an386` machine (a Cortex-M4), in about 6 minutes for the three modes. Building the `kpi` or `report` target afterwards adds the measured stack, the instruction counts and the linked size to the reports. `target/README.md` explains the protocol and how to run the same tests on a real board over its UART.

### What the tests cover

| Test (`ctest`) | What it does | Windows | Linux |
| --- | --- | :---: | :---: |
| `unit_tests` | Hash known answers, exhaustive compression, NTT | yes | yes |
| `testapp`, `testapp_balanced`, `testapp_secure`, `testapp_v2`, `testapp_v2_secure` | TESTAPP: 6 ML-KEM and 12 ML-DSA embedded vectors with negative tests, one run per library variant, no database (`make testapp`) | yes | yes |
| `vectors_recompute`, `vectors_balanced` | All 10,830 database vectors, in each memory mode | yes | yes |
| `kpi_budgets` | Measures stack and timing, builds for Cortex-M4, checks `kpi_budgets.json` | yes | yes |
| `ct_check`, `ct_sanity` | Valgrind constant-time check and its negative control | — (no Valgrind; runs in CI, or in WSL2) | yes |
| `qemu_recompute`, `qemu_balanced` (preset `m4-qemu`) | All vectors on an emulated Cortex-M4; measured stack, instruction counts, linked size | yes | yes |
| `qemu_*_uart` (preset `m4-qemu`) | The board path: same firmware protocol over the UART, every 100th vector | yes | yes |
| `vectors_secure` | All 10,830 database vectors in the secure build | yes | yes |
| `fault_sim_baseline`, `fault_sim_secure` | Simulated fault injection at 8 points: the baseline must be exploited, the secure build must detect every fault | yes | yes |
| `ct_check_secure` | Valgrind constant-time check of the secure build | — | yes |
| `qemu_secure`, `qemu_secure_uart` (preset `m4-qemu`) | The secure build on the emulated Cortex-M4 | yes | yes |
| `unit_tests_mldsa` | ML-DSA arithmetic, NTT, CCTV field hash over all of ℤq, streamed μ | yes | yes |
| `mldsa_vectors_recompute`, `_balanced`, `_secure`, `_recompute_v2`, `_secure_v2` | All 4,273 ML-DSA vectors and the CCTV accumulated tests (`-DPQC_MLDSA_ACCUMULATED=10000` for the long one) | yes | yes |
| `fault_sim_mldsa_baseline`, `fault_sim_mldsa_secure`, `fault_sim_mldsa_v2_*` | 8 simulated faults on ML-DSA-65, V1 and V2 | yes | yes |
| `ct_check_mldsa`, `ct_sanity_mldsa`, `ct_check_mldsa_secure`, `ct_check_mldsa_v2`, `ct_check_mldsa_v2_secure` | Valgrind constant-time check of ML-DSA, V1 and V2 | — | yes |
| `qemu_mldsa_recompute`, `_balanced`, `_secure`, `_recompute_v2`, `_secure_v2` (preset `m4-qemu`) | All ML-DSA vectors on the emulated Cortex-M4 | yes | yes |

- **Targets.** `kpi` writes `report/KPI.md` and `report/kpi.json`. `report` runs everything and writes `report/REPORT.md`. The `kpi_budgets` test writes its copy into the build folder, so running the tests never changes tracked files.
- **Fewer timed calls.** Configure with `-DPQC_KPI_ITERS=200` to reduce the number of timed calls per operation (default 2000).
- **Nothing extra to install.**
  - The vector database is unpacked with Python's `lzma` module, so no `xz` tool is needed.
  - SQLite is built from `third_party/sqlite`, so no system library is needed.
  - The Cortex-M4 figures need clang and `llvm-objdump`, both included in LLVM. Without clang they are skipped.

For an embedded target, compile `src/common/fips202.c`, `src/mlkem/arith.c` and `src/mlkem/mlkem.c` with these flags:
- `-DMLKEM_K=2|3|4` for ML-KEM-512, -768 or -1024.
- Optionally `-DMLKEM_RECOMPUTE_R=0` for balanced mode, which is faster and uses 384·k bytes more RAM.
- Optionally `-DMLKEM_SECURE=1` for the secure build, and provide the two functions in `include/pqc_platform.h`.

For ML-DSA, compile `src/mldsa/mldsa.c` once per set with `-DMLDSA_PS=44|65|87`, plus `src/mldsa/mldsa_shared.c`, `src/common/fips202.c` and `src/common/pqc_common.c`; optionally `-DMLDSA_RECOMPUTE=0` (balanced), `-DMLDSA_SECURE=1` and `-DMLDSA_VERSION=2` (V2, less signing RAM; not with balanced mode).

| File | Contents |
| --- | --- |
| `include/mlkem.h` | Public API for the three parameter sets |
| `include/mldsa.h`, `include/pqc.h` | ML-DSA API; `pqc.h` includes both algorithms |
| `src/mldsa/mldsa.c`, `mldsa_arith.h`, `mldsa_shared.c`, `mldsa_secure.h` | Streamed ML-DSA (per parameter set), its arithmetic, the shared NTT and μ code, the secure-build switches |
| `tests/*_mldsa.c`, `tests/mldsa_common.h`, `tests/mldsa_field.c` | ML-DSA unit tests, vector runner, KPI benchmark, fault simulation, constant-time check |
| `src/mlkem/mlkem.c` | Streamed key generation, encapsulation, decapsulation, input checks |
| `src/mlkem/arith.c`, `src/mlkem/arith.h` | Montgomery/Barrett arithmetic, NTT, compression, packing |
| `src/common/fips202.c`, `src/common/fips202.h` | Compact Keccak-f[1600], SHA3-256/512, SHAKE128/256 |
| `src/mlkem/secure.h`, `src/mlkem/ntt_shuffled.h` | Countermeasure switches and macros; shuffled NTT (secure build only) |
| `include/pqc_platform.h` | Random-source and fault-response functions the product provides for the secure build |
| `tests/unit_tests.c` | Hash known answers, exhaustive compression tests, NTT checks |
| `tests/run_vectors.c` | Runs every database vector and writes the report section |
| `tests/kpi_bench.c`, `tests/bench_common.h` | Measures peak stack and timing of every operation |
| `tools/kpi_report.py` | Cortex-M4 call-graph stack and code size; writes `report/KPI.md` and `report/kpi.json` |
| `kpi_budgets.json` | Stack (and optional flash) budgets checked by the `kpi_budgets` test |
| `tests/ct_check.c` | Valgrind constant-time check |
| `tests/fault_sim.c` | Fault-injection simulation, baseline against secure |
| `tests/hooks.c` | Test versions of the platform functions (predictable random source: never use in a product) |
| `tests/platform.c`, `tests/platform.h` | Clock, tick counter and stack meter for Windows and POSIX (test programs only) |
| `tools/make_report.py` | Assembles `report/REPORT.md` |
| `testapp/testapp.c`, `testapp_vectors.h`, `sha3_ref.c`, `testapp_platform.c` | TESTAPP, its embedded vectors, its own SHA3 and its platform hooks |
| `tools/make_testapp_vectors.py` | Extracts the TESTAPP vectors from the databases into `testapp/testapp_vectors.h` |
| `tools/unpack_db.py` | Unpacks the `.xz` database |
| `tools/setup-windows.ps1` | Installs the Windows tools with winget |
| `CMakeLists.txt`, `CMakePresets.json` | The build, for every platform |
| `third_party/sqlite` | SQLite 3.52.0 amalgamation, used by the vector runner only |
| `target/` | Cortex-M4 test firmware: startup, linker script, board support, request loop |
| `tools/qemu_runner.py` | Runs the database on the firmware under QEMU or on a board; on-target KPIs |
| `cmake/arm-none-eabi.cmake` | Toolchain file for the `m4-qemu` preset |
| `docs/` | Installation guide, user manual, CI manual and countermeasures catalog (Markdown sources and PDFs) |
| `tools/make_docs.py` | Renders `docs/*.md` to PDF |

## Limits

- **Cortex-M4 timing is in instructions, not cycles.** The Cortex-M4 figures are measured under QEMU, which counts instructions; cycle counts need a real board. The firmware and runner are ready for one: see `target/README.md`.
- The constant-time check runs on the shipped `-Os` code with both gcc and clang. Clang showed why both are needed: without a value barrier it compiled the message encoding into a branch on secret bits (the "Clangover" pattern), which gcc did not. Check the disassembly for your own compiler and target.
- `Compress` uses 64-bit multiplications, which are variable-time on some cores (for example Cortex-M3). Check the target's disassembly before deploying.
- The same happened in ML-DSA: clang turned Decompose and SampleInBall's masked selections into conditional moves on secret data until value barriers were added.
- Seed-only key storage and masking are not implemented. Fault countermeasures are in the secure builds.
- ML-DSA timing depends on the number of rejected signing attempts (4 to 5 on average, many more occasionally): budget for the worst case, not the median.
