# Convenience wrapper around CMake for Linux and the cloud. The build itself
# is CMakeLists.txt; on Windows use the cmake/ctest commands in README.md.
#   make            configure and build (preset linux-gcc)
#   make test       unit tests, every database vector, KPI budgets, constant-time check
#   make ctcheck    constant-time check only (Valgrind)
#   make kpi        writes report/KPI.md and report/kpi.json
#   make report     everything, writes report/REPORT.md and report/KPI.md
#   make PRESET=linux-clang test    same with clang
PRESET ?= linux-gcc

all:
	cmake --preset $(PRESET)
	cmake --build --preset $(PRESET)

test: all
	ctest --preset $(PRESET)

ctcheck: all
	ctest --preset $(PRESET) -L ct

kpi: all
	cmake --build --preset $(PRESET) --target kpi

report: all
	cmake --build --preset $(PRESET) --target report

clean:
	cmake --build --preset $(PRESET) --target clean

.PHONY: all test ctcheck kpi report clean
