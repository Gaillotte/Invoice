# ML-KEM test-vector database

`mlkem_vectors.sqlite.xz` is a SQLite database of 10,830 public test vectors for ML-KEM (FIPS 203), collected from four sources and stored in one schema. It covers ML-KEM-512, -768 and -1024, positive and negative cases.

```sh
xz -dk mlkem_vectors.sqlite.xz          # gives mlkem_vectors.sqlite (49 MB)
```

To rebuild it from the pinned sources:

```sh
./fetch_sources.sh /tmp/mlkem-sources    # sparse, pinned git checkouts
python3 -I build_db.py --sources /tmp/mlkem-sources --out mlkem_vectors.sqlite
```

The build needs only Python 3 and git. It checks every byte length and fails on any mismatch.

## Contents

| Source | Commit | Vectors | What it covers |
| --- | --- | ---: | --- |
| [NIST ACVP-Server](https://github.com/usnistgov/ACVP-Server) | `c719d09` (2026-12-01) | 501 | Key generation, encapsulation, decapsulation (expanded and seed keys, FIPS203 and FIPS203-tr1 revisions), ek and dk input checks |
| [C2SP CCTV](https://github.com/C2SP/CCTV/tree/main/ML-KEM) | `b88c4b2` (2026-11-01) | 2,604 | 2,595 invalid encapsulation keys (every out-of-range value and position), unlucky SampleNTT keys, `strcmp` decapsulation traps; plus 117 intermediate values and 6 accumulated hashes |
| [C2SP Wycheproof](https://github.com/C2SP/wycheproof) | `c0cfeee` (2026-11-29) | 1,725 | Decapsulation from seed, encapsulation (including modulus overflow), key generation from seed, malformed dk and ciphertext lengths, corrupted dk hash |
| [post-quantum-cryptography KAT](https://github.com/post-quantum-cryptography/KAT) | `f238e34` (2025-04-05) | 6,000 | 1,000 DRBG-generated chains per parameter set, each with an implicit-rejection decapsulation |

By operation:

| Operation | Valid | Invalid |
| --- | ---: | ---: |
| `full` (keygen → encaps → decaps chain) | 3,000 | 0 |
| `decaps` | 3,654 | 138 |
| `ek_check` (encapsulation-key validation) | 30 | 2,625 |
| `encaps` | 552 | 396 |
| `keygen` | 375 | 0 |
| `dk_check` (decapsulation-key validation) | 30 | 30 |

No vector appears in more than one source, so the sources could not be cross-checked against each other.

All 10,830 vectors pass against the C library in `../mlkem` (see its report).

**Draft-era CCTV data.** CCTV's intermediate values and unlucky-sampling keys were generated with the FIPS 203 draft key generation, (ρ, σ) = G(d), not the final G(d‖k). Checking ρ against SHA3-512 confirms this for all three parameter sets. The unlucky vectors are therefore loaded as encapsulation and decapsulation tests only: those steps did not change, and the rare sampling path depends only on the ρ inside ek. Their d and z are kept in `extra`. Use the intermediate values for debugging steps after key generation, or with draft key generation.

## Schema

- `sources`: name, URL, git commit, commit date, licence, description.
- `files`: every source file loaded, with its SHA-256.
- `vectors`: one row per test.
  - Context: `parameter_set`, `operation`, `key_format` (`seed` or `expanded`), `expected_result` (`valid`, `invalid`, `acceptable`).
  - Source references: `src_group`, `src_test`, `test_type`, `reason` (ACVP reason or Wycheproof comment), `flags` (JSON).
  - Byte fields, as BLOBs: `d`, `z`, `seed` (Wycheproof's 64-byte d‖z), `m`, `ek`, `dk`, `c`, `k`.
  - `extra`: JSON of any other source field.
  - `fingerprint`: SHA-256 over the operation, parameter set and all byte fields.
- `vectors_hex`: view of `vectors` with byte fields in hex and source and file names joined in.
- `summary`: view with counts by source, parameter set, operation and result.
- `intermediate_values`: CCTV's step-by-step values (ρ, σ, Â, NTT(s), t, u, v, …) for one example per parameter set, in file order.
- `accumulated_hashes`: CCTV's SHAKE-128 hashes over 10,000 and 1,000,000 pq-crystals tests. The test inputs are generated, not stored; see the CCTV README for the procedure.
- `build_info`: schema version, vector count and check results.

How to read a row: inputs are the fields the operation consumes, and the expected outputs are the rest.

| Operation | Inputs | Expected outputs |
| --- | --- | --- |
| `keygen` | `d`,`z` or `seed` | `ek`,`dk` |
| `encaps` | `ek`,`m` | `c`,`k`, or rejection of `ek` when invalid |
| `decaps` | `dk`,`c` (or the seed form) | `k`, or rejection when invalid |
| `full` | `d`,`z`,`m` | `ek`,`dk`,`c`,`k` |
| `ek_check` | `ek` | accept or reject |
| `dk_check` | `dk` | accept or reject |

An `invalid` result means the implementation must reject the input. An implicit rejection is still `valid`: the implementation must return the given `k`. ACVP's own `testPassed` flag is kept in `extra`.

## Example queries

```sql
-- Every ML-KEM-768 decapsulation test, in hex
SELECT dk, c, k, reason FROM vectors_hex
WHERE parameter_set = 'ML-KEM-768' AND operation = 'decaps' AND expected_result = 'valid';

-- Negative encapsulation-key tests from all sources
SELECT source, parameter_set, count(*) FROM vectors_hex
WHERE operation IN ('ek_check','encaps') AND expected_result = 'invalid' GROUP BY 1, 2;

-- Edge cases flagged by the sources
SELECT source, parameter_set, operation, flags FROM vectors_hex
WHERE flags LIKE '%Strcmp%' OR flags LIKE '%UnluckySampleNTT%';
```

```python
import sqlite3
db = sqlite3.connect("mlkem_vectors.sqlite")
for d, z, ek, dk in db.execute(
        "SELECT d, z, ek, dk FROM vectors WHERE operation='keygen' "
        "AND parameter_set='ML-KEM-768' AND d IS NOT NULL"):
    assert my_keygen(d, z) == (ek, dk)   # your implementation
```

## Limits

- The build checks hex syntax and byte lengths only. The vectors were not run through an ML-KEM implementation here; their correctness rests on the sources.
- Not included:
  - Wycheproof's HPKE files, because they test a protocol built on ML-KEM, not ML-KEM itself.
  - NIST's example files on csrc.nist.gov, because they are PDFs, are not served from an allowed host, and per CCTV reuse the same random values in a way that does not follow the spec.
  - The pq-crystals raw output (about 300 MB), which is covered by the accumulated hashes instead.
- Licences: ACVP-Server is NIST software (see its repository), CCTV is CC0-1.0, Wycheproof is Apache-2.0, and post-quantum-cryptography/KAT is MIT. Each source's terms apply to its vectors.
