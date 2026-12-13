# Toolchain file for bare-metal Cortex-M with the Arm GNU Toolchain
# (arm-none-eabi-gcc; Ubuntu package gcc-arm-none-eabi, or the Arm installer
# on Windows). Used by the m4-qemu preset.
set(CMAKE_SYSTEM_NAME Generic)
set(CMAKE_SYSTEM_PROCESSOR arm)
set(CMAKE_C_COMPILER arm-none-eabi-gcc)
set(CMAKE_ASM_COMPILER arm-none-eabi-gcc)
set(CMAKE_TRY_COMPILE_TARGET_TYPE STATIC_LIBRARY)
find_program(MLKEM_ARM_SIZE arm-none-eabi-size)
find_program(MLKEM_ARM_OBJCOPY arm-none-eabi-objcopy)
set(CMAKE_FIND_ROOT_PATH_MODE_PROGRAM NEVER)
set(CMAKE_FIND_ROOT_PATH_MODE_LIBRARY ONLY)
set(CMAKE_FIND_ROOT_PATH_MODE_INCLUDE ONLY)
