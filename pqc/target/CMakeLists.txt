# Cortex-M4 firmware and QEMU tests (preset m4-qemu). Included from the
# top-level CMakeLists.txt when cross-compiling with cmake/arm-none-eabi.cmake.
#
#   cmake --preset m4-qemu && cmake --build --preset m4-qemu && ctest --preset m4-qemu
set(PQC_QEMU_MACHINE mps2-an386 CACHE STRING "QEMU machine (Cortex-M4)")
set(PQC_QEMU_SAMPLE 0 CACHE STRING
    "Run every Nth database vector under QEMU (0 or 1 = all)")
find_program(PQC_QEMU qemu-system-arm)

set(FW_CPU -mcpu=cortex-m4 -mthumb -mfloat-abi=soft)
set(FW_OPT -Os)
set(FW_WARN -Wall -Wextra -Wpedantic -Wshadow)
if(PQC_WERROR)
  list(APPEND FW_WARN -Werror)
endif()
set(FW_CFLAGS ${FW_CPU} ${FW_OPT} -std=c99 ${FW_WARN} -ffunction-sections -fdata-sections
              -fstack-usage)
string(REPLACE ";" " " FW_CFLAGS_STR "${FW_CFLAGS}")

function(fw_target t)
  target_compile_options(${t} PRIVATE ${FW_CFLAGS})
  target_include_directories(${t} PRIVATE ${PROJECT_SOURCE_DIR}/include
                             ${PROJECT_SOURCE_DIR}/src/common ${PROJECT_SOURCE_DIR}/src/mlkem
                             ${PROJECT_SOURCE_DIR}/src/mldsa ${CMAKE_CURRENT_SOURCE_DIR})
endfunction()

# Library objects, one per parameter set and mode, named so the linker map
# attributes code size to each part (fwlib_common, fwlib_rec_768, ...).
add_library(fwlib_common OBJECT ${PROJECT_SOURCE_DIR}/src/common/fips202.c ${PROJECT_SOURCE_DIR}/src/common/pqc_common.c
            ${PROJECT_SOURCE_DIR}/src/mlkem/arith.c)
fw_target(fwlib_common)
add_library(fwlib_mldsa_common OBJECT ${PROJECT_SOURCE_DIR}/src/mldsa/mldsa_shared.c)
fw_target(fwlib_mldsa_common)

set(_k_512 2)
set(_k_768 3)
set(_k_1024 4)
set(PQC_QEMU_TESTS "")
foreach(mode recompute balanced secure)
  set(sec 0)
  if(mode STREQUAL "recompute")
    set(r 1)
    set(m rec)
  elseif(mode STREQUAL "balanced")
    set(r 0)
    set(m bal)
  else() # secure: recompute mode with every countermeasure (src/mlkem/secure.h)
    set(r 1)
    set(m sec)
    set(sec 1)
  endif()
  set(objs $<TARGET_OBJECTS:fwlib_common>)
  foreach(ps 512 768 1024)
    add_library(fwlib_${m}_${ps} OBJECT ${PROJECT_SOURCE_DIR}/src/mlkem/mlkem.c)
    fw_target(fwlib_${m}_${ps})
    target_compile_definitions(fwlib_${m}_${ps} PRIVATE MLKEM_K=${_k_${ps}} MLKEM_RECOMPUTE_R=${r}
                               MLKEM_SECURE=${sec})
    list(APPEND objs $<TARGET_OBJECTS:fwlib_${m}_${ps}>)
  endforeach()
  list(APPEND objs $<TARGET_OBJECTS:fwlib_mldsa_common>)
  foreach(ps 44 65 87)
    add_library(fwlib_${m}_mldsa${ps} OBJECT ${PROJECT_SOURCE_DIR}/src/mldsa/mldsa.c)
    fw_target(fwlib_${m}_mldsa${ps})
    target_compile_definitions(fwlib_${m}_mldsa${ps} PRIVATE MLDSA_PS=${ps} MLDSA_RECOMPUTE=${r}
                               MLDSA_SECURE=${sec})
    list(APPEND objs $<TARGET_OBJECTS:fwlib_${m}_mldsa${ps}>)
  endforeach()

  # fw_<mode>: requests preloaded into memory (fast, QEMU); fw_<mode>_uart:
  # requests over the UART, as on a real board.
  foreach(link batch uart)
    if(link STREQUAL "batch")
      set(fw fw_${mode})
      set(sh 1)
    else()
      set(fw fw_${mode}_uart)
      set(sh 0)
    endif()
    add_executable(${fw} fw_main.c board_mps2.c startup.c ${objs})
    fw_target(${fw})
    target_compile_definitions(${fw} PRIVATE FW_MODE="${mode}" FW_CFLAGS="${FW_CFLAGS_STR}"
                               FW_LINK_BATCH=${sh} FW_LINK_NAME="${link}")
    set_target_properties(${fw} PROPERTIES SUFFIX ".elf"
                          RUNTIME_OUTPUT_DIRECTORY ${CMAKE_BINARY_DIR}
                          LINK_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/mps2_an386.ld)
    target_link_options(${fw} PRIVATE ${FW_CPU} -nostartfiles --specs=nano.specs --specs=nosys.specs
      -T${CMAKE_CURRENT_SOURCE_DIR}/mps2_an386.ld -Wl,--gc-sections
      -Wl,-Map=${CMAKE_BINARY_DIR}/${fw}.map -Wl,--print-memory-usage)
  endforeach()
  set(fw fw_${mode})

  if(PQC_QEMU)
    add_test(NAME qemu_${mode}
      COMMAND Python3::Interpreter -I ${PROJECT_SOURCE_DIR}/tools/qemu_runner.py
              --qemu "${PQC_QEMU}" --machine ${PQC_QEMU_MACHINE}
              --link batch --elf $<TARGET_FILE:${fw}> --map ${CMAKE_BINARY_DIR}/${fw}.map
              --db "${PQC_MLKEM_DB}" --sample ${PQC_QEMU_SAMPLE}
              --out-json ${CMAKE_BINARY_DIR}/qemu_${mode}.json
              --out-md ${CMAKE_BINARY_DIR}/qemu_${mode}.md)
    set_tests_properties(qemu_${mode} PROPERTIES TIMEOUT 7200 LABELS qemu)
    # The board path: same protocol over the UART, on a sample of vectors.
    add_test(NAME qemu_${mode}_uart
      COMMAND Python3::Interpreter -I ${PROJECT_SOURCE_DIR}/tools/qemu_runner.py
              --qemu "${PQC_QEMU}" --machine ${PQC_QEMU_MACHINE}
              --link uart --elf $<TARGET_FILE:fw_${mode}_uart> --db "${PQC_MLKEM_DB}" --sample 100
              --out-json ${CMAKE_BINARY_DIR}/qemu_${mode}_uart.json
              --out-md ${CMAKE_BINARY_DIR}/qemu_${mode}_uart.md)
    set_tests_properties(qemu_${mode}_uart PROPERTIES TIMEOUT 1800 LABELS qemu)
    # ML-DSA: same firmware, every vector of the ML-DSA database.
    add_test(NAME qemu_mldsa_${mode}
      COMMAND Python3::Interpreter -I ${PROJECT_SOURCE_DIR}/tools/qemu_runner.py --alg mldsa
              --qemu "${PQC_QEMU}" --machine ${PQC_QEMU_MACHINE}
              --link batch --elf $<TARGET_FILE:${fw}> --map ${CMAKE_BINARY_DIR}/${fw}.map
              --db "${PQC_MLDSA_DB}" --sample ${PQC_QEMU_SAMPLE}
              --out-json ${CMAKE_BINARY_DIR}/qemu_mldsa_${mode}.json
              --out-md ${CMAKE_BINARY_DIR}/qemu_mldsa_${mode}.md)
    set_tests_properties(qemu_mldsa_${mode} PROPERTIES TIMEOUT 7200 LABELS "qemu;mldsa")
  endif()
endforeach()

# ML-DSA V2 (MLDSA_VERSION=2): the same firmware with the V2 ML-DSA objects
# (ML-KEM objects shared with recompute / secure); ML-DSA vectors only.
foreach(mode recompute-v2 secure-v2)
  if(mode STREQUAL "recompute-v2")
    set(m rec)
    set(sec 0)
  else()
    set(m sec)
    set(sec 1)
  endif()
  set(objs $<TARGET_OBJECTS:fwlib_common> $<TARGET_OBJECTS:fwlib_mldsa_common>)
  foreach(ps 512 768 1024)
    list(APPEND objs $<TARGET_OBJECTS:fwlib_${m}_${ps}>)
  endforeach()
  foreach(ps 44 65 87)
    add_library(fwlib_${m}2_mldsa${ps} OBJECT ${PROJECT_SOURCE_DIR}/src/mldsa/mldsa.c)
    fw_target(fwlib_${m}2_mldsa${ps})
    target_compile_definitions(fwlib_${m}2_mldsa${ps} PRIVATE MLDSA_PS=${ps} MLDSA_RECOMPUTE=1
                               MLDSA_SECURE=${sec} MLDSA_VERSION=2)
    list(APPEND objs $<TARGET_OBJECTS:fwlib_${m}2_mldsa${ps}>)
  endforeach()
  string(REPLACE "-" "_" fw "fw_${mode}")
  add_executable(${fw} fw_main.c board_mps2.c startup.c ${objs})
  fw_target(${fw})
  target_compile_definitions(${fw} PRIVATE FW_MODE="${mode}" FW_CFLAGS="${FW_CFLAGS_STR}"
                             FW_LINK_BATCH=1 FW_LINK_NAME="batch")
  set_target_properties(${fw} PROPERTIES SUFFIX ".elf"
                        RUNTIME_OUTPUT_DIRECTORY ${CMAKE_BINARY_DIR}
                        LINK_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/mps2_an386.ld)
  target_link_options(${fw} PRIVATE ${FW_CPU} -nostartfiles --specs=nano.specs --specs=nosys.specs
    -T${CMAKE_CURRENT_SOURCE_DIR}/mps2_an386.ld -Wl,--gc-sections
    -Wl,-Map=${CMAKE_BINARY_DIR}/${fw}.map -Wl,--print-memory-usage)
  if(PQC_QEMU)
    string(REPLACE "-" "_" tname "qemu_mldsa_${mode}")
    add_test(NAME ${tname}
      COMMAND Python3::Interpreter -I ${PROJECT_SOURCE_DIR}/tools/qemu_runner.py --alg mldsa
              --qemu "${PQC_QEMU}" --machine ${PQC_QEMU_MACHINE}
              --link batch --elf $<TARGET_FILE:${fw}> --map ${CMAKE_BINARY_DIR}/${fw}.map
              --db "${PQC_MLDSA_DB}" --sample ${PQC_QEMU_SAMPLE}
              --out-json ${CMAKE_BINARY_DIR}/qemu_mldsa_${mode}.json
              --out-md ${CMAKE_BINARY_DIR}/qemu_mldsa_${mode}.md)
    set_tests_properties(${tname} PROPERTIES TIMEOUT 7200 LABELS "qemu;mldsa")
  endif()
endforeach()

if(NOT PQC_QEMU)
  message(STATUS "qemu-system-arm not found: firmware is built, QEMU tests are skipped")
endif()
