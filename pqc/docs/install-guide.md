---
title: Installation Guide
subtitle: Low-memory ML-KEM and ML-DSA in C: tools, build and first test run on Windows and Linux
---

# 1. What you will install

This guide sets up a computer to build and test the low-memory ML-KEM and ML-DSA library. When you finish, one command builds the library and its test programs, and a second runs every test: the unit tests, all 10,830 ML-KEM and 4,273 ML-DSA test vectors, the memory and code-size budgets and, on Linux, the constant-time check. An optional extra step adds the Cortex-M4 firmware and the QEMU emulator, so the same vectors also run on an emulated microcontroller.

The build works the same way everywhere, because it uses only portable tools:

- **CMake** describes the build. The file `CMakePresets.json` names one ready-made configuration per platform, called a *preset*.
- **Ninja** runs the compiler.
- **Python 3** runs every script. No shell scripts, `make` or Unix tools are needed on Windows.
- **SQLite** is included as source code in `third_party/sqlite`, so no database library has to be installed.

| Platform | Status | Presets |
| --- | --- | --- |
| Windows 10 and 11 (64-bit) | Supported; CI tests Windows Server 2022, which shares the Windows 10/11 code base | `windows-clang`, `windows-msvc`, `m4-qemu` |
| Ubuntu 24.04 | Supported; tested in CI | `linux-gcc`, `linux-clang`, `m4-qemu` |
| Ubuntu 22.04, Debian 12, Fedora, Arch | Should work with the tools below; not tested in CI | `linux-gcc`, `linux-clang`, `m4-qemu` |
| macOS | Not supported: the stack meter in the test programs is untested there | — |

# 2. Requirements

## 2.1 Tools

| Tool | Minimum version | Needed for |
| --- | --- | --- |
| Git | any recent | Getting the source code |
| CMake | 3.21 | The build (presets need 3.21) |
| Ninja | 1.10 | Running the build |
| Python | 3.8 | Unpacking the vector database, reports, QEMU runner |
| A C compiler | gcc 9, clang 14 or Visual Studio 2022 | Library and test programs |
| LLVM (`clang`, `llvm-objdump`) | 14 | Cortex-M4 code size and worst-case stack in the KPI report. Optional: those figures are skipped without it |
| Valgrind | 3.18 | Constant-time check. Linux only, optional |
| Arm GNU Toolchain (`arm-none-eabi-gcc`, newlib) | 10 | Cortex-M4 firmware. Optional |
| QEMU (`qemu-system-arm`) | 7.0 | Emulated Cortex-M4. Optional |
| pyserial (Python package) | 3.5 | Testing on a real board over a serial port. Optional |

## 2.2 Disk space and time

- About 2 GB on Windows for the Visual Studio Build Tools and LLVM, and 300 MB on Linux.
- About 110 MB per build folder, mostly the unpacked vector databases (49 MB for ML-KEM, 45 MB for ML-DSA) and test programs.
- A full build takes about one to two minutes. The full test run takes about two minutes on the host (add 6 minutes with `-DPQC_MLDSA_ACCUMULATED=10000`) and about 6 minutes under QEMU, most of it the ML-DSA vectors.

# 3. Get the source code

```sh
git clone https://github.com/gaillotte/invoice.git
cd invoice/pqc
```

All later commands run from the `pqc` folder. The repository contains:

| Folder | Contents |
| --- | --- |
| `pqc/` | The library, tests, firmware, build files and reports |
| `testvectors/` | The compressed test-vector database (`mlkem_vectors.sqlite.xz`) and the scripts that rebuild it |
| `.github/workflows/` | The continuous-integration definition (see the CI Manual) |

**Line endings.** The file `.gitattributes` makes Git check out text files with LF line endings on every system, so build outputs are byte-identical between Windows and Linux. Do not override it with `core.autocrlf`.

# 4. Windows 10 and 11

## 4.1 Automatic installation (recommended)

The script `tools\setup-windows.ps1` installs every tool with `winget`, which comes with Windows ("App Installer" in the Microsoft Store if it is missing).

1. Open **PowerShell** (no administrator rights needed; installers ask for elevation when they need it).
2. Go to the `pqc` folder and run:
   ```powershell
   powershell -ExecutionPolicy Bypass -File tools\setup-windows.ps1
   ```
3. To also install the Cortex-M4 tools (Arm GNU Toolchain and QEMU), add `-Embedded`:
   ```powershell
   powershell -ExecutionPolicy Bypass -File tools\setup-windows.ps1 -Embedded
   ```
4. **Close PowerShell and open a new window** so the updated `PATH` takes effect.

The script installs:

| winget package | What it gives |
| --- | --- |
| `Git.Git` | Git |
| `Microsoft.VisualStudio.2022.BuildTools` (C++ workload) | Windows SDK, C runtime and linker. clang uses them on Windows; `windows-msvc` uses the `cl` compiler from it |
| `LLVM.LLVM` | clang and llvm-objdump |
| `Kitware.CMake` | CMake |
| `Ninja-build.Ninja` | Ninja |
| `Python.Python.3.12` | Python |
| `Arm.GnuArmEmbeddedToolchain` (with `-Embedded`) | arm-none-eabi-gcc and newlib |
| `SoftwareFreedomConservancy.QEMU` (with `-Embedded`) | qemu-system-arm |

winget reports an error code for a package that is already installed. The script ignores it, so running it again is safe.

## 4.2 Manual installation

If winget is not allowed on your computer, install the same programs from their websites and tick the option **"Add to PATH"** in each installer:

- Visual Studio 2022 Build Tools: select the workload **"Desktop development with C++"**.
- LLVM from github.com/llvm/llvm-project/releases (the `win64` installer).
- CMake from cmake.org, Ninja from github.com/ninja-build/ninja/releases (copy `ninja.exe` to a folder on `PATH`), Python from python.org.
- Optional: the Arm GNU Toolchain from developer.arm.com (`arm-none-eabi`, Windows hosted) and QEMU from qemu.weilnetz.de.

## 4.3 Check the tools

In a new PowerShell window:

```powershell
cmake --version        # 3.21 or later
ninja --version
python --version       # 3.8 or later
clang --version
llvm-objdump --version
arm-none-eabi-gcc --version    # only with -Embedded
qemu-system-arm --version      # only with -Embedded
```

If `clang` is not found, add `C:\Program Files\LLVM\bin` to `PATH`. If `qemu-system-arm` is not found, add `C:\Program Files\qemu`.

## 4.4 First build and test (clang)

```powershell
cmake --preset windows-clang
cmake --build --preset windows-clang
ctest --preset windows-clang
```

The last command should end with:

```text
100% tests passed, 0 tests failed out of 22
```

The 22 tests are, for ML-KEM, `unit_tests`, `vectors_recompute`, `vectors_balanced`, `vectors_secure`, `fault_sim_baseline`, `fault_sim_secure`; for ML-DSA, `unit_tests_mldsa`, `mldsa_vectors_recompute`, `mldsa_vectors_balanced`, `mldsa_vectors_secure`, `fault_sim_mldsa_baseline`, `fault_sim_mldsa_secure` and the same four for the V2 build (`mldsa_vectors_recompute_v2`, `mldsa_vectors_secure_v2`, `fault_sim_mldsa_v2_baseline`, `fault_sim_mldsa_v2_secure`); TESTAPP in each of the five library variants (`testapp`, `testapp_balanced`, `testapp_secure`, `testapp_v2`, `testapp_v2_secure`); and `kpi_budgets`. The constant-time check needs Valgrind, which does not run on Windows; see section 6.1.

## 4.5 Building with Microsoft's compiler (optional)

The `windows-msvc` preset uses `cl.exe`. It needs the Visual Studio environment variables, so run it from the Start menu entry **"Developer PowerShell for VS 2022"**:

```powershell
cmake --preset windows-msvc
cmake --build --preset windows-msvc
ctest --preset windows-msvc
```

It gives the same test results. MSVC cannot write stack-usage files, so the host stack figures in the KPI report come from the clang build only.

## 4.6 Cortex-M4 under QEMU on Windows

After installing with `-Embedded`:

```powershell
cmake --preset m4-qemu
cmake --build --preset m4-qemu
ctest --preset m4-qemu
```

Expected result: `100% tests passed, 0 tests failed out of 11` (ML-KEM in three builds in batch and serial-link mode, ML-DSA in three V1 builds and two V2 builds).

# 5. Linux

## 5.1 Ubuntu and Debian

```sh
sudo apt-get update
sudo apt-get install -y git cmake ninja-build python3 gcc clang llvm valgrind
# optional, for the Cortex-M4 firmware under QEMU
sudo apt-get install -y gcc-arm-none-eabi libnewlib-arm-none-eabi qemu-system-arm
# optional, for testing a real board over a serial port
sudo apt-get install -y python3-serial
```

Ubuntu 20.04 ships CMake 3.16, which is too old for presets. Install a newer one with `pip install --user cmake` or from apt.kitware.com.

## 5.2 Other distributions

| Distribution | Command |
| --- | --- |
| Fedora | `sudo dnf install git cmake ninja-build python3 gcc clang llvm valgrind arm-none-eabi-gcc-cs arm-none-eabi-newlib qemu-system-arm` |
| Arch Linux | `sudo pacman -S git cmake ninja python gcc clang llvm valgrind arm-none-eabi-gcc arm-none-eabi-newlib qemu-system-arm` |

## 5.3 First build and test

```sh
make test              # = cmake --preset linux-gcc, cmake --build ..., ctest --preset linux-gcc
make PRESET=linux-clang test
make qemu              # Cortex-M4 under QEMU, if the Arm tools are installed
```

`make` is only a shortcut for the CMake commands. On Linux the host run has 30 tests: the 22 that also run on Windows (unit tests, vectors and fault simulation for each algorithm and build, including the two ML-DSA V2 builds, TESTAPP in five variants and the KPI budgets) plus eight constant-time checks, `ct_check*` and `ct_sanity*`. The `ct_sanity` programs are deliberately leaky and must be caught, which proves the check works.

# 6. Optional components

## 6.1 The constant-time check from Windows (WSL2)

Valgrind runs only on Linux. To run the constant-time check from a Windows computer, use the Windows Subsystem for Linux:

```powershell
wsl --install -d Ubuntu-24.04
```

Then, inside Ubuntu, follow section 5.1 and run `make ctcheck`. You can work on the same checkout through `/mnt/c/...`, but a separate clone inside the Linux file system builds much faster. The CI also runs this check on every push.

## 6.2 Using the system SQLite

Linux distributions already ship SQLite. To link it instead of the bundled copy, install `libsqlite3-dev` and configure with:

```sh
cmake --preset linux-gcc -DPQC_SYSTEM_SQLITE=ON
```

## 6.3 A real Cortex-M board

To run the vectors on hardware you need the Arm GNU Toolchain (section 4.1 with `-Embedded`, or 5.1), a programmer for your board, a serial connection to the board's UART, and pyserial (`pip install pyserial`). The User Manual, chapter 7, describes the porting steps.

# 7. Check the installation

| Check | Command | Expected |
| --- | --- | --- |
| Host build | `ctest --preset <preset>` | `100% tests passed` (22 tests on Windows, 30 on Linux) |
| Cortex-M4 | `ctest --preset m4-qemu` | `100% tests passed, 0 tests failed out of 11` |
| Reports | `cmake --build --preset <preset> --target report` | `report/REPORT.md` says PASS; `report/KPI.md` says the budgets are met |

# 8. Troubleshooting

| Symptom | Cause and fix |
| --- | --- |
| `CMake Error: Could not read presets` or `Unrecognized "version" field` | CMake is older than 3.21. Install a newer CMake and check that it comes first on `PATH`. |
| `CMake was unable to find a build program corresponding to "Ninja"` | Ninja is not on `PATH`. Open a new terminal after installing, or add its folder to `PATH`. |
| `clang: error: unable to find a Visual Studio installation` or `cannot open file 'kernel32.lib'` | The Visual Studio Build Tools C++ workload is missing. Re-run the setup script, or add "Desktop development with C++" in the Visual Studio Installer. |
| `windows-msvc`: `cl` not found | Run it from "Developer PowerShell for VS 2022", not a normal PowerShell. |
| `Could NOT find Python3` | Install Python 3.8 or later. On Windows, untick the Microsoft Store alias for `python` in Settings > Apps > App execution aliases if it hides the real one. |
| `kpi_budgets` reports the Cortex-M4 figures as skipped | clang or llvm-objdump is not on `PATH`. The test still passes; install LLVM to get those figures. |
| `ct_check` and `ct_sanity` are missing from the test list | Valgrind is not installed, or you are on Windows. This is expected. |
| No `qemu_*` tests in `ctest --preset m4-qemu` | `qemu-system-arm` was not found when the preset was configured. Install QEMU, delete `build/m4-qemu` and configure again. |
| `arm-none-eabi-gcc: not found` or `cannot find -lc_nano` | The Arm toolchain or newlib is missing. On Ubuntu install `libnewlib-arm-none-eabi` as well as `gcc-arm-none-eabi`. |
| Tests fail after changing tools | Delete the build folder (`build/<preset>`) and configure again. CMake caches compiler paths. |

# 9. Clean up and uninstall

- To delete build outputs, remove the `build` folder, or one preset's folder in it. Nothing outside `build/` is written by the build or by `ctest`. Only the `kpi` and `report` targets rewrite files under `report/`.
- To remove the tools on Windows, use `winget uninstall --id <package>` with the package names from section 4.1.
