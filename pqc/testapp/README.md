# TESTAPP: quick known-answer test of the library

TESTAPP is a small application written on top of libpqc. It checks ML-KEM and ML-DSA with a few official test vectors embedded in its source. It does not need the test-vector databases, SQLite or Python, and runs in well under a second. Use it:

- as a smoke test after building or porting the library, before the full vector runs;
- as an example of an application that uses only the public API (`include/pqc.h`) and provides the platform hooks of the secure build;
- on a new target: it is portable C99 and only needs `printf`.

It does not replace the full test suite: `run_vectors` and `run_vectors_mldsa` run all 10,830 ML-KEM and 4,273 ML-DSA vectors, including the edge cases.

## What it checks

| Algorithm | Vectors | Per vector |
| --- | --- | --- |
| ML-KEM-512, -768, -1024 | 2 KAT chains per set (post-quantum-cryptography KAT, tests 0 and 1) | keygen(d, z) gives the expected ek and dk; both pass the FIPS 203 input checks; encaps(ek, m) gives the expected ciphertext and shared key; decaps gives the same key. **Negative:** a modified ciphertext gives the implicit-rejection key SHAKE256(z ‖ c′), computed by TESTAPP; an ek with a coefficient ≥ q is refused |
| ML-DSA-44, -65, -87 | 4 KAT chains per set (pqc-kat, test 0): pure deterministic, pure hedged, HashML-DSA deterministic (SHA2-256, -384, -512), internal hedged | keygen(ξ) gives the expected pk and sk; signing gives the expected signature; verification accepts it. **Negative:** a modified signature, a modified context (or message for the internal interface) are rejected; a 256-byte context is refused |

That is 6 ML-KEM and 12 ML-DSA vectors, 185 checks. At the end TESTAPP also checks that the fault hook of the secure build was never called.

**Independence.** Large expected values (keys, ciphertexts, signatures) are stored as SHA3-256 digests. TESTAPP recomputes them with its own SHA3 (`sha3_ref.c`, checked against the FIPS 202 "abc" value at start-up), not with the library's Keccak, so a fault in the library cannot hide itself. The vectors come from the official sources through `tools/make_testapp_vectors.py`, which was run once to write `testapp_vectors.h`. TESTAPP itself never reads a database.

## Files

| File | Contents |
| --- | --- |
| `testapp.c` | The application |
| `testapp_vectors.h` | The embedded vectors (generated, committed) |
| `sha3_ref.c`, `sha3_ref.h` | Independent SHA3-256 and SHAKE256 |
| `testapp_platform.c` | `pqc_platform_random32` and `pqc_platform_fault` for the secure builds (test quality only: a product uses its TRNG and erases its keys on faults) |

## Building and running

CMake builds one executable per library variant, and CTest runs them all (label `testapp`):

| Executable | Library | ML-KEM | ML-DSA |
| --- | --- | --- | --- |
| `testapp` | `pqc` | recompute | V1 recompute |
| `testapp_balanced` | `pqc_balanced` | balanced | V1 balanced |
| `testapp_secure` | `pqc_secure` | secure | V1 secure |
| `testapp_v2` | `pqc_v2` | recompute | V2 recompute |
| `testapp_v2_secure` | `pqc_v2_secure` | secure | V2 secure |

```sh
cmake --preset linux-gcc && cmake --build --preset linux-gcc
ctest --preset linux-gcc -L testapp          # or: make testapp
build/linux-gcc/testapp --verbose            # one line per check
```

On Windows, use the `windows-clang` or `windows-msvc` preset; the executables are `build\<preset>\testapp*.exe`.

Against an installed or prebuilt library, by hand:

```sh
cc -std=c99 -Iinclude -DTESTAPP_VARIANT='"pqc"' testapp/testapp.c testapp/sha3_ref.c \
   testapp/testapp_platform.c build/linux-gcc/libpqc.a -o testapp
```

Output (secure V2 build):

```text
TESTAPP: ML-KEM and ML-DSA known-answer tests, library variant: secure-v2

ML-KEM (FIPS 203)
  PASS  ML-KEM-512   KAT #0         keygen, encaps, decaps, implicit rejection, ek check
  ...
ML-DSA (FIPS 204)
  PASS  ML-DSA-65    KAT #0 prehash keygen, deterministic sign with SHA2-384, verify, negative tests
  ...
TESTAPP PASSED: 185 of 185 checks passed (6 ML-KEM and 12 ML-DSA vectors)
```

A failed check is printed with its step, for example `FAIL  ML-DSA-44 KAT #0 pure  sign: signature = expected`, and the exit code is 1.

## Changing the vectors

```sh
python tools/make_testapp_vectors.py --kem-db build/linux-gcc/mlkem_vectors.sqlite \
    --dsa-db build/linux-gcc/mldsa_vectors.sqlite
```

The choice of vectors is fixed in the script, so running it again gives the same header. Edit its queries to pick other vectors.
