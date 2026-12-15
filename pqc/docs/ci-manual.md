---
title: CI Manual
subtitle: Low-memory ML-KEM and ML-DSA in C: how the GitHub Actions pipeline builds and tests every change
---

# 1. Purpose

The continuous-integration (CI) pipeline builds and tests the library automatically every time code is pushed to GitHub. It guarantees three things:

- **Correctness on every platform.** Every change is tested on Linux, on Windows and on an emulated Cortex-M4, with four compilers. No platform can silently stop working.
- **The memory budgets hold.** A change that makes the stack grow past `kpi_budgets.json` fails the pipeline.
- **Constant time.** The Valgrind check catches a branch or memory access that depends on secret data, at the optimisation level that ships.

The pipeline runs the same CMake presets and `ctest` commands that you run on your own computer. A green CI therefore means that the commands in the Installation Guide work, and a red CI can be reproduced locally (chapter 7).

# 2. Where it is defined

| Item | Value |
| --- | --- |
| Service | GitHub Actions |
| Definition | `.github/workflows/ci.yml` at the repository root |
| Workflow name | `CI` |
| Runners | GitHub-hosted: `ubuntu-24.04` and `windows-2022` |
| Permissions | `contents: read` only. The pipeline cannot push, comment or change anything in the repository |
| Secrets | None used |

## 2.1 When it runs

| Event | When |
| --- | --- |
| `push` | Every push, to any branch |
| `pull_request` | Every pull request opened or updated |
| `workflow_dispatch` | By hand: Actions tab > CI > **Run workflow** |

# 3. The jobs

The workflow has three jobs. Each one uses a *matrix*, so it runs once per entry, giving six parallel runs. `fail-fast: false` is set everywhere: a failure in one run does not cancel the others, so you always see every platform's result.

| Job name in GitHub | Runner | Preset | Compiler | Tests | Typical time |
| --- | --- | --- | --- | --- | ---: |
| Linux (linux-gcc) | ubuntu-24.04 | `linux-gcc` | gcc 13 | 19 | 9 min |
| Linux (linux-clang) | ubuntu-24.04 | `linux-clang` | clang 18 | 19 | 2 min 40 s |
| Windows (windows-clang) | windows-2022 | `windows-clang` | clang (LLVM) | 13 | 2 min 40 s |
| Windows (windows-msvc) | windows-2022 | `windows-msvc` | Microsoft `cl` (VS 2022) | 13 | 3 min 30 s |
| Cortex-M4 under QEMU (ubuntu-24.04) | ubuntu-24.04 | `m4-qemu` | arm-none-eabi-gcc | 9 | 11 min |
| Cortex-M4 under QEMU (windows-2022) | windows-2022 | `m4-qemu` | arm-none-eabi-gcc | 9 | 17 min |

The six runs start together, so the whole pipeline takes about as long as its slowest job: about 17 minutes, set by the Windows QEMU job (QEMU runs slower there).

```text
            push / pull request / manual
                         |
     +-------------------+--------------------+
     |                   |                    |
   linux               windows               qemu
 (gcc, clang)      (clang, msvc)     (ubuntu, windows)
     |                   |                    |
 30 tests each      22 tests each      11 tests each
     |                   |                    |
 artifacts          artifacts            artifacts
```

## 3.1 Job `linux`

All steps run in the `pqc` folder.

| Step | Command | What it does |
| --- | --- | --- |
| Checkout | `actions/checkout@v4` | Gets the commit being tested |
| Install tools | `apt-get install -y ninja-build valgrind clang llvm` | Ninja, Valgrind for the constant-time check, clang and llvm-objdump for the Cortex-M4 figures. gcc, CMake and Python come with the runner |
| Configure | `cmake --preset <preset> -DPQC_KPI_ITERS=500` (linux-gcc adds `-DPQC_MLDSA_ACCUMULATED=10000`) | Configures the build. Fewer timed calls than the default 2000 keep the job short; the gcc job runs the full 10,000-iteration CCTV accumulated test for ML-DSA |
| Build | `cmake --build --preset <preset>` | Builds with warnings as errors |
| Test | `ctest --preset <preset>` | ML-KEM: `unit_tests`, `vectors_recompute`, `vectors_balanced`, `vectors_secure`, `fault_sim_baseline`, `fault_sim_secure`, `ct_check`, `ct_sanity`, `ct_check_secure`. ML-DSA: `unit_tests_mldsa`, `mldsa_vectors_recompute`, `mldsa_vectors_balanced`, `mldsa_vectors_secure`, `fault_sim_mldsa_baseline`, `fault_sim_mldsa_secure`, `ct_check_mldsa`, `ct_sanity_mldsa`, `ct_check_mldsa_secure`. ML-DSA V2 (`MLDSA_VERSION=2`): `mldsa_vectors_recompute_v2`, `mldsa_vectors_secure_v2`, `fault_sim_mldsa_v2_baseline`, `fault_sim_mldsa_v2_secure`, `ct_check_mldsa_v2`, `ct_check_mldsa_v2_secure`. Both: `kpi_budgets`, and TESTAPP in each library variant (`testapp`, `testapp_balanced`, `testapp_secure`, `testapp_v2`, `testapp_v2_secure`: a few embedded vectors, no database) |
| Upload reports | `actions/upload-artifact@v4` | Runs even after a failure (`if: always()`) |

## 3.2 Job `windows`

| Step | Command | What it does |
| --- | --- | --- |
| Checkout | `actions/checkout@v4` | |
| Python | `actions/setup-python@v5`, Python 3.12 | A known Python version |
| Developer environment | `ilammy/msvc-dev-cmd@v1` | Sets the Visual Studio variables (`INCLUDE`, `LIB`, `PATH`) that `cl` and clang need for headers, libraries and the linker |
| Install Ninja | `choco install ninja` | |
| Tool versions | `cmake`, `ninja`, `clang`, `llvm-objdump --version` | Records the versions in the log, to explain a future change in results |
| Configure, Build, Test | Same as Linux | The Linux tests without the eight constant-time tests: Valgrind does not exist on Windows |
| Upload reports | `actions/upload-artifact@v4` | |

## 3.3 Job `qemu`

| Step | Command | What it does |
| --- | --- | --- |
| Checkout, Python | as above | |
| Install tools (Linux) | `apt-get install -y ninja-build qemu-system-arm gcc-arm-none-eabi libnewlib-arm-none-eabi` | Only on the Ubuntu runner |
| Install tools (Windows) | `choco install ninja gcc-arm-embedded qemu` | Only on the Windows runner. Then adds `C:\Program Files\qemu` and the folder containing `arm-none-eabi-gcc.exe` to `GITHUB_PATH`, because the Chocolatey packages do not put them on `PATH` |
| Tool versions | `arm-none-eabi-gcc --version`, `qemu-system-arm --version` | Recorded in the log |
| Configure | `cmake --preset m4-qemu` | Cross-compiling configuration (`cmake/arm-none-eabi.cmake`) |
| Build firmware | `cmake --build --preset m4-qemu` | Six firmware images, each containing both algorithms: three modes (recompute, balanced, secure), each with batch and UART link |
| Run every vector | `ctest --preset m4-qemu` | `qemu_recompute`, `qemu_balanced`, `qemu_secure` (all 10,830 ML-KEM vectors), `qemu_*_uart` (every 100th ML-KEM vector over the UART), `qemu_mldsa_recompute`, `qemu_mldsa_balanced`, `qemu_mldsa_secure`, `qemu_mldsa_recompute_v2`, `qemu_mldsa_secure_v2` (all 4,273 ML-DSA vectors, V1 and V2 firmware) |
| Upload reports | `actions/upload-artifact@v4` | |

# 4. What makes a run fail

| Cause | Where it shows | Example |
| --- | --- | --- |
| Compiler warning | Build step | An unused variable, a sign conversion. `PQC_WERROR` is on, so every warning is an error |
| A wrong result | `vectors_*` or `qemu_*` test | A change in the arithmetic breaks some vectors |
| A unit test fails | `unit_tests`, `unit_tests_mldsa` | A SHA3 known answer, the NTT round trip or the CCTV field hash is wrong |
| The CCTV accumulated hash differs | `mldsa_vectors_*` | A rare signing path (many rejections, a rare hint pattern) is wrong; only the accumulated test reaches it |
| A budget is exceeded | `kpi_budgets` | The decapsulation stack grows past the limit in `kpi_budgets.json` |
| Secret-dependent code | `ct_check*` (Linux) | A compiler turns a constant-time selection into a branch or a conditional move (clang did in ML-DSA's Decompose and SampleInBall; fixed with value barriers) |
| The constant-time check stops detecting leaks | `ct_sanity` (Linux) | Valgrind no longer reports the deliberate leak; this test is expected to fail, so CTest reports it as failed if it passes |
| A countermeasure stops working | `fault_sim_secure` | A simulated fault is no longer detected in the secure build |
| The fault simulation stops proving anything | `fault_sim_baseline` | A simulated fault no longer succeeds against the baseline, so the secure result shows nothing |
| Firmware crash or hang | `qemu_*` | A hard fault exits QEMU with code 3; a hang hits the per-request timeout |
| Tool installation | Install step | A package mirror is down. Re-run the job (section 6.3) |

# 5. Artifacts

Every run uploads its reports, even when tests fail, so you can see what went wrong without reproducing it. GitHub keeps artifacts for 90 days by default.

| Artifact | From | Contents |
| --- | --- | --- |
| `reports-linux-gcc`, `reports-linux-clang` | Linux jobs | `KPI.md`, `kpi.json`, `vectors_*.md`, `mldsa_vectors_*.md` |
| `reports-windows-clang`, `reports-windows-msvc` | Windows jobs | `KPI.md`, `kpi.json`, `vectors_*.md`, `mldsa_vectors_*.md` |
| `qemu-ubuntu-24.04`, `qemu-windows-2022` | QEMU jobs | `qemu_*.md` and `qemu_mldsa_*.md`, with their `.json` |

The KPI figures in these artifacts are measured on shared cloud machines. Stack and code size are exact; the host timings vary from run to run and should be compared only within the same runner type.

# 6. Using the results

## 6.1 In the browser

1. Open the repository on GitHub and click the **Actions** tab.
2. Click a run of the **CI** workflow. Its title is the commit message.
3. The run page shows the six jobs, each with a green tick or a red cross. Click a job to see its steps, then a step to see its log.
4. Scroll down the run page to **Artifacts** and click one to download it as a zip file.

A tick or cross also appears next to each commit on the branch page and on pull requests.

## 6.2 Reading a failed test

Open the failed job, then the **Test** step. CTest prints a line per test and, with `outputOnFailure` set in the presets, the full output of every failed test. For a vector failure, the output names the source, parameter set, operation and vector id. The `vectors_*.md` artifact lists the failed vectors.

## 6.3 Re-running

On the run page, **Re-run jobs** > **Re-run failed jobs** runs only the failed jobs again on the same commit. Use it for infrastructure problems such as a download failure. A real test failure will fail again.

## 6.4 With the GitHub command-line tool

```sh
gh run list --workflow CI --limit 5            # latest runs and their status
gh run view <run-id>                           # jobs of one run
gh run view <run-id> --log-failed              # logs of the failed steps only
gh run download <run-id> -n reports-linux-gcc  # one artifact
gh run rerun <run-id> --failed                 # re-run the failed jobs
gh workflow run CI --ref <branch>              # start a run by hand
```

# 7. Reproducing a CI job on your computer

Each job runs the same three commands as a local build, so a failure can be reproduced with the same preset:

| CI job | On your computer |
| --- | --- |
| Linux (linux-gcc) | Linux or WSL2: `cmake --preset linux-gcc -DPQC_KPI_ITERS=500`, `cmake --build --preset linux-gcc`, `ctest --preset linux-gcc` |
| Linux (linux-clang) | Same with `linux-clang` |
| Windows (windows-clang) | PowerShell: the same three commands with `windows-clang` |
| Windows (windows-msvc) | "Developer PowerShell for VS 2022": the same with `windows-msvc` |
| Cortex-M4 under QEMU | `cmake --preset m4-qemu`, `cmake --build --preset m4-qemu`, `ctest --preset m4-qemu` |

To match the CI exactly, use the same tool versions: the **Tool versions** step of each job prints them. A clean build folder avoids stale caches: delete `build/<preset>` first.

# 8. Maintaining the pipeline

## 8.1 Adding a test

Add it in `CMakeLists.txt` with `add_test(...)`. Every job runs `ctest` without a filter, so the new test runs everywhere at the next push. Use `set_tests_properties(... LABELS ...)` to group it, and only add a test on platforms where its tools exist, as is done for Valgrind with `if(MLKEM_VALGRIND)`.

## 8.2 Adding a compiler or platform

1. Add a configure, build and test preset to `CMakePresets.json`, inheriting from `base`.
2. Add the preset name to the `matrix.preset` list of the matching job in `ci.yml`, or add a new job with its own install step.
3. Push and check that the new job is green.

## 8.3 Changing a budget

Edit `kpi_budgets.json` in the same commit as the code change that needs it, and explain why in the commit message. The CI then checks the new limit.

## 8.4 Updating actions and tools

- The workflow pins actions by major version (`@v4`, `@v5`, `@v1`). GitHub announces when a major version is retired; update the number then.
- The runner images are pinned (`ubuntu-24.04`, `windows-2022`), so tools change only when GitHub updates the image. Move to a newer image deliberately, in its own commit, and compare the KPI artifacts before and after.
- Packages installed with `apt-get` and `choco` take the current version. If a new version breaks the build, pin it, for example `choco install qemu --version <x.y.z>`.

## 8.5 Making a branch require green CI

In the repository settings, under **Branches** > **Branch protection rules** (or **Rules** > **Rulesets**), protect the main branch and add the six job names as required status checks. A pull request then cannot be merged until every job passes.

# 9. Troubleshooting

| Symptom | Likely cause and fix |
| --- | --- |
| MSVC build fails with `'/RTC1' and '/O1' command-line options are incompatible` | The build type was not `MinSizeRel`. The presets and `CMakeLists.txt` set it; keep `CMAKE_BUILD_TYPE` at `MinSizeRel` if you change them |
| clang on Windows warns about `__int64` in `sqlite3.h` | The bundled SQLite must be included as a system header (`SYSTEM` in `target_include_directories`) so its warnings do not count as errors |
| Windows QEMU job: `qemu-system-arm` or `arm-none-eabi-gcc` not found | The Chocolatey install paths changed. Check the paths added to `GITHUB_PATH` in the "Install tools (Windows)" step |
| Only one platform fails | Usually a portability issue: a POSIX-only function, `long` being 32 bits on Windows, or a Windows-only warning. Reproduce with that platform's preset |
| `kpi_budgets` fails on CI but passes locally | Different compiler version. Compare the **Tool versions** output with your own, then decide whether to optimise the code or raise the budget |
| Artifacts are missing | The job failed before the build folder existed (for example in the install step). Fix the install step first |
| A job is stuck in "Queued" | No runner is free; GitHub-hosted runners are shared. Wait, or cancel older runs of the same branch |
