# Low-memory post-quantum library (ML-KEM and ML-DSA): library, unit tests,
# vector runners, KPI report, fault simulation and constant-time checks. Same commands on Linux, Windows and in CI:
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
project(pqc LANGUAGES C)


option(PQC_WERROR "Treat warnings as errors in the library and tests" ON)
option(PQC_SYSTEM_SQLITE "Link the system SQLite instead of third_party/sqlite" OFF)
set(PQC_KPI_ITERS 2000 CACHE STRING "Timed calls per operation in the KPI benchmark")
set(PQC_MLKEM_DB_XZ "${CMAKE_CURRENT_SOURCE_DIR}/../testvectors/mlkem/mlkem_vectors.sqlite.xz"
    CACHE FILEPATH "Compressed ML-KEM test-vector database")
set(PQC_MLDSA_DB_XZ "${CMAKE_CURRENT_SOURCE_DIR}/../testvectors/mldsa/mldsa_vectors.sqlite.xz"
    CACHE FILEPATH "Compressed ML-DSA test-vector database")
set(PQC_MLDSA_ACCUMULATED 100 CACHE STRING
    "Iterations of CCTV's ML-DSA accumulated test in CTest (100 or 10000; 0 = skip)")

find_package(Python3 3.8 REQUIRED COMPONENTS Interpreter)

# Test-vector databases, unpacked with Python's lzma (no xz needed).
set(PQC_MLKEM_DB "${CMAKE_BINARY_DIR}/mlkem_vectors.sqlite")
set(PQC_MLDSA_DB "${CMAKE_BINARY_DIR}/mldsa_vectors.sqlite")
add_custom_command(OUTPUT "${PQC_MLKEM_DB}"
  COMMAND Python3::Interpreter -I "${CMAKE_CURRENT_SOURCE_DIR}/tools/unpack_db.py"
          "${PQC_MLKEM_DB_XZ}" "${PQC_MLKEM_DB}"
  DEPENDS "${PQC_MLKEM_DB_XZ}" tools/unpack_db.py
  COMMENT "Unpacking the ML-KEM test-vector database")
add_custom_command(OUTPUT "${PQC_MLDSA_DB}"
  COMMAND Python3::Interpreter -I "${CMAKE_CURRENT_SOURCE_DIR}/tools/unpack_db.py"
          "${PQC_MLDSA_DB_XZ}" "${PQC_MLDSA_DB}"
  DEPENDS "${PQC_MLDSA_DB_XZ}" tools/unpack_db.py
  COMMENT "Unpacking the ML-DSA test-vector database")
add_custom_target(vectors_db ALL DEPENDS "${PQC_MLKEM_DB}" "${PQC_MLDSA_DB}")

# Cross build for Cortex-M (preset m4-qemu): firmware and QEMU tests only.
if(CMAKE_CROSSCOMPILING)
  enable_testing()
  add_subdirectory(target)
  return()
endif()

# ------------------------------------------------------------------ flags
if(MSVC AND NOT CMAKE_C_COMPILER_ID STREQUAL "Clang")
  set(PQC_IS_MSVC ON)
endif()
if(CMAKE_C_COMPILER_FRONTEND_VARIANT STREQUAL "MSVC")
  set(PQC_MSVC_DRIVER ON) # cl.exe or clang-cl
endif()

if(PQC_MSVC_DRIVER)
  set(PQC_OPT /O1)
  set(PQC_WARN /W3)
  if(PQC_WERROR AND NOT PQC_IS_MSVC)
    list(APPEND PQC_WARN /WX)
  endif()
  set(PQC_STD "")
  set(PQC_STACK_USAGE "")
else()
  set(PQC_OPT -Os)
  set(PQC_WARN -Wall -Wextra -Wpedantic -Wshadow)
  if(PQC_WERROR)
    list(APPEND PQC_WARN -Werror)
  endif()
  set(PQC_STD -std=c99)
  set(PQC_STACK_USAGE -fstack-usage)
endif()
if(PQC_IS_MSVC)
  set(PQC_STD /std:c11) # MSVC has no C99 switch; the code is C99
endif()
set(PQC_CFLAGS ${PQC_OPT} ${PQC_STD} ${PQC_WARN} ${PQC_STACK_USAGE})
string(REPLACE ";" " " PQC_CFLAGS_STR "${PQC_CFLAGS}")

function(pqc_target t)
  target_compile_options(${t} PRIVATE ${PQC_CFLAGS})
  target_include_directories(${t} PRIVATE include src/common src/mlkem src/mldsa tests)
  if(WIN32)
    target_compile_definitions(${t} PRIVATE _CRT_SECURE_NO_WARNINGS)
  endif()
endfunction()

# ---------------------------------------------------------------- library
# src/common (Keccak, helpers) is shared by every algorithm. For ML-KEM,
# arith.c is shared by the parameter sets and mlkem.c is compiled once per
# parameter set and build mode: rec (recompute, default), bal (balanced) and
# sec (secure: recompute with every countermeasure of src/mlkem/secure.h).
# ML-DSA follows the same pattern: mldsa_shared.c (NTT, mu) once, mldsa.c
# per parameter set and mode (src/mldsa/mldsa_secure.h for sec).
add_library(pqc_common OBJECT src/common/fips202.c src/common/pqc_common.c)
pqc_target(pqc_common)
add_library(mlkem_arith OBJECT src/mlkem/arith.c)
pqc_target(mlkem_arith)
add_library(mldsa_shared OBJECT src/mldsa/mldsa_shared.c)
pqc_target(mldsa_shared)
set(PQC_MLDSA_SETS 44 65 87)

set(PQC_MLKEM_SETS 512 768 1024)
set(PQC_MLKEM_K_512 2)
set(PQC_MLKEM_K_768 3)
set(PQC_MLKEM_K_1024 4)
# rec2 and sec2 are the ML-DSA V2 builds (MLDSA_VERSION=2: lower signing
# stack, byte-identical output); their ML-KEM part is the rec / sec objects.
foreach(mode rec bal sec rec2 sec2)
  set(objs $<TARGET_OBJECTS:pqc_common> $<TARGET_OBJECTS:mlkem_arith>)
  set(r 1)
  set(sec 0)
  set(ver 1)
  set(kmode ${mode})
  if(mode STREQUAL "bal")
    set(r 0)
  elseif(mode STREQUAL "sec")
    set(sec 1)
  elseif(mode STREQUAL "rec2")
    set(ver 2)
    set(kmode rec)
  elseif(mode STREQUAL "sec2")
    set(sec 1)
    set(ver 2)
    set(kmode sec)
  endif()
  foreach(ps ${PQC_MLKEM_SETS})
    if(ver EQUAL 1)
      add_library(mlkem${ps}_${mode} OBJECT src/mlkem/mlkem.c)
      pqc_target(mlkem${ps}_${mode})
      target_compile_definitions(mlkem${ps}_${mode} PRIVATE MLKEM_K=${PQC_MLKEM_K_${ps}}
                                 MLKEM_RECOMPUTE_R=${r} MLKEM_SECURE=${sec})
    endif()
    list(APPEND objs $<TARGET_OBJECTS:mlkem${ps}_${kmode}>)
  endforeach()
  list(APPEND objs $<TARGET_OBJECTS:mldsa_shared>)
  foreach(ps ${PQC_MLDSA_SETS})
    add_library(mldsa${ps}_${mode} OBJECT src/mldsa/mldsa.c)
    pqc_target(mldsa${ps}_${mode})
    target_compile_definitions(mldsa${ps}_${mode} PRIVATE MLDSA_PS=${ps}
                               MLDSA_RECOMPUTE=${r} MLDSA_SECURE=${sec} MLDSA_VERSION=${ver})
    list(APPEND objs $<TARGET_OBJECTS:mldsa${ps}_${mode}>)
  endforeach()
  set(PQC_OBJS_${mode} ${objs})
endforeach()

# The libraries: pqc (default), pqc_balanced and pqc_secure, with ML-DSA V1;
# pqc_v2 and pqc_v2_secure, the same with ML-DSA V2. The old names mlkem,
# mlkem_balanced and mlkem_secure are kept as aliases.
add_library(pqc STATIC ${PQC_OBJS_rec})
add_library(pqc_balanced STATIC ${PQC_OBJS_bal})
add_library(pqc_secure STATIC ${PQC_OBJS_sec})
add_library(pqc_v2 STATIC ${PQC_OBJS_rec2})
add_library(pqc_v2_secure STATIC ${PQC_OBJS_sec2})
add_library(mlkem ALIAS pqc)
add_library(mlkem_balanced ALIAS pqc_balanced)
add_library(mlkem_secure ALIAS pqc_secure)
foreach(l pqc pqc_balanced pqc_secure pqc_v2 pqc_v2_secure)
  set_target_properties(${l} PROPERTIES LINKER_LANGUAGE C)
  target_include_directories(${l} PUBLIC include)
endforeach()

# ------------------------------------------------------------ test support
if(PQC_SYSTEM_SQLITE)
  find_package(SQLite3 REQUIRED)
  add_library(pqc_sqlite ALIAS SQLite::SQLite3)
else()
  add_library(pqc_sqlite_lib STATIC third_party/sqlite/sqlite3.c)
  # SYSTEM: sqlite3.h uses __int64 on Windows, which -Wpedantic would flag.
  target_include_directories(pqc_sqlite_lib SYSTEM PUBLIC third_party/sqlite)
  target_compile_definitions(pqc_sqlite_lib PRIVATE
    SQLITE_THREADSAFE=0 SQLITE_OMIT_LOAD_EXTENSION SQLITE_DEFAULT_MEMSTATUS=0)
  if(PQC_MSVC_DRIVER)
    target_compile_options(pqc_sqlite_lib PRIVATE /O2 /w)
  else()
    target_compile_options(pqc_sqlite_lib PRIVATE -O2 -w)
  endif()
  if(UNIX)
    target_link_libraries(pqc_sqlite_lib PUBLIC m)
  endif()
  add_library(pqc_sqlite ALIAS pqc_sqlite_lib)
endif()

add_library(pqc_testplat STATIC tests/platform.c)
pqc_target(pqc_testplat)
if(WIN32 AND NOT PQC_MSVC_DRIVER)
  # windows.h uses C11 anonymous unions; this file only.
  target_compile_options(pqc_testplat PRIVATE -Wno-pedantic)
endif()
if(UNIX)
  set(THREADS_PREFER_PTHREAD_FLAG ON)
  find_package(Threads REQUIRED)
  target_link_libraries(pqc_testplat PUBLIC Threads::Threads)
endif()

# Platform hooks for the secure build: test programs only (predictable RNG).
# pqc_secure itself does not link them; a product provides its own
# pqc_platform_random32 and pqc_platform_fault (include/pqc_platform.h).
add_library(pqc_test_hooks STATIC tests/hooks.c)
pqc_target(pqc_test_hooks)

# ---------------------------------------------------------------- TESTAPP
# A small application on top of the library: a few embedded known-answer
# vectors per algorithm, no database (testapp/README.md). One executable per
# library variant; it provides its own platform hooks, as a product would.
foreach(variant "testapp;pqc;recompute" "testapp_balanced;pqc_balanced;balanced"
                "testapp_secure;pqc_secure;secure" "testapp_v2;pqc_v2;recompute-v2"
                "testapp_v2_secure;pqc_v2_secure;secure-v2")
  list(GET variant 0 exe)
  list(GET variant 1 lib)
  list(GET variant 2 name)
  add_executable(${exe} testapp/testapp.c testapp/sha3_ref.c testapp/testapp_platform.c)
  # Public headers only (from the library target): no internal include paths.
  target_compile_options(${exe} PRIVATE ${PQC_CFLAGS})
  if(WIN32)
    target_compile_definitions(${exe} PRIVATE _CRT_SECURE_NO_WARNINGS)
  endif()
  target_compile_definitions(${exe} PRIVATE TESTAPP_VARIANT="${name}")
  target_link_libraries(${exe} PRIVATE ${lib})
  add_test(NAME ${exe} COMMAND ${exe})
  set_tests_properties(${exe} PROPERTIES LABELS testapp TIMEOUT 300)
endforeach()

# ------------------------------------------------------------------ tests
add_executable(unit_tests tests/unit_tests.c $<TARGET_OBJECTS:pqc_common> $<TARGET_OBJECTS:mlkem_arith>)
pqc_target(unit_tests)

# ML-DSA unit tests: the rounding functions are static in mldsa.c, so
# tests/mldsa_field.c includes it once per gamma2 (44 and 65).
foreach(ps 44 65)
  add_library(mldsa_field${ps} OBJECT tests/mldsa_field.c)
  pqc_target(mldsa_field${ps})
  target_compile_definitions(mldsa_field${ps} PRIVATE MLDSA_PS=${ps})
endforeach()
add_executable(unit_tests_mldsa tests/unit_tests_mldsa.c $<TARGET_OBJECTS:pqc_common>
               $<TARGET_OBJECTS:mldsa_shared> $<TARGET_OBJECTS:mldsa_field44>
               $<TARGET_OBJECTS:mldsa_field65>)
pqc_target(unit_tests_mldsa)

foreach(variant "run_vectors_mldsa;pqc;recompute" "run_vectors_mldsa_balanced;pqc_balanced;balanced"
                "run_vectors_mldsa_secure;pqc_secure;secure"
                "run_vectors_mldsa_v2;pqc_v2;recompute-v2"
                "run_vectors_mldsa_v2_secure;pqc_v2_secure;secure-v2")
  list(GET variant 0 exe)
  list(GET variant 1 lib)
  list(GET variant 2 mode)
  add_executable(${exe} tests/run_vectors_mldsa.c)
  pqc_target(${exe})
  target_compile_definitions(${exe} PRIVATE MODE_NAME="${mode}")
  target_link_libraries(${exe} PRIVATE ${lib} pqc_sqlite pqc_testplat)
  if(lib MATCHES "secure$")
    target_link_libraries(${exe} PRIVATE pqc_test_hooks)
  endif()
endforeach()

foreach(variant "run_vectors;pqc;recompute" "run_vectors_balanced;pqc_balanced;balanced"
                "run_vectors_secure;pqc_secure;secure"
                "kpi_bench;pqc;recompute" "kpi_bench_balanced;pqc_balanced;balanced"
                "kpi_bench_secure;pqc_secure;secure")
  list(GET variant 0 exe)
  list(GET variant 1 lib)
  list(GET variant 2 mode)
  if(exe MATCHES "^run_vectors")
    add_executable(${exe} tests/run_vectors.c)
    target_link_libraries(${exe} PRIVATE pqc_sqlite)
  else()
    add_executable(${exe} tests/kpi_bench.c)
    target_compile_definitions(${exe} PRIVATE KPI_CFLAGS="${PQC_CFLAGS_STR}")
  endif()
  pqc_target(${exe})
  target_compile_definitions(${exe} PRIVATE MODE_NAME="${mode}")
  target_link_libraries(${exe} PRIVATE ${lib} pqc_testplat)
  if(lib STREQUAL "pqc_secure")
    target_link_libraries(${exe} PRIVATE pqc_test_hooks)
  endif()
endforeach()

foreach(variant "kpi_bench_mldsa;pqc;recompute" "kpi_bench_mldsa_balanced;pqc_balanced;balanced"
                "kpi_bench_mldsa_secure;pqc_secure;secure"
                "kpi_bench_mldsa_v2;pqc_v2;recompute-v2"
                "kpi_bench_mldsa_v2_secure;pqc_v2_secure;secure-v2")
  list(GET variant 0 exe)
  list(GET variant 1 lib)
  list(GET variant 2 mode)
  add_executable(${exe} tests/kpi_bench_mldsa.c)
  pqc_target(${exe})
  target_compile_definitions(${exe} PRIVATE MODE_NAME="${mode}" KPI_CFLAGS="${PQC_CFLAGS_STR}")
  target_link_libraries(${exe} PRIVATE ${lib} pqc_testplat)
  if(lib MATCHES "secure$")
    target_link_libraries(${exe} PRIVATE pqc_test_hooks)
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
  add_executable(${exe} tests/fault_sim.c src/mlkem/mlkem.c tests/hooks.c
                 $<TARGET_OBJECTS:pqc_common> $<TARGET_OBJECTS:mlkem_arith>)
  pqc_target(${exe})
  target_compile_definitions(${exe} PRIVATE MLKEM_K=3 MLKEM_SECURE=${sec} MLKEM_FAULT_SIM FS_SECURE=${sec})
endforeach()

# Fault-injection simulation for ML-DSA-65, same scheme, V1 and V2.
foreach(ver 1 2)
  if(ver EQUAL 2)
    set(vs "_v2")
  else()
    set(vs "")
  endif()
  foreach(sec 0 1)
    if(sec)
      set(exe fault_sim_mldsa${vs}_secure)
    else()
      set(exe fault_sim_mldsa${vs}_baseline)
    endif()
    add_executable(${exe} tests/fault_sim_mldsa.c src/mldsa/mldsa.c tests/hooks.c
                   $<TARGET_OBJECTS:pqc_common> $<TARGET_OBJECTS:mldsa_shared>)
    pqc_target(${exe})
    target_compile_definitions(${exe} PRIVATE MLDSA_PS=65 MLDSA_SECURE=${sec} MLDSA_VERSION=${ver}
                               MLDSA_FAULT_SIM FS_SECURE=${sec})
  endforeach()
endforeach()

# --------------------------------------------------- constant-time check
# Valgrind memcheck: Linux (and other Valgrind platforms) only.
find_program(PQC_VALGRIND valgrind)
include(CheckIncludeFile)
check_include_file(valgrind/memcheck.h PQC_HAVE_MEMCHECK_H)
if(PQC_VALGRIND AND PQC_HAVE_MEMCHECK_H AND NOT WIN32)
  set(PQC_CT ON)
  foreach(kind ct sanity secure)
    set(objs "")
    foreach(ps ${PQC_MLKEM_SETS})
      add_library(mlkem${ps}_${kind} OBJECT src/mlkem/mlkem.c)
      pqc_target(mlkem${ps}_${kind})
      target_compile_options(mlkem${ps}_${kind} PRIVATE -g) # shipped -Os, plus debug info
      target_compile_definitions(mlkem${ps}_${kind} PRIVATE MLKEM_CT_TEST MLKEM_K=${PQC_MLKEM_K_${ps}})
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
    add_executable(${exe} tests/ct_check.c src/common/fips202.c src/common/pqc_common.c
                   src/mlkem/arith.c ${objs})
    pqc_target(${exe})
    target_compile_options(${exe} PRIVATE -g)
    target_compile_definitions(${exe} PRIVATE MLKEM_CT_TEST)
  endforeach()
  # ML-DSA: same three programs, plus the V2 library and V2 secure build.
  foreach(kind ct sanity secure ct2 secure2)
    set(objs "")
    foreach(ps ${PQC_MLDSA_SETS})
      add_library(mldsa${ps}_${kind} OBJECT src/mldsa/mldsa.c)
      pqc_target(mldsa${ps}_${kind})
      target_compile_options(mldsa${ps}_${kind} PRIVATE -g)
      target_compile_definitions(mldsa${ps}_${kind} PRIVATE PQC_CT_TEST MLDSA_PS=${ps})
      if(kind STREQUAL "sanity")
        target_compile_definitions(mldsa${ps}_${kind} PRIVATE PQC_CT_NO_DECLASSIFY)
      elseif(kind STREQUAL "secure")
        target_compile_definitions(mldsa${ps}_${kind} PRIVATE MLDSA_SECURE=1)
      elseif(kind STREQUAL "ct2")
        target_compile_definitions(mldsa${ps}_${kind} PRIVATE MLDSA_VERSION=2)
      elseif(kind STREQUAL "secure2")
        target_compile_definitions(mldsa${ps}_${kind} PRIVATE MLDSA_SECURE=1 MLDSA_VERSION=2)
      endif()
      list(APPEND objs $<TARGET_OBJECTS:mldsa${ps}_${kind}>)
    endforeach()
    if(kind STREQUAL "ct")
      set(exe ct_check_mldsa)
    elseif(kind STREQUAL "ct2")
      set(exe ct_check_mldsa_v2)
    elseif(kind STREQUAL "secure")
      set(exe ct_check_mldsa_secure)
      list(APPEND objs tests/hooks.c)
    elseif(kind STREQUAL "secure2")
      set(exe ct_check_mldsa_v2_secure)
      list(APPEND objs tests/hooks.c)
    else()
      set(exe ct_sanity_mldsa)
    endif()
    add_executable(${exe} tests/ct_check_mldsa.c src/common/fips202.c src/common/pqc_common.c
                   src/mldsa/mldsa_shared.c ${objs})
    pqc_target(${exe})
    target_compile_options(${exe} PRIVATE -g)
    target_compile_definitions(${exe} PRIVATE PQC_CT_TEST)
  endforeach()
else()
  set(PQC_CT OFF)
  message(STATUS "Valgrind not available: constant-time check skipped on this platform")
endif()

# ------------------------------------------------------------- KPI inputs
# Cortex-M4 cross-compile uses clang's Arm target (compiled, never run).
find_program(PQC_ARM_CLANG NAMES clang clang-20 clang-19 clang-18 clang-17)
if(PQC_ARM_CLANG)
  get_filename_component(_clang_dir "${PQC_ARM_CLANG}" DIRECTORY)
endif()
find_program(PQC_OBJDUMP
  NAMES llvm-objdump llvm-objdump-20 llvm-objdump-19 llvm-objdump-18 llvm-objdump-17
  HINTS "${_clang_dir}")

set(_host_objs "")
foreach(mode rec bal sec)
  foreach(ps ${PQC_MLKEM_SETS})
    string(APPEND _host_objs "    \"${mode}_${ps}\": \"$<JOIN:$<TARGET_OBJECTS:mlkem${ps}_${mode}>,>\",\n")
  endforeach()
endforeach()
foreach(mode rec bal sec rec2 sec2)
  foreach(ps ${PQC_MLDSA_SETS})
    string(APPEND _host_objs "    \"mldsa_${mode}_${ps}\": \"$<JOIN:$<TARGET_OBJECTS:mldsa${ps}_${mode}>,>\",\n")
  endforeach()
endforeach()
file(GENERATE OUTPUT "${CMAKE_BINARY_DIR}/kpi_inputs.json" CONTENT "{
  \"source_dir\": \"${CMAKE_CURRENT_SOURCE_DIR}\",
  \"build_dir\": \"${CMAKE_BINARY_DIR}\",
  \"cflags\": \"${PQC_CFLAGS_STR}\",
  \"compiler\": \"${CMAKE_C_COMPILER_ID} ${CMAKE_C_COMPILER_VERSION}\",
  \"system\": \"${CMAKE_SYSTEM_NAME} ${CMAKE_SYSTEM_PROCESSOR}\",
  \"arm_clang\": \"${PQC_ARM_CLANG}\",
  \"objdump\": \"${PQC_OBJDUMP}\",
  \"bench\": {
    \"recompute\": \"$<TARGET_FILE:kpi_bench>\",
    \"balanced\": \"$<TARGET_FILE:kpi_bench_balanced>\",
    \"secure\": \"$<TARGET_FILE:kpi_bench_secure>\"
  },
  \"bench_mldsa\": {
    \"recompute\": \"$<TARGET_FILE:kpi_bench_mldsa>\",
    \"balanced\": \"$<TARGET_FILE:kpi_bench_mldsa_balanced>\",
    \"secure\": \"$<TARGET_FILE:kpi_bench_mldsa_secure>\",
    \"recompute-v2\": \"$<TARGET_FILE:kpi_bench_mldsa_v2>\",
    \"secure-v2\": \"$<TARGET_FILE:kpi_bench_mldsa_v2_secure>\"
  },
  \"host_objects\": {
${_host_objs}    \"mldsa_common\": \"$<JOIN:$<TARGET_OBJECTS:mldsa_shared>,;>\",
    \"common\": \"$<JOIN:$<TARGET_OBJECTS:pqc_common>;$<TARGET_OBJECTS:mlkem_arith>,;>\"
  }
}
")

set(PQC_KPI_CMD Python3::Interpreter -I "${CMAKE_CURRENT_SOURCE_DIR}/tools/kpi_report.py"
    --manifest "${CMAKE_BINARY_DIR}/kpi_inputs.json"
    --budgets "${CMAKE_CURRENT_SOURCE_DIR}/kpi_budgets.json"
    --iterations ${PQC_KPI_ITERS})

# `kpi`: writes report/KPI.md and report/kpi.json in the source tree.
add_custom_target(kpi
  COMMAND ${PQC_KPI_CMD} --out-md "${CMAKE_CURRENT_SOURCE_DIR}/report/KPI.md"
          --out-json "${CMAKE_CURRENT_SOURCE_DIR}/report/kpi.json"
  DEPENDS kpi_bench kpi_bench_balanced kpi_bench_secure kpi_bench_mldsa kpi_bench_mldsa_balanced
          kpi_bench_mldsa_secure kpi_bench_mldsa_v2 kpi_bench_mldsa_v2_secure
          pqc pqc_balanced pqc_secure pqc_v2 pqc_v2_secure
  USES_TERMINAL)

# `report`: everything, writes report/REPORT.md (runs `kpi` first).
set(_ct_args "")
if(PQC_CT)
  set(_ct_args --valgrind "${PQC_VALGRIND}" --ct-check $<TARGET_FILE:ct_check>
               --ct-sanity $<TARGET_FILE:ct_sanity> --ct-check-secure $<TARGET_FILE:ct_check_secure>
               --mldsa-ct-check $<TARGET_FILE:ct_check_mldsa>
               --mldsa-ct-sanity $<TARGET_FILE:ct_sanity_mldsa>
               --mldsa-ct-check-secure $<TARGET_FILE:ct_check_mldsa_secure>
               --mldsa-v2-ct-check $<TARGET_FILE:ct_check_mldsa_v2>
               --mldsa-v2-ct-check-secure $<TARGET_FILE:ct_check_mldsa_v2_secure>)
endif()
add_custom_target(report
  COMMAND Python3::Interpreter -I "${CMAKE_CURRENT_SOURCE_DIR}/tools/make_report.py"
          --unit-tests $<TARGET_FILE:unit_tests>
          --run-vectors $<TARGET_FILE:run_vectors>
          --run-vectors-balanced $<TARGET_FILE:run_vectors_balanced>
          --run-vectors-secure $<TARGET_FILE:run_vectors_secure>
          --fault-sim $<TARGET_FILE:fault_sim_baseline> $<TARGET_FILE:fault_sim_secure>
          ${_ct_args}
          --db "${PQC_MLKEM_DB}" --manifest "${CMAKE_BINARY_DIR}/kpi_inputs.json"
          --out "${CMAKE_CURRENT_SOURCE_DIR}/report/REPORT.md"
          --mldsa-unit-tests $<TARGET_FILE:unit_tests_mldsa>
          --mldsa-run-vectors $<TARGET_FILE:run_vectors_mldsa> $<TARGET_FILE:run_vectors_mldsa_balanced>
                              $<TARGET_FILE:run_vectors_mldsa_secure>
          --mldsa-fault-sim $<TARGET_FILE:fault_sim_mldsa_baseline> $<TARGET_FILE:fault_sim_mldsa_secure>
          --mldsa-v2-run-vectors $<TARGET_FILE:run_vectors_mldsa_v2> $<TARGET_FILE:run_vectors_mldsa_v2_secure>
          --mldsa-v2-fault-sim $<TARGET_FILE:fault_sim_mldsa_v2_baseline> $<TARGET_FILE:fault_sim_mldsa_v2_secure>
          --mldsa-db "${PQC_MLDSA_DB}" --mldsa-accumulated ${PQC_MLDSA_ACCUMULATED}
  DEPENDS kpi unit_tests run_vectors run_vectors_balanced run_vectors_secure
          fault_sim_baseline fault_sim_secure vectors_db
          unit_tests_mldsa run_vectors_mldsa run_vectors_mldsa_balanced run_vectors_mldsa_secure
          fault_sim_mldsa_baseline fault_sim_mldsa_secure run_vectors_mldsa_v2
          run_vectors_mldsa_v2_secure fault_sim_mldsa_v2_baseline fault_sim_mldsa_v2_secure
  USES_TERMINAL)

# ------------------------------------------------------------------ CTest
enable_testing()
add_test(NAME unit_tests COMMAND unit_tests)
add_test(NAME vectors_recompute COMMAND run_vectors --db "${PQC_MLKEM_DB}"
         --out "${CMAKE_BINARY_DIR}/vectors_recompute.md")
add_test(NAME vectors_balanced COMMAND run_vectors_balanced --db "${PQC_MLKEM_DB}"
         --out "${CMAKE_BINARY_DIR}/vectors_balanced.md")
# KPI measured and checked against kpi_budgets.json; output kept in the build tree.
add_test(NAME kpi_budgets COMMAND ${PQC_KPI_CMD}
         --out-md "${CMAKE_BINARY_DIR}/KPI.md" --out-json "${CMAKE_BINARY_DIR}/kpi.json")
set_tests_properties(kpi_budgets PROPERTIES TIMEOUT 3600 RUN_SERIAL TRUE LABELS kpi)
add_test(NAME vectors_secure COMMAND run_vectors_secure --db "${PQC_MLKEM_DB}"
         --out "${CMAKE_BINARY_DIR}/vectors_secure.md")
set_tests_properties(vectors_recompute vectors_balanced vectors_secure PROPERTIES TIMEOUT 1800 LABELS vectors)
add_test(NAME fault_sim_baseline COMMAND fault_sim_baseline --out "${CMAKE_BINARY_DIR}/fault_sim_baseline.md")
add_test(NAME fault_sim_secure COMMAND fault_sim_secure --out "${CMAKE_BINARY_DIR}/fault_sim_secure.md")
set_tests_properties(fault_sim_baseline fault_sim_secure PROPERTIES LABELS fault)

# ML-DSA
add_test(NAME unit_tests_mldsa COMMAND unit_tests_mldsa)
set_tests_properties(unit_tests_mldsa PROPERTIES LABELS mldsa)
add_test(NAME mldsa_vectors_recompute COMMAND run_vectors_mldsa --db "${PQC_MLDSA_DB}"
         --accumulated ${PQC_MLDSA_ACCUMULATED} --out "${CMAKE_BINARY_DIR}/mldsa_vectors_recompute.md")
add_test(NAME mldsa_vectors_balanced COMMAND run_vectors_mldsa_balanced --db "${PQC_MLDSA_DB}"
         --accumulated 100 --out "${CMAKE_BINARY_DIR}/mldsa_vectors_balanced.md")
add_test(NAME mldsa_vectors_secure COMMAND run_vectors_mldsa_secure --db "${PQC_MLDSA_DB}"
         --accumulated 100 --out "${CMAKE_BINARY_DIR}/mldsa_vectors_secure.md")
add_test(NAME mldsa_vectors_recompute_v2 COMMAND run_vectors_mldsa_v2 --db "${PQC_MLDSA_DB}"
         --accumulated ${PQC_MLDSA_ACCUMULATED} --out "${CMAKE_BINARY_DIR}/mldsa_vectors_recompute-v2.md")
add_test(NAME mldsa_vectors_secure_v2 COMMAND run_vectors_mldsa_v2_secure --db "${PQC_MLDSA_DB}"
         --accumulated 100 --out "${CMAKE_BINARY_DIR}/mldsa_vectors_secure-v2.md")
set_tests_properties(mldsa_vectors_recompute mldsa_vectors_balanced mldsa_vectors_secure
                     mldsa_vectors_recompute_v2 mldsa_vectors_secure_v2
                     PROPERTIES TIMEOUT 3600 LABELS "vectors;mldsa")
add_test(NAME fault_sim_mldsa_baseline COMMAND fault_sim_mldsa_baseline
         --out "${CMAKE_BINARY_DIR}/fault_sim_mldsa_baseline.md")
add_test(NAME fault_sim_mldsa_secure COMMAND fault_sim_mldsa_secure
         --out "${CMAKE_BINARY_DIR}/fault_sim_mldsa_secure.md")
add_test(NAME fault_sim_mldsa_v2_baseline COMMAND fault_sim_mldsa_v2_baseline
         --out "${CMAKE_BINARY_DIR}/fault_sim_mldsa_v2_baseline.md")
add_test(NAME fault_sim_mldsa_v2_secure COMMAND fault_sim_mldsa_v2_secure
         --out "${CMAKE_BINARY_DIR}/fault_sim_mldsa_v2_secure.md")
set_tests_properties(fault_sim_mldsa_baseline fault_sim_mldsa_secure fault_sim_mldsa_v2_baseline
                     fault_sim_mldsa_v2_secure PROPERTIES LABELS "fault;mldsa")
if(PQC_CT)
  add_test(NAME ct_check COMMAND "${PQC_VALGRIND}" -q --error-exitcode=1 $<TARGET_FILE:ct_check>)
  # Negative control: rho left marked secret, so memcheck must report the
  # rejection sampling. Shows the check can see secret-dependent branches.
  add_test(NAME ct_sanity COMMAND "${PQC_VALGRIND}" -q --error-exitcode=1 $<TARGET_FILE:ct_sanity>)
  set_tests_properties(ct_sanity PROPERTIES WILL_FAIL TRUE)
  # The secure build must stay constant-time too.
  add_test(NAME ct_check_secure COMMAND "${PQC_VALGRIND}" -q --error-exitcode=1 $<TARGET_FILE:ct_check_secure>)
  set_tests_properties(ct_check ct_sanity ct_check_secure PROPERTIES LABELS ct TIMEOUT 1800)
  add_test(NAME ct_check_mldsa COMMAND "${PQC_VALGRIND}" -q --error-exitcode=1 $<TARGET_FILE:ct_check_mldsa>)
  # Negative control: no declassification, so the rejection branches must be reported.
  add_test(NAME ct_sanity_mldsa COMMAND "${PQC_VALGRIND}" -q --error-exitcode=1 $<TARGET_FILE:ct_sanity_mldsa>)
  set_tests_properties(ct_sanity_mldsa PROPERTIES WILL_FAIL TRUE)
  add_test(NAME ct_check_mldsa_secure COMMAND "${PQC_VALGRIND}" -q --error-exitcode=1 $<TARGET_FILE:ct_check_mldsa_secure>)
  add_test(NAME ct_check_mldsa_v2 COMMAND "${PQC_VALGRIND}" -q --error-exitcode=1 $<TARGET_FILE:ct_check_mldsa_v2>)
  add_test(NAME ct_check_mldsa_v2_secure COMMAND "${PQC_VALGRIND}" -q --error-exitcode=1 $<TARGET_FILE:ct_check_mldsa_v2_secure>)
  set_tests_properties(ct_check_mldsa ct_sanity_mldsa ct_check_mldsa_secure ct_check_mldsa_v2
                       ct_check_mldsa_v2_secure PROPERTIES LABELS "ct;mldsa" TIMEOUT 1800)
endif()
