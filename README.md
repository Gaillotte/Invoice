# Low-memory post-quantum cryptography in C

ML-KEM (FIPS 203) and ML-DSA (FIPS 204) for small embedded devices, in one C99 library with no heap and no writable globals. ML-KEM-768 decapsulates in 1.7 KB of stack and ML-DSA-65 signs in 4.3 KB, or 3.1 KB with the V2 implementation chosen at compile time (`-DMLDSA_VERSION=2`) (Cortex-M4 worst case).

| Where | What |
| --- | --- |
| [`pqc/`](pqc/README.md) | The library, its tests, reports, Cortex-M4 firmware and manuals |
| [`pqc/testapp/`](pqc/testapp/README.md) | TESTAPP: a quick check of both algorithms with a few embedded vectors, no database |
| [`testvectors/`](testvectors/README.md) | One SQLite test-vector database per algorithm, rebuilt from pinned public sources |
| `Low-memory ML-KEM in C for embedded devices.pdf` | ML-KEM design document |
| `Low-memory ML-DSA in C for embedded devices.pdf` | ML-DSA design document |
| `ML-KEM and ML-DSA - how they work - slides.pdf` | Introduction slides: the maths, key generation and management, encapsulation and decapsulation, signing and verification |
| `Post-quantum cryptography in a few KB of RAM - slides.pdf` | Design and KPI slides: how the library fits in a few KB of RAM |
| [`PLAYBOOK.md`](PLAYBOOK.md) | Every step from a standard to a tested library, reusable for another algorithm |
| [`PLAN-MLDSA.md`](PLAN-MLDSA.md) | The plan that added ML-DSA |
| [`SECURITY-SCAN.md`](SECURITY-SCAN.md) | Security scan findings and how each was resolved |
| `.github/workflows/ci.yml` | CI: Linux (gcc, clang), Windows (clang, MSVC), Cortex-M4 under QEMU |

Quick start on Linux: `cd pqc && make test` (everything) or `make testapp` (TESTAPP only, seconds). On Windows: see `pqc/docs/install-guide.pdf`.
