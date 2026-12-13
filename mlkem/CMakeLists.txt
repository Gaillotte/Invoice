# Low-memory ML-KEM: library, unit tests, vector runner, KPI report and
# constant-time check. Same commands on Linux, Windows and in CI:
#
#   cmake --preset <name>          configure (see CMakePresets.json)
#   cmake --build --preset <name>  build
#   ctest --preset <name>          unit tests, every database vector, KPI budgets
#   cmake --build --preset <name> --target report   writes report/REPORT.md and KPI.md
# The m4-qemu preset cross-compiles the test firmware instead (target/).
cmake_minimum_required(VERSION 3.21)
# Size-optimised by default on every generator (otherwise Windows defaults to a
# Debug build, whose /RTC1 and -O0 clash with the library's -Os / /O1).
if(NOT CMAKE_BUILD_TYPE AND NOT CMAKE_CONFIGURATION_TYPES)
  set(CMAKE_BUILD_TYPE MinSizeRel CACHE STRING "Build type" FORCE)
endif()
project(mlkem LANGUAGES C)

option(MLKEM_WERROR "Treat warnings as errors in the library and tests" ON)
option(MLKEM_SYSTEM_SQLITE "Link the system SQLite instead of third_party/sqlite" OFF)
set(MLKEM_KPI_ITERS 2000 CACHE STRING "Timed calls per operation in the KPI benchmark")
set(MLKEM_DB_XZ "${CMAKE_CURRENT_SOURCE_DIR}/../testvectors/mlkem_vectors.sqlite.xz"
    CACHE FILEPATH "Compressed test-vector database")

find_package(Python3 3.8 REQUIRED COMPONENTS Interpreter)

# Test-vector database, unpacked with Python's lzma (no xz needed).
set(MLKEM_DB "${CMAKE_BINARY_DIR}/mlkem_vectors.sqlite")
add_custom_command(OUTPUT "${MLKEM_DB}"
  COMMAND Python3::Interpreter -I "${CMAKE_CURRENT_SOURCE_DIR}/tools/unpack_db.py"
          "${MLKEM_DB_XZ}" "${MLKEM_DB}"
  DEPENDS "${MLKEM_DB_XZ}" tools/unpack_db.py
  COMMENT "Unpacking the test-vector database")
add_custom_target(vectors_db ALL DEPENDS "${MLKEM_DB}")

# Cross build for Cortex-M (preset m4-qemu): firmware and QEMU tests only.
if(CMAKE_CROSSCOMPILING)
  enable_testing()
  add_subdirectory(target)
  return()
endif()

# ------------------------------------------------------------------ flags
if(MSVC AND NOT CMAKE_C_COMPILER_ID STREQUAL "Clang")
  set(MLKEM_IS_MSVC ON)
endif()
if(CMAKE_C_COMPILER_FRONTEND_VARIANT STREQUAL "MSVC")
  set(MLKEM_MSVC_DRIVER ON) # cl.exe or clang-cl
endif()

if(MLKEM_MSVC_DRIVER)
  set(MLKEM_OPT /O1)
  set(MLKEM_WARN /W3)
  if(MLKEM_WERROR AND NOT MLKEM_IS_MSVC)
    list(APPEND MLKEM_WARN /WX)
  endif()
  set(MLKEM_STD "")
  set(MLKEM_STACK_USAGE "")
else()
  set(MLKEM_OPT -Os)
  set(MLKEM_WARN -Wall -Wextra -Wpedantic -Wshadow)
  if(MLKEM_WERROR)
    list(APPEND MLKEM_WARN -Werror)
  endif()
  set(MLKEM_STD -std=c99)
  set(MLKEM_STACK_USAGE -fstack-usage)
endif()
if(MLKEM_IS_MSVC)
  set(MLKEM_STD /std:c11) # MSVC has no C99 switch; the code is C99
endif()
set(MLKEM_CFLAGS ${MLKEM_OPT} ${MLKEM_STD} ${MLKEM_WARN} ${MLKEM_STACK_USAGE})
string(REPLACE ";" " " MLKEM_CFLAGS_STR "${MLKEM_CFLAGS}")

function(mlkem_target t)
  target_compile_options(${t} PRIVATE ${MLKEM_CFLAGS})
  target_include_directories(${t} PRIVATE include src tests)
  if(WIN32)
    target_compile_definitions(${t} PRIVATE _CRT_SECURE_NO_WARNINGS)
  endif()
endfunction()

# ---------------------------------------------------------------- library
# fips202 and arith are shared; mlkem.c is compiled once per parameter set
# and build mode: rec (recompute, default), bal (balanced) and sec (secure:
# recompute with every countermeasure of src/secure.h, MLKEM_SECURE=1).
add_library(mlkem_common OBJECT src/fips202.c src/arith.c)
mlkem_target(mlkem_common)

set(MLKEM_PS 512 768 1024)
set(MLKEM_K_512 2)
set(MLKEM_K_768 3)
set(MLKEM_K_1024 4)
foreach(mode rec bal sec)
  set(objs $<TARGET_OBJECTS:mlkem_common>)
  foreach(ps ${MLKEM_PS})
    add_library(mlkem${ps}_${mode} OBJECT src/mlkem.c)
    mlkem_target(mlkem${ps}_${mode})
    set(r 1)
    set(sec 0)
    if(mode STREQUAL "bal")
      set(r 0)
    elseif(mode STREQUAL "sec")
      set(sec 1)
    endif()
    target_compile_definitions(mlkem${ps}_${mode} PRIVATE MLKEM_K=${MLKEM_K_${ps}}
                               MLKEM_RECOMPUTE_R=${r} MLKEM_SECURE=${sec})
    list(APPEND objs $<TARGET_OBJECTS:mlkem${ps}_${mode}>)
  endforeach()
  set(MLKEM_OBJS_${mode} ${objs})
endforeach()

add_library(mlkem STATIC ${MLKEM_OBJS_rec})
add_library(mlkem_balanced STATIC ${MLKEM_OBJS_bal})
add_library(mlkem_secure STATIC ${MLKEM_OBJS_sec})
foreach(l mlkem mlkem_balanced mlkem_secure)
  set_target_properties(${l} PROPERTIES LINKER_LANGUAGE C)
  target_include_directories(${l} PUBLIC include)
endforeach()

# ------------------------------------------------------------ test support
if(MLKEM_SYSTEM_SQLITE)
  find_package(SQLite3 REQUIRED)
  add_library(mlkem_sqlite ALIAS SQLite::SQLite3)
else()
  add_library(mlkem_sqlite_lib STATIC third_party/sqlite/sqlite3.c)
  # SYSTEM: sqlite3.h uses __int64 on Windows, which -Wpedantic would flag.
  target_include_directories(mlkem_sqlite_lib SYSTEM PUBLIC third_party/sqlite)
  target_compile_definitions(mlkem_sqlite_lib PRIVATE
    SQLITE_THREADSAFE=0 SQLITE_OMIT_LOAD_EXTENSION SQLITE_DEFAULT_MEMSTATUS=0)
  if(MLKEM_MSVC_DRIVER)
    target_compile_options(mlkem_sqlite_lib PRIVATE /O2 /w)
  else()
    target_compile_options(mlkem_sqlite_lib PRIVATE -O2 -w)
  endif()
  if(UNIX)
    target_link_libraries(mlkem_sqlite_lib PUBLIC m)
  endif()
  add_library(mlkem_sqlite ALIAS mlkem_sqlite_lib)
endif()

add_library(mlkem_platform STATIC tests/platform.c)
mlkem_target(mlkem_platform)
if(WIN32 AND NOT MLKEM_MSVC_DRIVER)
  # windows.h uses C11 anonymous unions; this file only.
  target_compile_options(mlkem_platform PRIVATE -Wno-pedantic)
endif()
if(UNIX)
  set(THREADS_PREFER_PTHREAD_FLAG ON)
  find_package(Threads REQUIRED)
  target_link_libraries(mlkem_platform PUBLIC Threads::Threads)
endif()

# Platform hooks for the secure build: test programs only (predictable RNG).
# mlkem_secure itself does not link them; a product provides its own
# mlkem_platform_random32 and mlkem_platform_fault (include/mlkem_platform.h).
add_library(mlkem_test_hooks STATIC tests/hooks.c)
mlkem_target(mlkem_test_hooks)

# ------------------------------------------------------------------ tests
add_executable(unit_tests tests/unit_tests.c $<TARGET_OBJECTS:mlkem_common>)
mlkem_target(unit_tests)

foreach(variant "run_vectors;mlkem;recompute" "run_vectors_balanced;mlkem_balanced;balanced"
                "run_vectors_secure;mlkem_secure;secure"
                "kpi_bench;mlkem;recompute" "kpi_bench_balanced;mlkem_balanced;balanced"
                "kpi_bench_secure;mlkem_secure;secure")
  list(GET variant 0 exe)
  list(GET variant 1 lib)
  list(GET variant 2 mode)
  if(exe MATCHES "^run_vectors")
    add_executable(${exe} tests/run_vectors.c)
    target_link_libraries(${exe} PRIVATE mlkem_sqlite)
  else()
    add_executable(${exe} tests/kpi_bench.c)
    target_compile_definitions(${exe} PRIVATE KPI_CFLAGS="${MLKEM_CFLAGS_STR}")
  endif()
  mlkem_target(${exe})
  target_compile_definitions(${exe} PRIVATE MODE_NAME="${mode}")
  target_link_libraries(${exe} PRIVATE ${lib} mlkem_platform)
  if(lib STREQUAL "mlkem_secure")
    target_link_libraries(${exe} PRIVATE mlkem_test_hooks)
  endif()
endforeach()

# Fault-injection simulation (ML-KEM-768): the same scenarios against the
# baseline build (every fault must be exploitable: negative control) and the
# secure build (every fault must be detected).
foreach(sec 0 1)
  if(sec)
    set(exe fault_sim_secure)
  else()
    set(exe fault_sim_baseline)
  endif()
  add_executable(${exe} tests/fault_sim.c src/mlkem.c tests/hooks.c $<TARGET_OBJECTS:mlkem_common>)
  mlkem_target(${exe})
  target_compile_definitions(${exe} PRIVATE MLKEM_K=3 MLKEM_SECURE=${sec} MLKEM_FAULT_SIM FS_SECURE=${sec})
endforeach()

# --------------------------------------------------- constant-time check
# Valgrind memcheck: Linux (and other Valgrind platforms) only.
find_program(MLKEM_VALGRIND valgrind)
include(CheckIncludeFile)
check_include_file(valgrind/memcheck.h MLKEM_HAVE_MEMCHECK_H)
if(MLKEM_VALGRIND AND MLKEM_HAVE_MEMCHECK_H AND NOT WIN32)
  set(MLKEM_CT ON)
  foreach(kind ct sanity secure)
    set(objs "")
    foreach(ps ${MLKEM_PS})
      add_library(mlkem${ps}_${kind} OBJECT src/mlkem.c)
      mlkem_target(mlkem${ps}_${kind})
      target_compile_options(mlkem${ps}_${kind} PRIVATE -g) # shipped -Os, plus debug info
      target_compile_definitions(mlkem${ps}_${kind} PRIVATE MLKEM_CT_TEST MLKEM_K=${MLKEM_K_${ps}})
      if(kind STREQUAL "sanity")
        target_compile_definitions(mlkem${ps}_${kind} PRIVATE MLKEM_CT_NO_DECLASSIFY)
      elseif(kind STREQUAL "secure")
        target_compile_definitions(mlkem${ps}_${kind} PRIVATE MLKEM_SECURE=1)
      endif()
      list(APPEND objs $<TARGET_OBJECTS:mlkem${ps}_${kind}>)
    endforeach()
    if(kind STREQUAL "ct")
      set(exe ct_check)
    elseif(kind STREQUAL "secure")
      set(exe ct_check_secure)
      list(APPEND objs tests/hooks.c)
    else()
      set(exe ct_sanity)
    endif()
    add_executable(${exe} tests/ct_check.c src/fips202.c src/arith.c ${objs})
    mlkem_target(${exe})
    target_compile_options(${exe} PRIVATE -g)
    target_compile_definitions(${exe} PRIVATE MLKEM_CT_TEST)
  endforeach()
else()
  set(MLKEM_CT OFF)
  message(STATUS "Valgrind not available: constant-time check skipped on this platform")
endif()

# ------------------------------------------------------------- KPI inputs
# Cortex-M4 cross-compile uses clang's Arm target (compiled, never run).
find_program(MLKEM_ARM_CLANG NAMES clang clang-20 clang-19 clang-18 clang-17)
if(MLKEM_ARM_CLANG)
  get_filename_component(_clang_dir "${MLKEM_ARM_CLANG}" DIRECTORY)
endif()
find_program(MLKEM_OBJDUMP
  NAMES llvm-objdump llvm-objdump-20 llvm-objdump-19 llvm-objdump-18 llvm-objdump-17
  HINTS "${_clang_dir}")

set(_host_objs "")
foreach(mode rec bal sec)
  foreach(ps ${MLKEM_PS})
    string(APPEND _host_objs "    \"${mode}_${ps}\": \"$<JOIN:$<TARGET_OBJECTS:mlkem${ps}_${mode}>,>\",\n")
  endforeach()
endforeach()
file(GENERATE OUTPUT "${CMAKE_BINARY_DIR}/kpi_inputs.json" CONTENT "{
  \"source_dir\": \"${CMAKE_CURRENT_SOURCE_DIR}\",
  \"build_dir\": \"${CMAKE_BINARY_DIR}\",
  \"cflags\": \"${MLKEM_CFLAGS_STR}\",
  \"compiler\": \"${CMAKE_C_COMPILER_ID} ${CMAKE_C_COMPILER_VERSION}\",
  \"system\": \"${CMAKE_SYSTEM_NAME} ${CMAKE_SYSTEM_PROCESSOR}\",
  \"arm_clang\": \"${MLKEM_ARM_CLANG}\",
  \"objdump\": \"${MLKEM_OBJDUMP}\",
  \"bench\": {
    \"recompute\": \"$<TARGET_FILE:kpi_bench>\",
    \"balanced\": \"$<TARGET_FILE:kpi_bench_balanced>\",
    \"secure\": \"$<TARGET_FILE:kpi_bench_secure>\"
  },
  \"host_objects\": {
${_host_objs}    \"common\": \"$<JOIN:$<TARGET_OBJECTS:mlkem_common>,;>\"
  }
}
")

set(MLKEM_KPI_CMD Python3::Interpreter -I "${CMAKE_CURRENT_SOURCE_DIR}/tools/kpi_report.py"
    --manifest "${CMAKE_BINARY_DIR}/kpi_inputs.json"
    --budgets "${CMAKE_CURRENT_SOURCE_DIR}/kpi_budgets.json"
    --iterations ${MLKEM_KPI_ITERS})

# `kpi`: writes report/KPI.md and report/kpi.json in the source tree.
add_custom_target(kpi
  COMMAND ${MLKEM_KPI_CMD} --out-md "${CMAKE_CURRENT_SOURCE_DIR}/report/KPI.md"
          --out-json "${CMAKE_CURRENT_SOURCE_DIR}/report/kpi.json"
  DEPENDS kpi_bench kpi_bench_balanced kpi_bench_secure mlkem mlkem_balanced mlkem_secure
  USES_TERMINAL)

# `report`: everything, writes report/REPORT.md (runs `kpi` first).
set(_ct_args "")
if(MLKEM_CT)
  set(_ct_args --valgrind "${MLKEM_VALGRIND}" --ct-check $<TARGET_FILE:ct_check>
               --ct-sanity $<TARGET_FILE:ct_sanity> --ct-check-secure $<TARGET_FILE:ct_check_secure>)
endif()
add_custom_target(report
  COMMAND Python3::Interpreter -I "${CMAKE_CURRENT_SOURCE_DIR}/tools/make_report.py"
          --unit-tests $<TARGET_FILE:unit_tests>
          --run-vectors $<TARGET_FILE:run_vectors>
          --run-vectors-balanced $<TARGET_FILE:run_vectors_balanced>
          --run-vectors-secure $<TARGET_FILE:run_vectors_secure>
          --fault-sim $<TARGET_FILE:fault_sim_baseline> $<TARGET_FILE:fault_sim_secure>
          ${_ct_args}
          --db "${MLKEM_DB}" --manifest "${CMAKE_BINARY_DIR}/kpi_inputs.json"
          --out "${CMAKE_CURRENT_SOURCE_DIR}/report/REPORT.md"
  DEPENDS kpi unit_tests run_vectors run_vectors_balanced run_vectors_secure
          fault_sim_baseline fault_sim_secure vectors_db
  USES_TERMINAL)

# ------------------------------------------------------------------ CTest
enable_testing()
add_test(NAME unit_tests COMMAND unit_tests)
add_test(NAME vectors_recompute COMMAND run_vectors --db "${MLKEM_DB}"
         --out "${CMAKE_BINARY_DIR}/vectors_recompute.md")
add_test(NAME vectors_balanced COMMAND run_vectors_balanced --db "${MLKEM_DB}"
         --out "${CMAKE_BINARY_DIR}/vectors_balanced.md")
# KPI measured and checked against kpi_budgets.json; output kept in the build tree.
add_test(NAME kpi_budgets COMMAND ${MLKEM_KPI_CMD}
         --out-md "${CMAKE_BINARY_DIR}/KPI.md" --out-json "${CMAKE_BINARY_DIR}/kpi.json")
set_tests_properties(kpi_budgets PROPERTIES TIMEOUT 3600 RUN_SERIAL TRUE LABELS kpi)
add_test(NAME vectors_secure COMMAND run_vectors_secure --db "${MLKEM_DB}"
         --out "${CMAKE_BINARY_DIR}/vectors_secure.md")
set_tests_properties(vectors_recompute vectors_balanced vectors_secure PROPERTIES TIMEOUT 1800 LABELS vectors)
add_test(NAME fault_sim_baseline COMMAND fault_sim_baseline --out "${CMAKE_BINARY_DIR}/fault_sim_baseline.md")
add_test(NAME fault_sim_secure COMMAND fault_sim_secure --out "${CMAKE_BINARY_DIR}/fault_sim_secure.md")
set_tests_properties(fault_sim_baseline fault_sim_secure PROPERTIES LABELS fault)
if(MLKEM_CT)
  add_test(NAME ct_check COMMAND "${MLKEM_VALGRIND}" -q --error-exitcode=1 $<TARGET_FILE:ct_check>)
  # Negative control: rho left marked secret, so memcheck must report the
  # rejection sampling. Shows the check can see secret-dependent branches.
  add_test(NAME ct_sanity COMMAND "${MLKEM_VALGRIND}" -q --error-exitcode=1 $<TARGET_FILE:ct_sanity>)
  set_tests_properties(ct_sanity PROPERTIES WILL_FAIL TRUE)
  # The secure build must stay constant-time too.
  add_test(NAME ct_check_secure COMMAND "${MLKEM_VALGRIND}" -q --error-exitcode=1 $<TARGET_FILE:ct_check_secure>)
  set_tests_properties(ct_check ct_sanity ct_check_secure PROPERTIES LABELS ct TIMEOUT 1800)
endif()
