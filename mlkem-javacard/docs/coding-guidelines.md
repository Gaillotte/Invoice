# Coding guidelines for efficient and robust embedded and Java Card code

Dec 19, 2026 · @Yannick COURQUIN

## Purpose and how to use this guide

This guide collects the coding rules that make code for small embedded targets, and Java Card applets in particular, **fast, small, predictable and hard to break**. It merges the established embedded rule sets (MISRA C, SEI CERT, the NASA/JPL “Power of Ten”) with Java Card platform rules and the lessons measured on the ML-KEM-768 applet in this repository.

The rules apply to:

- Java Card Classic applets and libraries (3.0.4 and later);
- C or C++ firmware on microcontrollers and secure elements;
- host-side test and personalisation code, where a rule says so.

**Rule levels.** Each rule has an ID and a level:

| Level | Meaning |
| --- | --- |
| **Must** | Breaking it is a defect. A deviation needs a written justification approved in review. |
| **Should** | The default. Deviate when a measurement or a constraint shows a better choice, and note why in the code. |

**Rule IDs** name the family: GEN (general embedded), JC (Java Card platform), PERF (speed and size), MEM (RAM, NVM and stack), ROB (robustness), SEC (security), BLD (structure and build), TST (testing and measurement). The checklist at the end lists every rule.

**Measure before optimising.** Most rules about speed are defaults. When a profile shows where time goes, it overrides any rule of thumb here. Robustness and security rules do not bend to speed.

## General embedded principles

Embedded code must behave the same way every time, within a known budget of memory and time. These rules come mainly from the NASA/JPL Power of Ten, MISRA C:2023 and SEI CERT C, and apply in any language.

| ID | Level | Rule | Why |
| --- | --- | --- | --- |
| GEN-01 | Must | Keep control flow simple: no `goto`, no `setjmp`/`longjmp`, no recursion. | Recursion makes the stack depth depend on data, so it cannot be bounded statically. |
| GEN-02 | Must | Give every loop a fixed upper bound that a reviewer or a tool can prove. | A loop driven by external data must not hang the device. |
| GEN-03 | Must | Allocate all memory at start-up; no dynamic allocation afterwards. | Heap exhaustion and fragmentation are the classic field failure. On Java Card there is no reliable garbage collection. |
| GEN-04 | Should | Keep functions short: about 60 lines, one job each. | Short functions are reviewable and testable. Inline them later if a profile asks (PERF rules). |
| GEN-05 | Must | Check every return value and every parameter that crosses a trust boundary. | Unchecked errors turn into wrong outputs far from their cause. |
| GEN-06 | Must | Declare data at the smallest scope; make constants `final` or `const`. | Lets the compiler fold constants and catches accidental writes. |
| GEN-07 | Must | Use fixed-width types and know the integer promotion rules (in Java, `byte` and `short` widen to `int`; in C, the usual arithmetic conversions). | Most embedded arithmetic bugs are silent overflow or sign extension. |
| GEN-08 | Must | Compile with every warning on, treat warnings as errors, and run a static analyser on every change. | Cheap defects are found before review. |
| GEN-09 | Should | Limit the preprocessor (C) to includes and simple guards; select build variants with typed constants. | Macros hide control flow from tools and reviewers. |
| GEN-10 | Must | Make every state machine explicit: a state variable, a table of allowed transitions, a default branch that fails safe. | Undefined states are where fault attacks and tearing leave the code. |
| GEN-11 | Should | Use at least two runtime assertions per non-trivial function for conditions that must never be false; on failure, go to a safe state, never continue. | Turns silent corruption into a detected, contained failure. |
| GEN-12 | Must | Make the timing of security code independent of secret data. | See SEC rules. |

**Failing safe.** On any detected error, the code stops the operation, wipes working secrets, returns a generic error and leaves persistent state consistent. It never tries to “carry on” with partial results.

## Java Card platform rules

Java Card looks like Java but runs on a few kilobytes of RAM, with objects in persistent memory (EEPROM or flash) by default. Code written in desktop Java style wears out NVM, runs slowly and can be left inconsistent by a power cut.

**Memory model in one paragraph.** Every object created with `new` lives in NVM and survives power-off. Only arrays created with `JCSystem.makeTransient*Array` live in RAM, and they are cleared on reset or on deselect. Local variables and the operand stack live in a small RAM stack. NVM writes are slow (milliseconds per page) and wear out after about 100,000 to 1,000,000 cycles per cell.

| ID | Level | Rule |
| --- | --- | --- |
| JC-01 | Must | Create every object and array in the applet constructor or `install()`. Never call `new` in `process()` or any code it calls. |
| JC-02 | Must | Put every buffer that changes per command in a transient array: `CLEAR_ON_DESELECT` for session data, `CLEAR_ON_RESET` for data that must survive a reselect within one power-up. |
| JC-03 | Must | Keep keys in `Key` objects (`AESKey`, `ECPrivateKey`…), built with `KeyBuilder`, transient key types where the platform offers them. Never keep long-term secrets in plain byte arrays. |
| JC-04 | Must | Write persistent state that must change together inside `JCSystem.beginTransaction()` / `commitTransaction()`. Keep transactions short: the commit buffer is small. |
| JC-05 | Should | Use `Util.arrayCopyNonAtomic` and `arrayFillNonAtomic` for transient arrays and for NVM data that needs no atomicity. Use `Util.arrayCopy` (atomic) only where a torn write would leave a bad state. |
| JC-06 | Must | Design every NVM update for tearing: a power cut at any instruction leaves either the old or the new state, checked by a flag or counter written last. |
| JC-07 | Must | Update security counters (PIN tries, attack counter) before the operation they protect, never after. |
| JC-08 | Must | Check `getAvailableMemory` assumptions at install and fail `install()` cleanly if RAM is short, rather than failing later at run time. |
| JC-09 | Must | Share objects with other applets only through a `Shareable` interface, and check the caller’s AID in `getShareableInterfaceObject`. Never pass a transient or global array (APDU buffer) reference across the firewall. |
| JC-10 | Must | Never store a reference to the APDU buffer or to another global array in a field. |
| JC-11 | Should | Use only the standard API, and detect optional features (`int` support, SHA-3, extended length) at install. Keep a fallback. |
| JC-12 | Must | Handle `select()` and `deselect()`: reset the session state on select, wipe secrets on deselect. |
| JC-13 | Should | Mark constant tables `static final` arrays; on most converters they go into the static field image once, not into each instance. |
| JC-14 | Must | Target the oldest Java Card version that the fleet runs, convert with that converter, and run the off-card verifier on every CAP. |

**Example from this repository.** The ML-KEM applet allocates all 4,018 B (V1) of transient RAM in the constructor, and a test sends three Encaps and two GET IDENTITY commands, then checks that the simulator allocated nothing more (JC-01).

## Performance on Java Card

Java Card bytecode is interpreted, at roughly 0.5 to 2 million simple bytecodes per second on a 32-bit secure element. The costs that matter are method calls, field and array accesses, NVM writes and `int` arithmetic. Native API calls (`Util`, `MessageDigest`, `Cipher`) run tens to hundreds of times faster than the same work in bytecode.

| ID | Level | Rule |
| --- | --- | --- |
| PERF-01 | Must | Profile before optimising. Count executed bytecodes per method (simulator or instrumented interpreter), then work on the top three. |
| PERF-02 | Should | Use a native API wherever one does the job: `Util.arrayCopyNonAtomic`, `arrayFillNonAtomic`, `arrayCompare`, `getShort`/`setShort`, `MessageDigest`, `Cipher`, `RandomData`. |
| PERF-03 | Should | Copy fields and array references used in a loop into local variables first. A local access is one short bytecode; a field access needs `this` and a constant-pool lookup. |
| PERF-04 | Should | Inline small helpers called in hot loops by hand. The converter does not inline, and each `invokestatic`/`invokevirtual` costs a frame. Prefer `static` and `private` methods to virtual ones. |
| PERF-05 | Should | Unroll short fixed loops in the hottest kernel when the profile justifies the code size. |
| PERF-06 | Should | Use `short` arithmetic by default. Use `int` only where the range needs it, and only if the target supports it (check at install). |
| PERF-07 | Should | Replace `/` and `%` by shifts, masks or multiply-and-shift (Barrett, Montgomery). They are slow, and their timing can depend on the operands. |
| PERF-08 | Should | Reduce lazily: let values grow within the type’s range and reduce once per stage instead of after every operation. |
| PERF-09 | Must | Minimise NVM writes: compute in RAM, write the result once. Never use a persistent array as a scratch buffer. |
| PERF-10 | Should | Precompute and store in NVM what is fixed per personalisation (expanded keys, matrices, hashes) when NVM is cheaper than time. |
| PERF-11 | Should | Avoid exceptions on the normal path; throwing allocates nothing but is slow on many VMs. |
| PERF-12 | Should | Avoid `switch` on sparse values in hot code; `tableswitch` on a dense range is cheaper than `lookupswitch`. |
| PERF-13 | Should | Weigh every speed change against code size: unrolled code is bigger and costs NVM and verification time. |

**Measured on the ML-KEM-768 applet.** Profiling the first build showed Keccak at 60 % of the work and method calls at 22 %. Six changes cut one Encaps from 6.66 M to 2.25 M weighted bytecode units (3.0×), with the same RAM:

| Change | Rules | Units saved per Encaps |
| --- | --- | --- |
| Keccak round as straight-line code, lanes in locals | PERF-03, PERF-04, PERF-05 | 2.82 M |
| NTT butterflies inlined | PERF-04 | 0.55 M |
| Base multiply with 3 reductions instead of 5 | PERF-07, PERF-08 | 0.52 M |
| χ step unrolled, inline squeeze, lazy NTT reduction | PERF-05, PERF-08 | 0.21 M |
| Row products fused into one pass | PERF-03 | 0.16 M |
| CBD, compression and codecs on 16-bit words | PERF-06 | 0.15 M |

The cost was code: 6.8 KB to 12.7 KB of loaded bytecode, mostly the unrolled Keccak round (PERF-13). Method calls fell from 22 % to under 1 % of the work.

## RAM, NVM and stack budgeting

RAM is the scarcest resource: a typical card gives an applet 2 to 10 KB of transient memory and a stack of a few hundred bytes to a few kilobytes. Budget it like money: write the budget down at design time, then measure it on every build.

| ID | Level | Rule |
| --- | --- | --- |
| MEM-01 | Must | Write a RAM budget per buffer (size, lifetime, clear event) in the design, with a target and a margin. |
| MEM-02 | Should | Reuse buffers whose lifetimes do not overlap. Document each reuse next to the buffer declaration and in the budget. |
| MEM-03 | Should | Stream large data instead of holding it: absorb input as it arrives, regenerate values on the fly, produce output in chunks. |
| MEM-04 | Should | Store data packed (bytes, bit-packed coefficients) and unpack one element or one row at a time, when the extra work is cheaper than the RAM. |
| MEM-05 | Should | Use the APDU buffer as working space for data that is consumed before the response is built, and only after every input byte is read. |
| MEM-06 | Must | Bound the stack: no recursion (GEN-01), few call levels on the deepest path, few locals in deep frames. Compute the worst-case depth from the CAP method headers. |
| MEM-07 | Should | Keep large local sets (unrolled kernels) in leaf methods, so that their frame is the only big one on the stack. |
| MEM-08 | Must | Measure transient RAM, NVM data and stack on the built CAP for every release, and fail the build if a budget is exceeded. |
| MEM-09 | Should | Keep a total of RAM plus stack, in case a card counts the stack against the same memory. |
| MEM-10 | Should | Choose between NVM and RAM per buffer: data fixed after personalisation goes to NVM; data that changes per command goes to RAM (JC-02). |

**Measured on the ML-KEM-768 applet.** One Encaps fits in 4,018 B of transient RAM (V1), against about 15 KB for a straight port of the reference C code. The techniques were MEM-02 to MEM-04: the public matrix kept in NVM, the noise vector packed, one shared work polynomial, Keccak state and sponge variables in 208 B. The worst-case stack is 384 B over 10 frames; one leaf, the unrolled Keccak permutation, takes 200 B of it (MEM-07). The build reports all three figures on every run (MEM-08).

## Robustness and security

A card is attacked by people who hold it: they send malformed commands, cut power at chosen instants, measure power and timing, and inject faults with lasers or glitches. Robust code rejects bad input cleanly; secure code also resists these physical attacks. The companion countermeasure catalogue gives the full set of 49 measures; the rules below are the coding baseline.

### Input and APDU handling

| ID | Level | Rule |
| --- | --- | --- |
| ROB-01 | Must | Check CLA, INS, P1, P2, Lc and Le of every command before any work. Accept only the documented values; answer anything else with the matching ISO 7816-4 status word. |
| ROB-02 | Must | Check that the received length equals the expected length (`setIncomingAndReceive` and the full receive loop) before reading the data. |
| ROB-03 | Must | Check every offset and length against the array it indexes, including sums that could overflow a `short`. |
| ROB-04 | Must | Check the applet state before each command; a command out of sequence returns `SW_CONDITIONS_NOT_SATISFIED` and changes nothing. |
| ROB-05 | Must | Catch exceptions at one place in `process()`: wipe secrets, reset the session state, return one status word. Never let a `RuntimeException` escape with partial state. |
| ROB-06 | Should | Keep status words generic for security failures, so that an attacker learns nothing about which check failed. |
| ROB-07 | Must | Use chaining or GET RESPONSE for data larger than a short APDU, with the remaining length tracked in RAM and checked on each call. |

### Side channels, faults and secrets

| ID | Level | Rule |
| --- | --- | --- |
| SEC-01 | Must | Make execution time and memory-access pattern independent of secret values: no branch, early exit, table index or variable-length loop on a secret. |
| SEC-02 | Must | Compare secrets (MACs, PINs, tags) in constant time: accumulate the XOR of all bytes, then test once. |
| SEC-03 | Must | Never let a secret leave the card unless the protocol requires it. Derive session keys into `Key` objects and wipe intermediate buffers after use. |
| SEC-04 | Must | Wipe every buffer that held a secret on exit, on error and on deselect (`finally` blocks, `deselect()`). |
| SEC-05 | Must | Use the card’s certified RNG (`RandomData.OneShot` or `ALG_KEYGENERATION`), check it at start-up, and fail closed if it fails. |
| SEC-06 | Must (hardened build) | Check critical decisions twice, with values that are not simple booleans (for example 0x5AA5 / 0xA55A), so that one fault cannot flip the outcome. |
| SEC-07 | Must (hardened build) | Count the steps of each sensitive operation and check the count before releasing output (control-flow integrity). |
| SEC-08 | Must (hardened build) | Check the integrity of persistent sensitive data (checksums of keys and tables) before use. |
| SEC-09 | Should (hardened build) | Shuffle the order of independent operations on secrets and add random delays, to hide single-trace leaks. |
| SEC-10 | Must (hardened build) | Keep an attack counter in NVM, incremented before the checked operation, that terminates the applet after a few detected faults. |
| SEC-11 | Must | Authenticate any command that changes keys or life-cycle state (SCP03, issuer signature or MAC). |

**Example.** In this repository’s V2, the peer-key checksums are computed in the same pass as the row product (SEC-08), and the control-flow counter and double checks (SEC-06, SEC-07) gate the output. Together the countermeasures cost 6.1 % of Encaps time and 164 B of RAM.

## Code structure, review and build

On a card, every method in the CAP costs NVM, whether called or not: the converter removes nothing. Structure the code so that each build contains only what it needs, and make the build prove it.

| ID | Level | Rule |
| --- | --- | --- |
| BLD-01 | Should | Separate the library (algorithms, no APDU code) from the applet (command parsing, state, I/O). The library takes buffers and offsets; it never touches the APDU. |
| BLD-02 | Must | Select build variants with a `static final boolean` (for example `Config.HARDENED`). `javac` drops the dead branch, so the other variant’s calls vanish from the bytecode. |
| BLD-03 | Must | Put code used by only one variant in a class that only that variant’s source tree implements; the other tree has an empty stand-in that is left out of the CAP. |
| BLD-04 | Must | Ship no debug, test or derandomised commands in a release CAP. Keep them in a debug-only class or a separate CAP, never loaded on a production card. |
| BLD-05 | Must | Make the build fail if a variant refers to a class it must not contain (a class-reference check over the compiled classes). |
| BLD-06 | Must | Remove dead code: methods with no caller still cost NVM and review time. Check with the coverage report. |
| BLD-07 | Must | Convert with the Oracle SDK converter for the target version and run the off-card verifier on every CAP in the build. |
| BLD-08 | Should | Report the loaded size of each CAP component (Method, Constant Pool, Reference Location, Static Field) on every build, and track it against a budget. |
| BLD-09 | Must | Review every change against this checklist, with a second reviewer for security code. Tag reviewed source and keep the records for certification. |
| BLD-10 | Should | Name constants for every status word, instruction byte, offset and length; no magic numbers. |
| BLD-11 | Must | Keep keys and issuer secrets out of the repository; tests use generated or published test keys. |
| BLD-12 | Should | Make the build reproducible: pinned tool versions, a checksum per CAP, scripts for load and install (GlobalPlatform). |

**Example.** This repository builds V1 and V2 from one tree plus a per-build folder. `checkV1Clean` fails if any V1 class refers to the V2 class `Sec`; `checkV2Clean` fails if any V2 class refers to the V1 debug class `Debug` (BLD-03 to BLD-05).

## Testing and measurement

Test on the host first, where it is fast, then confirm on the real card, where the timings, memory and attacks are real. A simulator proves the logic; it does not prove the speed or the resistance.

| ID | Level | Rule |
| --- | --- | --- |
| TST-01 | Must | Run every test in a simulator (jCardSim or the SDK simulator) on every build, for every variant. |
| TST-02 | Must | Check cryptography against official test vectors (NIST ACVP, RFC known answers) and against an independent implementation (for example BouncyCastle) on random inputs. |
| TST-03 | Must | Test every command with valid and invalid CLA, INS, P1, P2, lengths and states; every documented status word must be produced by at least one test. |
| TST-04 | Must | Measure line and branch coverage of the card code; explain every uncovered line, or test it, or delete it (BLD-06). |
| TST-05 | Must | Test tearing: cut power (or simulate a reset) at every NVM write of personalisation and counter updates, then check the state. |
| TST-06 | Must (hardened build) | Inject simulated faults (corrupted tables, skipped checks) and check that the applet detects them and refuses output. |
| TST-07 | Must | Check that the variants agree: with the same inputs (derandomised in the debug build), V1 and V2 give identical outputs. |
| TST-08 | Must | Check that no allocation happens after install: run several full sessions and compare the transient and persistent memory allocated. |
| TST-09 | Should | Profile execution with an instrumented simulator: executed bytecodes per method, weighted by bytecode class, mapped onto the CAP. |
| TST-10 | Must | Before release, measure on the target card: command times, RAM and NVM available after install, and, for hardened builds, timing (TVLA) and fault campaigns. |
| TST-11 | Should | Fuzz the APDU interface on the simulator and the card: no crash, no unexpected status word, no data leak. |

**Example.** This repository runs 107 tests in each build, with JaCoCo coverage plus exact per-line execution counts: 98.5 % of card lines are covered, and each uncovered line is listed with its reason (TST-04).

## Review checklist

Use this list in every code review. It covers the Must rules; tick an item only when the change meets it or does not touch it.

**Memory and platform**

- [ ] No `new`, no recursion, no unbounded loop after install (JC-01, GEN-01, GEN-02)
- [ ] Per-command buffers are transient; keys are `Key` objects (JC-02, JC-03)
- [ ] Persistent updates are tear-safe; counters are updated first (JC-04, JC-06, JC-07)
- [ ] No stored reference to the APDU buffer; sharing only through `Shareable` with an AID check (JC-09, JC-10)
- [ ] RAM, NVM and stack measured and inside budget (MEM-06, MEM-08)

**Input and errors**

- [ ] Header, lengths, offsets and state checked before any work (ROB-01 to ROB-04)
- [ ] One exception handler: wipe, reset, one status word (ROB-05)
- [ ] Every return value checked; failures go to a safe state (GEN-05, GEN-11)

**Security**

- [ ] No branch, index or loop length depends on a secret; secret compares are constant time (SEC-01, SEC-02)
- [ ] Secrets never leave the card and are wiped on every exit path (SEC-03, SEC-04)
- [ ] RNG checked and fail-closed; key and life-cycle changes authenticated (SEC-05, SEC-11)
- [ ] Hardened build: double checks, step counter, data checksums, attack counter (SEC-06 to SEC-08, SEC-10)

**Build and tests**

- [ ] Variant code in its own class; build checks pass; no debug command in a release CAP (BLD-02 to BLD-05)
- [ ] CAP converted and verified; dead code removed (BLD-06, BLD-07)
- [ ] Tests pass in every variant; vectors, negative cases and coverage reviewed (TST-01 to TST-04)
- [ ] Tearing, fault and no-allocation tests pass (TST-05, TST-06, TST-08)

## References

Standards and rule sets the rules draw on (cited by name and edition; not re-checked online for this guide):

- Gerard J. Holzmann, *The Power of Ten: Rules for Developing Safety-Critical Code*, NASA/JPL, 2006.
- MISRA C:2023, *Guidelines for the use of the C language in critical systems*.
- SEI CERT C Coding Standard and SEI CERT Oracle Coding Standard for Java.
- Oracle, *Java Card Platform Virtual Machine Specification*, *Runtime Environment Specification* and *Application Programming Interface*, versions 3.0.4 and 3.0.5.
- GlobalPlatform Card Specification 2.3, and Amendment D (SCP03).
- ISO/IEC 7816-4, *Organization, security and commands for interchange*.
- Common Criteria and the JIL documents *Attack Methods for Smartcards and Similar Devices* and *Application of Attack Potential to Smartcards*.
- In this repository: the design document, the countermeasure catalogue, the profiling report and the test and coverage report (`docs/`).
