# Installs the tools needed to build and test the ML-KEM library on Windows 10/11.
# Run from PowerShell:   powershell -ExecutionPolicy Bypass -File tools\setup-windows.ps1
# Uses winget (part of "App Installer", preinstalled on current Windows 10 and 11).
#
# What it installs (the same tools the Linux CI job uses):
#   - Git
#   - Visual Studio 2022 Build Tools with the C++ workload: Windows SDK, C runtime
#     and linker, which clang uses on Windows
#   - LLVM (clang, llvm-objdump; also does the Cortex-M4 cross-build)
#   - CMake and Ninja
#   - Python 3
# Optional, with -Embedded: the Arm GNU Toolchain and QEMU, for on-target tests.
param([switch]$Embedded)
$ErrorActionPreference = "Stop"

function Install($id, $extra = @()) {
  Write-Host "==> $id"
  winget install --id $id --exact --silent --accept-package-agreements --accept-source-agreements @extra
  # winget returns a non-zero code when the package is already installed; that is fine.
}

Install "Git.Git"
Install "Microsoft.VisualStudio.2022.BuildTools" @("--override",
  "--quiet --wait --norestart --add Microsoft.VisualStudio.Workload.VCTools --includeRecommended")
Install "LLVM.LLVM"
Install "Kitware.CMake"
Install "Ninja-build.Ninja"
Install "Python.Python.3.12"
if ($Embedded) {
  Install "Arm.GnuArmEmbeddedToolchain"
  Install "SoftwareFreedomConservancy.QEMU"
}

Write-Host ""
Write-Host "Done. Open a NEW PowerShell window (so PATH is refreshed), then in the mlkem folder:"
Write-Host "  cmake --preset windows-clang"
Write-Host "  cmake --build --preset windows-clang"
Write-Host "  ctest --preset windows-clang"
Write-Host "  cmake --build --preset windows-clang --target report"
Write-Host "If clang is not found, add C:\Program Files\LLVM\bin to PATH."
