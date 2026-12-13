# Test-vector databases

One SQLite database per algorithm, built the same way: pinned public sources, one schema, length checks and file hashes.

| Folder | Algorithm | Contents |
| --- | --- | --- |
| [`mlkem/`](mlkem/README.md) | ML-KEM (FIPS 203) | 10,830 vectors from NIST ACVP-Server, C2SP CCTV, C2SP Wycheproof and post-quantum-cryptography KAT |
| [`mldsa/`](mldsa/README.md) | ML-DSA (FIPS 204) | 4,273 vectors from NIST ACVP-Server, C2SP Wycheproof and post-quantum-cryptography KAT, plus C2SP CCTV accumulated hashes and benchmark messages |
