# ML-DSA test-vector database

`mldsa_vectors.sqlite.xz` is a SQLite database of 4,273 public test vectors for ML-DSA (FIPS 204), collected from four sources and stored in one schema. It covers ML-DSA-44, -65 and -87, all four signing interfaces (internal, pure with context, HashML-DSA, external μ), deterministic and hedged signing, and positive and negative cases. It also holds CCTV's accumulated hashes (which stand for 10,000 more key generations and signatures per set, generated at test time) and CCTV's signing benchmark messages.

```sh
xz -dk mldsa_vectors.sqlite.xz          # gives mldsa_vectors.sqlite (45 MB)
```

To rebuild it from the pinned sources:

```sh
./fetch_sources.sh /tmp/mldsa-sources    # sparse, pinned git checkouts
python3 -I build_db.py --sources /tmp/mldsa-sources --out mldsa_vectors.sqlite
```

The build needs only Python 3 and git. It checks hex syntax and every byte length (pk, sk, signature, ξ) of valid vectors, checks that each KAT `sm` is the signature followed by the message, and fails on any mismatch.

## Contents

| Source | Commit | Vectors | What it covers |
| --- | --- | ---: | --- |
| [NIST ACVP-Server](https://github.com/usnistgov/ACVP-Server) | `c719d09` (2026-12-01) | 1,335 | Key generation from ξ; signing with all four interfaces and 12 pre-hash functions, deterministic and hedged, messages up to 8,192 bytes (FIPS204 and FIPS204-tr1 revisions); verification with ACVP's failure reasons (modified signature, z too large, too many hints, modified message, …) |
| [C2SP Wycheproof](https://github.com/C2SP/wycheproof) | `c0cfeee` (2026-11-29) | 1,138 | Signing from expanded keys and from seeds, with many rejection steps and boundary values; malformed hint encodings, infinity-norm violations, zero public keys, wrong key and signature lengths, contexts over 255 bytes, private keys with out-of-range s1/s2 |
| [post-quantum-cryptography KAT](https://github.com/post-quantum-cryptography/KAT) | `f238e34` (2025-04-05) | 1,800 | 100 DRBG-generated keygen → sign → verify chains for each of 18 files: deterministic and hedged × internal ("raw"), pure and HashML-DSA (SHA2-256 for 44, SHA2-384 for 65, SHA2-512 for 87) × 3 sets |
| [C2SP CCTV](https://github.com/C2SP/CCTV/tree/main/ML-DSA) | `b88c4b2` (2026-11-01) | — | 6 accumulated hashes (100 and 10,000 iterations per set), the field-operation hash over every r in ℤq, and 898 benchmark messages |

By operation:

| Operation | Valid | Invalid |
| --- | ---: | ---: |
| `full` (keygen → sign → verify chain) | 1,800 | 0 |
| `sign` | 1,560 | 27 |
| `verify` | 263 | 548 |
| `keygen` | 75 | 0 |

By interface: 1,984 pure, 915 internal, 915 HashML-DSA and 384 external μ; the 75 key-generation rows have none.

No vector appears in more than one source, so the sources could not be cross-checked against each other. 56 rows repeat another row of the same source (Wycheproof reuses some inputs across files).

All 4,273 vectors pass against the C library in `../../pqc` in both memory modes, together with the accumulated and field-operation hashes (see the library's report).

## Schema

- `sources`: name, URL, git commit, commit date, licence, description.
- `files`: every source file loaded, with its SHA-256.
- `vectors`: one row per test.
  - Context: `parameter_set`, `operation` (`keygen`, `sign`, `verify`, `full`), `interface` (`internal`, `pure`, `prehash`, `mu`), `key_format` (`seed` = sign from ξ, `expanded` = sign from sk), `deterministic` (1 = rnd is 32 zero bytes), `expected_result` (`valid`, `invalid`).
  - Source references: `src_group`, `src_test`, `test_type`, `reason` (ACVP reason or Wycheproof comment), `flags` (Wycheproof flags, JSON), `hash_alg` (ACVP name of the pre-hash function).
  - Byte fields, as BLOBs: `xi`, `pk`, `sk`, `msg`, `ctx`, `rnd`, `mu`, `oid`, `ph`, `sig`.
  - For HashML-DSA rows, `oid` (the 11-byte DER OID) and `ph` (PH(M)) are computed by the builder with Python's `hashlib`, so a test program needs no SHA-2 implementation. `msg` keeps the original message.
  - `extra`: JSON of any other source field (ACVP revision, KAT DRBG seed, Wycheproof's μ for pure tests).
  - `fingerprint`: SHA-256 over the operation, parameter set, interface, determinism and all byte fields.
- `accumulated_hashes`: CCTV's SHAKE-128 results. `parameter_set = 'field'` is the field-operation test (`test_count` = q); the others are the keygen + deterministic-sign accumulations. The inputs are generated, not stored; see the CCTV README for the procedure. The 60,000,000-iteration values are left out (development only).
- `benchmark_messages`: CCTV's ASCII messages per set (`alternate` 0 or 1, in file order). Signing them deterministically, with an empty context and the key from ξ = 0³², gives a representative mix of rejection counts, so their average is a fair "typical signing time".
- `vectors_hex`: view of `vectors` with byte fields in hex and source and file names joined in.
- `summary`: view with counts by source, parameter set, operation, interface and result.
- `build_info`: vector count and the cross-source duplicate check.

How to read a row: inputs are the fields the operation consumes, and the expected outputs are the rest.

| Operation | Inputs | Expected outputs |
| --- | --- | --- |
| `keygen` | `xi` | `pk`, `sk` |
| `sign` | `sk` (or `xi` when `key_format = 'seed'`), the message input for `interface`, `rnd` when hedged | `sig` (byte-exact), or rejection when invalid |
| `verify` | `pk`, the message input, `sig` | accept, or reject when invalid |
| `full` | `xi`, the message input, `rnd` when hedged | `pk`, `sk`, `sig`, and the signature must verify |

The message input is `msg` for `internal`; `msg` and `ctx` for `pure`; `ph`, `oid` and `ctx` for `prehash`; `mu` for `mu`. A missing `ctx` means the empty context. Wycheproof signing rows from expanded keys sometimes have no `pk`; check the signature byte-for-byte and skip verification there. A `sign` row that is `invalid` must be refused (bad context length, bad key length, private key with an out-of-range coefficient, seed of the wrong length).

## Example queries

```sql
-- Every hedged ML-DSA-65 pure signing test, in hex
SELECT sk, msg, ctx, rnd, sig FROM vectors_hex
WHERE parameter_set = 'ML-DSA-65' AND operation = 'sign' AND interface = 'pure'
  AND deterministic = 0;

-- Negative verification tests by reason
SELECT source, coalesce(flags, reason) AS why, count(*) FROM vectors_hex
WHERE operation = 'verify' AND expected_result = 'invalid' GROUP BY 1, 2 ORDER BY 3 DESC;

-- HashML-DSA coverage by hash function
SELECT hash_alg, count(*) FROM vectors WHERE interface = 'prehash' GROUP BY 1;
```

```python
import sqlite3
db = sqlite3.connect("mldsa_vectors.sqlite")
for xi, pk, sk in db.execute(
        "SELECT xi, pk, sk FROM vectors WHERE operation='keygen' AND parameter_set='ML-DSA-44'"):
    assert my_keygen(xi) == (pk, sk)   # your implementation
```

## Limits

- Not included:
  - NIST's example PDFs on csrc.nist.gov (not served from an allowed host; the ACVP files cover the same ground).
  - Wycheproof's ML-DSA tests inside X.509 or PKCS#8 encodings; they test the encoding, not ML-DSA.
  - CCTV's 60,000,000-iteration hashes.
- The KAT repository's HashML-DSA files are tied to one hash per set; ACVP covers all 12 hash functions.
- Licences: ACVP-Server is NIST software (see its repository), CCTV is CC0-1.0, Wycheproof is Apache-2.0, and post-quantum-cryptography/KAT is MIT. Each source's terms apply to its vectors.
