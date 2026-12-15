---
title: User Manual
subtitle: Low-memory ML-KEM and ML-DSA in C: using the library, running the tests, reading the reports
---

# 1. Introduction

This library (`libpqc`) implements two NIST post-quantum algorithms in portable C99: ML-KEM, the key-encapsulation mechanism of FIPS 203, and ML-DSA, the signature scheme of FIPS 204 (chapter 10). They share the Keccak code, the build modes and the test tools. Chapters 2 to 9 describe ML-KEM and everything common; chapter 10 adds what is specific to ML-DSA.

The ML-KEM part It is written for small microcontrollers: it never stores the public matrix, keeps at most two 512-byte polynomials and one Keccak state on the stack, and streams everything else.

| Property | Value |
| --- | --- |
| Standard | FIPS 203 (ML-KEM-512, ML-KEM-768, ML-KEM-1024) |
| Language | C99, no compiler extensions required |
| Heap | None |
| Writable global data | None (0 B of `.data` and `.bss`) |
| Peak stack, ML-KEM-768, Cortex-M4 | 984 B keygen, 1,640 B encaps, 1,736 B decaps (worst case) |
| Flash, ML-KEM-768, Cortex-M4 | about 4.9 KB (gcc, linked) to 6.1 KB (clang objects) |
| Instructions, ML-KEM-768, Cortex-M4 | 2.8 M keygen, 3.7 M encaps, 4.4 M decaps |
| Validation | All 10,830 vectors of the bundled database (NIST ACVP, C2SP CCTV, Wycheproof, KAT), on the host and on an emulated Cortex-M4 |
| ML-DSA (chapter 10) | FIPS 204, all three sets; 4.3 KB stack to sign, 3.0 KB to verify (ML-DSA-65, Cortex-M4 worst case); all 4,273 vectors pass |

The installation of the tools is covered by the separate Installation Guide. The continuous-integration pipeline is covered by the CI Manual.

## 1.1 Folder layout

| Path | Contents |
| --- | --- |
| `include/mlkem.h`, `include/mldsa.h`, `include/pqc.h` | The public APIs; `pqc.h` includes both |
| `src/` | The library: `src/mlkem/` (`mlkem.c`, `arith.c`), `src/mldsa/` (`mldsa.c` per parameter set, `mldsa_shared.c` for the NTT and μ, `mldsa_secure.h`), `src/common/` (`fips202.c` Keccak, SHA3, SHAKE; `pqc_common.c`) |
| `tests/` | Host test programs: unit tests, vector runner, KPI benchmark, constant-time check |
| `target/` | Cortex-M4 test firmware: startup code, linker script, board support, request loop |
| `tools/` | Python scripts: reports, QEMU runner, database unpacker, Windows setup |
| `report/` | The latest generated reports: `REPORT.md`, `KPI.md`, `kpi.json` |
| `kpi_budgets.json` | Memory budgets checked by the tests |
| `docs/` | This manual, the Installation Guide, the CI Manual, the ML-DSA design document and the countermeasures catalog, with their sources; `docs/survey/` the ML-DSA survey page |
| `../testvectors/` | The test-vector database and the scripts that rebuild it |

# 2. Using the library

## 2.1 The API

Each function exists three times, with the prefix `mlkem512_`, `mlkem768_` or `mlkem1024_`. The ML-KEM-768 versions are:

```c
#include "mlkem.h"

int mlkem768_keypair_derand(uint8_t ek[1184], uint8_t dk[2400],
                            const uint8_t d[32], const uint8_t z[32]);
int mlkem768_encaps_derand(uint8_t ct[1088], uint8_t ss[32],
                           const uint8_t *ek, size_t ek_len, const uint8_t m[32]);
int mlkem768_decaps(uint8_t ss[32], const uint8_t *ct, size_t ct_len,
                    const uint8_t *dk, size_t dk_len);
int mlkem768_check_ek(const uint8_t *ek, size_t ek_len);
int mlkem768_check_dk(const uint8_t *dk, size_t dk_len);
```

| Function | FIPS 203 name | What it does |
| --- | --- | --- |
| `keypair_derand` | ML-KEM.KeyGen_internal(d, z) | Makes an encapsulation key `ek` (public) and a decapsulation key `dk` (secret) from two 32-byte random seeds |
| `encaps_derand` | ML-KEM.Encaps_internal(ek, m) | Checks `ek`, then writes a ciphertext `ct` and a 32-byte shared secret `ss` from a 32-byte random `m` |
| `decaps` | ML-KEM.Decaps_internal(dk, c) | Checks the lengths and the hash inside `dk`, then recovers the shared secret from `ct` |
| `check_ek` | Encapsulation key check | Length and modulus check (every coefficient below q = 3329) |
| `check_dk` | Decapsulation key check | Length and hash check (H(ek) stored in dk matches) |

## 2.2 Sizes

| Constant | ML-KEM-512 | ML-KEM-768 | ML-KEM-1024 |
| --- | ---: | ---: | ---: |
| `MLKEM<n>_EK_BYTES` (encapsulation key) | 800 | 1,184 | 1,568 |
| `MLKEM<n>_DK_BYTES` (decapsulation key) | 1,632 | 2,400 | 3,168 |
| `MLKEM<n>_CT_BYTES` (ciphertext) | 768 | 1,088 | 1,568 |
| `MLKEM_SS_BYTES` (shared secret) | 32 | 32 | 32 |
| `MLKEM_SEED_BYTES` (d, z and m) | 32 | 32 | 32 |

## 2.3 Return codes

| Value | Name | Meaning |
| --- | --- | --- |
| 0 | — | Success |
| -1 | `MLKEM_ERR_LENGTH` | An input buffer has the wrong length |
| -2 | `MLKEM_ERR_INPUT` | An input fails a FIPS 203 check: a coefficient of `ek` is not below q, or the hash in `dk` is wrong |

**Wrong ciphertexts are not errors.** Decapsulating a well-formed but wrong or tampered ciphertext returns 0 and a pseudo-random key derived from the secret value z, as FIPS 203 requires ("implicit rejection"). The two sides then hold different keys, and the protocol layer above detects it, for example when a MAC fails. Never add a separate "decapsulation failed" signal.

## 2.4 Example

```c
#include <string.h>
#include "mlkem.h"

/* Replace with your platform's approved random source (TRNG, DRBG). */
extern int get_random(uint8_t *buf, size_t len);

int key_exchange_demo(void)
{
  static uint8_t ek[MLKEM768_EK_BYTES];   /* may live in flash once made */
  static uint8_t dk[MLKEM768_DK_BYTES];   /* decapsulation key: keep in protected RAM */
  uint8_t ct[MLKEM768_CT_BYTES];
  uint8_t d[32], z[32], m[32];
  uint8_t ss_sender[MLKEM_SS_BYTES], ss_receiver[MLKEM_SS_BYTES];
  int rc;

  /* Receiver: make a key pair, publish ek. */
  if (get_random(d, 32) || get_random(z, 32)) return -1;
  rc = mlkem768_keypair_derand(ek, dk, d, z);
  if (rc != 0) return rc;

  /* Sender: encapsulate to ek, send ct. */
  if (get_random(m, 32)) return -1;
  rc = mlkem768_encaps_derand(ct, ss_sender, ek, sizeof ek, m);
  if (rc != 0) return rc;          /* MLKEM_ERR_INPUT: ek is not valid */

  /* Receiver: decapsulate ct. */
  rc = mlkem768_decaps(ss_receiver, ct, sizeof ct, dk, sizeof dk);
  if (rc != 0) return rc;

  /* Both sides now hold the same 32-byte shared secret. */
  return memcmp(ss_sender, ss_receiver, 32) == 0 ? 0 : -1;
}
```

## 2.5 Rules for callers

- **Randomness.** d, z and m must each be 32 fresh bytes from an approved random source. The library has no random-number hook: the `_derand` functions take the random bytes as arguments, so the same code runs the test vectors and the real thing.
- **Buffers.** The caller owns every buffer. `ek` and `dk` must not overlap `d` or `z`, because `dk` is used as scratch space during key generation.
- **Keys in flash.** `ek` and `dk` are only read after they are made, so they may sit in flash or other read-only memory.
- **Wipe secrets.** Clear `d`, `z`, `m`, the shared secret and, when no longer needed, `dk` with a wipe that the compiler cannot remove (for example `memset_s` or a volatile loop).
- **Thread safety.** The functions keep no state between calls, so they are reentrant and can run in several tasks at once, each with its own stack.
- **Stack.** Give the calling task at least the worst-case stack in section 2.8 plus your own frames.

## 2.6 Linking on a PC

The build makes five static libraries in the build folder, each containing all parameter sets:

| Library | Mode |
| --- | --- |
| `pqc` (`libpqc.a` or `pqc.lib`) | Recompute (default, least RAM) |
| `pqc_balanced` | Balanced (faster, more RAM) |
| `pqc_secure` | Secure build (recompute mode with the countermeasures) |
| `pqc_v2` | Recompute mode with ML-DSA V2 (`MLDSA_VERSION=2`, less signing RAM, section 10.5); ML-KEM as in `pqc` |
| `pqc_v2_secure` | Secure build with ML-DSA V2; ML-KEM as in `pqc_secure` |

To use the library in another project, either link one of these libraries and add `include/` to the include path, or add the three source files to your own build as described in section 2.7. By hand:

```sh
gcc -std=c99 -Ipqc/include app.c pqc/build/linux-gcc/libpqc.a -o app
```

## 2.7 Compiling for a microcontroller

Add three files to your firmware project and compile them with your usual flags:

```sh
arm-none-eabi-gcc -mcpu=cortex-m4 -mthumb -Os -std=c99 -Iinclude -DMLKEM_K=3 \
    -c src/mlkem/mlkem.c src/mlkem/arith.c src/common/fips202.c
```

| Define | Values | Effect |
| --- | --- | --- |
| `MLKEM_K` | 2, 3 or 4 (required) | ML-KEM-512, -768 or -1024. Compile `src/mlkem/mlkem.c` once per parameter set you need; `arith.c` and `fips202.c` are shared |
| `MLKEM_RECOMPUTE_R` | 1 (default) or 0 | 1 = recompute mode, 0 = balanced mode (see section 2.8) |
| `MLKEM_SECURE` | 0 (default) or 1 | 1 = secure build: fault and side-channel countermeasures. The product must provide `pqc_platform_random32` and `pqc_platform_fault` (`include/pqc_platform.h`); a detected fault wipes the outputs and returns `MLKEM_ERR_FAULT`. Each countermeasure can also be switched alone with `MLKEM_CM_*`; see `docs/countermeasures-catalog.pdf` |

For several parameter sets in one image, compile `src/mlkem/mlkem.c` once for each `MLKEM_K` value into separate object files. The function prefixes keep them apart.

## 2.8 Choosing a memory mode

Encapsulation and decapsulation need the noise vector r in two places. *Recompute* mode samples it twice from the hash; *balanced* mode keeps it packed on the stack (384 bytes per k).

| ML-KEM-768 on a Cortex-M4 | Recompute | Balanced |
| --- | ---: | ---: |
| Worst-case stack, keygen / encaps / decaps | 984 / 1,640 / 1,736 B | 976 / 2,272 / 2,368 B |
| Instructions, keygen / encaps / decaps | 2.82 M / 3.72 M / 4.38 M | 2.80 M / 3.01 M / 3.68 M |

Choose recompute when RAM is the tightest resource; choose balanced when 0.6 KB more stack is affordable and encapsulation and decapsulation should be about 16-19% faster.

# 3. Building

## 3.1 Presets

Every build uses a preset from `CMakePresets.json`. The three commands are always the same:

```sh
cmake --preset <preset>           # configure: creates build/<preset>
cmake --build --preset <preset>   # build
ctest --preset <preset>           # test
```

| Preset | System | Compiler | Notes |
| --- | --- | --- | --- |
| `linux-gcc` | Linux | gcc | Default of the Makefile wrapper |
| `linux-clang` | Linux | clang | |
| `windows-clang` | Windows | clang | Recommended on Windows |
| `windows-msvc` | Windows | Microsoft `cl` | Run from "Developer PowerShell for VS 2022" |
| `m4-qemu` | Any | arm-none-eabi-gcc | Cortex-M4 firmware, tested under QEMU |

All presets build `MinSizeRel` (`-Os`, or `/O1` with MSVC), the configuration a microcontroller would use, with warnings treated as errors.

## 3.2 Build options

Pass these at configure time, for example `cmake --preset linux-gcc -DPQC_KPI_ITERS=200`.

| Option | Default | Effect |
| --- | --- | --- |
| `PQC_WERROR` | `ON` | Treat compiler warnings as errors |
| `PQC_SYSTEM_SQLITE` | `OFF` | Link the system SQLite instead of the bundled copy |
| `PQC_KPI_ITERS` | `2000` | Timed calls per operation in the KPI benchmark. Lower it for quicker runs |
| `PQC_MLKEM_DB_XZ` | `../testvectors/mlkem/mlkem_vectors.sqlite.xz` | The compressed vector database to unpack |
| `PQC_MLDSA_DB_XZ` | `../testvectors/mldsa/mldsa_vectors.sqlite.xz` | The ML-DSA vector database |
| `PQC_MLDSA_ACCUMULATED` | `100` | CCTV accumulated iterations checked by the ML-DSA recompute vector test: 100 or 10,000 (10,000 takes about 6 minutes; CI uses it on linux-gcc) |
| `PQC_QEMU_SAMPLE` | `0` | `m4-qemu` only: run every Nth vector in the batch tests (0 = all) |
| `PQC_QEMU_MACHINE` | `mps2-an386` | `m4-qemu` only: the QEMU machine |

## 3.3 Build targets

| Target | Command | Result |
| --- | --- | --- |
| (default) | `cmake --build --preset <p>` | Libraries, test programs, unpacked database |
| `kpi` | `cmake --build --preset <p> --target kpi` | Rewrites `report/KPI.md` and `report/kpi.json` |
| `report` | `cmake --build --preset <p> --target report` | Runs every check and rewrites `report/REPORT.md` and `report/KPI.md` |

On Linux, the Makefile offers the same as short commands: `make`, `make test`, `make ctcheck`, `make kpi`, `make report`, `make qemu` and `make clean`. Add `PRESET=linux-clang` to change the preset. `make kpi` and `make report` run `make qemu` first when the Arm tools are installed, so the reports include the Cortex-M4 figures.

# 4. Running the tests

## 4.1 The test list

| Test | Label | What it checks | Time |
| --- | --- | --- | ---: |
| `unit_tests` | — | SHA3/SHAKE known answers, exhaustive compression tests, NTT round trip | < 1 s |
| `vectors_recompute` | `vectors` | All 10,830 database vectors, recompute mode | 4 s |
| `vectors_balanced` | `vectors` | All 10,830 database vectors, balanced mode | 3 s |
| `kpi_budgets` | `kpi` | Measures stack and time, builds for Cortex-M4, checks `kpi_budgets.json` | 6 s |
| `ct_check` | `ct` | Valgrind constant-time check of all operations (Linux) | < 1 s |
| `ct_sanity` | `ct` | Negative control: a deliberately leaky program that must be caught (Linux) | < 1 s |
| `qemu_recompute`, `qemu_balanced` | `qemu` | All vectors on the emulated Cortex-M4 (`m4-qemu` preset) | 20-35 s |
| `qemu_recompute_uart`, `qemu_balanced_uart` | `qemu` | Every 100th vector over the emulated UART, as on a board (`m4-qemu` preset) | 3 s |
| `vectors_secure` | `vectors` | All 10,830 database vectors, secure build | 6 s |
| `fault_sim_baseline`, `fault_sim_secure` | `fault` | Simulated fault injection at 8 points: every fault must succeed in the baseline and be detected in the secure build | < 1 s |
| `ct_check_secure` | `ct` | Valgrind constant-time check of the secure build (Linux) | 1 s |
| `qemu_secure`, `qemu_secure_uart` | `qemu` | The secure build on the emulated Cortex-M4 (`m4-qemu` preset) | 3-45 s |
| ML-DSA tests | `mldsa` | See section 10.6 | |
| `testapp`, `testapp_balanced`, `testapp_secure`, `testapp_v2`, `testapp_v2_secure` | `testapp` | TESTAPP (section 4.5): a few embedded vectors per algorithm, one run per library variant, no database | < 1 s |

## 4.2 Choosing tests

```sh
ctest --preset linux-gcc -R vectors       # tests whose name matches a pattern
ctest --preset linux-gcc -L ct            # tests with a label
ctest --preset linux-gcc -E kpi           # all but these
ctest --preset linux-gcc -V -R unit       # show the program output
```

## 4.3 Running the vector runner directly

```sh
build/linux-gcc/run_vectors --db build/linux-gcc/mlkem_vectors.sqlite \
    --out vectors.md --max-failures 20
```

| Argument | Meaning |
| --- | --- |
| `--db FILE` | The unpacked database (required). The build unpacks it into the build folder |
| `--out FILE` | Write the Markdown result table to this file |
| `--max-failures N` | List at most N failing vectors in the report (default 100) |

The program exits with 0 when every vector passes and 1 otherwise. `run_vectors_balanced` is the same program linked with the balanced library.

## 4.4 What "pass" means

Each vector is checked according to its operation:

| Operation | Pass when |
| --- | --- |
| `keygen` | `ek` and `dk` match the expected bytes |
| `encaps` (valid) | `ct` and `ss` match |
| `encaps` (invalid) | The function returns an error |
| `decaps` | `ss` matches, including implicit rejection for wrong ciphertexts; malformed lengths or bad `dk` hashes return an error |
| `ek_check`, `dk_check` | The check accepts valid keys and rejects invalid ones |
| `full` | The chain keygen, encaps, decaps (and an implicit-rejection decaps) matches at every step |

## 4.5 TESTAPP: a quick check without the database

`testapp/` is a small application on top of the library. It runs 6 ML-KEM and 12 ML-DSA official vectors embedded in its source (two KAT chains per ML-KEM set; four per ML-DSA set, one per interface: pure deterministic, pure hedged, HashML-DSA, internal), plus negative tests: implicit rejection of a modified ciphertext, an ek with a coefficient ≥ q, a modified signature, a modified context, a context over 255 bytes. That is 185 checks in under a second, with no database, SQLite or Python.

```sh
ctest --preset linux-gcc -L testapp       # every library variant (or: make testapp)
build/linux-gcc/testapp_secure --verbose  # one variant, one line per check
```

| Executable | Library | ML-KEM | ML-DSA |
| --- | --- | --- | --- |
| `testapp` | `pqc` | recompute | V1 recompute |
| `testapp_balanced` | `pqc_balanced` | balanced | V1 balanced |
| `testapp_secure` | `pqc_secure` | secure | V1 secure |
| `testapp_v2` | `pqc_v2` | recompute | V2 recompute |
| `testapp_v2_secure` | `pqc_v2_secure` | secure | V2 secure |

TESTAPP uses only `include/pqc.h` and provides its own platform hooks, as an application does, and checks large outputs against SHA3-256 digests with its own SHA3, not the library's. Use it as a smoke test after a build or a port, and as a template for your own application; the full vector runs remain the reference. `testapp/README.md` describes the vectors and how to pick others (`tools/make_testapp_vectors.py`).

# 5. Reports

## 5.1 The files

| File | Written by | Contents |
| --- | --- | --- |
| `report/REPORT.md` | `report` target | Overall PASS/FAIL, unit tests, vector results by source, parameter set and operation, both memory modes, Cortex-M4 results, constant-time check, KPI summary |
| `report/KPI.md` | `kpi` and `report` targets | Scorecard, budgets, stack, RAM, code size and performance tables, Cortex-M4 measurements, method |
| `report/kpi.json` | `kpi` and `report` targets | The same figures in machine-readable form, for tracking over time |
| `build/<preset>/KPI.md`, `kpi.json` | `kpi_budgets` test | A copy made by the test run, so `ctest` never changes tracked files |
| `build/<preset>/vectors_*.md` | vector tests | Vector results of each mode |
| `build/m4-qemu/qemu_<mode>.md`, `.json` | QEMU tests | Cortex-M4 results: vectors, measured stack, instruction counts, linked size |

## 5.2 Reading the KPI report

- **Worst-case stack** is computed from the Cortex-M4 object code: each function's frame from `-fstack-usage`, summed along the deepest path of the call graph. It is an upper bound.
- **Measured stack** paints the stack with a known pattern, makes the call and finds the deepest byte overwritten. It is measured on the host and on the emulated Cortex-M4, and is always at or below the worst case.
- **Static RAM** is `.data` plus `.bss` of the library: 0 bytes.
- **Code size** is the Thumb-2 `.text` of one parameter set (Keccak, arithmetic and that set's ML-KEM code).
- **Time** on the host is the median of `PQC_KPI_ITERS` calls. On the Cortex-M4 it is an instruction count under QEMU, not a cycle count.

## 5.3 Setting budgets

`kpi_budgets.json` holds the limits that the `kpi_budgets` test enforces. The defaults are the design document's estimates plus 25%. Edit them to match your product:

```json
{
  "stack_bytes": {
    "ML-KEM-768": {
      "recompute": {"keygen": 1024, "encaps": 1664, "decaps": 1920},
      "balanced":  {"keygen": 1024, "encaps": 2560, "decaps": 2688}
    }
  },
  "code_flash_bytes": 7000
}
```

- Parameter sets or modes you leave out are not checked.
- `code_flash_bytes`, when not `null`, is checked against the Cortex-M4 code size of one parameter set.
- A budget that is exceeded makes the test, and therefore the CI, fail.

# 6. Cortex-M4 under QEMU

## 6.1 What it does

The `m4-qemu` preset builds a test firmware for a Cortex-M4 and runs it on QEMU's `mps2-an386` machine. No test data is stored in the firmware: the host sends requests (keygen, encaps, decaps, key checks) and the firmware answers with the result, the stack used and the elapsed ticks. The runner `tools/qemu_runner.py` turns every database vector into requests and checks the answers with the same rules as the host runner.

| Firmware | Link | Used by |
| --- | --- | --- |
| `fw_recompute.elf`, `fw_balanced.elf` | Batch: requests are loaded into the board's memory, answers come back through the UART into a file. Several QEMU processes run in parallel | `qemu_recompute`, `qemu_balanced` (all vectors) |
| `fw_recompute_uart.elf`, `fw_balanced_uart.elf` | Interactive: request by request over the emulated UART | `qemu_*_uart` (every 100th vector) |

**Timing.** QEMU runs with `-icount shift=0`, so every instruction takes the same virtual time. The runner calibrates the board timer with a loop of known length and reports instruction counts.

## 6.2 Running the runner by hand

```sh
python tools/qemu_runner.py --elf build/m4-qemu/fw_recompute.elf --map build/m4-qemu/fw.map \
    --db build/m4-qemu/mlkem_vectors.sqlite --out-json r.json --out-md r.md
```

| Option | Meaning |
| --- | --- |
| `--elf` | The firmware to run |
| `--map` | The linker map, for the linked code size |
| `--db` | The unpacked vector database |
| `--link batch` or `uart` | Batch (default) or interactive link |
| `--sample N` | Run every Nth vector (0 or 1 = all) |
| `--jobs N` | Parallel QEMU processes (default: number of CPUs) |
| `--batch-vectors N` | Vectors per QEMU process (default 400) |
| `--timeout S` | Seconds allowed per request (default 60) |
| `--no-icount` | Faster, but ticks are then not instructions |
| `--serial PORT`, `--baud N` | A real board on a serial port (chapter 7) |
| `--out-json`, `--out-md` | Result files |

# 7. Testing on a real board

The firmware in `target/` runs unchanged on hardware once the board support is adapted. `target/README.md` has the details.

1. **Board support.** Copy `target/board_mps2.c` to `board_<yourboard>.c` and change three things:
   - the UART driver in `fw_getc` and `fw_putc`;
   - the tick counter: use the DWT cycle counter (`CoreDebug->DEMCR |= TRCENA; DWT->CTRL |= 1;` then read `DWT->CYCCNT`), and set `fw_ticks_bits = 32` and `fw_ticks_name = "DWT cycles"`;
   - `fw_exit`: stop in a loop, because semihosting faults without a debugger.
2. **Memory map.** Set the `MEMORY` block of `target/mps2_an386.ld` to your part's flash and RAM. The firmware needs about 13 KB of flash, 64 KB of stack and about 21 KB of buffers. Lower `STACK_SIZE` in the linker script and `FIELD_CAP` in `fw_main.c` for a smaller part; the library itself needs less than 3 KB of stack.
3. **Build and flash** the `_uart` firmware with your programmer.
4. **Run** from the host:

```sh
pip install pyserial
python tools/qemu_runner.py --serial COM5 --baud 921600 --elf fw.elf \
    --db build/m4-qemu/mlkem_vectors.sqlite --out-json board.json --out-md board.md
```

On Linux the port is a name such as `/dev/ttyACM0`. The report then contains real cycle counts. For figures comparable with published benchmarks, run the core at a clock where flash has no wait states (24 MHz on most STM32 parts).

# 8. The test-vector database

`../testvectors/mlkem/mlkem_vectors.sqlite.xz` holds 10,830 public vectors in one SQLite schema. The build unpacks it into the build folder automatically.

| Source | Vectors | What it covers |
| --- | ---: | --- |
| NIST ACVP-Server | 501 | Key generation, encapsulation, decapsulation, key checks |
| C2SP CCTV | 2,604 | Every invalid encapsulation-key value and position, rare sampling paths, decapsulation traps |
| C2SP Wycheproof | 1,725 | Seed keys, modulus overflow, malformed lengths, corrupted dk hashes |
| post-quantum-cryptography KAT | 6,000 | 1,000 keygen-encaps-decaps chains per parameter set |

The main table is `vectors`; the view `vectors_hex` shows the byte fields in hex and `summary` gives counts. To query it with Python:

```python
import sqlite3
db = sqlite3.connect("build/linux-gcc/mlkem_vectors.sqlite")
for row in db.execute("SELECT * FROM summary"):
    print(row)
```

To rebuild the database from the pinned upstream sources, run `testvectors/fetch_sources.sh` and then `python3 -I testvectors/build_db.py` as described in `testvectors/README.md`.

# 9. Limits and security notes

- **Timing on the Cortex-M4 is in instructions, not cycles.** Real silicon adds cycles for loads, multiplies, branches and flash wait states. Use a real board for cycle counts.
- **Constant time.** The Valgrind check runs on the shipped `-Os` code with gcc and clang on x86-64. Compilers can still turn constant-time C into branches (clang did, before a value barrier was added in the message encoding). Check the disassembly for your own compiler and target.
- **Variable-time multipliers.** Compression uses 64-bit multiplications, which are variable-time on some cores, for example the Cortex-M3. Check before deploying on those cores.
- **Not implemented.** Seed-only key storage and masking against power analysis. Fault countermeasures are in the secure build (`MLKEM_SECURE`, `MLDSA_SECURE`).
- **Randomness is your responsibility.** The library takes d, z and m from the caller.
- **ML-DSA randomness.** Key generation takes ξ and hedged signing takes rnd from the caller; pass NULL as rnd only when deterministic signatures are required, since deterministic signing is the target of differential fault attacks.

# 10. ML-DSA

The design and the memory budget are explained in `docs/mldsa-design.pdf` ("Low-memory ML-DSA in C for embedded devices").

## 10.1 The API

```c
#include "mldsa.h"

int mldsa65_keypair_internal(uint8_t pk[1952], uint8_t sk[4032], const uint8_t xi[32]);
int mldsa65_sign(uint8_t sig[3309], const uint8_t *m, size_t m_len,
                 const uint8_t *ctx, size_t ctx_len, const uint8_t *rnd,
                 const uint8_t *sk, size_t sk_len);
int mldsa65_verify(const uint8_t *sig, size_t sig_len, const uint8_t *m, size_t m_len,
                   const uint8_t *ctx, size_t ctx_len, const uint8_t *pk, size_t pk_len);
```

The same functions exist with the prefixes `mldsa44_` and `mldsa87_`.

| Function | FIPS 204 | Use |
| --- | --- | --- |
| `_keypair_internal` | KeyGen_internal | Key pair from a 32-byte seed ξ from your random source |
| `_sign`, `_verify` | ML-DSA.Sign / Verify | Pure ML-DSA with a context string (0 to 255 bytes, may be empty) |
| `_sign_prehash`, `_verify_prehash` | HashML-DSA | You hash the message (PH) and pass the digest and the DER OID of the hash |
| `_sign_internal`, `_verify_internal` | Sign_internal / Verify_internal | M′ given as it is (for test vectors and protocols that build M′) |
| `_sign_mu`, `_verify_mu` | external μ | Sign or verify a 64-byte μ computed elsewhere |
| `mldsa_mu_init_pure`, `mldsa_mu_init_prehash`, `mldsa_mu_update`, `mldsa_mu_final` | — | Compute μ from a message in pieces (streaming) |
| `mldsa_tr_from_pk` | — | tr = H(pk) for the streaming API on the verifier side |
| `_check_sk` | — | Checks the secret-key length and that s1 and s2 are in range |

`rnd` is 32 bytes of fresh randomness for hedged signing, or NULL for deterministic signing.

## 10.2 Sizes and return codes

| Set | Public key | Secret key | Signature | NIST category |
| --- | ---: | ---: | ---: | ---: |
| ML-DSA-44 | 1,312 B | 2,560 B | 2,420 B | 2 |
| ML-DSA-65 | 1,952 B | 4,032 B | 3,309 B | 3 |
| ML-DSA-87 | 2,592 B | 4,896 B | 4,627 B | 5 |

| Code | Value | Meaning |
| --- | ---: | --- |
| 0 | 0 | Success; for verification, a valid signature |
| `MLDSA_ERR_LENGTH` | −1 | Wrong key or signature length, or a context over 255 bytes |
| `MLDSA_ERR_INPUT` | −2 | Secret key with s1 or s2 out of range |
| `MLDSA_ERR_FAULT` | −3 | Secure build: a fault was detected |
| `MLDSA_ERR_ATTEMPTS` | −4 | Signing gave up after `MLDSA_MAX_ATTEMPTS` (1,000) rejections; happens only under faults |
| `MLDSA_ERR_VERIFY` | −5 | The signature is not valid |

The signature buffer is wiped on every error: use it only when the call returned 0.

## 10.3 Example: signing a long message in pieces

```c
#include <string.h>
#include "mldsa.h"

int sign_stream(uint8_t sig[MLDSA65_SIG_BYTES], const uint8_t sk[MLDSA65_SK_BYTES],
                const uint8_t rnd[32], int (*next)(const uint8_t **p, size_t *n))
{
  mldsa_mu_t st;
  uint8_t mu[64];
  const uint8_t *p;
  size_t n;
  if (mldsa_mu_init_pure(&st, sk + 64, NULL, 0) != 0) return -1; /* tr is at offset 64 of sk */
  while (next(&p, &n)) mldsa_mu_update(&st, p, n);
  mldsa_mu_final(&st, mu);
  return mldsa65_sign_mu(sig, mu, rnd, sk, MLDSA65_SK_BYTES);
}
```

## 10.4 Compiling for a microcontroller

```sh
arm-none-eabi-gcc -mcpu=cortex-m4 -mthumb -Os -std=c99 -Iinclude -Isrc/common -Isrc/mldsa \
    -DMLDSA_PS=65 -c src/mldsa/mldsa.c src/mldsa/mldsa_shared.c src/common/fips202.c src/common/pqc_common.c
```

| Define | Values | Effect |
| --- | --- | --- |
| `MLDSA_PS` | 44, 65 or 87 (required) | Parameter set; compile `mldsa.c` once per set you need |
| `MLDSA_RECOMPUTE` | 1 (default) or 0 | Recompute or balanced mode (section 10.5) |
| `MLDSA_VERSION` | 1 (default) or 2 | Implementation version (section 10.5). V2 needs `MLDSA_RECOMPUTE=1`: V2 with balanced mode is a build error |
| `MLDSA_SECURE` | 0 (default) or 1 | Secure build: verify-after-sign, hardened verification, key-pair check, control-flow counters, shuffling, delays. Needs `pqc_platform_random32` and `pqc_platform_fault`. Single countermeasures: `MLDSA_CM_*` in `src/mldsa/mldsa_secure.h` |
| `MLDSA_MAX_ATTEMPTS` | 1000 | Signing attempts before `MLDSA_ERR_ATTEMPTS` |

## 10.5 Choosing a memory mode

| ML-DSA-65, Cortex-M4 worst case | Recompute | Balanced | Secure |
| --- | ---: | ---: | ---: |
| Stack, keygen / sign / verify | 2,864 / 4,256 / 2,952 B | 7,992 / 9,368 / 8,072 B | 2,880 / 4,264 / 3,304 B |
| Instructions, median signature (QEMU) | 143 M | 64 M | 166 M |

Balanced mode keeps w during signing (and NTT(s1), NTT(z) in key generation and verification): signing is 2 to 2.6 times faster for 5 KB more stack. Key generation and verification gain under 10%.

**V1 or V2.** `MLDSA_VERSION` chooses between two implementations of the same algorithm at compile time. V1 (the default) is the one described above. V2 lowers the RAM of signing and key generation further and costs signing time:

| ML-DSA-65, Cortex-M4 worst case | V1 recompute | V2 recompute (`pqc_v2`) | V1 secure | V2 secure (`pqc_v2_secure`) |
| --- | ---: | ---: | ---: | ---: |
| Stack, keygen / sign / verify | 2,864 / 4,256 / 2,960 B | 2,592 / 3,112 / 2,960 B | 2,880 / 4,264 / 3,304 B | 2,616 / 3,336 / 3,304 B |
| Signing time, host mean | 10.3 ms | 12.2 ms | 11.9 ms | 14.0 ms |
| Instructions, median signature (QEMU) | 143 M | 179 M | 167 M | 206 M |

V2 keeps the challenge c as 64 bytes of bit masks instead of its 1 KB NTT form, computes c·s2 and c·t0 one coefficient at a time and writes the hints straight into the signature buffer. Keys and signatures are byte-identical to V1, verification is the same code, and the API does not change: switch by recompiling with `-DMLDSA_VERSION=2` or by linking `pqc_v2` instead of `pqc`. V2 is not available with balanced mode (a build error), because balanced mode spends RAM to save time. Choose V2 when signing sets your peak RAM; the design document, chapter 15, has the details.

## 10.6 Tests

| Test | Label | What it checks | Time |
| --- | --- | --- | ---: |
| `unit_tests_mldsa` | `mldsa` | Zetas, Montgomery arithmetic, NTT, CCTV field hash over all of ℤq, streamed μ | 13 s |
| `mldsa_vectors_recompute` | `mldsa;vectors` | All 4,273 vectors plus `PQC_MLDSA_ACCUMULATED` CCTV accumulated iterations | 10 s (100) to 6 min (10,000) |
| `mldsa_vectors_balanced`, `mldsa_vectors_secure` | `mldsa;vectors` | All vectors, 100 accumulated iterations | 10-20 s |
| `fault_sim_mldsa_baseline`, `fault_sim_mldsa_secure` | `mldsa;fault` | 8 simulated faults: exploited in the baseline, detected in the secure build | < 1 s |
| `ct_check_mldsa`, `ct_sanity_mldsa`, `ct_check_mldsa_secure` | `mldsa;ct` | Valgrind constant-time check and its negative control (Linux) | 1 s |
| `mldsa_vectors_recompute_v2` | `mldsa;vectors` | V2 build: all vectors plus `PQC_MLDSA_ACCUMULATED` accumulated iterations | 10 s (100) to 8 min (10,000) |
| `mldsa_vectors_secure_v2` | `mldsa;vectors` | V2 secure build: all vectors, 100 accumulated iterations | 20 s |
| `fault_sim_mldsa_v2_baseline`, `fault_sim_mldsa_v2_secure` | `mldsa;fault` | The 8 faults on the V2 builds | < 1 s |
| `ct_check_mldsa_v2`, `ct_check_mldsa_v2_secure` | `mldsa;ct` | Constant-time check of the V2 builds (Linux) | 1 s |
| `qemu_mldsa_recompute`, `_balanced`, `_secure`, `_recompute_v2`, `_secure_v2` | `qemu` | All vectors on the emulated Cortex-M4 (the V2 tests use `fw_recompute_v2.elf` and `fw_secure_v2.elf`) | 2-5 min |

Run only the ML-DSA tests with `ctest --preset linux-gcc -L mldsa`. The runner can be called directly:

```sh
build/linux-gcc/run_vectors_mldsa --db build/linux-gcc/mldsa_vectors.sqlite \
    --accumulated 10000 --out mldsa.md
```

On QEMU, `tools/qemu_runner.py --alg mldsa` runs the ML-DSA vectors against the same firmware (it contains both algorithms).

## 10.7 The ML-DSA test-vector database

`../testvectors/mldsa/mldsa_vectors.sqlite.xz` holds 4,273 vectors; `testvectors/mldsa/README.md` describes the tables and the pass rules.

| Source | Vectors | What it covers |
| --- | ---: | --- |
| NIST ACVP-Server | 1,335 | keyGen, sigGen (pure, HashML-DSA with 12 hashes, internal, external μ; deterministic and hedged), sigVer |
| C2SP Wycheproof | 1,138 | Signing and verification edge cases: boundary values, many rejections, malformed hints, wrong lengths, invalid contexts and keys |
| post-quantum-cryptography KAT | 1,800 | keygen → sign → verify chains |
| C2SP CCTV | — | Accumulated tests (100 and 10,000 iterations), the field test, 898 benchmark messages; stored in their own tables |

