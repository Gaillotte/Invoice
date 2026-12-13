---
title: Low-memory ML-DSA in C for embedded devices
subtitle: Design document: how every operation of FIPS 204 is implemented with the least RAM, where every byte goes, and how it is checked
---

# 1. Summary, goals and non-goals

This document describes how the library implements ML-DSA, the module-lattice digital signature algorithm standardised by NIST in FIPS 204 (August 2024), for small microcontrollers. It is the counterpart of *Low-memory ML-KEM in C for embedded devices*, and the two algorithms share one library (`libpqc`), one Keccak implementation and one build.

**The result in one table** (Cortex-M4, worst-case stack from the call graph of the clang `-Os` objects, default recompute mode):

| | ML-DSA-44 | ML-DSA-65 | ML-DSA-87 |
| --- | ---: | ---: | ---: |
| Key generation, stack | 2,864 B | 2,864 B | 2,864 B |
| Signing, stack | 4,192 B | 4,256 B | 4,320 B |
| Verification, stack | 2,936 B | 2,952 B | 2,968 B |
| Static RAM (.data + .bss) | 0 B | 0 B | 0 B |
| Code (flash), with Keccak | 8,572 B | 8,476 B | 8,532 B |
| Signing, Cortex-M4 instructions (median) | 58.7 M | 142.7 M | 185.3 M |

The stack is the same for all three sets within 130 bytes, because no buffer depends on k or l in recompute mode: only the hint bitmap (k·32 bytes) grows.

**Version 2.** The library has two implementations of ML-DSA, chosen at compile time with `MLDSA_VERSION` (chapter 15). The figures above are those of V1, the default. V2 (`-DMLDSA_VERSION=2`) signs in **3,112 B** for every parameter set (−27% against V1) and generates keys in **2,592 B**, at the price of more signing time (on the emulated Cortex-M4, median signing instructions +38%, +25% and +6% for ML-DSA-44, -65 and -87); outputs are byte-identical, and verification is the same code. With V2, signing and verification need about the same RAM (3.1 KB and 3.0 KB).

A reference-style implementation keeps the expanded matrix and every vector in RAM: 50 to 100 KB for signing. Published low-memory work on Cortex-M4 reached under 12 KB (Greconici, Kannwischer and Sprenkels, TCHES 2021) and under 7 KB for key generation and signing, under 3 KB for verification (Bos, Renes and Sprenkels, AFRICACRYPT 2022). This design signs in about 4 KB and verifies in under 3 KB for every parameter set, at the price of recomputing the matrix product twice per attempt.

**Goals.**
- Bit-exact FIPS 204 for ML-DSA-44, -65 and -87: key generation from a 32-byte seed ξ, signing (pure with a context, HashML-DSA with a caller-supplied pre-hash, the internal interface, and external μ), deterministic and hedged, verification.
- Lowest peak RAM with a documented worst case, and RAM that does not grow with the message length.
- Constant time with respect to secrets; only decisions that FIPS 204 makes public are branches.
- C99, no heap, no variable-length arrays, no recursion, no writable global data.
- The same API shape and build modes as the ML-KEM part.

**Non-goals.** Maximum speed, assembly, and full protection against physical attacks (the secure build adds fault detection and desynchronisation; masking is not implemented, see chapter 13).

**How this document was produced.** The plan foresaw this document before the code. Because the whole plan was implemented in one pass, it was written from the implementation and its measurements; every figure here comes from the KPI report (`report/KPI.md`), and every data flow was checked against FIPS 204 by the test vectors (chapter 14).

# 2. Memory budget

## 2.1 What a straightforward implementation keeps

Each polynomial has n = 256 coefficients; as 32-bit integers it takes 1,024 bytes. A reference-style signer expands the matrix Â once and keeps every vector:

| Object | Polynomials | ML-DSA-44 | ML-DSA-65 | ML-DSA-87 |
| --- | --- | ---: | ---: | ---: |
| Â (NTT domain) | k·l | 16 KB | 30 KB | 56 KB |
| s1, s2 (NTT domain) | l + k | 8 KB | 11 KB | 15 KB |
| t0 (NTT domain) | k | 4 KB | 6 KB | 8 KB |
| y, z | 2l | 8 KB | 10 KB | 14 KB |
| w, w1 (and w0) | 2k to 3k | 8–12 KB | 12–18 KB | 16–24 KB |
| c, h, scratch | 2 to 3 | 2–3 KB | 2–3 KB | 2–3 KB |
| **Total** | | **about 46–51 KB** | **about 71–78 KB** | **about 111–120 KB** |

Implementations that sample Â on the fly and pack the secrets bring this down to the 12 KB and 7 KB figures quoted above.

## 2.2 What this library keeps

The principle is the one of the ML-KEM part: **nothing that can be recomputed or read from the caller's buffers is kept**. In recompute mode, signing holds three polynomials (3 KB) plus one Keccak state at a time; verification and key generation hold two.

| Operation | Recompute mode (default) | Balanced mode |
| --- | --- | --- |
| Key generation | acc, tmp (2 KB), seeds (128 B), one Keccak state | + NTT(s1): l KB |
| Signing | ĉ, acc, tmp (3 KB), hint bitmap (k·32 B), ρ″ (64 B), the c̃ hash state and one sampler state | w kept instead of acc: + (k − 1) KB |
| Verification | acc, tmp (2 KB), c̃′ (≤ 64 B), the c̃ hash state and one sampler state | + NTT(z): l KB |

Measured (worst-case) figures for every set and mode are in chapter 11. V2 (chapter 15) removes ĉ and the hint bitmap from signing, and the seeds from key generation.

**Caller buffers.** pk (1,312 / 1,952 / 2,592 B), sk (2,560 / 4,032 / 4,896 B) and the signature (2,420 / 3,309 / 4,627 B) belong to the caller. sk and pk are only read and may stay in flash. The message is never stored: it is absorbed into μ as it arrives.

# 3. Streaming rules

The rules of the ML-KEM design still apply:

1. **The matrix is sampled on use.** Each entry Â[i][j] = RejNTTPoly(ρ ‖ j ‖ i) is squeezed from SHAKE128 three bytes at a time, and each accepted coefficient is multiplied straight into an accumulator (`mat_acc`). Â is never stored.
2. **One accumulator per row.** A matrix-vector product is computed one output row at a time.
3. **Packed vectors stay in the caller's buffers.** s1, s2 and t0 are read from sk, t1 from pk, z from the signature, one polynomial at a time.
4. **Outputs are written at once.** t1 and t0 go into pk and sk as soon as a row of t is final; z goes into the signature as soon as it is computed.
5. **One Keccak state per stream**, wiped when the stream ends.
6. **Recompute when RAM is short.** The balanced mode trades RAM for fewer recomputations.

ML-DSA adds:

7. **Regenerate y.** The mask y = ExpandMask(ρ″, κ) is a pure function of ρ″ and the counter; it is regenerated one polynomial at a time whenever it is needed (three times per attempt in recompute mode).
8. **Hash w1 row by row.** c̃ = H(μ ‖ w1Encode(w1)) is absorbed incrementally: each row of w is decomposed and its high bits packed into the hash, then dropped.
9. **Use the signature buffer as workspace.** c̃ and z are written into the signature during the attempt; the hints are kept as a k × 256-bit bitmap and encoded only once the attempt is accepted.
10. **Absorb the message incrementally.** μ = H(tr ‖ M′, 64) is computed with `mldsa_mu_init_*`, `mldsa_mu_update` and `mldsa_mu_final`, so a message of any length needs 200 bytes of state.
11. **Keep ĉ once per attempt.** c = SampleInBall(c̃) is transformed once (ĉ = NTT(c), 1 KB) and reused for c·s1, c·s2 and c·t0 of every row.

*V2 reverses rule 11* (chapter 15): it keeps c as two 32-byte bit masks and computes c·s2 and c·t0 one coefficient at a time, and it writes the hints straight into the signature (rule 9) instead of a bitmap.

*Deviation from the plan.* The plan proposed a sparse multiplication by c in the normal domain (c has only τ non-zero coefficients). The implementation instead stores ĉ and multiplies in the NTT domain: unpack one secret polynomial into tmp, NTT, pointwise product with ĉ, inverse NTT. This costs one extra 1 KB polynomial but is constant time without any care about the positions of c (a sparse product indexed by the positions of c must hide them, which costs a masked scan over all 256 positions for each of the τ terms), and it is faster: τ·n = 15,000 multiply-adds for the sparse product against about 2 × 1,024 butterflies plus 256 products for the NTT route.

# 4. Data flow: key generation

FIPS 204 Algorithm 6 (ML-DSA.KeyGen_internal), as `mldsaXX_keypair_internal(pk, sk, xi)`:

1. (ρ, ρ′, K) = H(ξ ‖ k ‖ l, 128). The 128 bytes are the only seed storage. ρ is copied into pk and sk, K into sk.
2. For r = 0 … l + k − 1: s = RejBoundedPoly(ρ′ ‖ r) into tmp, packed at once into sk (s1 then s2, which are contiguous in sk). Nothing of s1 or s2 stays in RAM.
3. For each row i = 0 … k − 1:
   - acc = Σj Â[i][j] ∘ NTT(s1[j]): s1[j] is unpacked from sk into tmp and transformed (recompute), or read from the l transformed polynomials kept on the stack (balanced);
   - acc = InvNTT(acc) + s2[i] (s2[i] unpacked into tmp);
   - per coefficient: t = acc mod q, (t1, t0) = Power2Round(t); t1 is packed into pk (10 bits), t0 into sk (13 bits).
4. tr = H(pk, 64) into sk.
5. The seeds, acc, tmp and the Keccak state are wiped.

**RAM held:** seeds (128 B) + acc + tmp (2 KB) + one Keccak state (200 B, in the sampler being called). The secret s1 is unpacked and transformed k·l times in recompute mode (once per matrix entry); balanced mode does it l times.

# 5. Data flow: signing

FIPS 204 Algorithm 7 (ML-DSA.Sign_internal), as `sign_core(sig, mu, rnd, sk)`:

1. **μ** is computed before the core runs (chapter 8), from tr (in sk) and the message.
2. **ρ″** = H(K ‖ rnd ‖ μ, 64), rnd = 32 zero bytes for deterministic signing.
3. **Attempt loop**, κ = 0, l, 2l, …:
   - **(a) w and c̃.** For each row i: acc = Σj Â[i][j] ∘ NTT(y[j]), each y[j] regenerated from (ρ″, κ + j) into tmp and transformed; InvNTT; w1 = HighBits(acc) is packed (6 bits for ML-DSA-44, 4 bits otherwise) into the c̃ hash. After the last row, c̃ is squeezed straight into the signature. *Balanced mode:* the loops are swapped (for each j, y[j] is generated once and multiplied into all k rows of w kept on the stack), so y is generated l times instead of k·l times.
   - **(b) ĉ** = NTT(SampleInBall(c̃)), kept for the attempt.
   - **(c) z.** For each r: tmp = s1[r] unpacked, multiplied by c (NTT, product with ĉ, inverse NTT), then y[r] regenerated and added. Each coefficient is checked (‖z‖∞ < γ1 − β) and packed into the signature. If any coefficient fails, the attempt restarts (step e).
   - **(d) Second pass: r0, c·t0, hints.** For each row i: w_i is recomputed (recompute mode) or taken from the stack (balanced); w_i −= c·s2[i]; r0 = LowBits(w_i − c·s2[i]) is checked (‖r0‖∞ < γ2 − β); c·t0[i] is computed in tmp and checked (‖c·t0‖∞ < γ2); the hint bit MakeHint(−c·t0, w − c·s2 + c·t0) goes into the bitmap and is counted. The hint count must not exceed ω.
   - **(e) Decision.** If any check failed: the next attempt starts with κ += l. Otherwise the hints are encoded into the signature (positions per row, then the k cumulative counts) and the signature is complete.
4. ρ″, the hint bitmap, ĉ, the work polynomials and the hash state are wiped. On any failure, the whole signature buffer is wiped.

**Matrix passes per attempt.** Recompute mode computes w = A·y twice per accepted attempt (step a and step d) and once per attempt rejected on z; each pass samples all k·l entries of Â and regenerates and transforms y k·l times. Balanced mode computes it once, and regenerates y l times in step (a) plus l times in step (c).

**RAM held at the peak** (inside step a or d, while a matrix entry is being sampled): ĉ, acc, tmp (3 KB), the hint bitmap (k·32 B), ρ″ (64 B), the c̃ hash state (208 B with its counters), and the SHAKE128 state of the matrix sampler. The signature buffer, sk and the message are the caller's.

# 6. The rejection loop

**Why each check exists.**

| Check | Bound | Why |
| --- | --- | --- |
| ‖z‖∞ < γ1 − β | γ1 − β | z = y + c·s1 must not reveal s1: rejection makes z independent of s1 |
| ‖r0‖∞ < γ2 − β | γ2 − β | Ensures HighBits(w − c·s2) = HighBits(A·z − c·t1·2^d − c·t0 …) so the verifier recomputes the same w1 (correctness), and hides s2 |
| ‖c·t0‖∞ < γ2 | γ2 | Bounds the error the hints must absorb |
| Hint count ≤ ω | ω | The hint encoding has room for ω positions |

**Expected attempts.** FIPS 204 gives an expected number of repetitions of 4.25, 5.1 and 3.85 for ML-DSA-44, -65 and -87. The KPI report shows the effect: the mean signing time is several times the time of one attempt, and the slowest calls (p95, max) take many attempts.

**What is public.** The decision to restart, and which check failed, are public by design: an observer sees the signing time anyway. The values behind the decisions (the coefficients of z, r0, c·t0) are secret. The code therefore computes each check without branches (`mldsa_ge`, `mldsa_abs`), ORs the results into one flag over the whole polynomial, and only the final flag is a branch (declassified for the constant-time check). The hints of the accepted attempt become part of the signature and are declassified then.

**Cap.** `MLDSA_MAX_ATTEMPTS` (default 1,000) bounds the loop; past it the function returns `MLDSA_ERR_ATTEMPTS` with the signature wiped. The probability of needing more than 1,000 attempts is below 2^−200 for every parameter set (each attempt is accepted with probability above 1/6), so the cap only matters against faults.

**Between attempts.** z in the signature buffer is overwritten by the next attempt, and the hint bitmap is cleared; nothing else of a rejected attempt survives (y is regenerated, never stored). The buffers are wiped when the function returns.

# 7. Data flow: verification

FIPS 204 Algorithm 8 (ML-DSA.Verify_internal), as `verify_core(sig, mu, pk)`:

1. **Lengths.** Signature and pk must have the exact lengths, or `MLDSA_ERR_LENGTH`.
2. **Decode and check the encoding first,** before any arithmetic (HintBitUnpack, Algorithm 21): each row's cumulative count must not decrease and must not exceed ω; positions within a row must strictly increase; unused positions must be zero. Then every coefficient of z must satisfy ‖z‖∞ < γ1 − β. A malformed signature is rejected after reading it once.
3. **μ** = H(tr ‖ M′), tr = H(pk) computed by streaming pk (chapter 8).
4. **Per row i:** tmp = NTT(SampleInBall(c̃)); acc = NTT(t1[i] · 2^d) (t1 read from pk); acc = −acc ∘ tmp; then for each j, acc += Â[i][j] ∘ NTT(z[j]) with z[j] unpacked from the signature into tmp and transformed (recompute) or taken from the l polynomials transformed once (balanced); InvNTT; w1′ = UseHint(h, acc) per coefficient, walking the hint list; w1′ packed into the hash.
5. **Compare** H(μ ‖ w1′) with c̃.

**RAM held:** acc, tmp (2 KB), the c̃ hash state, c̃′ (up to 64 B), and one sampler state. c is regenerated for every row (k times SampleInBall) rather than kept, which saves 1 KB.

# 8. Message interfaces

| Interface | M′ absorbed after tr | Function |
| --- | --- | --- |
| Pure ML-DSA (with context) | 0 ‖ len(ctx) ‖ ctx ‖ M | `mldsaXX_sign`, `mldsaXX_verify` |
| HashML-DSA | 1 ‖ len(ctx) ‖ ctx ‖ OID ‖ PH(M) | `mldsaXX_sign_prehash`, `mldsaXX_verify_prehash` |
| Internal | M′ as given | `mldsaXX_sign_internal`, `mldsaXX_verify_internal` |
| External μ | — (the caller gives μ) | `mldsaXX_sign_mu`, `mldsaXX_verify_mu` |

- The context is at most 255 bytes (`MLDSA_ERR_LENGTH` otherwise).
- For HashML-DSA the caller computes PH(M) with its own hash and passes the DER-encoded OID of that hash (11 bytes for the SHA-2, SHA-3 and SHAKE functions of FIPS 204). The library does not include SHA-2: on a device, the pre-hash usually comes from a hardware hash engine or from the host. The test vectors cover all 12 hash functions of FIPS 204.
- **Streaming.** For long messages, the caller uses the μ API and then `sign_mu`:

```c
mldsa_mu_t st;
uint8_t tr[64], mu[64];
memcpy(tr, sk + 64, 64);                 /* or mldsa_tr_from_pk(tr, pk, pk_len) */
mldsa_mu_init_pure(&st, tr, ctx, ctx_len);
while (more) mldsa_mu_update(&st, chunk, chunk_len);
mldsa_mu_final(&st, mu);
mldsa65_sign_mu(sig, mu, rnd, sk, sk_len);
```

The convenience functions (`sign`, `verify`, …) compute μ in a separate, non-inlined function, so its Keccak state is gone before the signing core runs.

# 9. Arithmetic

- **Field.** q = 8,380,417 = 2^23 − 2^13 + 1. Coefficients are 32-bit signed integers. `mldsa_mont(a)` = a·2^−32 mod q for 64-bit products; `mldsa_reduce32` maps into about ±6.3 M; `mldsa_caddq` and `mldsa_freeze` give the standard representative. All without branches.
- **NTT.** 8 layers of Cooley–Tukey butterflies with ζ = 1,753 (a primitive 512th root of unity), 256 precomputed constants in Montgomery form (1 KB of flash, checked by a unit test against ζ^brv8(k)·2^32 mod q). The inverse NTT uses Gentleman–Sande butterflies and multiplies by f = 41,978 = 2^64/256 mod q, so `invntt_tomont(ntt(a)) = a·2^32`, which cancels the 2^−32 of one pointwise Montgomery product.
- **Power2Round, Decompose, HighBits, LowBits, MakeHint, UseHint.** Decompose uses the multiply-and-shift formulas of the reference implementation (no division); the exceptional case r − r0 = q − 1 is handled without a branch. CCTV's field test hashes these functions over all q inputs for both γ2, and the library matches (unit test).
- **Samplers.** ExpandA (RejNTTPoly: 23-bit candidates, rejected if ≥ q; public), ExpandS (RejBoundedPoly: half-bytes, rejected if ≥ 15 for η = 2 or ≥ 9 for η = 4; the rejection does not depend on the accepted values, and t mod 5 is computed as t − 5·⌊205t/1024⌋), ExpandMask (18- or 20-bit fields from SHAKE256, no rejection), SampleInBall (masked swaps over the whole prefix, so the positions of c do not appear in the memory access pattern).
- **Bit packing.** One pair of helpers (`get_bits`, `put_bits`) reads and writes little-endian bit fields of any width at any position; every encoding of FIPS 204 (3, 4, 6, 10, 13, 18, 20 bits) uses it, which lets s1, s2, t0, t1 and z be read coefficient by coefficient in any order.

# 10. API

```c
#include "mldsa.h"   /* or pqc.h for both algorithms */

int mldsa65_keypair_internal(uint8_t pk[1952], uint8_t sk[4032], const uint8_t xi[32]);
int mldsa65_sign(uint8_t sig[3309], const uint8_t *m, size_t m_len,
                 const uint8_t *ctx, size_t ctx_len, const uint8_t *rnd /* NULL = deterministic */,
                 const uint8_t *sk, size_t sk_len);
int mldsa65_verify(const uint8_t *sig, size_t sig_len, const uint8_t *m, size_t m_len,
                   const uint8_t *ctx, size_t ctx_len, const uint8_t *pk, size_t pk_len);
/* also: _sign_prehash, _sign_internal, _sign_mu, _verify_prehash, _verify_internal,
   _verify_mu, _check_sk, and the mldsa_mu_* streaming functions */
```

| Return code | Value | Meaning |
| --- | ---: | --- |
| 0 | 0 | Success / valid signature |
| `MLDSA_ERR_LENGTH` | −1 | Wrong key or signature length, or context over 255 bytes |
| `MLDSA_ERR_INPUT` | −2 | Secret key with a coefficient of s1 or s2 outside [−η, η] |
| `MLDSA_ERR_FAULT` | −3 | Secure build: a countermeasure detected a fault |
| `MLDSA_ERR_ATTEMPTS` | −4 | The attempt cap was reached (only under faults) |
| `MLDSA_ERR_VERIFY` | −5 | Invalid signature |

- Key generation takes ξ, and signing takes rnd: the random source is the caller's (a TRNG or an approved DRBG). Pass a fresh rnd for hedged signing; NULL selects deterministic signing.
- The signature buffer must not be read unless the call returned 0: it is wiped on every error.
- All functions are re-entrant and use no global state.
- **Build switches** (compile `mldsa.c` once per parameter set): `MLDSA_PS` = 44, 65 or 87; `MLDSA_RECOMPUTE` = 1 (default) or 0 (balanced); `MLDSA_SECURE` = 0 or 1; `MLDSA_VERSION` = 1 (default) or 2 (chapter 15; V2 requires recompute mode, and V2 with `MLDSA_RECOMPUTE=0` is a build error). The API, the sizes and the outputs are the same in every combination: an application changes version by recompiling, not by changing code. CMake builds `pqc`, `pqc_balanced`, `pqc_secure` (V1) and `pqc_v2`, `pqc_v2_secure` (V2).

# 11. Stack: estimates and measurements

The estimate counts the buffers of chapter 2 plus about 600 to 900 bytes for the Keccak state, counters and call frames. The measurements are the worst case from the call graph (clang, Cortex-M4, `-Os`) and the peak measured by stack painting on the emulated Cortex-M4 (gcc firmware). They became the budgets in `kpi_budgets.json`.

| Set | Operation | Estimate (chapter 2) | Worst case, clang | Measured, QEMU (gcc) | Balanced, worst case | Secure, worst case |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| ML-DSA-44 | keygen | 2.9 KB | 2,864 B | 2,808 B | 6,968 B | 2,880 B |
| ML-DSA-44 | sign | 4.2 KB | 4,192 B | 4,096 B | 7,256 B | 4,200 B |
| ML-DSA-44 | verify | 3.0 KB | 2,936 B | 2,880 B | 7,032 B | 3,280 B |
| ML-DSA-65 | keygen | 2.9 KB | 2,864 B | 2,808 B | 7,992 B | 2,880 B |
| ML-DSA-65 | sign | 4.3 KB | 4,256 B | 4,160 B | 9,368 B | 4,264 B |
| ML-DSA-65 | verify | 3.0 KB | 2,952 B | 2,896 B | 8,072 B | 3,304 B |
| ML-DSA-87 | keygen | 2.9 KB | 2,864 B | 2,808 B | 10,040 B | 2,880 B |
| ML-DSA-87 | sign | 4.3 KB | 4,320 B | 4,224 B | 11,488 B | 4,328 B |
| ML-DSA-87 | verify | 3.0 KB | 2,968 B | 2,912 B | 10,136 B | 3,320 B |

The deepest path of ML-DSA-65 signing is mldsa65_sign → sign_any → mldsa65_sign_mu → sign_core (3,648 B: the three polynomials, the hint bitmap, ρ″ and the c̃ hash state) → expand_mask → shake256_seed → pqc_keccak_absorb → pqc_keccak_f1600. The budgets in `kpi_budgets.json` are these worst cases plus about 10%. The caller's buffers come on top (chapter 2.2): with both keys in RAM, ML-DSA-65 signing needs about 11.6 KB in total, of which the library's share is 4.3 KB.

- The stack does not depend on the number of attempts or on the message length.
- V2 (chapter 15) brings signing down to 3,112 B and key generation to 2,592 B for every set; verification is unchanged.
- Balanced mode adds k − 1 KB to signing, l KB to verification and l KB to key generation.
- The secure build adds the verify-after-sign pass (its own frame, after the signing core has returned) and the key-pair check; its peak is the larger of the two passes.

**Time.** On the emulated Cortex-M4 (instruction counts, median over the database's calls):

| Set | Mode | keygen | sign (median) | sign (max) | verify |
| --- | --- | ---: | ---: | ---: | ---: |
| ML-DSA-44 | recompute | 6.9 M | 58.7 M | 594 M | 7.8 M |
| ML-DSA-44 | balanced | 6.5 M | 27.1 M | 661 M | 7.3 M |
| ML-DSA-65 | recompute | 12.4 M | 142.7 M | 658 M | 13.7 M |
| ML-DSA-65 | balanced | 11.7 M | 63.7 M | 604 M | 12.7 M |
| ML-DSA-87 | recompute | 21.5 M | 185.3 M | 668 M | 23.8 M |
| ML-DSA-87 | balanced | 20.0 M | 71.6 M | 671 M | 21.9 M |

At 168 MHz and roughly one instruction per cycle (a lower bound: loads and multiplies take longer), a median ML-DSA-65 signature takes under one second in recompute mode and about 0.4 s in balanced mode; verification takes about 0.1 s. The maximum comes from the database vectors that need many attempts. The minimum is not shown because the signing figures also include invalid-input vectors, which return before the first attempt. On the host (Xeon, 2.3 GHz), balanced signing is 2.1 to 2.6 times faster than recompute; key generation and verification differ by under 10%.

Signing time varies with the number of attempts: the minimum is one attempt, the median and mean several. Recompute mode pays about two matrix passes per attempt; balanced mode one.

# 12. Combined library

| Shared | Where |
| --- | --- |
| Keccak-f[1600] with incremental absorb and squeeze, SHA3 and SHAKE | `src/common/fips202.c` |
| Wiping, value barriers, the constant-time declassification hook | `src/common/pqc_common.c`, `pqc_common.h` |
| Platform hooks of the secure build (`pqc_platform_random32`, `pqc_platform_fault`) | `include/pqc_platform.h` |
| Build modes rec / bal / sec, one CMake library each (`pqc`, `pqc_balanced`, `pqc_secure`) | `CMakeLists.txt` |
| Test platform layer, SQLite, KPI and report tools, QEMU firmware | `tests/`, `tools/`, `target/` |

- **Symbol prefixes:** `mlkemNNN_`, `mldsaNN_`, `mldsa_` (shared ML-DSA functions), `pqc_` (common code). No symbol clashes; each algorithm's internal functions are `static`.
- **Flash** (Cortex-M4, clang `-Os`): Keccak and helpers 1.3 KB, shared ML-DSA code (NTT, μ) 1.9 KB, each ML-DSA parameter set 5.3 to 5.4 KB. ML-DSA-65 alone needs 8.5 KB; ML-KEM-768 and ML-DSA-65 together 13.3 KB; all six parameter sets in one image 32.5 KB.
- **Stack:** an application that uses both algorithms needs the larger of the two peaks, not their sum: no ML-DSA function calls ML-KEM or the reverse.

# 13. Side-channel and fault notes

**Constant time.** Every function that handles secrets runs in time and with memory addresses independent of them. The Valgrind check (`ct_check_mldsa`) marks ξ, K, s1, s2, t0 and rnd as secret and runs key generation, deterministic and hedged signing for all three sets with 0 reports. Declassified by design: ρ, t1, the rejection decisions of RejBoundedPoly and SampleInBall (they depend on bytes independent of the accepted values), each attempt's restart decision, the accepted hints. A negative control without declassification must report errors, and does. The check runs with gcc and clang: clang at first compiled the masked selections of Decompose and SampleInBall into conditional moves on secret data, which gcc did not; value barriers (`ct_barrier_u32`) fixed both.

**Attacks on signing** and how the secure build (`MLDSA_SECURE=1`) answers them, in short (details in chapter 12 of the countermeasures catalog):

| Attack | Countermeasure |
| --- | --- |
| Differential fault attack on deterministic signing (one faulty, one correct signature of the same message reveal s1) | Verify-after-sign; hedged signing |
| Loop-abort (SampleInBall or c·s1 cut short) | Verify-after-sign; loop-completion checks |
| Skipped rejection checks (a z out of bound is released) | Verify-after-sign (verification checks the bound) |
| Fault on the verification decision | Two comparison accumulators, control-flow counter |
| Corrupted key generation | Key-pair consistency check (t1 recomputed and compared, tr compared) |
| Corrupted stored key | Verify-after-sign recomputes t1 from s1, s2 and compares H(pk) with tr |
| Leakage of rejected challenges, DPA on s1, s2 | Shuffled z rows and products, random delays; masking would be needed and is not implemented |

**Verify-after-sign without the public key.** The signing API takes only sk, so the verification recomputes t1 = Power2Round(A·s1 + s2) row by row from sk while verifying (no extra buffer: acc and tmp are reused), and checks that H(ρ ‖ t1) equals the tr stored in sk. This costs about one key generation and one verification per signature.

**Masking** would split s1, s2, t0, y and the intermediate values into shares and needs masked rejection checks and masked hint computation; published masked ML-DSA implementations cost several times the time and RAM of unmasked ones. It is left out and marked as such (`MLDSA_CM_MASKING` is a build error).

# 14. Test plan and results

| Test | What it checks | Result |
| --- | --- | --- |
| Unit tests (`unit_tests_mldsa`) | Zeta table, Montgomery and reduction ranges, NTT round trip, NTT product against schoolbook, streamed μ against one-shot, context length, **CCTV field test** over all of ℤq | 11/11 pass |
| Database vectors (`run_vectors_mldsa`) | 4,273 vectors: ACVP keyGen, sigGen (all interfaces, 12 pre-hashes, deterministic and hedged), sigVer; Wycheproof signing and verification edge cases; 1,800 KAT chains | All pass, in recompute, balanced and secure builds |
| CCTV accumulated tests | 100 and 10,000 key generations and deterministic signatures per set, hashed | Match |
| Negative cases | Invalid contexts, wrong lengths, out-of-range secret keys, malformed hints, z out of bound, modified signatures (548 invalid verification and 27 invalid signing vectors) | All rejected |
| Constant-time check | Valgrind, `-Os`, default and secure builds; negative control | 0 reports; control detected |
| Fault simulation | 8 faults on ML-DSA-65 (chapter 13) | Baseline: all exploited; secure: all detected |
| Cortex-M4 under QEMU | Every database vector on the firmware, three modes | 4,273 of 4,273 in each build |
| KPI | Stack, code size, time; budgets in `kpi_budgets.json` | Budgets met |
| V2 (`MLDSA_VERSION=2`) | The same vectors, 10,000 accumulated iterations, fault simulation, constant-time check and QEMU run, on the `pqc_v2` and `pqc_v2_secure` builds | All pass; same outputs as V1 |

Pass rules per operation are in `testvectors/mldsa/README.md`: key generation must give pk and sk exactly; a valid signing vector must give the signature byte for byte and the signature must verify; an invalid one must be refused; verification must accept exactly the valid vectors.

**Bit-exactness traps** that a low-memory reordering could break, and the test that guards each:
- the order of absorption into each hash (μ, ρ″, c̃, tr): all ACVP and KAT vectors;
- the κ increment by l per attempt: any vector that needs more than one attempt (most);
- the hint encoding (positions per row, cumulative counts, zero padding): ACVP sigGen and Wycheproof verification;
- the final-standard changes from the 2023 draft (context string and domain separator in μ, the 64-byte tr, the c̃ length λ/4): ACVP FIPS204 vectors, which follow the final standard.

# 15. Version 2: less signing RAM (`MLDSA_VERSION=2`)

V1 is the implementation described in chapters 2 to 14. V2 is a second implementation in the same source file, selected at compile time; V1 remains the default and is unchanged. The two give byte-identical keys and signatures (every database vector and the 10,000-iteration CCTV hash pass on both), and they have the same API, the same security level and the same constant-time and fault-detection properties. V2 trades signing time for RAM.

```sh
cc -DMLDSA_PS=65 -DMLDSA_VERSION=2 ... -c src/mldsa/mldsa.c   # or link pqc_v2 / pqc_v2_secure
```

V2 exists for recompute mode and the secure build. Balanced mode keeps w on the stack to save time, which is the opposite trade, so `MLDSA_VERSION=2` with `MLDSA_RECOMPUTE=0` stops the build with an `#error`.

## 15.1 What V2 removes

| Buffer in V1 | Size (ML-DSA-65) | V2 |
| --- | ---: | --- |
| ĉ = NTT(c), kept for the attempt | 1,024 B | c kept as two 32-bit-word masks (64 B): `nz` (coefficient ≠ 0) and `neg` (coefficient = −1) |
| Hint bitmap, k × 256 bits | 192 B (k·32) | Hints written straight into the h field of the signature buffer |
| Key-generation seeds (ρ, ρ′, K) in `keygen_core` | 128 B | Derived in a separate non-inlined function whose Keccak state is gone before the matrix work; only ρ′ (64 B) is kept, ρ is read back from sk |

**Signing frame:** 3,648 B → 2,504 B (clang, Cortex-M4). **Key-generation frame:** 2,472 B → 2,200 B. Verification already regenerates c per row (chapter 7) and is the same code in both versions.

## 15.2 How signing works without ĉ

**Challenge.** c = SampleInBall(c̃) is generated into acc, which is free at that point, and packed into the two masks.

**z pass (c·s1).** acc is free during this pass in recompute mode, so ĉ = NTT(c) is rebuilt in acc and the NTT route of V1 is used unchanged: for each r, tmp = s1[r], NTT, product with ĉ, inverse NTT, add y[r].

**Second pass (c·s2, c·t0).** acc now holds w_i, so there is no room for ĉ. Each coefficient of c·s2[i] and c·t0[i] is computed exactly in ℤ[X]/(X^256 + 1) by `c_mul_coef`:

(c·a)[m] = Σ_{i ≤ m} c_i · a[m − i] − Σ_{i > m} c_i · a[m − i + 256]

The loop runs over all 256 positions of c whatever their value, reads c_i from the masks with shifts and multiplies (c_i = nz − 2·(nz ∧ neg)), and the sign of the wrap-around depends only on the public indices i and m. The memory addresses and the time are independent of c, s2 and t0. In the secure build each row's products start at a random coefficient (shuffling, as V1's NTT products do). With |c_i| ≤ 1, |s2| ≤ η and |t0| ≤ 2^12, every partial sum stays below 2^21 in absolute value: no reduction is needed.

**Hints.** h_i[n] = MakeHint(−c·t0, w − c·s2 + c·t0) is computed as in V1, then stored with `hint_put`: the position n goes into slot `cnt` of the h field with a masked write to every one of the ω slots, so neither the slot index (the running hint count, secret until acceptance) nor the bit appears in the address pattern. A count beyond ω writes nothing and rejects the attempt anyway. After each row, the cumulative count goes into h[ω + i]. The h field is cleared at the start of every second pass, so a rejected attempt leaves nothing behind.

**Accepted attempt.** The h field is already in its final FIPS 204 encoding (positions per row, zero padding, cumulative counts): no encoding step remains. It is declassified at that point, as in V1.

**Cost.** `c_mul_coef` costs n = 256 multiply-adds per coefficient, so 2·k·65,536 per second pass, against 2·k NTT-domain multiplications (two transforms each) in V1. On the host this makes signing 10 to 25% slower (mean over many messages), on the emulated Cortex-M4 6 to 38% (section 15.3); the second pass runs only for attempts that pass the z check. Key generation and verification are not slower.

## 15.3 Measurements

| ML-DSA-65, Cortex-M4 worst case (clang) | V1 recompute | V2 recompute | V1 secure | V2 secure |
| --- | ---: | ---: | ---: | ---: |
| Key generation, stack | 2,864 B | 2,592 B | 2,880 B | 2,616 B |
| Signing, stack | 4,256 B | 3,112 B | 4,264 B | 3,336 B |
| Verification, stack | 2,960 B | 2,960 B | 3,304 B | 3,304 B |
| Code (flash), with Keccak | 8,510 B | 8,660 B | 9,652 B | 9,808 B |
| Signing, host mean time | 10.3 ms | 12.2 ms | 11.9 ms | 14.0 ms |

The signing stack of V2 is 3,112 B for ML-DSA-44, -65 and -87 alike: nothing that remains depends on k or l. In the secure build, the peak of V2 signing is the verify-after-sign pass (3,336 B), no longer the signing core.

Measured on the emulated Cortex-M4 (gcc firmware, all 4,273 vectors pass on both V2 builds):

| Set | Peak stack sign, V1 → V2 | Peak stack keygen, V1 → V2 | Signing instructions (median), V1 → V2 | Ratio |
| --- | ---: | ---: | ---: | ---: |
| ML-DSA-44 | 4,096 → 3,024 B | 2,808 → 2,528 B | 58.9 M → 81.0 M | 1.38× |
| ML-DSA-65 | 4,160 → 3,024 B | 2,808 → 2,528 B | 143.0 M → 178.9 M | 1.25× |
| ML-DSA-87 | 4,224 → 3,024 B | 2,808 → 2,528 B | 185.5 M → 197.4 M | 1.06× |

The relative cost is highest for ML-DSA-44, whose attempts are cheap (small matrix) while the coefficient-wise products cost the same per row for every set. Key generation and verification take the same number of instructions in both versions (within 0.1%).

**When to choose V2.** When signing sets the device's peak RAM and 1.1 KB matters more than a quarter more signing time. With V2, signing no longer needs more RAM than verification, so a device that both signs and verifies needs about 3.1 KB of library stack in total (plus the caller's buffers). Two further steps were considered and left out of V2: splitting the NTT so that only half-polynomials are held, and streaming the signature out instead of keeping it in a caller buffer (with keys stored as seeds). They cost much more time or change the API.

# Appendix A. Sizes and parameters

| Parameter | ML-DSA-44 | ML-DSA-65 | ML-DSA-87 |
| --- | ---: | ---: | ---: |
| (k, l) | (4, 4) | (6, 5) | (8, 7) |
| η | 2 | 4 | 2 |
| τ (non-zero coefficients of c) | 39 | 49 | 60 |
| β = τ·η | 78 | 196 | 120 |
| γ1 | 2^17 | 2^19 | 2^19 |
| γ2 | (q − 1)/88 | (q − 1)/32 | (q − 1)/32 |
| ω (maximum hints) | 80 | 55 | 75 |
| c̃ length | 32 B | 48 B | 64 B |
| s1, s2 field width | 3 bits | 4 bits | 3 bits |
| z field width | 18 bits | 20 bits | 20 bits |
| w1 field width | 6 bits | 4 bits | 4 bits |
| Public key | 1,312 B | 1,952 B | 2,592 B |
| Secret key | 2,560 B | 4,032 B | 4,896 B |
| Signature | 2,420 B | 3,309 B | 4,627 B |
| Expected attempts (FIPS 204) | 4.25 | 5.1 | 3.85 |

Secret-key layout: ρ (32) ‖ K (32) ‖ tr (64) ‖ s1 (l·32·η-bits) ‖ s2 (k·32·η-bits) ‖ t0 (k·416). Public key: ρ (32) ‖ t1 (k·320). Signature: c̃ ‖ z (l·32·z-bits) ‖ h (ω + k).

# References

- NIST FIPS 204, *Module-Lattice-Based Digital Signature Standard*, August 2024.
- L. Ducas et al., *CRYSTALS-Dilithium: Algorithm Specifications and Supporting Documentation* (version 3.1), and the reference implementation (pq-crystals/dilithium).
- J. W. Bos, J. Renes, A. Sprenkels, *Dilithium for Memory Constrained Devices*, AFRICACRYPT 2022 (ePrint 2022/323).
- D. O. C. Greconici, M. J. Kannwischer, A. Sprenkels, *Compact Dilithium Implementations on Cortex-M3 and Cortex-M4*, TCHES 2021(1).
- M. J. Kannwischer et al., *pqm4: Benchmarking NIST Additional Post-Quantum Signature Schemes on Microcontrollers*, and the pqm4 repository.
- pq-code-package, *mldsa-native*.
- C2SP CCTV, ML-DSA accumulated tests and benchmark messages; C2SP Wycheproof ML-DSA vectors; NIST ACVP-Server ML-DSA vectors; post-quantum-cryptography/KAT.
- L. Groot Bruinderink, P. Pessl, *Differential Fault Attacks on Deterministic Lattice Signatures*, TCHES 2018(3).
- T. Espitau, P.-A. Fouque, B. Gérard, M. Tibouchi, *Loop-Abort Faults on Lattice-Based Signature Schemes and Key Exchange Protocols*, SAC 2016.
- The countermeasures catalog of this library (`docs/countermeasures-catalog.pdf`), chapter 12.
