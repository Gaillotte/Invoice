# Security scan: findings and resolutions

The repository was scanned with gitleaks, semgrep (OWASP Top 10 and CWE Top 25 rule sets), bandit, cppcheck and custom CWE pattern checks. The scan reported **15 FAIL** findings (79 PASS, 6 WARN). This file records each FAIL, what it was, and how it was resolved, so that a later scan can be checked against it.

| # | File | Tool / rule | Verdict | Resolution |
| --- | --- | --- | --- | --- |
| 1–6 | `pqc/third_party/sqlite/sqlite3.c` (lines 78638, 78640, 141803, 141959, 142051, 257474) | gitleaks `generic-api-key` | False positive | Excluded from the scan (see below) |
| 7 | `pqc/third_party/sqlite/sqlite3.c` (line 43466) | custom CWE-78 | False positive | Excluded from the scan (see below) |
| 8–11 | `pqc/tools/kpi_report.py` (2 calls, each reported by 2 rule sets) | semgrep `dangerous-subprocess-use-tainted-env-args` | Not exploitable, hardened | Code changed |
| 12 | `pqc/tools/qemu_runner.py` | bandit B608 (SQL built from strings) | Not exploitable, hardened | Code changed |
| 13 | `pqc/tools/qemu_runner.py` (line 345) | custom CWE-78 | Not exploitable, hardened | Code changed |
| 14 | `pqc/tests/run_vectors_mldsa.c` (line 241) | custom CWE-120 (`sprintf`) | Bounded in practice, fixed | Code changed |
| 15 | `pqc/docs/user-manual.md` (line 99) | custom CWE-798 (hard-coded credential) | False positive | Comment reworded |

## 1–7. Vendored SQLite

`sqlite3.c` is the unmodified SQLite 3.52.0 amalgamation, used only by the test programs, never by the library. The hits are upstream identifiers and comments, not secrets or command calls:

- `assert( pIdxKey->default_rc==1 ... || pIdxKey->default_rc==-1 )`
- `#define sqlite3_column_bytes16 sqlite3_api->column_bytes16`, and the same for `soft_heap_limit64` and `hard_heap_limit64`
- `if( iKey==FTS5_AVERAGES_ROWID ){`
- a comment about `FULLFSYNC` (line 43466)

**Resolution:** third-party code is excluded from scanning, by path only, with every rule still active elsewhere:

- `.gitleaks.toml` (repository root): default rules plus a path allowlist for `pqc/third_party/`.
- `.semgrepignore` (repository root): `pqc/third_party/`.
- `pqc/third_party/sqlite/README.md` gives the version and SHA-256 of the files, so anyone can check they are still identical to upstream.

The custom CWE pattern checker must be given the same exclusion in its own configuration (`pqc/third_party/`). It is not configured from inside the repository.

## 8–11. `kpi_report.py`: benchmark programs

The two `subprocess.run` calls start the KPI benchmark programs whose paths come from `kpi_inputs.json`, the manifest CMake writes into the build directory. They already used an argument list without a shell. Changes:

- new `bench_exe()`: the mode must be one of the known modes, and the path, once resolved with `os.path.realpath`, must be a regular executable file **inside the build directory**; anything else stops the script;
- `shell=False` is now written explicitly;
- the manifest is opened with a `with` block.

## 12–13. `qemu_runner.py`

- **SQL (B608):** the ML-DSA query was assembled with `", ".join("v." + x for x in blobs)` from a constant list. It is now one complete literal query, like the ML-KEM one. The database is also opened **read-only** (`mode=ro` URI).
- **Command (CWE-78):** new `check_inputs()` runs before anything starts. It resolves QEMU with `shutil.which` and requires an executable, and requires the firmware ELF and the database to be existing files. Both `subprocess.run` and `subprocess.Popen` are called with an argument list and `shell=False` written explicitly.

## 14. `run_vectors_mldsa.c`: `hex()`

`hex()` used `sprintf(dst + 2*i, "%02x", ...)` with no bound on the output size. The only caller passed a 65-byte buffer for 32 bytes, so it did not overflow, but nothing enforced it. It now takes the buffer size, writes digits from a lookup table (no `sprintf`), and writes an empty string if the buffer is too small. No other `sprintf`, `strcpy` or `strcat` remains in `pqc/tests` or `pqc/testapp`.

## 15. User manual code sample

Line 99 is `static uint8_t dk[MLKEM768_DK_BYTES];` in a C example: an empty buffer for the decapsulation key, not a credential. The comment `/* secret: protect it */` matched the rule. It now reads `/* decapsulation key: keep in protected RAM */`; `user-manual.pdf` was rebuilt.

## WARN findings (not changed here)

- gitleaks version without `--ignore-gitleaks-allow` (scanner set-up, not repository content).
- `mldsa-survey.html` CWE-79, `setup-windows.ps1` `ExecutionPolicy Bypass`, `unit_tests.c` `rand()` (test data only), `testapp.c` possible NULL `api`, SQLite `assert` side effect (covered by the exclusion above).

## Checks after the changes

- Linux gcc and clang builds and the full `ctest` suites.
- QEMU runner on samples: ML-KEM batch, ML-DSA batch and UART link all pass; an invalid QEMU path is rejected.
- `kpi_report.bench_exe()` accepts all benchmark programs in the manifest and rejects a program outside the build directory.
