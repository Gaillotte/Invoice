# Low-memory ML-KEM in C

A FIPS 203 ML-KEM library written for small embedded devices, following the design document "Low-memory ML-KEM in C for embedded devices". It keeps at most two 512-byte polynomials and one Keccak state on the stack, and streams everything else.

All 10,830 vectors in `../testvectors` pass in both memory modes, and the constant-time check reports nothing. See [`report/REPORT.md`](report/REPORT.md).

## Memory

Measured peak stack, ML-KEM-768, including every callee (x86-64 host build, `-Os`):

| Operation | Recompute mode (default) | Balanced mode |
| --- | ---: | ---: |
| Key generation | 887 B | 967 B |
| Encapsulation | 1,559 B | 2,263 B |
| Decapsulation | 1,639 B | 2,343 B |

There is no heap, no writable global state and no recursion. Key and ciphertext buffers belong to the caller, and the encapsulation key may sit in flash.

## How the memory is kept down

- **The matrix Â is never stored.** Its coefficients are sampled two at a time from SHAKE128 and multiplied straight into an accumulator.
- **Packed vectors stay where they are.** ŝ, t̂ and, in balanced mode, r̂ stay 12-bit packed and are unpacked one coefficient pair at a time.
- **Noise needs no buffer.** Noise added in the normal domain (e1, e2) is sampled straight from the SHAKE256 stream into the accumulator.
- **Output is written immediately.** Each ciphertext polynomial is compressed and written as soon as it is final.
- **Decapsulation stores no second ciphertext.** It compares the re-encrypted ciphertext with the received one in groups of at most 11 bytes.
- **One Keccak state serves every hash.** Bytes are read straight from the state, so there is no squeeze buffer.

## API

```c
#include "mlkem.h"   /* mlkem512_*, mlkem768_*, mlkem1024_* */

int mlkem768_keypair_derand(uint8_t ek[1184], uint8_t dk[2400],
                            const uint8_t d[32], const uint8_t z[32]);
int mlkem768_encaps_derand(uint8_t ct[1088], uint8_t ss[32],
                           const uint8_t *ek, size_t ek_len, const uint8_t m[32]);
int mlkem768_decaps(uint8_t ss[32], const uint8_t *ct, size_t ct_len,
                    const uint8_t *dk, size_t dk_len);
int mlkem768_check_ek(const uint8_t *ek, size_t ek_len);   /* modulus check */
int mlkem768_check_dk(const uint8_t *dk, size_t dk_len);   /* hash check */
```

- Each function returns 0 on success, `MLKEM_ERR_LENGTH` for a wrong input length, and `MLKEM_ERR_INPUT` for a failed FIPS 203 input check.
- Decapsulating a wrong ciphertext returns 0 with the implicit-rejection key, as FIPS 203 requires.
- d, z and m must come from an approved random source; the library has no random-number hook.

## Build

```sh
make            # libraries, unit tests, vector runner, constant-time check
make test       # unit tests + every database vector, both modes
make ctcheck    # constant-time check under Valgrind
make report     # all of the above, writes report/REPORT.md
```

Running the vectors needs the SQLite development library and the database (`make` unpacks `../testvectors/mlkem_vectors.sqlite.xz`). The constant-time check needs Valgrind.

For an embedded target, compile `src/fips202.c`, `src/arith.c` and `src/mlkem.c` with these flags:
- `-DMLKEM_K=2|3|4` for ML-KEM-512, -768 or -1024.
- Optionally `-DMLKEM_RECOMPUTE_R=0` for balanced mode, which is faster and uses 384·k bytes more RAM.

| File | Contents |
| --- | --- |
| `include/mlkem.h` | Public API for the three parameter sets |
| `src/mlkem.c` | Streamed key generation, encapsulation, decapsulation, input checks |
| `src/arith.c`, `src/arith.h` | Montgomery/Barrett arithmetic, NTT, compression, packing |
| `src/fips202.c`, `src/fips202.h` | Compact Keccak-f[1600], SHA3-256/512, SHAKE128/256 |
| `tests/unit_tests.c` | Hash known answers, exhaustive compression tests, NTT checks |
| `tests/run_vectors.c` | Runs every database vector; measures stack and time; writes the report section |
| `tests/ct_check.c` | Valgrind constant-time check |
| `make_report.sh` | Assembles `report/REPORT.md` |

## Limits

- Measurements are from an x86-64 host, not yet from a microcontroller.
- `Compress` uses 64-bit multiplications, which are variable-time on some cores (for example Cortex-M3). Check the target's disassembly before deploying.
- Seed-only key storage, masking and fault countermeasures from the design document are not implemented.
