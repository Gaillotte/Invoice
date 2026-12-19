# ML-KEM-768 on Java Card: design document, memory prerequisites and development plan

Dec 16, 2026 · @Yannick COURQUIN

## Executive summary

The card performs only **ML-KEM-768 encapsulation** (FIPS 203 Encaps) toward one fixed peer public key, which is registered once at personalisation. KeyGen and Decaps run on the peer side, for example a server or HSM. A portable Java Card library for this is feasible, and it is smaller and faster than a full KEM implementation. It needs **about 1.7 to 4.5 KB of transient RAM**, **about 5.8 KB of NVM for the peer key** and **about 11 to 18 KB of code**. Encaps stays short because the peer key and its expanded matrix Â are computed once and stored: the built applet executes **1.64 M Java Card bytecodes per Encaps, an estimated 1.1 to 4.5 s** (2.2 s at 1 M simple bytecodes per second).

Both builds are implemented and optimised. Their CAP files load **14.3 KB of code for V1 and 16.9 KB for V2** (Oracle SDK 3.2 converter, target 3.0.5, both verified), inside the code estimate. Most of the code is the unrolled Keccak round that makes Encaps three times faster. All measured figures include the PQ-SUCI extension, an emulated GET IDENTITY command that returns a post-quantum SUCI built with this library; the PQ-SUCI design document (docs/pq-suci-design.pdf) describes it.

Measured in the jCardSim simulator, the applet allocates **4,018 B of transient RAM in V1 and 4,182 B in V2**. The worst-case Java Card stack, read from the CAP method headers, adds about 0.4 KB.

Profiling the built V1 in jCardSim showed that Keccak took 60 % of an Encaps, mostly in helper-method calls. Six code changes cut the work from 6.66 M to 2.23 M weighted bytecodes: **3.0 times faster with no extra RAM**. V2 gained 2.8 times, with a second round of its own: fused row product, lazy shuffled inverse NTT and a group-wise NTT shuffle. The report Doc gives the details.

Key decisions:

- **No private key on the card.** The card never stores dk and never runs Decaps, so the FO re-encryption, implicit rejection and long-term key protection all go away. The assets to protect are the per-session secrets m, r and K, and the authenticity of the peer key.
- **The fixed peer key is the main performance lever.** The card stores the peer's ek once in NVM, together with H(ek) and the expanded matrix Â. Each Encaps then needs only about 8 Keccak permutations instead of 47.
- **Peer-key registration must be authenticated**, either through a GlobalPlatform secure channel (SCP03) or a signature check. Otherwise a substituted key gives an attacker every session key.
- **Three build-time RAM profiles** trade RAM against speed:
  - **Low-RAM**: about 1.7 KB, with the ciphertext streamed out one polynomial at a time.
  - **Balanced**: about 3.7 KB. This is the default.
  - **Fast**: about 4.5 KB.
- **Arithmetic uses 16-bit coefficients (`short[]`) with a pluggable reduction backend.** The `int` backend is the default. A `short`-only backend is the fallback and runs 2.5 to 4 times slower.
- **Secret handling is constant-time**, the TRNG must be approved, and **K stays in the card**. The release applet derives session keys from K and never exports it.
- **Tests check every result against the NIST ACVP encapsulation vectors.** End-to-end tests decapsulate the card's ciphertext on the host with BouncyCastle and check that both sides obtain the same key.

Scope of what can be built here: the library, the demonstration applet, the host tools and the full JVM, jCardSim and simulator test suite, all with CI. Runs on a physical card need a PC/SC reader and the target card on the developer's machine.

The work ships as two releases from one code base. **V1, functional**, runs Encaps correctly on the card with no added countermeasures and is ready in **about 13 weeks**. **V2, secured**, adds the countermeasures of the companion catalogue and is ready for a certification lab at **about week 24**. Both assume one experienced Java Card engineer, with part-time cryptographic review for V1 and a security engineer joining for V2. Phase 0 measures the target card first, because every performance figure in this document is an engineering estimate until then.

## KPI at a glance

With the default Balanced profile, the design estimates are **3.7 KB of RAM, about 25 KB of NVM in total, and 0.7 to 2.7 s per Encaps** on a Class A card. The rows marked measured come from the built applet:

- RAM from jCardSim;
- code from the CAP files;
- Encaps time from the measured bytecode count, at an assumed 0.5 to 2 M simple bytecodes per second.

Phase 0 replaces the assumed speed with a measurement on the card (gate G0). Gate G2 checks every KPI on the real card against the target column.

The table gives **V1** figures. V2 adds:

- 350 to 500 B of RAM (164 B measured);
- 3 to 5 KB of code (2.6 KB measured);
- 20 to 30 % Encaps time (6.1 % measured).

V2’s full KPIs are in the next section.

| KPI | Low-RAM | Balanced (default) | Fast | Target at G2 |
| --- | --- | --- | --- | --- |
| Transient RAM workspace | 1,736 B | 3,656 B | 4,536 B | ≤ 4 KB (Balanced) |
| Transient RAM, measured (V1 / V2) | not built | 4,018 B / 4,182 B | not built | ≤ 4 KB / ≤ 4.5 KB |
| Java Card stack, measured worst case (V1 / V2) | not built | about 446 B / 450 B | not built | – |
| Card RAM required (incl. stack headroom) | 2 KB | 4 KB | 5 KB | – |
| NVM for the fixed peer key | 5,840 B | 5,840 B | 5,840 B | ≤ 6 KB |
| NVM for code (release CAP) | 11 to 18 KB | 11 to 18 KB | 11 to 18 KB | ≤ 20 KB |
| NVM for code, measured (V1 / V2) | not built | 14,698 B / 17,272 B | not built | ≤ 20 KB |
| NVM in total (code + key + instance) | about 25 KB | about 25 KB | about 25 KB | ≤ 32 KB |
| Encaps time, software Keccak | 1.3 to 5.0 s | 0.7 to 2.7 s | 0.6 to 2.3 s | ≤ 3 s |
| Encaps time, from measured bytecodes at 0.5 to 2 M/s (V1 / V2) | not built | 1.1 to 4.5 s / 1.2 to 4.7 s | not built | ≤ 3 s |
| Java Card bytecodes per Encaps, measured (V1 / V2) | not built | 1.64 M / 1.77 M | not built | – |
| Encaps time, vendor SHAKE | 0.7 to 2.4 s | 0.4 to 1.5 s | 0.4 to 1.3 s | ≤ 1.5 s |
| Peer-key registration (one-off) | 1.8 to 6.2 s | 1.8 to 6.2 s | 1.8 to 6.2 s | ≤ 10 s |
| Peer-key registration, from measured bytecodes at 1 M/s (V1 / V2) | not built | 4.7 s / 4.8 s | not built | ≤ 10 s |
| Keccak permutations per Encaps | 17 | 8 | 8 | – |
| Forward / inverse NTTs per Encaps | 12 / 4 | 3 / 4 | 3 / 4 | – |
| APDUs per Encaps (short APDUs) | 1 command + 4 GET RESPONSE | same | same | – |

**Measured code size.** The built V1 CAP loads 14,698 B of code and the V2 CAP 17,272 B, with PQ-SUCI, the performance work and the code review (6,805 B and 8,376 B before it). Code plus peer key comes to about 20.5 KB for V1 and 23.2 KB for V2, inside the 20 KB code and 32 KB total targets. The breakdown is in the code-size section.

**Measured RAM.** The built applet allocates 4,018 B of transient RAM in V1 and 4,182 B in V2, measured in jCardSim. V1 is 362 B over the 3,656 B estimate, mostly the applet’s own buffers and those of PQ-SUCI; V2 stays inside its 4.5 KB target. The breakdown is in the memory prerequisites section.

**Measured Encaps time.** The built V1 executes 1,629,994 Java Card bytecodes per Encaps, and V2 at most 1,762,207, counted in jCardSim and mapped onto the CAP. Weighted by bytecode class, that is 2.23 M and 2.37 M simple-bytecode units: 1.1 to 4.5 s for V1 and 1.2 to 4.7 s for V2, at 0.5 to 2 M units per second. At 1 M units per second or more, both meet the 3 s target. The performance section gives the breakdown.

For comparison, a straight port of the reference C code would need about 15 KB of RAM. The memory-saving techniques section explains how the design gets this down to 3.7 KB.

## Two releases: V1 functional, V2 secured

The library ships in two versions from one code base. **V1** proves the algorithm, the memory budget and the timings on a real card by week 13. **V2** adds the countermeasures, except masking, of the companion [countermeasure catalogue](https://claude.ai/artifact/VTUbfsW68gzeGUm3QhWLYL) and is ready for a certification lab by week 24. V1 must never hold a production peer key or protect real traffic.

|  | V1 functional | V2 secured |
| --- | --- | --- |
| Goal | Correct Encaps, RAM and time measured on the target card | Pass a composite CC evaluation with AVA\_VAN.5, or EMVCo or FIPS 140-3 level 3 |
| Countermeasures | None added. It keeps only what the design already has at no cost: constant-time kernels (mask-based CBD, multiply-shift compression, no / or %), APDU length checks, no allocation in process() | 47 of the 49 catalogue measures (SC, FI, LG and SE families); ML-KEM hardening levels A and B. Masking (SC-06, SC-07) is the V2.1 option |
| Peer-key registration | Plain APDU, no authentication | SCP03 or issuer signature, slot locked after personalisation |
| Debug commands | Present in a separate debug CAP: derandomised Encaps, K export, kernel APDUs | Removed from the release CAP; the debug CAP is never loaded on an evaluated card |
| Secret K | May be exported for testing in the debug CAP | Never leaves the card; KDF into AESKey objects |
| Life cycle | No states beyond IDLE and READY | INSTALLED → PERSONALISED → LOCKED → TERMINATED, attack counter |
| Evidence | ACVP results, benchmarks | Security Target inputs, tagged source, TVLA and fault-campaign reports, review records |
| Use | Lab bench, demonstrations, integration with the peer | Field deployment after certification |

**One code base, two builds.** A compile-time constant `Config.HARDENED` (`static final boolean`) selects the version. The Java compiler removes dead branches, so the V1 CAP carries no countermeasure code and no cost. Countermeasure calls sit at fixed hooks from the first commit: `Sec.step(id)` for the control-flow counter, `Sec.check(...)` for double checks, an index permutation for shuffled loops, and `Sec.wipe(...)` in every `finally`. V2 therefore fills in hooks rather than reworking kernels.

**V1 is the reference for V2.** With the same m (derandomised debug build), V1 and V2 must give byte-identical ciphertexts. This differential test runs on every V2 commit and catches any countermeasure that breaks correctness.

**KPIs per version** (Balanced profile, Class A card, design estimates):

| KPI | V1 | V2 (level B) | V2.1 option (level C, masking) |
| --- | --- | --- | --- |
| Transient RAM, Balanced | 3,656 B | 4.0–4.2 KB | 5.5–6.2 KB |
| Transient RAM, measured | 4,018 B | 4,182 B | not built |
| Java Card stack, measured worst case | about 446 B | about 450 B | not built |
| Transient RAM, Low-RAM | 1,736 B | 2.1–2.2 KB | 3.3–4.0 KB |
| Transient RAM, Fast | 4,536 B | 4.9–5.0 KB | 6.4–7.0 KB |
| Minimum card RAM, Balanced | 4 KB | 5 KB | 8 KB |
| Peer-key data in NVM | 5,840 B | about 5,920 B (row checksums, state, attack counter) | about 5,920 B |
| Code (CAP) | 11–18 KB | 14–23 KB | 17–28 KB |
| Code (CAP), measured | 14,698 B | 17,272 B | not built |
| Total NVM | about 25 KB | about 29 KB | about 34 KB |
| Encaps, software Keccak | 0.7–2.7 s | 0.9–3.5 s | 2–8 s |
| Encaps, from measured bytecodes at 0.5–2 M/s | 1.1–4.5 s | 1.2–4.7 s (+6.1 %) | not built |
| Encaps, vendor SHAKE | 0.4–1.5 s | 0.5–2.0 s | 1.2–4.5 s |
| Peer-key registration (once) | 1.8–6.2 s | 2.0–6.8 s | 2.0–6.8 s |

V1 keeps the G2 targets (RAM ≤ 4 KB, Encaps ≤ 3 s). V2 needs its own targets: **RAM ≤ 4.5 KB on a 5 KB card, Encaps ≤ 3.5 s (≤ 2 s with vendor SHAKE), total NVM ≤ 32 KB**. V2.1 is built only if the in-house or lab evaluation breaks level B, and it needs an 8 KB RAM card.

## ML-KEM-768 parameters and Encaps cost

ML-KEM-768 works on vectors of k = 3 polynomials, each with n = 256 coefficients modulo q = 3329, so every coefficient fits in 12 bits. A polynomial takes 512 B as `short[256]` and 384 B packed. The 3 × 3 matrix Â would take 4,608 B unpacked, so it is either streamed from the seed ρ or read from an NVM cache.

| Item | Value |
| --- | --- |
| k, η1, η2, du, dv | 3, 2, 2, 10, 4 |
| Peer encapsulation key ek (input) | 1,184 B (t̂ 1,152 B + ρ 32 B) |
| Ciphertext c (output) | 1,088 B (u: 3 × 320 B, v: 128 B) |
| Shared secret K (kept in the card) | 32 B |
| Fresh randomness m per Encaps | 32 B from an approved RBG |

Encaps computes (K, r) = G(m ‖ H(ek)), then c = K-PKE.Encrypt(ek, m, r). Its cost depends mainly on how the peer key reaches the card. Permutations use the SHAKE128 rate of 168 B and the SHA3-256 / SHAKE256 rate of 136 B.

| Work item | Inline ek (sent with each command) | Registered ek | Registered ek + Â cache |
| --- | --- | --- | --- |
| H(ek) = SHA3-256 over 1,184 B | 9 perms | 0 (stored) | 0 (stored) |
| Matrix Â from SHAKE128 (9 polys, about 3 to 4 blocks each) | about 30 perms | about 30 perms | 0 (read from NVM) |
| CBD noise r, e₁, e₂ from SHAKE256 (7 polys) | 7 | 7 | 7 |
| G = SHA3-512 | 1 | 1 | 1 |
| **Keccak-f\[1600\] total** | **about 47** | **about 38** | **about 8** |
| Forward / inverse NTT | 3 / 4 | 3 / 4 | 3 / 4 |
| Pointwise base multiplication (polys) | 12 | 12 | 12 |
| Encode, decode and compress passes (polys) | about 8 | about 8 | about 17 (incl. Â decode) |
| ek modulus check | every Encaps | once, at registration | once, at registration |

The card always encapsulates to one fixed peer, so it uses the last column: the Â cache cuts Keccak work by a factor of about 6. Expanding the matrix once costs about 39 permutations, or 2 to 6 s, at registration.

## Java Card platform constraints and target assumptions

The library targets Java Card Classic 3.0.4 at minimum, with 3.0.5 recommended, and uses only the standard API. It detects optional platform features at install and uses them when present.

| Constraint | Impact on design | Response |
| --- | --- | --- |
| No `long`. `int` is optional (`JCSystem` / converter flag) | A coefficient product is up to 3328², which needs 24 bits and overflows `short` | Pluggable reduction backend: `int` Montgomery/Barrett by default, `short`-only limb arithmetic as the fallback |
| Interpreted bytecode, about 0.5 to 2 M simple bytecodes/s on 32-bit SEs (estimate) | Software Keccak is the bottleneck | Use native digests where possible. Hand-tune inner loops: local variables, no virtual calls, unrolled rounds |
| Transient RAM for applets is typically 2 to 10 KB (`getAvailableMemory`) | Cannot hold A, or several polyvecs at once | Memory profiles, streaming, and one shared workspace |
| No dependable garbage collection, and `new` writes to NVM | No allocation per operation | Allocate everything at install time |
| NVM writes are slow (about 1 to 5 ms per page) and wear-limited | Secrets and temporaries must not go to NVM per operation | Write NVM only at peer-key registration, inside a transaction |
| APDU payload ≤ 255 B (short) or up to the extended-length buffer | ek (1,184 B) and c (1,088 B) span several APDUs | ISO 7816-4 command chaining, plus GET RESPONSE or extended length |
| SHA3-256/512 constants exist since 3.0.5 but are optional. SHAKE128/256 are not in the standard API up to 3.1 (to verify per vendor) | XOFs need software Keccak | `Keccak` software core plus a `NativeDigest` adapter for G and H, and for SHAKE where a vendor API exists |
| `RandomData.ALG_TRNG` (3.0.5) or `ALG_SECURE_RANDOM` | Needed for m (32 B per Encaps), the only fresh secret | Use the TRNG when available, otherwise the platform DRBG |
| `Util.arrayCompare` is not guaranteed constant-time | It would leak when checking MACs on session data | Custom branchless compare and select |

Reference target classes for estimates and tests:

- **Class A, recommended**: 32-bit SE with `int` support, at least 5 KB applet RAM and at least 40 KB free NVM. Examples are NXP JCOP 4.x (J3R180/J3R200) and recent Infineon SECORA or Thales platforms.
- **Class B, constrained**: `int` supported, 3 to 4 KB RAM. Use the Balanced or Low-RAM profile.
- **Class C, legacy**: no `int`, at most 2 KB RAM. Use the Low-RAM profile with the `short` backend. Expect 5 to 20 s per Encaps, so this class is for demonstration only.

Before committing to this library, check whether the chosen card exposes a **vendor-native ML-KEM API**. Several secure-element vendors have announced or certified native ML-KEM. When it exists, it will be far faster and side-channel hardened, and this library then serves as the portable fallback and the test oracle.

## Library architecture

The library is one Java Card package, `org.pqc.mlkem`, in five layers. A separate applet package depends on it. It has no static state other than constant tables. A single `MLKEM768` instance, created at install, owns the workspace and the peer-key store.

*Diagram: Five layers share one preallocated workspace; only the applet sees APDUs (library architecture · 5 layers, 12 components)*

MLKEM768 also calls Keccak directly for G and H. The memory profile fixes every workspace offset at install, so no layer allocates memory during an operation. Compared with a full KEM, the K-PKE decryption, KeyGen, the FO comparison and the private-key store are all left out, which saves about 3 to 4 KB of code.

The public API is streaming, so that the applet can pass APDU chunks straight through:

```java
MLKEM768 kem = new MLKEM768(workspace, peerKeys, rng);   // at install

// once per peer key, under an authenticated channel
kem.registerBegin(slot);
kem.registerUpdate(apdu, off, len);                      // ek chunks: modulus check, H(ek)
kem.registerFinal(cacheMatrix);                          // stores ek, H(ek), optional Â cache

// per session
kem.encapsBegin(slot);                                   // the fixed peer: slot 0
kem.encapsFinal();                                       // draws m, derives K and r, builds c
short n = kem.getCiphertext(out, off, from, len);        // c in pieces (computed lazily in Low-RAM)
kem.deriveSessionKeys(label, labelOff, labelLen);        // KDF(K) into AESKey objects; K is then zeroised
```

## How Encaps runs on the card

Encaps runs as six steps over one preallocated workspace. It reads the fixed peer key and its precomputed matrix from NVM and never writes NVM, not even through a crypto object: its SHA-256 and random calls run on Java Card 3.0.5 one-shot objects. NvmWriteTest checks every store of the session commands. Each secret (m, σ, r, K) exists only in transient RAM, and the workspace is zeroised when the operation ends.

*Diagram: Encaps only reads NVM; every secret lives in one transient workspace (Encaps data flow · 6 steps, where each buffer lives)*

Step 4 is the heaviest. For each output column j, the card multiplies the three Â entries from NVM by the three r̂ polynomials and adds the products into one accumulator, then compresses the result straight into the ciphertext buffer. The full matrix and the full u' vector therefore never exist in RAM. In the Low-RAM profile, steps 3 to 5 run again for each output polynomial when the host asks for it, so there is no c buffer and r̂ is regenerated instead of stored.

**Java Card coding rules the design depends on.**

- **No objects at run time.** All buffers are carved out of one `short[]` and one `byte[]` that `JCSystem.makeTransientShortArray` and `makeTransientByteArray` allocate at install with `CLEAR_ON_DESELECT`. Methods take (array, offset) pairs, not polynomial objects.
- **Static, final, non-virtual kernels.** Inner loops call no methods, because each invoke costs as much as tens of arithmetic bytecodes. Hot values are kept in local variables, which are faster than array or field access.
- **16-bit storage, 32-bit products.** Coefficients are stored as `short`, and only a product is widened to `int` for Montgomery reduction. Every result is cast back to `short` at once.
- **NVM only for reading during Encaps.** Persistent arrays (ek, Â) are read directly, which is about as fast as RAM on flash cards. Writes happen only at registration, and a transaction covers the slot flag.
- **No secret-dependent control flow or indexing.** Sampling, decompression and selection use masks, and every loop has a fixed bound.
- **Cleanup on every exit.** A try/finally block zeroes the workspace even when an `ISOException` or `CryptoException` aborts the command.

## Arithmetic design

Polynomial arithmetic follows the standard ML-KEM structure. It is adapted so that every stored value stays a signed 16-bit `short` and only products are widened.

**Representation.** A polynomial is a `short[]` region of 256 entries at an offset inside the workspace, so there are no per-polynomial objects. Coefficients are kept in \[0, q) at API boundaries and in lazily reduced (−q, q) form inside the NTT.

**Reduction backends.** `ModArith` is chosen at install from the platform capabilities. The NTT and base multiplication call it through static methods, never through virtual dispatch.

| Backend | Multiply a · b mod q | Cost per mulmod (estimate) | Requirement |
| --- | --- | --- | --- |
| `IntMontgomery` (default) | int product, Montgomery with R = 2¹⁶, q' = −3327 | about 12 to 15 bytecodes | `int` support |
| `IntBarrett` | int product, Barrett with v = ⌊2²⁶ / q⌉ | about 14 to 18 bytecodes | `int` support |
| `ShortLimb` | split into 6-bit limbs, 4 partial products in `short`, folded with 2¹² ≡ 767 (mod q) and a short Barrett | about 40 to 60 bytecodes | none |

The twiddle factors (128 zetas, 256 B) are precomputed in Montgomery form in a static `short[]` in NVM. Reading from NVM is roughly as fast as reading from RAM on flash-based cards.

**NTT.** It uses the in-place Cooley–Tukey forward transform and the Gentleman–Sande inverse transform, 7 layers with 896 butterflies each, with lazy reduction: Barrett reduction only every second layer. The inverse NTT folds the factor 1/128 into its final pass. The Fast profile unrolls the innermost two layers.

**Base multiplication.** It uses pairwise degree-1 products modulo X² − ζ. A multiply-accumulate variant `basemulAcc(acc, a, b)` adds into an accumulator, so matrix-vector products never materialise a full row.

**Matrix sampling.** `SampleNTT` rejection-samples 12-bit candidates from SHAKE128 output 3 bytes at a time. It feeds coefficient pairs straight into `basemulAcc`, so an Â entry never needs its own 512 B buffer. Rejection depends only on public ρ, so its timing variation is harmless.

**CBD sampling (η = 2).** It counts bits with masks and shifts, with no table lookups and no branches: per coefficient, (a₀ + a₁) − (b₀ + b₁) from 4 bits. Noise that stays in the normal domain (e₁, e₂) is generated coefficient by coefficient and added on the fly.

**Compression.** Compress\_d(x) = ⌈(2^d / q) · x⌋ uses the multiply-shift form, never `/` or `%` on secret values. This avoids the KyberSlash class of timing leaks. du = 10 and dv = 4 each use a fixed multiplier. Encaps needs only one decompression, Decompress₁(m), and its input is secret. It is computed with a mask, (−bit) & 1665, and no branch.

**Codecs.** ByteEncode and ByteDecode for d ∈ {1, 4, 10, 12} work on byte streams with a running bit buffer. This lets packed data be consumed in APDU-sized pieces, because a polynomial boundary does not line up with a 255-byte APDU.

**Input checks (FIPS 203 §7.2).** The ek modulus check requires every decoded 12-bit coefficient of t̂ to be below q, and the length must be exactly 1,184 B. The fixed peer key is checked once, at registration.

## Keccak, SHA-3 and SHAKE strategy

Keccak gets the most optimisation effort, because it takes the largest share of every operation. One `Keccak` core serves SHA3-256 (H), SHA3-512 (G), SHAKE128 (XOF) and SHAKE256 (PRF and J), with an incremental absorb and squeeze API.

**Native first.** At install the applet probes `MessageDigest.getInstance(ALG_SHA3_256 / ALG_SHA3_512, false)` and any vendor SHAKE extension, and catches `CryptoException.NO_SUCH_ALGORITHM`. Where SHA3 is native, it is used for G and H: H(ek) alone is 9 permutations. SHAKE stays in software unless the vendor offers it. The SHA3 padding (0x06) and the SHAKE padding (0x1F) differ, and the standard API does not expose the state, so a native SHA3 engine cannot emulate SHAKE.

**Software core: three lane layouts, chosen at build time.**

| Layout | State | Rotation cost | Estimated time per permutation | Use |
| --- | --- | --- | --- | --- |
| `int` hi/lo pairs | `int[50]` (200 B) | 2 shifts plus 2 ORs per word, special-cased for offsets of 0 and 32 | about 40 to 150 ms | `int` platforms, the default |
| Bit-interleaved `int` (even and odd bits) | `int[50]` | 64-bit rotations become 32-bit rotations, with no carry between words | about 30 to 120 ms | Fast profile, once interleaving at absorb and squeeze has been measured as worth it |
| 4 × `short` per lane | `short[100]` (200 B) | 4-limb shifts | about 100 to 300 ms | `short`-only cards |

**Measured.** The built library uses the 4 × `short` layout with 16-bit operations only, so it runs on `short`-only cards too. A generator script (`scripts/gen-keccak.py`) writes the round as straight-line code: θ parities in 20 locals, accumulated during χ; ρ and π with constant rotations; χ fully unrolled. One permutation costs 117,195 weighted bytecode units (126,230 with absorb and squeeze), about 60 to 250 ms at 0.5 to 2 M units per second, four times less than the first loop-based version.

Implementation rules:

- Fully unroll ρ and π with constant offsets, and loop over rounds only. Hold the five θ column parities in local variables, not in an array. Compute χ row by row with 5 locals.
- Keep the state in transient RAM with `CLEAR_ON_DESELECT`. Store the round constants (24 × 8 B) as a static `short[96] (the 4 × short layout that is built)`.
- Absorb and squeeze straight from or into caller byte arrays at an offset, so there is no copy into a block buffer.
- One sponge instance (208 B: the 200 B state plus the sponge’s rate, position, domain and phase) is enough, because Encaps never runs two hashes at the same time.

If the vendor provides no SHAKE, each Encaps to the fixed, cached peer key still runs about 8 software permutations: 7 for the noise and 1 for G. On a Class A card that is 0.3 to 1.2 s, and it should be the first figure measured in Phase 0.

## Memory-saving techniques

A straight port of the reference C code would hold every intermediate value at once: the matrix, four polynomial vectors, three single polynomials, ek and c. That needs about 15 KB of RAM, more than most cards give an applet. Six techniques bring it down to 3.7 KB (Balanced), and two more reach 1.7 KB (Low-RAM).

*Chart: Six techniques cut Encaps RAM from 15.1 KB to 3.7 KB; two more reach 1.7 KB (RAM budget per technique · design estimates, bytes of transient RAM during one Encaps)*

The principle behind all of them is the same: **a value that can be produced at the moment it is consumed is never stored.** Each technique trades a little computation or NVM space for RAM.

1. **Stream Â into one accumulator.** The matrix-vector product is computed one output column at a time. Each Â entry is read from NVM, multiplied by r̂ᵢ and added into a single accumulator polynomial, so the 3 × 3 matrix is never held in RAM.
2. **Read t̂ from NVM.** Because the peer is fixed, its key already sits in NVM. t̂ is decoded two coefficients at a time directly inside the multiply loop, so neither the ek bytes nor the decoded vector need RAM.
3. **Add noise and message on the fly.** e₁, e₂ and Decompress₁(m) are only ever added to a result. Each coefficient is sampled from the SHAKE output and added at the moment it is needed, so none of these polynomials is stored.
4. **Compress straight into the output.** Each finished u'ⱼ is compressed to 10 bits and written into the ciphertext buffer at its final position. The 32-bit-wide u' vector never exists.
5. **Pack r̂ to 12 bits.** Coefficients mod q need only 12 of their 16 bits, so 2 coefficients go into 3 bytes. They are unpacked inside the multiply loop.
6. **Reuse the APDU buffer.** The platform's APDU buffer is RAM the applet already has. Between I/O steps it serves as the SHAKE block buffer.

One cost goes the other way: a 512 B work polynomial is needed to sample each rᵢ and run its NTT before packing.

The Low-RAM profile adds two more techniques:

7. **Lazy output.** Each part of the ciphertext is computed only when the host asks for it with GET RESPONSE, so no 1,088 B ciphertext buffer is needed. Only a 320 B staging buffer for one compressed u'ⱼ remains.
8. **Regenerate instead of store.** r̂ is recomputed from the 32-byte seed σ whenever it is needed. This saves 1,152 B of RAM but costs 9 extra Keccak permutations and 9 extra NTTs per Encaps, which is why Low-RAM is about twice as slow.

**The general rules** that come out of this, for any Java Card cryptography:

- Keep in RAM only what is both secret and reused. Public, fixed data (the peer key and Â) belongs in NVM, which costs nothing to read.
- Prefer recomputation from a short seed over storage when RAM is the hard limit and time is not.
- Size every buffer for one polynomial, not one vector, and process vectors one element at a time.
- Allocate once at install and share regions between steps that never run at the same time. The work polynomial and the accumulator are reused by every step.

## RAM versus performance: profiles for a fixed peer

The card encapsulates to a single fixed peer key, so the design keeps one mode: **registered once with the Â cache**. The inline-key path is left out of the release build, which removes the ek receive code, its 1,184 B buffer and the per-Encaps modulus check. The only remaining trade-off is the build-time RAM profile (`Config.PROFILE`).

| Choice | Low-RAM | Balanced (default) | Fast |
| --- | --- | --- | --- |
| r̂ (3 polys, NTT domain) | Regenerated for each output poly (12 regenerations instead of 3) | Held packed at 12 bits (1,152 B) | Held unpacked (1,536 B) |
| Ciphertext output | Each poly computed when the host asks for it (GET RESPONSE), through a 320 B staging buffer | Built whole in RAM (1,088 B), then sent | Built whole in RAM |
| Keccak | 1 state | 1 state | 1 state plus scratch, unrolled |
| Extra cost vs Balanced | +9 perms, +9 NTT | 0 | About −10 to 20 % |

**Peer-key storage.** The single slot holds ek, H(ek) and Â stored **unpacked** as `short` (4,608 B). That costs 1.2 KB more NVM than the packed form but skips 9 polynomial decodes on every Encaps, which is worth it when there is only one key. The slot is written once at personalisation and then locked. Replacing the peer key later (key rotation) means an authenticated re-registration, which takes about 2 to 6 s.

**Lazy output (Low-RAM).** Order matters, because c = u'₀ ‖ u'₁ ‖ u'₂ ‖ v'. Each u'ⱼ is computed when the host first asks for one of its bytes: r̂ is regenerated, multiplied with column j of Â, inverted, and then e₁ and compression are applied. The 320 B result is sent from the staging buffer. The workspace holds only m, the r seed and K between APDUs.

**Reuse of the APDU buffer.** Between I/O steps, the APDU buffer (at least 261 B, often 1 to 2 KB with extended length) is used as scratch, for example as the SHAKE128 block buffer. This saves 168 to 300 B in every profile.

## Memory prerequisites

The card must offer at least **2 KB of transient RAM to the applet for Low-RAM, 4 KB for Balanced and 5 KB for Fast**. That covers the workspace plus about 300 B of headroom for the VM stack. It must also have **at least 26 KB of free NVM** for the code and the fixed peer key, with **32 KB recommended** so there is room for a debug build.

The figures below are for V1. For V2, plan **5 KB of transient RAM** (Balanced, level B), **about 80 B more peer-key data** for checksums, life-cycle state and the attack counter, and **14 to 23 KB of code**, about 29 KB of NVM in total. The built V2 CAP measures 17,272 B of loaded code.

**Transient RAM by workspace region (bytes, during Encaps).**

| Region | Low-RAM | Balanced | Fast |
| --- | --- | --- | --- |
| Ciphertext buffer | 0 (lazy output) | 1,088 | 1,088 |
| r̂ | 0 (regenerated) | 1,152 (packed) | 1,536 |
| Accumulator poly | 512 | 512 | 512 |
| Work poly | 512 | 512 | 512 |
| Keccak state and scratch | 200 | 200 | 400 |
| Seeds (m, K, r seed, H(ek), ρ) | 160 | 160 | 160 |
| Output staging (one compressed u'ⱼ) | 320 | 0 | 0 |
| SHAKE block / PRF buffer | 0 (APDU buffer) | 0 (APDU buffer) | 296 |
| Codec carry and session state | 32 | 32 | 32 |
| **Total workspace** | **1,736** | **3,656** | **4,536** |
| Card minimum incl. stack headroom | 2 KB | 4 KB | 5 KB |

Registration at personalisation needs about 0.7 KB: ek is hashed and checked as it arrives, and each Â entry goes through a 512 B staging buffer before its NVM write. The platform's APDU buffer is not counted above. It needs at least 261 B. Extended length of at least 1,100 B lets c leave in a single response.

**Measured transient RAM (Balanced, built applet).** A test installs each build in jCardSim, reads every transient array the simulator hands out, and names it by the applet field that holds it. It also checks that three full sessions allocate nothing more.

| Transient buffer | V1 (B) | V2 (B) |
| --- | --- | --- |
| r̂, packed | 1,152 | 1,152 |
| Ciphertext buffer (clear on reset) | 1,088 | 1,088 |
| Accumulator poly | 512 | 512 |
| Work poly | 512 | 512 |
| Keccak state | 208 | 208 |
| SHAKE block / PRF buffer | 168 | 168 |
| Random bytes for the countermeasures | – | 160 |
| KDF and HMAC scratch (shared by the applet and PQ-SUCI) | 128 | 128 |
| PQ-SUCI KDF output (AES key, counter block, MAC key) | 80 | 80 |
| G output: K and σ | 64 | 64 |
| m and K (applet) | 64 | 64 |
| PQ-SUCI output staging (clear on reset) | 21 | 21 |
| Session key, AES-128 transient | 16 | 16 |
| PQ-SUCI response state (clear on reset) | 4 | 4 |
| Control-flow counter and output gate | – | 4 |
| Flags (applet) | 1 | 1 |
| **Total transient RAM** | **4,018** | **4,182** |

V1 uses 362 B more than the 3,656 B estimate. The applet’s own buffers (m and K, scratch, flags, session key) account for 209 B, and the PQ-SUCI extension (GET IDENTITY) adds 105 B: its KDF output, output staging and response state. The library workspace is 48 B larger: the SHAKE block has its own 168 B buffer instead of the APDU buffer, and the Keccak sponge keeps its rate, position, domain and phase in its transient state (8 B) rather than in NVM fields.

**Measured stack.** The worst case comes from the CAP’s method headers along the deepest call path: a GET IDENTITY that builds a new PQ-SUCI, down through Encaps and SHAKE into the Keccak permutation, 10 frames deep. The frames take 386 B in V1 and 390 B in V2. `Keccak.permute` alone takes 200 B, because the unrolled round keeps its 94 values in locals instead of a RAM array. With 6 B of VM overhead per frame, the total is about 446 B and 450 B. Before PQ-SUCI the deepest path was a plain Encaps, 8 frames and about 396 B and 404 B in total. Native API code (SHA-256, AES, RNG) and the APDU buffer are not counted.

The transient total is what `getAvailableMemory(MEMORY_TYPE_TRANSIENT_DESELECT)` must return at install. On most cards the Java stack is a separate area. If a card counts it against the same memory, V1 needs about 4.4 KB, above the 4 KB card minimum in the table above, and V2 about 4.6 KB.

**Persistent NVM for the fixed peer key (bytes).** No private key is ever stored.

| Item | Size |
| --- | --- |
| ek (t̂ and ρ) | 1,184 |
| H(ek) | 32 |
| Â, unpacked `short` (9 × 512) | 4,608 |
| Slot flags, lock state, integrity CRC | 16 |
| **Total** | **5,840** |

If NVM is tight, store Â packed (3,456 B, total 4,688 B) at a cost of about 50 to 140 ms per Encaps.

**Code and constant data.**

| Component | Estimated CAP size |
| --- | --- |
| Keccak core plus SHA3/SHAKE wrappers | 3 to 5 KB |
| Poly, NTT, reduction, sampling, codecs (Encrypt subset) | 4 to 6 KB |
| K-PKE Encrypt, ML-KEM Encaps, registration, streaming output | 2 to 3 KB |
| Demonstration applet (APDU, chaining, registration, KDF) | 2 to 4 KB |
| Static tables (zetas 256 B, round constants 192 B) | 0.5 KB |
| **Release total** | **about 11 to 18 KB** |
| Debug and test APDUs (test build only) | +3 to 5 KB |

**Total NVM to plan for:** code (up to 18 KB), the peer key (5.8 KB) and about 1 KB of instance overhead come to about 25 KB, or about 30 KB for a debug build.

**Measured code size.** The implementation in the repository builds both CAP files with the Oracle SDK 3.2 converter (target 3.0.5, 32-bit int support), and both pass the off-card verifier. The loaded code is inside the estimate above. The unrolled Keccak round (6.6 KB of bytecode) is most of the growth from the first build (6,805 B and 8,376 B) and buys a threefold speed-up.

| CAP component, as loaded | V1 | V2 | V2 − V1 |
| --- | --- | --- | --- |
| Method (bytecode) | 12,772 B | 15,086 B | +2,314 B |
| Constant pool | 569 B | 629 B | +60 B |
| Reference locations | 599 B | 799 B | +200 B |
| Static fields (NTT and Keccak tables) | 488 B | 488 B | 0 |
| Header, directory, import, applet, class | 270 B | 270 B | 0 |
| **Loaded code** | **14,698 B** | **17,272 B** | **+2,574 B (+18 %)** |

The Descriptor component and the class files stay off the card, so the .cap files themselves are larger (about 67 KB and 77 KB). V1 contains no V2 code: every V2 helper lives in a class that only the V2 build implements, and a build check fails if any V1 class refers to it. In the same way V2 contains no debug code: the derandomised m and the K export live in a class that only V1 implements, left out of the V2 CAP, and a second build check fails if any V2 class refers to it. The peer key adds 5,824 B for V1 and 5,872 B for V2 (with 48 B of matrix checksums). PQ-SUCI stores the 12 B SUPI (plus a 4 B checksum in V2), and V2 keeps a 32 B issuer key, so the measured NVM data is 5,836 B for V1 and 5,920 B for V2. The review against the coding guidelines added 288 B (V1) and 160 B (V2) of code: named constants, one error handler for both builds, in-order key loading with a power-cut-safe restart, and an install-time RAM check (see the code review report).

## Expected performance

On a Class A card with no native SHAKE, the design estimate was **Encaps in about 0.7 to 2.7 s with the fixed, cached peer key** in the Balanced profile, from the operation counts above and the unit costs below. The built V1 now gives a firmer figure: **1,629,994 Java Card bytecodes per Encaps, 2.23 M weighted units, so 1.1 to 4.5 s at 0.5 to 2 M units per second** (2.2 s at 1 M). The assumed speed has a spread of 4×, and Phase 0 replaces it with a measurement on the card.

These are V1 timings. V2 at level B adds shuffling, random delays and checks. Measured, it executes at most 1,762,207 bytecodes, 2.37 M units: **1.2 to 4.7 s, 6.1 % more than V1** (estimate: 0.9 to 3.5 s, or 0.5 to 2.0 s with vendor SHAKE). The optional V2.1 masking takes 2 to 8 s. V2 uses the same fused row product as V1, with the row checksums computed in the same pass, and a lazy shuffled inverse NTT. Its shuffled NTT runs group by group: the groups in a random order, the butterflies of each group in a second one, with the zeta read once per group. The remaining overhead is mostly that shuffle: 94,000 and 101,000 units per forward and inverse transform, against 82,000 and 90,000 in V1.

**Where the V1 time goes (measured).** Keccak 45 %, NTT and inverse NTT 27 %, row products 15 %, compression 7 %, CBD 3 %. Profiling the first build showed Keccak at 60 % and method calls at 22 % of the work; six changes cut Encaps from 6.66 M to 2.23 M units with the same RAM. The profiling report has the details.

**Unit costs assumed (Class A card, `int` backend).**

| Kernel | Estimated time | Built V1, measured units (time at 0.5–2 M/s) |
| --- | --- | --- |
| Keccak-f\[1600\], software | 40 to 150 ms | 117,195 (59 to 234 ms) |
| Forward or inverse NTT (1 poly) | 30 to 100 ms | about 82,000 / 90,000 (41 to 180 ms) |
| Base multiply-accumulate (1 poly) | 15 to 50 ms | about 27,600 per row term (14 to 55 ms) |
| Compress, decode or encode (1 poly) | 5 to 15 ms | about 14,000 to 18,000 (7 to 36 ms) |
| NVM write | 10 to 40 ms per KB | not measured |

**Estimated Encaps time.**

| Configuration | Low-RAM | Balanced | Fast |
| --- | --- | --- | --- |
| Fixed peer, Â cached unpacked (recommended) | 1.3 to 5.0 s | 0.7 to 2.7 s | 0.6 to 2.3 s |
| Fixed peer, Â cached packed (tight NVM) | 1.4 to 5.1 s | 0.8 to 2.8 s | 0.7 to 2.4 s |
| Fixed peer, Â cached unpacked, vendor SHAKE | 0.7 to 2.4 s | 0.4 to 1.5 s | 0.4 to 1.3 s |

- Registering the peer key at personalisation is a one-off cost of about 1.8 to 6.2 s: 39 permutations, the modulus check and 5.8 KB of NVM writes. The built applet measures 4.7 s at 1 M units per second (V2: 4.8 s), NVM writes excluded.
- The `short`-only backend (Class C) multiplies arithmetic time by about 3 and Keccak time by about 2, which gives 5 to 20 s per Encaps.
- Native SHA3-512 without SHAKE saves only the G permutation, about 40 to 150 ms. With H(ek) and Â precomputed, the 7 SHAKE256 noise permutations are what remains.
- For contactless use (ISO 14443), the platform sends S(WTX) automatically. Above about 2 s the user experience suffers, so a contactless deployment that needs under 1.5 s every time should pick a card with native SHAKE.
- Shuffling countermeasures (see the next section) add 10 to 30 %.

## Security design

An encapsulate-only card holds no long-term secret, so its two critical assets are **the authenticity of the registered peer key** and **the secrecy of each session's m and K**. If either fails, the attacker gets the session keys. Side-channel leakage now costs at most one session per attack trace, not the device key, which makes a non-certified portable implementation much easier to defend.

| Threat | V1 functional | V2 secured | Catalogue IDs | Where |
| --- | --- | --- | --- | --- |
| Peer-key substitution (attacker registers their own ek) | Plain registration APDU, no authentication; lab keys only | Registration only under SCP03 (C-MAC and C-DEC), or with an issuer signature on ek verified with native ECDSA. Slot locked after personalisation | LG-03, LG-04, LG-05, SE-07 | Applet, `PeerKeyStore` |
| Weak or repeated m | m from `RandomData.ALG_TRNG`; call result not checked | Same source, result checked, m not constant, RNG self-test at install; Encaps fails closed | SE-05, SE-10 | `MLKEM.encaps` |
| Timing from branches on secrets | No `if`, `switch`, `?:` or loop bound on m, r, e₁, e₂ or K; Decompress₁(m) and selections use masks (built into the kernels) | Same, plus a static checker in the build and constant-time compares | SC-02, SC-03, SC-04, SC-05 | Everywhere |
| Timing from division | No `/` or `%` on secrets; multiply-shift compression (built into the kernels) | Same | SC-02 | `Codec.compress` |
| Single-trace SPA on m encoding, CBD of r and NTT of r | None | Random shuffling of butterflies, coefficients, the three rᵢ and the 8 bits per byte of m; random delays. Costs 6.1 % (measured) | SC-08, SC-09, SC-10 | `Config.HARDENED`, `Ntt`, `Sampler` |
| Fault that skips noise or zeroes r (the ciphertext could then reveal m) | None | Control-flow counter over sampling and NTT loops; check that r̂ and e are not all zero; output released only after the checks | FI-03, FI-04, FI-10 | `MLKEM`, `Ntt`, `Sampler` |
| Malformed or corrupted peer key | ek modulus and length check at registration | Same, plus checksums per row of Â and over t̂, checked once per session | FI-06, SE-09 | `Codec`, `PeerKeyStore` |
| Skipped security checks | Single checks | Hardened booleans, double inverted checks, default-deny results, attack counter | FI-01, FI-02, FI-07, FI-09 | Applet, `Sec` |
| K leaving the card | K exported only by the debug CAP | K never output. KDF(K) fills `AESKey` objects, then K is zeroised | SE-03, LG-08 | Applet, build |
| Secrets left in memory | Workspace is `CLEAR_ON_DESELECT` | Same, plus explicit zeroing after each Encaps and on every exception (try/finally) | SE-06, SC-12, FI-12 | `Workspace` |
| Tearing during registration | Slot-valid flag set last inside a transaction | Same, plus tearing tests on every NVM-writing command | LG-06 | `PeerKeyStore` |
| Debug interfaces | Present in the debug CAP | Absent from the release CAP; build fails if referenced; CAP hash recorded | LG-12 | Build |
| Life cycle | IDLE and READY only | INSTALLED → PERSONALISED → LOCKED → TERMINATED | LG-05, SE-08 | Applet |

V1 keeps the constant-time kernels because they cost nothing and would be hard to add later. It is otherwise unprotected and must only hold lab keys.

The FO re-encryption, implicit rejection and private-key protection all run on the peer that decapsulates. They are outside this card's scope.

## Demonstration applet

`MLKEMDemoApplet` registers peer keys, encapsulates toward them, and uses the resulting session keys, over a proprietary command set (CLA 0x80). Large data uses ISO 7816-4 command chaining (CLA bit 0x10) and 61xx / GET RESPONSE, or a single extended-length APDU when the card supports it.

| INS | Command | Data in | Data out | Build |
| --- | --- | --- | --- | --- |
| 0x10 | REGISTER\_PEER\_KEY (P1 = slot, P2 = cache Â yes/no) | ek 1,184 B (chained), under SCP03 or followed by an issuer signature | H(ek) 32 B | both |
| 0x12 | GET\_PEER\_KEY\_INFO (P1 = slot) | none | H(ek), mode, lock state | both |
| 0x14 | DELETE\_PEER\_KEY / LOCK\_SLOT (P1 = slot) | none | none | both |
| 0x20 | ENCAPSULATE (P1 = slot 0, the fixed peer) | none | c 1,088 B (chained). Release: K stays inside and session keys are derived. Test: K 32 B is appended | both |
| 0x22 | ENCAPSULATE\_DERANDOMISED (P1 = slot) | m 32 B. Each ACVP vector's ek is registered first in an unlocked test slot | c and K | test |
| 0x40 | SESSION\_WRAP / UNWRAP | data | AES-GCM, or AES-CBC with CMAC, under the KDF(K) session keys | both |
| 0xF0 | GET\_INFO | none | version, profile, backend, native-algorithm flags, free RAM and NVM | both |
| 0xF2 | SELF\_TEST | none | pass or fail for the built-in known-answer tests (Keccak, NTT, one Encaps vector) and the RNG check | both |
| 0xFA–0xFE | KERNEL\_\* (Keccak-f, SHAKE, NTT, invNTT, basemul, CBD, SampleNTT, compress, codec) | raw operands | raw result | test |

**Session state machine.** IDLE → RECEIVING (registration data, at personalisation only) → COMPUTING → SENDING (61xx, lazily computed in Low-RAM) → READY (session keys available) → IDLE. These rules apply:

- A new INS during RECEIVING or SENDING aborts the session and zeroes the workspace.
- State lives in transient RAM, so deselection or power loss resets it to IDLE and destroys the session keys.
- Status words are fixed: 6700 wrong length, 6982 security status not satisfied (registration without a secure channel), 6985 conditions not satisfied, 6A80 ek fails the modulus check, 6A88 empty slot, 6F00 internal error.

**Long computations.** The platform sends T=0 procedure bytes or T=1 / ISO 14443 WTX automatically during long `process()` calls. With a cached key, Encaps normally completes within one APDU. For weak readers, the Low-RAM lazy output already spreads the work over the GET RESPONSE commands.

## Test environment

One JUnit 5 suite runs unchanged against four targets through a `CardTarget` interface. The library is plain Java Card-subset Java, so its kernels can also be tested directly on the JVM. Every result is checked against two independent oracles:

- the **NIST ACVP ML-KEM vectors**, imported from the usnistgov ACVP-Server JSON files. These are the encapDecap encapsulation groups (ek and m in, c and K expected) and the encapsulation key check (modulus check) groups. Derandomised Encaps in the test CAP makes these deterministic;
- **BouncyCastle ML-KEM** (bcprov 1.79 or later) on the host, which generates key pairs and **decapsulates every ciphertext the card produces**. A test passes only if the host's K equals the card's K (test CAP), or if the host can verify a MAC made under the card's session key (release CAP).

| Layer | Target | What it proves | Runs |
| --- | --- | --- | --- |
| L0 Unit | Plain JVM, library classes called directly | Kernel correctness: Keccak, NTT round-trip, reduction bounds, CBD distribution, codecs. Over 10⁵ random differential cases. JaCoCo coverage of at least 95 % | Every commit, about 1 min |
| L1 Applet | jCardSim 3.0.5 with the applet installed | APDU protocol, chaining, state machine, full ACVP suite end to end, negative and fuzz tests | Every commit, about 5 min |
| L2 Platform | Oracle Java Card SDK 3.1 simulator, CAP built by the official converter | Subset compliance (int, no long, transient limits), CAP size, real `getAvailableMemory`, exceptions | Every commit or nightly |
| L3 Card | Real Class A and Class B cards over PC/SC with GlobalPlatformPro and apdu4j | Timings, RAM and NVM fit, native-algorithm detection, tearing, WTX on contactless | Nightly on a self-hosted runner, and at release |

**Test catalogue.**

- **Known answers**: all ACVP ML-KEM-768 encapsulation and key-check groups, the SHA3 and SHAKE NIST vectors, and an in-card SELF\_TEST.
- **Round trip**: over 10⁴ random key pairs, the host registers ek in a test slot, the card encapsulates, and the host decapsulates with BouncyCastle. This runs in every profile, with Â both packed and unpacked.
- **Differential**: each KERNEL\_\* APDU compared with the host reference on random inputs, so a bug is located at kernel level on the real card.
- **Peer-key handling**: an ek with a coefficient of at least q is rejected (6A80). Wrong length is rejected. Registration without SCP03 or a valid signature is refused (6982). A locked slot cannot be overwritten. The Â cache matches a fresh expansion.
- **Randomness**: no two ciphertexts repeat over 10⁵ Encaps to one key. The RNG-failure path fails closed (simulated in jCardSim).
- **K confinement**: no release-CAP command ever returns K or the session keys, checked by an APDU sweep over every INS, P1 and P2.
- **Robustness**: APDU fuzzing (wrong order, abort mid-chain, oversize), deselection during a session, and tearing during registration. Tearing uses a reader with power control on the card, and the jCardSim tear hook in L1.
- **Constant-time evidence**: a dudect-style Welch t-test on Encaps response times over at least 10⁴ runs, with fixed versus random m in the test CAP. Static review: a CI script that scans the bytecode of secret-handling methods for branches on tainted locals. Lab SCA is optional.
- **Performance**: a benchmark job records Encaps and registration time and free RAM to CSV per card and profile. CI fails on a regression of more than 10 %.

**Tests per version.** V1 runs the catalogue above: ACVP vectors, BouncyCastle round trips, fuzzing and benchmarks. V2 runs all of V1 on the hardened build, plus the security tests below.

| Test | V1 | V2 | Pass criterion for V2 |
| --- | --- | --- | --- |
| ACVP Encaps vectors, BouncyCastle round trip | Yes | Yes | 100 % pass |
| V1 against V2 differential (same m) | — | Every commit | Byte-identical ciphertexts |
| APDU fuzzing, negative tests | Basic | Full grammar, every state | No crash, no unexpected status word |
| Tearing on every NVM-writing command | Registration only | All commands | State always consistent |
| Timing across random secrets | Smoke test | Full | No significant difference |
| TVLA leakage assessment (fixed vs random m) | — | 10⁵–10⁶ traces on the target card | abs(t) < 4.5 at every point |
| Single-trace profiling attack on NTT and Decompress₁(m) | — | In house, on an open sample | No better than guessing on the shuffled build |
| Fault simulation (skips and bit flips in bytecode) | — | Every instruction of Encaps and the checks | Each fault harmless or detected |
| Laser or EM fault campaign | — | If an open sample and bench are available | No exploitable fault |
| K-confinement sweep, debug-code check on the release CAP | — | Release build | No command returns K; CAP hash matches |

**Toolchain.** Gradle with a Java Card plugin (or ant-javacard), the Oracle Java Card SDKs 3.0.4, 3.0.5 and 3.1, JUnit 5, jCardSim, BouncyCastle, GlobalPlatformPro, and GitHub Actions. A Python helper based on a FIPS 203 reference converts the ACVP vectors and cross-checks BouncyCastle. Tool versions are from memory and are verified in Phase 0.

```
mlkem-javacard/
  lib/        org.pqc.mlkem      Keccak, ModArith, Ntt, Poly, Sampler, Codec, KPke, MLKEM768, KeyStore, Workspace
  applet/     org.pqc.mlkem.demo MLKEMDemoApplet (release CAP) + DebugApplet (test CAP)
  host/       CardTarget (JVM | jCardSim | Simulator | PCSC), CLI client, reference wrapper (BouncyCastle)
  vectors/    ACVP JSON + converters
  test/       L0..L3 suites, fuzz, timing (dudect), benchmarks
  ci/         GitHub Actions workflows, self-hosted reader runner config
  docs/       design (this document), APDU spec, memory map
```

## Development plan

The plan delivers a correct Encaps on a real card by **week 9**, the **V1 functional release in week 13**, and the **V2 secured release, ready for a certification lab, in week 24**. V1 assumes one Java Card engineer with part-time cryptographic review; a security engineer with a side-channel and fault bench joins for V2. The lab evaluation itself, typically 6 to 12 months, comes after G4 and is not in this plan.

*Chart: V1 functional ships in week 13; V2 secured is ready for the lab in week 24 (development roadmap · V1 in 8 phases and 4 gates, V2 in 5 phases and 1 gate, about 24 weeks)*

Each gate is a go or no-go checkpoint. At G0, if the measured costs point to an Encaps above about 3 s with a cached peer key on the chosen card, the project switches to a vendor-native API or a different card before writing more code.

| Phase | Release | Main deliverables | Exit check |
| --- | --- | --- | --- |
| P0 Platform characterisation (W0–W2) | V1 | Microbenchmark applet: bytecode, `int` vs `short`, transient vs persistent array access, native SHA3 and SHAKE probe, TRNG availability, `getAvailableMemory`. Calibrated cost model. Ask the vendor for platform guidance and the ETR for composition, needed by V2 | G0: target card and profile chosen |
| P1 Host reference, vectors, CI (W1–W3) | V1 | Gradle build of V1, V2 and debug CAPs from `Config.HARDENED`, `CardTarget` for 4 targets, BouncyCastle oracle, ACVP import, GitHub Actions | First green CI run with empty kernels |
| P2 Keccak, SHA-3, SHAKE (W3–W5) | V1 | `int` and `short` cores, incremental API, native adapter, minimal debug applet | All NIST SHA3 and SHAKE vectors pass on the card; permutation time measured |
| P3 Arithmetic kernels (W4–W7) | V1 | ModArith backends, NTT and inverse NTT, basemulAcc, SampleNTT, CBD, codecs, compression, Decompress₁; countermeasure hooks left empty | 10⁵ differential cases pass on the JVM; kernel APDUs match on the card |
| P4 K-PKE Encrypt and Encaps (W7–W9) | V1 | Encaps with the registered fixed peer key, streaming output, `PeerKeyStore` | G1: ACVP encapsulation 100 % and host round trip pass on jCardSim, the simulator and the card |
| P5 Profiles and Â cache (W9–W10) | V1 | Low-RAM lazy output, Fast profile, Â expansion at registration | RAM per profile and Encaps time measured on the card |
| P6 Applet, registration, CLI (W10–W12) | V1 | Full command set, chaining, plain registration, KDF session keys, CLI client | G2: V1 RAM and time targets met for the chosen profile |
| P7 V1 tuning and reports (W12–W13) | V1 | Unrolling and profiling, benchmark CSVs, APDU spec, integration guide for the peer | G3: V1 functional release, test and benchmark report |
| P8 Countermeasure framework, logical and secrets (W13–W15) | V2 | `Sec` hooks filled: hardened booleans, double checks, control-flow counter, wipes. SCP03 or signed registration, slot locking, life cycle and attack counter, K confinement, strict APDU parsing (LG and SE families) | V1/V2 differential test green; LG and SE review checklist closed |
| P9 Fault countermeasures (W15–W17) | V2 | r̂ and e weight checks, loop completion checks, Â and t̂ checksums, output gating, exception hygiene (FI family) | Fault simulation: every single skip or bit flip harmless or detected |
| P10 Side-channel hiding (W16–W19) | V2 | Shuffled NTT, basemul, CBD and Decompress₁(m); random delays; constant-time compares; static checker in the build (SC family, level B) | V2 RAM ≤ 4.5 KB and Encaps ≤ 3.5 s on the card |
| P11 In-house evaluation (W19–W22) | V2 | TVLA, single-trace profiling attempt, timing, full fuzzing, tearing on all commands, optional laser or EM campaign | Findings list with a severity for each |
| P12 Fix round and evidence pack (W22–W24) | V2 | Fixes for P11 findings; Security Target inputs, ADV\_ARC, tagged source, test reports, guidance mapping, CAP hashes | G4: V2 ready for the lab, no open high-severity finding |
| P13 Optional V2.1 masking (+6 to 8 weeks) | V2.1 | First-order masking of r, e₁, e₂ and m, masked CBD, masked Keccak if no hardened native SHA3 (level C) | Only if P11 or the lab breaks level B |

If the target card offers vendor SHAKE, P2 shrinks to the native adapter and V1 ships about 3 weeks earlier. A hardened native SHA3 and SHAKE also removes most of the Keccak work from P10 and from the optional P13.

## Risks, open questions and decisions needed

The largest risks are Keccak performance on the chosen card and the trust placed in the registered peer key. Phase 0 measures the first. The registration design in P6 addresses the second.

| Risk | Likelihood | Impact | Mitigation |
| --- | --- | --- | --- |
| Software Keccak slower than estimated | Medium | Encaps over 3 s even with a cached key | Measure in Phase 0. The built core is already unrolled: 117,195 units per permutation, 45 % of Encaps. Then a vendor SHAKE. Fall back to a vendor ML-KEM API |
| Peer key substituted at registration | Low with SCP03 | Every session key exposed | Registration only under SCP03 or with an issuer signature. Slot locking after personalisation |
| Weak platform RNG | Low | m predictable, so K predictable | Approved TRNG or DRBG only, self-test at startup, fail closed |
| Target card lacks `int` or has under 4 KB RAM | Medium | 3× slower, or Low-RAM only | Choose the card early. The `ShortLimb` backend and Low-RAM profile are already designed |
| Vendor-specific Java Card quirks (transient limits, extended APDU, WTX) | Medium | Integration delay | L2 simulator plus at least 2 real card models in L3 from Phase 2 onward |
| FIPS 203 errata or ACVP vector updates | Low | Re-test | Vectors are versioned in the repo, and CI re-runs them on every update |

**Risks specific to the V1 and V2 split:**

| Risk | Release | Mitigation |
| --- | --- | --- |
| V1 is deployed with real keys because it works | V1 | V1 CAP refuses to lock or personalise; its AID and version string say "not for production"; release notes state it |
| Countermeasures added late break correctness | V2 | Hooks in place from P3; V1/V2 differential test on every commit |
| V2 exceeds 4.5 KB RAM or 3.5 s on the chosen card | V2 | Measure level B cost in P0 with a shuffled NTT prototype; fall back to the Low-RAM profile for V2 |
| In-house or lab evaluation breaks level B | V2 | Optional P13 masking (V2.1), which needs an 8 KB RAM card and 6 to 8 more weeks |
| Platform guidance arrives late | V2 | Request it in P0; P8 cannot close without it |

**Decisions.**

- [x] Operations on the card: Encaps only. KeyGen and Decaps run on the peer. Decided on 16 December 2026.
- [ ] Target card or cards, and whether the vendor exposes SHA3, SHAKE or ML-KEM natively.
- [x] Peer key: one fixed peer, registered once at personalisation with the Â cache. Decided on 16 December 2026.
- [ ] How registration is authenticated: SCP03 at personalisation, or an issuer signature (which algorithm).
- [ ] What K is used for: on-card secure messaging (session keys stay inside), or export to the host application. Export weakens the design.
- [ ] Contact or contactless interface, and the acceptable Encaps time.
- [ ] Default RAM profile.
- [ ] Certification target (none, FIPS 140-3 or CC) and the required side-channel level.
- [ ] Adopt the V1 functional and V2 secured split, with one code base and a compile-time switch
- [ ] V2 target: hardening level B, with masking (V2.1) only if the evaluation requires it
- [ ] Certification scheme and lab for V2: CC composite, EMVCo or FIPS 140-3
