# Secure Java Card code: countermeasure catalogue for certification and lab evaluation

Dec 16, 2026 · @Yannick COURQUIN

## Purpose and scope

An applet passes a high-assurance evaluation when every asset has a named countermeasure, every countermeasure is in the code where the lab can see it, and in-house tests show it works before the lab tries to break it. This catalogue lists those countermeasures for Java Card Classic applets and the evidence each one needs.

The target is a Common Criteria composite evaluation at EAL4+ or higher with AVA\_VAN.5, where attackers are rated "high" under the JIL attack-potential method. The same measures also serve EMVCo, FIPS 140-3 level 3 and national schemes such as CSPN or BSZ.

How to use it:

- Sections on side channels, faults, logical attacks and secrets list countermeasures. Each has an ID (SC-, FI-, LG-, SE-) that the traceability matrix and review checklist reuse.
- Each item says what it stops, how to code it on Java Card, and what it costs.
- The last sections map the measures to the ML-KEM-768 Encaps applet and give a checklist for code review.

The lab never takes a countermeasure on trust. It reads the source, checks that the measure is where the design says, then attacks the card to confirm it.

## Releases: V1 functional and V2 secured

The ML-KEM-768 applet ships twice from one code base. **V1** (week 13) has no added countermeasures and only holds lab keys. **V2** (week 24) implements every measure in this catalogue except masking, and goes to the lab. A compile-time constant `Config.HARDENED` selects the build, so V1 carries no countermeasure code.

V1 still keeps a few measures, because the design already has them at no cost and adding them later would mean rewriting the kernels.

| Family | Kept in V1 (no added cost) | Added in V2 (level B) | Only in V2.1 (level C, optional) |
| --- | --- | --- | --- |
| SC side channels (12) | SC-02, SC-03, SC-04: constant-time kernels, mask-based selection, fixed loops | SC-01, SC-05, SC-08, SC-09, SC-10, SC-11, SC-12 | SC-06 first-order masking, SC-07 higher-order masking |
| FI fault injection (12) | None | All 12: FI-01 to FI-12 | None |
| LG logical and Java Card (15) | LG-01 length checks, LG-06 transaction on the slot flag, LG-07 transient workspace, LG-13 no allocation in process(), LG-15 bounds checks | LG-02, LG-03, LG-04, LG-05, LG-08, LG-09, LG-10, LG-11, LG-12, LG-14 | None |
| SE secrets and life cycle (10) | SE-02 keys in Key objects | SE-01, SE-03 to SE-10 | None |
| **Total of 49** | **9** | **38** | **2** |

What V1 deliberately lacks: authenticated peer-key registration, life cycle and lock, K confinement (the debug CAP exports K), fault detection, shuffling and delays, and the evidence pack. V2 adds them in phases P8 to P12 of the design document's plan. The V1 build is the reference for V2: with the same m, both must give byte-identical ciphertexts.

## What a lab attacks

Under AVA\_VAN.5 the lab runs every attack class in the JIL "Application of attack potential to smartcards" catalogue. It rates each successful path by elapsed time, expertise, knowledge of the target, access to samples and equipment. The applet passes when every path that succeeds needs more than a "High" attack potential, which is 31 points or more in the JIL tables.

| Attack class | What the lab does | Typical tools | What it targets in an applet |
| --- | --- | --- | --- |
| Timing | Measures APDU response time against secret data | Oscilloscope trigger, reader timestamps | Branches, early exits, variable-length loops on secrets |
| SPA / SEMA | Reads single power or EM traces | Oscilloscope, EM probe, 1–10 traces | Key-dependent branches, table lookups, Hamming weights of bytes |
| DPA / CPA / DEMA | Correlates many traces with a leakage model | 10³–10⁷ traces, statistics | Unmasked intermediate values, e.g. key ⊕ data, NTT inputs |
| Template and deep-learning profiling | Trains a model on an open sample, attacks the target | Profiled CNN, open card with known keys | Every value touched in few operations, including single-trace attacks on masks |
| Fault injection | Glitches voltage or clock, fires a laser or an EM pulse | Laser bench, EM fault injector, glitcher | Skipped instructions, flipped bits in RAM, registers or NVM reads |
| Combined attacks | A fault plus a side channel, or a fault that breaks the bytecode verifier's assumptions | Laser + oscilloscope | Type confusion after a fault, skipped checks, mask removal |
| Logical attacks | Ill-formed APDUs, unexpected command order, out-of-range lengths | Fuzzers, scripted test cases | Parsers, state machines, missing authentication |
| Card tearing | Cuts power mid-command | Programmable reader | NVM updates left half written, counters not decremented |
| Bytecode / CAP attacks | Loads a malicious applet to read another applet's data | Modified CAP files | Firewall, shareable interfaces, static fields (only if loading is open post-issuance) |

The lab always attacks the weakest step. One unmasked byte, or one check a single fault can skip, is enough to fail AVA\_VAN.5.

## Certification schemes and the evidence they expect

Common Criteria is the scheme that drives the countermeasures. The others mostly reuse a CC certificate, or ask for a subset.

| Scheme | Typical level | Applet-level evidence the lab inspects | Notes |
| --- | --- | --- | --- |
| Common Criteria, composite (ISO/IEC 15408) | EAL4+ to EAL6+, AVA\_VAN.5, ALC\_DVS.2 | Security Target; ADV\_ARC architecture; ADV\_FSP APDU interface; ADV\_TDS design; ADV\_IMP full source; ATE tests and coverage; AGD guidance; ALC site and configuration management | Built on the platform's certificate, its ETR for composition and its user guidance |
| Protection profiles | Java Card System PP (BSI-CC-PP-0099), SSCD PP EN 419211, eID or payment PPs | Conformance claim, SFRs met by the applet | The PP fixes which assets and threats must be covered |
| EMVCo (payment) | Card and applet security evaluation | Vulnerability analysis similar to AVA\_VAN.5, source review | Uses the platform's EMVCo or CC report |
| FIPS 140-3 (CMVP) | Level 3, sometimes 4 | Approved algorithms (ML-KEM is in FIPS 203), self-tests, zeroisation, physical security, non-invasive tests (ISO/IEC 17825 for side channels) | Level 3 and 4 need the non-invasive attack mitigation evidence |
| National schemes (CSPN, BSZ, NSCIB fast track) | Fixed-time evaluation | Short source review plus a penetration test budget | Faster, lower assurance; the same countermeasures help |

What the lab reads in the source, at ADV\_IMP level:

- That each SFR in the Security Target is enforced in the code path the design names.
- That each countermeasure in ADV\_ARC (self-protection, non-bypass, domain separation) is really present and cannot be skipped by one fault.
- That platform guidance rules are followed, for example "use Key objects for keys" and "do not use the platform's non-hardened API for secrets".
- That debug code, test commands and backdoors are absent from the evaluated CAP file, checked against the build hash.

The Security Target must also argue why the chosen countermeasures are enough. The traceability matrix later in this document is the starting point for that rationale.

## Platform and applet responsibilities

In a composite evaluation the applet inherits what the certified chip and Java Card platform protect, but only if it follows their guidance. Anything the platform does not cover, the applet must protect itself.

| Layer | Usually protects | The applet must still |
| --- | --- | --- |
| Chip (IC, CC EAL6+) | Sensors for light, voltage, clock and temperature; memory encryption; bus scrambling; TRNG with health tests | Not rely on sensors alone: they detect most but not all faults |
| OS and Java Card VM | Firewall, bytecode verification (off-card), atomic transactions, transient memory, hardened native crypto | Use the hardened APIs (Key objects, Cipher, Signature, RandomData) instead of its own code where possible |
| Platform crypto (native) | DPA- and fault-resistant AES, ECC, RSA, SHA | Code its own countermeasures for any algorithm it implements in bytecode, such as ML-KEM |
| Applet | Its own APDU interface, state machine, access control, secrets in its own arrays, any bytecode crypto | Everything in the following sections |

Three documents from the platform vendor drive the applet's rules:

1. **Platform user guidance (AGD)**: a list of rules such as "store keys only in Key objects", "check all lengths", "do not branch on secret data", "call JCSystem.requestObjectDeletion only in specific states".
2. **ETR for composition**: the lab's summary of what the platform resisted and which residual weaknesses the applet must cover.
3. **Security recommendations for bytecode cryptography**, where the vendor provides them: how fast or how leaky array access, int arithmetic and arrayCopy are on this chip.

The applet's Security Target must list each guidance rule and where it is met. A rule missed in the code is a finding even if no attack follows from it.

## Side-channel countermeasures

The first rule is to keep secrets out of bytecode where a hardened native API exists. Where the applet must compute on secrets itself, it needs constant-time code first, then masking and hiding.

| ID | Countermeasure | Stops | How on Java Card | Cost |
| --- | --- | --- | --- | --- |
| SC-01 | Use native crypto for secrets | DPA/SPA on bytecode | AESKey, Cipher, Signature, KeyAgreement, MessageDigest; only fall back to bytecode when no API exists | None; often faster |
| SC-02 | No secret-dependent branches | Timing, SPA | Select with masks: `r = (short)((a & m) \| (b & ~m))` where m is 0 or 0xFFFF from the secret bit | 2–4 extra ops per selection |
| SC-03 | No secret-dependent array indices | Cache and bus leakage, SPA | Scan the whole table and select with a mask, or use a bit-sliced formula | Table size × per lookup |
| SC-04 | Fixed loop counts and exits | Timing | Loops run to the public length; errors are recorded in a flag and checked at the end | Small |
| SC-05 | Constant-time compare | Timing on MAC, PIN or tag checks | Accumulate `diff \|= a[i] ^ b[i]` over the full length; never `Util.arrayCompare` on secrets unless the platform guidance says it is hardened | Small |
| SC-06 | Boolean or arithmetic masking | First-order DPA/CPA | Split each secret x into x⊕r or x−r mod q with a fresh random r from RandomData; compute on both shares | 2–3× time, 2× RAM for masked values |
| SC-07 | Higher-order masking | Second-order and profiled attacks | Three or more shares; needed at the highest evaluation levels | 4–10× time |
| SC-08 | Shuffling | DPA, template attacks | Process independent items (bytes, coefficients, polynomials) in a random order from a random permutation | Small; random generation |
| SC-09 | Random delays and dummy operations | Trace alignment | Insert random-length dummy loops between steps; combine with shuffling | 5–20 % time |
| SC-10 | Avoid Hamming-weight leaks of single values | SPA on bytes | Never copy a raw secret byte alone; copy masked values, or let the platform copy key material | Small |
| SC-11 | Uniform response | Timing and error oracles | Same status word and same processing time for every failure of the same command | Small |
| SC-12 | Wipe after use | Leakage from leftovers, cold reads | `Util.arrayFillNonAtomic` on secret buffers at the end, including error paths, in a `finally` block | Small |

Bytecode notes the lab checks:

- The interpreter's own timing differs by opcode, so `if` on a secret is visible even if both branches look equal in source.
- `Util.arrayCopy` and `arrayCompare` may be native and may exit early. Check the platform guidance before using them on secrets.
- Exceptions thrown on secret conditions are a branch. Throw only on public conditions.

## Fault-injection countermeasures

A lab with a laser can skip one instruction or flip one value at a chosen moment, and repeat it. The goal is that no single fault, and ideally no double fault, changes a security decision or leaks a secret.

| ID | Countermeasure | Stops | How on Java Card | Cost |
| --- | --- | --- | --- | --- |
| FI-01 | Hardened booleans | A flipped flag accepted as true | Use constants with large Hamming distance, e.g. TRUE = 0x5AA5, FALSE = 0xA55A; treat any other value as an attack | None |
| FI-02 | Double checks | Skipped `if` | Test a security condition twice, the second time in inverted form (`if (x != OK) fail; ... if (!(x == OK)) fail;`), ideally with a random delay between | Small |
| FI-03 | Control-flow counter | Skipped steps or functions | A step counter incremented in each step and checked against the expected total before the result is released | Small |
| FI-04 | Loop completion check | Early loop exit | Check the loop index equals its bound after the loop; for copies, compare checksums of source and destination | Small |
| FI-05 | Verify after compute | Faulty results that leak keys (Bellcore-type, ciphertext faults) | Recompute, or verify a signature or decryption with the public part, before output | Up to 2× time |
| FI-06 | Integrity of stored data | Faulted NVM read, corrupted keys or tables | Store a checksum or MAC with each sensitive NVM object; check it on use, or at least once per session | Small per check |
| FI-07 | Default-deny structure | Fault that jumps over a check | Set the result to "fail" first and only change it to "ok" in the last step after all checks | None |
| FI-08 | Redundant counters | Faulted try-counter decrement | Decrement the PIN or usage counter before the check, inside a transaction, with a redundant copy | Small |
| FI-09 | Attack response | Repeated fault attempts | On a detected fault: wipe session secrets, raise an internal attack counter in NVM; after N events, block the applet or kill keys | NVM writes |
| FI-10 | Sensitive APDU output gating | Fault that returns RAM contents | Build the output in a dedicated buffer, release it only after FI-03 and FI-05 pass; never reply with a buffer still holding secrets | Small |
| FI-11 | Random timing of checks | Synchronising the fault | Random delays (SC-09) before critical checks make the fault hard to time | 5–20 % time |
| FI-12 | Exception hygiene | Fault that turns an exception into a silent return | Catch exceptions at the top of `process()`, wipe, then rethrow with a fixed status word | Small |

What the lab will try first: skip the comparison of a PIN or MAC, skip the authentication check before a sensitive command, corrupt a length to read past a buffer, and skip the wipe before output. Every one of these needs FI-01, FI-02 and FI-07 in place.

## Logical and Java Card-specific countermeasures

Most lab findings on applets are logical, not physical: a length not checked, a command accepted in the wrong state, a secret left in a shared buffer. These measures are cheap and the lab checks them line by line.

| ID | Countermeasure | Stops | How on Java Card |
| --- | --- | --- | --- |
| LG-01 | Strict APDU parsing | Buffer overreads, malformed input | Check CLA, INS, P1, P2, Lc and Le against a whitelist; check `setIncomingAndReceive` returns the expected length; reject extra bytes |
| LG-02 | Explicit state machine | Commands in the wrong order | One state variable (hardened values, FI-01); each command lists the states it accepts; reset state on deselect and on error |
| LG-03 | Access control before action | Unauthenticated use | Check authentication (secure channel, PIN, role) at the top of each command, twice (FI-02); never infer it from state alone |
| LG-04 | Secure channel | Eavesdropping, replay, command injection | GlobalPlatform SCP03 with C-MAC, C-DEC, R-MAC and R-ENC for sensitive commands; check the security level on every APDU |
| LG-05 | Applet life cycle | Personalisation commands reused in the field | Personalisation commands only in the PERSO state; after LOCK, they return an error forever; the state change is one-way |
| LG-06 | Transaction and tearing safety | Half-written NVM after power cut | Wrap multi-field updates in `JCSystem.beginTransaction` / `commitTransaction`; design every NVM update so a torn write is detected and rolled back |
| LG-07 | Transient memory for session data | Secrets surviving in NVM or across sessions | Secrets live in `makeTransientByteArray(..., CLEAR_ON_DESELECT)`; never in persistent arrays except long-term keys, which go in Key objects |
| LG-08 | No secrets in the APDU buffer longer than needed | Readback by another command | Copy out, wipe the buffer region before returning, never leave a secret there between APDUs |
| LG-09 | Firewall and shareable interfaces | Other applets reading data | Expose no Shareable interface unless needed; if needed, check `JCSystem.getPreviousContextAID()` against a whitelist and pass no references to secret arrays |
| LG-10 | No static references to sensitive objects | Cross-context access | Keep sensitive arrays as instance fields of the applet object; static fields are reachable by all code in the package |
| LG-11 | Bytecode verification and clean CAP | Malicious or malformed bytecode | Run the Oracle off-card verifier on every CAP; disable post-issuance loading or restrict it to the issuer security domain |
| LG-12 | No debug or test code in release | Backdoors | Debug APDUs live in a separate package and CAP that is never loaded on the evaluated card; the build proves which CAP hash was evaluated |
| LG-13 | Bounded resources | Denial of service, allocation failures | Allocate all objects in the constructor or install; no `new` during `process()`; fixed maximum sizes |
| LG-14 | Error codes without information | Error oracles | One status word per failure class; no difference between "wrong MAC" and "wrong padding" |
| LG-15 | Integer overflow care | Wrapped short arithmetic | Java Card short arithmetic wraps at 32,767; check offsets and lengths with explicit bounds before any `(short)` addition |

## Secret and life-cycle handling

Every secret needs a stated place, a stated lifetime and a stated wipe point. The Security Target lists them as assets, and the lab follows each one through the code.

| ID | Countermeasure | How on Java Card |
| --- | --- | --- |
| SE-01 | Asset inventory | A table of every secret and integrity-sensitive value: where it is stored (Key object, transient or persistent array), who writes it, who reads it, when it is wiped |
| SE-02 | Long-term keys in Key objects | `KeyBuilder.buildKey` for long-term keys, which the platform stores protected; `TYPE_AES_TRANSIENT_DESELECT` for session keys; never a plain `byte[]` |
| SE-03 | Keys never leave the card | No command returns a key or a derived secret in clear; derived secrets are moved straight into Key objects |
| SE-04 | Key-usage separation | One key, one purpose; check the purpose before use |
| SE-05 | Random numbers | `RandomData.OneShot` or `RandomData.getInstance(ALG_TRNG)` / `ALG_KEYGENERATION` as the platform guidance says; check the call succeeded and fail closed |
| SE-06 | Zeroisation | Wipe transient secrets at end of command and on every exception; `clearKey()` on Key objects that hold session keys; a zeroise command for decommissioning |
| SE-07 | Personalisation under protection | Keys loaded only through an authenticated, encrypted channel (SCP03 or a signed and encrypted perso script), in a secure site under ALC\_DVS |
| SE-08 | Life-cycle lock | INSTALLED → PERSONALISED → LOCKED → TERMINATED; perso commands only before LOCKED; terminate wipes all keys |
| SE-09 | Integrity of public parameters | Public data that drives security (peer public keys, certificates, cached tables) carries a MAC or hash checked before use (FI-06) |
| SE-10 | Self-tests | Known-answer tests of bytecode crypto at install and on demand, as FIPS 140-3 requires; fail closed |

For FIPS 140-3, SE-06 and SE-10 are mandatory and the zeroisation of each critical security parameter must be shown in the documentation.

## Secure development process

The lab evaluates how the code is made as well as the code itself (the ALC and ATE classes). These practices produce the evidence it asks for.

1. **Written secure coding rules.** Turn the IDs in this catalogue and the platform guidance into a numbered rule set. Every rule must be checkable in review.
2. **Annotated sensitive code.** Mark each secret variable and each countermeasure in the source with a comment tag, e.g. `// [SC-06] masked share`, so reviewers and the lab find them fast.
3. **Static analysis.** Run checks for the rules that tools can find: secret-dependent branches, missing length checks, `new` in `process()`, static references, unchecked short arithmetic. Custom rules in SpotBugs, Semgrep or a Java Card-aware analyser work.
4. **Peer review with a checklist.** Every change to sensitive code is reviewed against the checklist at the end of this document, and the review is recorded.
5. **Configuration management.** Every source file, tool version, converter version and CAP hash is under version control (ALC\_CMC.4/ALC\_CMS.5). The evaluated CAP is rebuilt reproducibly from a tagged commit.
6. **Separated builds.** Release and debug CAPs are built from separate packages. The release build fails if a debug package is referenced.
7. **Development site security (ALC\_DVS.2).** Access control to the repository, signing keys in an HSM, and records of who built and signed the release.
8. **Flaw remediation (ALC\_FLR).** A process to receive, fix and report vulnerabilities after certification.
9. **Tool qualification.** Record the versions of the Java Card converter, off-card verifier and compiler, and run the verifier as part of the build.

## In-house testing and the evidence pack

Find the weaknesses before the lab does. A pre-evaluation campaign on the target card usually costs a few weeks and saves a failed evaluation round, which can cost months.

| Test | Method | Pass criterion | Feeds |
| --- | --- | --- | --- |
| Functional and negative tests | Every command, every state, every invalid length and class byte | 100 % of commands and states covered; all invalid inputs rejected with the specified status word | ATE\_FUN, ATE\_COV |
| Fuzzing | Grammar-based APDU fuzzer on simulator and real card | No crash, no unexpected status word, no data leak | AVA\_VAN |
| Tearing tests | Power cut at random points during every NVM-writing command | State always consistent after reset; counters never roll back | ATE, ADV\_ARC |
| Timing | Measure each command with fixed public input and many random secrets | No statistically significant timing difference | AVA\_VAN |
| Leakage assessment (TVLA) | Welch t-test, fixed versus random secrets, 10⁵–10⁶ traces per test | abs(t) below 4.5 at all points, first order; second order where masking claims it | AVA\_VAN, FIPS 140-3 (ISO/IEC 17825) |
| Fault simulation | Inject skips and bit flips into the bytecode on a simulator or instrumented JVM | Every single fault either has no effect or is detected | AVA\_VAN, ADV\_ARC |
| Physical fault campaign | Laser or EM fault injection on open samples, if available | No exploitable fault found within the budget | AVA\_VAN |
| Static analysis and review | Tools and checklist from the development process | Zero open findings on sensitive code | ADV\_IMP |

The evidence pack the lab receives:

- Security Target with the assets, threats, SFRs and the rationale from the traceability matrix.
- ADV\_ARC security architecture: self-protection, domain separation, non-bypassability, with the list of countermeasures.
- ADV\_FSP and ADV\_TDS: APDU interface specification and module design.
- ADV\_IMP: full source code with countermeasure tags.
- ATE: test plan, test results, coverage report.
- AGD: personalisation and user guidance.
- ALC: configuration list, build instructions, CAP hashes, delivery and site security.
- The platform's certificate, ETR for composition and guidance, with the mapping of each guidance rule to code.

## Threat to countermeasure traceability

Each threat in the Security Target needs at least two independent countermeasures, so that one fault or one leak does not defeat both. This matrix is the base for the ST rationale.

| Threat | Primary countermeasures | Backup countermeasures | Verified by |
| --- | --- | --- | --- |
| T.LEAK\_TIMING: secrets recovered from response time | SC-02, SC-04, SC-05 | SC-09, SC-11 | Timing test, code review |
| T.LEAK\_POWER\_EM: secrets recovered by SPA, DPA or profiling | SC-01, SC-06, SC-08 | SC-07, SC-09, SC-10 | TVLA, lab campaign |
| T.FAULT\_SKIP: a security check skipped | FI-01, FI-02, FI-07 | FI-03, FI-11 | Fault simulation, laser campaign |
| T.FAULT\_RESULT: a faulty result leaks a key | FI-05, FI-10 | FI-06, FI-09 | Fault simulation |
| T.DATA\_CORRUPTION: NVM keys or tables altered | FI-06, SE-09 | LG-06, FI-09 | Tearing and fault tests |
| T.UNAUTH\_ACCESS: commands used without authorisation | LG-03, LG-04, LG-02 | FI-02, LG-05 | Negative tests, fuzzing |
| T.MALFORMED\_INPUT: overflows from bad APDUs | LG-01, LG-15 | LG-13, FI-04 | Fuzzing, static analysis |
| T.KEY\_DISCLOSURE: keys read out of the card | SE-02, SE-03, LG-08 | SE-06, SC-12 | Review, negative tests |
| T.RESIDUAL\_DATA: secrets left in memory | SE-06, SC-12, LG-07 | LG-08, FI-12 | Memory dumps on simulator |
| T.TEARING: inconsistent state after power loss | LG-06, FI-08 | SE-08 | Tearing tests |
| T.CROSS\_APPLET: another applet reads data | LG-09, LG-10 | LG-11 | Review, firewall tests |
| T.BACKDOOR: debug or test functions left in | LG-12, LG-05 | ALC configuration list | CAP hash check, review |
| T.WEAK\_RNG: predictable nonces or masks | SE-05 | SE-10 | Self-tests, RNG failure test |

## Applying it to the ML-KEM-768 Encaps applet

Encaps uses fresh secrets every time, so classic DPA, which needs many traces of the same secret, does not apply. The real threats are single-trace profiled attacks and faults that make the ciphertext reveal m. Shuffling, fault checks and K confinement come first; full masking is the costly last step.

**Secrets per Encaps:** m, K, σ, r, e₁, e₂ and every value derived from them before compression. **Public:** ek, H(ek), Â and the ciphertext c. **Integrity-sensitive:** ek, H(ek) and Â in NVM.

| Attack on Encaps | Why it works | Countermeasures |
| --- | --- | --- |
| Single-trace attack on the NTT of r (soft-analytical, belief propagation) | Each NTT butterfly leaks Hamming weights; the NTT structure lets an attacker combine them | Shuffle butterflies within each layer and the order of the three rᵢ (SC-08); random delays (SC-09); masking r arithmetically (SC-06) at the top level |
| Single-trace attack on message encoding Decompress₁(m) | Each bit of m sets a coefficient to 0 or 1665; a profiled model reads the bits | Mask-based encoding already used; process bits in shuffled order; mask m with Boolean shares at the top level |
| Profiled attack on CBD sampling | Sampling reads bits of the SHAKE output that become r and e | Bit-sliced CBD (constant time), shuffled coefficient order |
| Leakage from Keccak on G(m ‖ H(ek)) | m enters the hash state in clear | Use the platform's native SHA3-512 if hardened; otherwise shuffle lanes in θ and χ, or mask Keccak (high cost) |
| Fault that zeroes or skips r or e | If r = 0, u = e₁ and v = e₂ + encoded m, so c reveals m and therefore K | Check after sampling that r̂ and e have plausible weight (not all zero); control-flow counter over the sampling loops (FI-03, FI-04) |
| Fault on the random number generator | A stuck or skipped TRNG call fixes m, so K becomes predictable | Check the RandomData call and that m is not constant (SE-05); run the RNG health test at install |
| Fault on the NVM read of Â or t̂ | Corrupted public data gives a wrong c; worse, a chosen corruption can reveal information | Checksum per row of Â and over t̂, checked once per session (FI-06, SE-09) |
| Fault that releases K | Skipping the KDF or the wipe could send K in the response | K never touches the APDU buffer; output gating (FI-10); wipe in finally (SC-12) |
| Unauthenticated peer-key replacement | The attacker substitutes their own ek and reads every K | Registration only over SCP03 or with an issuer signature; slot locked after perso (LG-03, LG-05, SE-07) |

Three hardening levels, on top of the Balanced profile (3,656 B RAM, 0.7–2.7 s per Encaps on a class A card). Figures are design estimates.

| Level | Adds | Extra RAM | Encaps time | Meant for |
| --- | --- | --- | --- | --- |
| A: baseline | Constant time, K confinement, TRNG fail-closed, authenticated registration, wipes, hardened booleans, double checks | About 0 B | 0.7–2.7 s | EAL4+ with AVA\_VAN.3 or 4, national schemes |
| B: hiding and fault checks | Level A plus shuffling of NTT, basemul and CBD; random delays; control-flow counters; r and e weight checks; Â and t̂ checksums | About 300–500 B (permutation tables, counters) | 0.9–3.5 s (+20–30 %; +6.1 % measured) | EAL5+ or EAL6+ with AVA\_VAN.5, if the lab's single-trace attacks fail |
| C: first-order masking | Level B plus arithmetic masking of r, e₁, e₂ and Boolean masking of m; masked CBD with B2A conversion; masked or native Keccak | About 1.5–2.5 KB (second shares) | 2–8 s (2.5–3×) | AVA\_VAN.5 when the lab breaks level B; needs a 6 KB RAM card |

The practical path is to build level B, run TVLA and a single-trace profiling attack in house, and add level C only to the parts that still leak. Ask the platform vendor early whether native SHA3 and SHAKE are hardened: that removes the costliest part of level C.

**Levels by release.** V1 sits below level A: it has the constant-time kernels but no authenticated registration, K confinement or fault checks. V2 implements levels A and B together. V2.1 adds level C only if the in-house evaluation (phase P11) or the lab breaks level B.

| Release | Hardening level | Transient RAM, Balanced: estimate, measured | Encaps time | Code: estimate, measured CAP |
| --- | --- | --- | --- | --- |
| V1 functional | Below A | 3,656 B; 4,018 B measured | 0.7–2.7 s; 1.1–4.5 s measured | 11–18 KB; 14,698 B measured |
| V2 secured | A + B | 4.0–4.2 KB; 4,182 B measured | 0.9–3.5 s; 1.2–4.7 s measured | 14–23 KB; 17,272 B measured |
| V2.1 option | A + B + C | 5.5–6.2 KB; not built | 2–8 s | 17–28 KB; not built |

The measured figures are the loaded code of the built CAP files (Oracle SDK 3.2 converter, target 3.0.5, both verified). V2’s countermeasures cost 2,574 B, or 18 % more code than V1. Most of the code in both is the unrolled Keccak round that makes Encaps three times faster than the first build (6,805 B and 8,376 B then). V1 holds none of the V2 code: a build check fails if any V1 class refers to the V2-only countermeasure class. V2 likewise holds no debug code (the derandomised m and the K export): it lives in a V1-only class, left out of the V2 CAP, and a second build check fails if any V2 class refers to it (LG family). Both builds include the PQ-SUCI extension (an emulated GET IDENTITY), which is part of these figures, and the changes from the review against the coding guidelines: one error handler in both builds (V2 counts the attack, then both wipe the session), in-order key loading that a power cut cannot corrupt (LG family), and an install-time RAM check. Measured RAM is the transient memory the applet allocates in the jCardSim simulator. V2’s countermeasures add 164 B: 160 B of random bytes and 4 B of control-flow state. The worst-case Java Card stack adds about 0.45 KB in both builds (446 B and 450 B). Measured Encaps times come from the Java Card bytecodes the built applet executes in jCardSim (1.63 M for V1, at most 1.76 M for V2), weighted by bytecode class and converted at an assumed 0.5 to 2 M simple bytecodes per second. V2’s shuffling, delays and checks cost 6.1 %, below the 20–30 % estimate: the Â and t̂ checksums are computed in the same pass as the row product, and the shuffled inverse NTT reduces lazily. Most of what remains is the shuffled NTT order (SC-08), which now runs group by group: the groups in a random order, the butterflies of each group in a second one. The card speed itself is still to be measured in Phase 0.

## Code review checklist

Use one copy per review of sensitive code, and keep it as ATE and ADV\_IMP evidence.

For V1 reviews, only the items tagged SC-02 to SC-04, LG-01, LG-07, LG-13, LG-15 and SE-02 apply. V2 reviews use the whole list.

**Input and state**

- [ ] Every command checks CLA, INS, P1, P2, Lc and Le against the specification (LG-01)
- [ ] Every offset and length is bounds-checked before short arithmetic (LG-15)
- [ ] Every command checks the applet state and the authentication level, twice (LG-02, LG-03, FI-02)
- [ ] Personalisation commands are refused after LOCK (LG-05)

**Secrets**

- [ ] Long-term keys are in Key objects; session secrets are in CLEAR\_ON\_DESELECT arrays (SE-02, LG-07)
- [ ] No command can return a key or derived secret (SE-03)
- [ ] Secrets are wiped at the end of the command and on every exception path (SE-06, SC-12, FI-12)
- [ ] The APDU buffer holds no secret when the command returns (LG-08)
- [ ] RandomData results are checked and the code fails closed (SE-05)

**Side channels**

- [ ] No branch, loop bound, exception or array index depends on a secret (SC-02, SC-03, SC-04)
- [ ] Secret comparisons are constant time (SC-05)
- [ ] Native crypto is used wherever an API exists (SC-01)
- [ ] Masking and shuffling, where claimed, use fresh randomness for every execution (SC-06, SC-08)

**Faults**

- [ ] Security flags use hardened values, not 0 and 1 (FI-01)
- [ ] Results start as "fail" and become "ok" only at the end (FI-07)
- [ ] A control-flow counter covers every sensitive sequence (FI-03)
- [ ] Sensitive NVM data carries an integrity check (FI-06, SE-09)
- [ ] Detected faults wipe secrets and increase the attack counter (FI-09)

**Build and platform**

- [ ] No `new` outside the constructor or install (LG-13)
- [ ] No static references to sensitive objects; no unneeded Shareable interfaces (LG-09, LG-10)
- [ ] Every platform guidance rule is met and mapped to a line of code
- [ ] The release CAP contains no debug package, passes the off-card verifier and matches the recorded hash (LG-11, LG-12)

## Limits and caveats

- The catalogue comes from general knowledge of smart card evaluation practice. It was written without access to the current JIL documents, the Java Card protection profiles or a specific lab's methodology. Check scheme versions and thresholds against the documents your lab uses.
- Costs and timings are design estimates. Measure them on the chosen card in Phase 0.
- The platform's guidance and ETR for composition override any general rule here. A vendor rule such as "never use arrayCompare on secrets", or a vendor statement that a native API is hardened, decides the matter.
- Certification needs a licensed lab and a certification body. Agree the attack-potential assumptions and the evaluation scope with them before coding level C.
- Post-quantum algorithms have a short side-channel track record. Expect the lab to try attacks published after the design freeze, and plan time for one hardening round.
