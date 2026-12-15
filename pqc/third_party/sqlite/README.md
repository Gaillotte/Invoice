# SQLite amalgamation (vendored)

`sqlite3.c` and `sqlite3.h` are the unmodified SQLite 3.52.0 amalgamation, so that the vector runner builds the same way on Linux, Windows and in CI without a system SQLite.

- **Version:** 3.52.0, source ID `2026-03-06 16:01:44 557aeb43869d3585137b17690cb3b64f7de6921774daae9e56403c3717dceab6`
- **Taken from:** the official release tarball `sqlite-autoconf-3520000.tar.gz` (SHA-256 `f6b50b0c103392af32a8be15b2b9d25959de9a00a70c3979128aafeaa5338b3f`), as redistributed unchanged in the npm package `sqlite3` 6.0.1 (`deps/`).
- **SHA-256 of the files here:**
  - `sqlite3.c`: `a503acc9fe98f628eed36eb2aa2116a26f2541270d757f9b7cdbc2f19eb72b8f`
  - `sqlite3.h`: `37537d6131c1d2e507b34a6cee5590e27cedb7d82f543f257afbc72c0cbbcc22`
- **License:** public domain (see the header of `sqlite3.c`).

Only the test programs link SQLite; the ML-KEM library does not. To use the system SQLite instead, configure with `-DPQC_SYSTEM_SQLITE=ON`.

## Security scanning

This directory is third-party code, kept byte-for-byte identical to upstream (check it against the SHA-256 values above), and is excluded from the repository's secret and static-analysis scans: `.gitleaks.toml` and `.semgrepignore` at the repository root. The scanner's hits here are identifier names and comments in upstream code (for example `#define sqlite3_soft_heap_limit64 sqlite3_api->soft_heap_limit64`), not secrets or command calls; see `SECURITY-SCAN.md`. To update SQLite, replace both files from an official release and update the version and hashes above.
