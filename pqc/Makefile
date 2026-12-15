# Convenience wrapper around CMake for Linux and the cloud. The build itself
# is CMakeLists.txt; on Windows use the cmake/ctest commands in README.md.
#   make            configure and build (preset linux-gcc)
#   make test       unit tests, every database vector, KPI budgets, constant-time check
#   make ctcheck    constant-time check only (Valgrind)
#   make testapp    TESTAPP only: a few embedded vectors, every library variant (seconds)
#   make kpi        writes report/KPI.md and report/kpi.json
#   make report     everything, writes report/REPORT.md and report/KPI.md
#   make qemu       Cortex-M4 firmware: every vector under QEMU (preset m4-qemu)
#   make PRESET=linux-clang test    same with clang
PRESET ?= linux-gcc
HAVE_QEMU := $(shell command -v qemu-system-arm >/dev/null && command -v arm-none-eabi-gcc >/dev/null && echo yes)

all:
	cmake --preset $(PRESET)
	cmake --build --preset $(PRESET)

test: all
	ctest --preset $(PRESET)

ctcheck: all
	ctest --preset $(PRESET) -L ct

testapp: all
	ctest --preset $(PRESET) -L testapp

qemu:
	cmake --preset m4-qemu
	cmake --build --preset m4-qemu
	ctest --preset m4-qemu

# kpi and report include the QEMU figures when the Arm tools are installed.
kpi: all $(if $(HAVE_QEMU),qemu)
	cmake --build --preset $(PRESET) --target kpi

report: all $(if $(HAVE_QEMU),qemu)
	cmake --build --preset $(PRESET) --target report

clean:
	cmake --build --preset $(PRESET) --target clean

.PHONY: all test ctcheck testapp qemu kpi report clean
