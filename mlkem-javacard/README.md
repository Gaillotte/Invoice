# ML-KEM-768 Encaps for Java Card — V1 and V2

An ML-KEM-768 (FIPS 203) **encapsulation-only** library and applet for Java Card
Classic 3.0.4+ with `int` support. The card encapsulates to one fixed peer key
registered at personalisation. On top of it the applet computes a **post-quantum 5G SUCI**
(PQ-SUCI, profile PQ-A): the SUPI concealed with ML-KEM-768 instead of ECIES, returned by
an emulated GET IDENTITY (see [`docs/pq-suci-design.pdf`](docs/pq-suci-design.pdf)).

Both versions are built from one source tree:

| | V1 (baseline) | V2 (hardened) |
|---|---|---|
| Sources | `src/main` + `src/v1` | `src/main` + `src/v2` |
| `Config.HARDENED` | `false` | `true` |
| Peer key registration | `LOAD_EK` + `COMMIT_EK` | `LOAD_EK` + `COMMIT_EK` with issuer HMAC-SHA-256 + `LOCK` |
| Debug commands | `ENCAPS_DET`, `GET_K`, `SUCI_DET` (class `Debug`) | not in the CAP: no command, no code |
| PQ-SUCI SUPI record | `SET_SUPI` | `SET_SUPI` with issuer HMAC-SHA-256, before `LOCK` |
| Side-channel / fault countermeasures | none (constant-time code only) | see below |

`Config.HARDENED` is a `static final boolean`, so `javac` removes every V2 branch
from V1. The converter keeps unused methods, so V2-only helpers must not live in
shared classes: they are all static methods of `Sec` (issuer HMAC check, matrix
checksums, double checks, control-flow counter, random delays, state and RNG checks),
and the attack response is inlined in the V2 branch of `process()`. The real `Sec` is
in `src/v2`. `src/v1` has an empty stand-in with the same names, only so the shared
code compiles; the build leaves it out of the V1 CAP and jar. `gradle checkV1Clean`
(part of `check` and of the V1 CAP build) fails if any V1 class names `Sec`, and the
converter would fail too. V1 also allocates no checksum array and no V2 state array.

The debug code works the same way in the other direction. The code behind `GET_K` (K
export) and the command-supplied m of `ENCAPS_DET` and `SUCI_DET` lives in `Debug`, real
in `src/v1` and an empty stand-in in `src/v2`. Every call to it sits inside
`if (!Config.HARDENED)`, the build leaves the stand-in out of the V2 CAP and jar, and
`gradle checkV2Clean` fails if any V2 class names `Debug`. The V2 CAP therefore holds no
code that outputs K or takes m from a command [LG-12, SE-03].

## Build and test

Gradle 8 and JDK 17+ (full setup from a clean machine: `docs/build-from-scratch.pdf`):

```
gradle testV1 testV2      # both test suites in jCardSim
gradle cap                # build/cap/mlkem-v1.cap and mlkem-v2.cap, verified off card
gradle stack              # worst-case Java Card stack of both CAPs (build/reports/ram/)
gradle time               # Encaps time estimate from executed bytecodes (build/reports/time/)
gradle assemble           # the CAP files, build/libs/mlkem-host.jar and the class jars
gradle coverage           # code coverage of both builds (build/reports/coverage/)
```

Test reports: `build/reports/tests/testV1/` and `build/reports/tests/testV2/`.

| Test class | What it checks |
|---|---|
| `KeccakTest` | SHA3-256/512 against the JDK, SHAKE128/256 against BouncyCastle |
| `ArithmeticTest` | Barrett and Montgomery reduction, NTT round trip, shuffled NTT = plain NTT, `Compress_d` for d = 1, 4, 10 (exhaustive), 12-bit packing |
| `EncapsTest` | 25 NIST ACVP Encaps vectors, 10 ACVP key checks, 60 runs against BouncyCastle 1.87 (c and K) and BC decapsulation |
| `AppletTest` | APDU flows in jCardSim: registration, ENCAPS, GET_CT, host decapsulation with BC, AES channel; length and P1P2 checks; V1 ACVP vector via `ENCAPS_DET`/`GET_K`; V2 HMAC refusal, `LOCK`, missing debug commands, NVM fault on Â → 6FA0, attack counter, termination |
| `CountermeasureTest` | Faults on Â, t̂ and the checksums: V2 throws 6FA0 and keeps the output gate closed; V1 silently gives a wrong ciphertext; randomisation never changes the result; control-flow counter value |
| `HostFlowTest` | The host tool's flow (`perso`, then `check`: Encaps on the card, Decaps on the host, AES channel) over the simulator; wrong peer key detected; V2 perso with a wrong issuer key refused (6982) |
| `RamUsageTest` | Transient RAM and NVM allocated at install, read from jCardSim and named per field; no allocation during three full sessions; RAM within the V1 (4 KB) or V2 (4.5 KB) target. Writes `build/reports/ram/ram-v*.txt` |
| `SuciTest` | PQ-SUCI: X9.63 KDF against BouncyCastle, SUPI encoding, V1 known answer on ACVP vectors, 20 SUCIs deconcealed by the host SIDF, tampering, single use, 61xx chaining, PREPARE_SUCI across reselect, ENCAPS invalidates a prepared SUCI, command errors, V2 issuer MAC, LOCK, corrupted SUPI and error drop |
| `ApduErrorTest` | Every command's wrong P1-P2, wrong length and wrong state; V1 debug command checks; V2 LOCK and COMMIT_EK lengths; V2 stuck RNG → 6FA0; `Keccak.absorbByte` across the rate. Added from the coverage analysis |
| `NvmWriteTest` | ENCAPS, GET_CT, ENCRYPT, PREPARE_SUCI and GET IDENTITY + GET RESPONSE chains on a bytecode-rewritten copy of the applet: no persistent store, allocation, transaction, key update or persistent crypto call; every one-shot object closed. A second test checks that the probe sees the personalisation writes |
| `TearingTest` | Power cut between any two personalisation commands, then the key load restarts cleanly; a power cut drops a prepared or partly sent SUCI. Added by the code review |
| `EncapsTimeTest` | Runs only under the profiling agent (`gradle time`): counts the bytecodes of registration, 20 ENCAPS commands and GET_CT, and checks that each instrumented Encaps still decapsulates on the host. Skipped in `testV1`/`testV2` |

`AppletTest` also installs V2 with the issuer key wrapped in a `C9` TLV, as some cards
pass the GlobalPlatform install parameters.

Current result: **testV1 109 tests, 0 failed (28 V2-only skipped, plus EncapsTimeTest); testV2 109 tests, 0 failed (3 V1-only skipped, plus EncapsTimeTest).**

Code coverage (`gradle coverage`, details in `docs/test-and-coverage.pdf`): the tests execute
1,653 of the 1,678 card source lines, V1 and V2 merged (98.5 %), and 89 to 91 % of branch outcomes
in each build. Lines are counted exactly by the profiling agent in coverage mode: JaCoCo, also run, marks
lines that end in a throw as missed. The 25 lines not run cannot be reached by a command (private
constructors, code after a throw, V2 fault-only second checks, the catch-all handlers, the install-time
RAM check that only fails on a card with too little RAM).
Outputs: `build/reports/coverage/coverage-summary.txt`, `coverage-card.csv` and JaCoCo HTML.

BouncyCastle is the reference oracle. jCardSim bundles an old BC, so the oracle runs
in its own class loader (`src/oracle`).

## CAP files

`gradle cap` converts each build with the Oracle Java Card SDK 3.2 converter
(`-target 3.0.5`) and runs the Oracle off-card verifier on the result [LG-11]:

| | Package AID | Applet AID | Version | Output |
|---|---|---|---|---|
| V1 | `F0504F53544D4C4B454D` | `F0504F53544D4C4B454D01` | 1.0 | `build/cap/mlkem-v1.cap` (+ `.sha256`) |
| V2 | `F0504F53544D4C4B454D` | `F0504F53544D4C4B454D01` | 2.0 | `build/cap/mlkem-v2.cap` (+ `.sha256`) |

Measured code size, as loaded on the card (CAP components without the Descriptor),
SDK 3.2 converter, `-target 3.0.5 -i`; both CAPs pass the off-card verifier:

| Component | V1 | V2 | Δ |
|---|---|---|---|
| Method (bytecode) | 12,772 B | 15,086 B | +2,314 B |
| ConstantPool | 569 B | 629 B | +60 B |
| RefLocation | 599 B | 799 B | +200 B |
| StaticField (NTT and Keccak tables) | 488 B | 488 B | 0 |
| Header, Directory, Import, Applet, Class | 270 B | 270 B | 0 |
| **Loaded code** | **14,698 B** | **17,272 B** | **+2,574 B (+18 %)** |

Moving the debug code out of V2 and the V2-only helpers out of V1, and removing two
unused methods (found by the coverage analysis), saved 164 B (V1) and 144 B (V2): the
figures were 14,426 B and 17,039 B. The code review against `docs/coding-guidelines.pdf`
(named constants, one error handler, in-order key loading, an install-time RAM check, the Keccak
sponge variables moved into RAM) then brought them from 14,262 B and 16,895 B to 14,550 B and 17,055 B;
see `docs/code-review.pdf`. The move to the Java Card 3.0.5 one-shot crypto objects (see
below) then gave the figures above.

PQ-SUCI (`Suci`, `Hmac` and five commands) added 1,706 B (V1) and 1,933 B (V2): the
Encaps applet alone was 12,720 B and 15,106 B. Before the performance work (see Encaps
time) the loaded code was 6,805 B (V1) and 8,376 B (V2); the unrolled Keccak round
accounts for most of that growth.

The `.cap` files themselves are larger (about 67 KB for V1, 77 KB for V2) because they
also carry the class files and the Descriptor component, which GlobalPlatformPro does
not send to the card. On top of the code, an installed instance holds about 5.8 KB of
persistent data (ek, Â, H(ek)) and the 12 B SUPI record; V2 adds 48 B of matrix checksums
and 4 B of SUPI checksum.

The SDK comes from `-PjcHome=<kit dir>` or `$JC_HOME`; otherwise the build downloads
the five `jc320v25.1_kit` jars it uses (about 1.5 MB) once, at a pinned commit of
github.com/martinpaljak/oracle_javacard_sdks, into `.jcsdk/`, and checks each against a
SHA-256 pinned in `build.gradle` (no git, no external process). The converter needs JDK 17 or later. The card must support `int`
(the converter warns: "This package requires int support").

The two builds share one package AID: install one or the other on a card, not both.
The AIDs use a proprietary RID (`F0...`); register your own RID before production.

## RAM usage

Measured with `gradle testV1 testV2` (RamUsageTest, report in `build/reports/ram/ram-v*.txt`)
and `gradle stack` (`scripts/cap-stack.py`, report in `build/reports/ram/stack-v*.txt`):

| | V1 | V2 |
|---|---|---|
| Transient arrays, clear on deselect | 2,889 B | 3,053 B |
| Transient arrays, clear on reset (ciphertext, SUCI header/tail and state) | 1,113 B | 1,113 B |
| Session key (AES-128, transient) | 16 B | 16 B |
| **Transient RAM allocated by the applet** | **4,018 B** | **4,182 B** |
| Java Card stack, worst case (frames only) | 386 B, 10 frames | 390 B, 10 frames |
| Stack with 6 B VM overhead per frame | about 446 B | about 450 B |
| **Transient RAM + stack** | **about 4.4 KB** | **about 4.6 KB** |

PQ-SUCI added 105 B of RAM (80 B KDF output, 21 B SUCI header and tail, 4 B state) and
moved the 1,088 B ciphertext buffer to clear-on-reset, so a prepared SUCI survives a
reselect. Before it: 3,905 B and 4,069 B, stack 396 B and 404 B. The code review moved the
Keccak sponge's rate, position, domain and phase from NVM fields into its transient state
(`short[104]`, +8 B), which removes about 1,300 NVM writes per Encaps.

- **Transient RAM** is read from jCardSim: it records every transient array, and the test
  names each one through the applet's fields. V2 adds `rnd` (160 B of random bytes drawn per Encaps for
  the countermeasures: shuffled order, delays, randomised loops) and the 4 B control-flow and output-gate state. The test
  also checks that three full sessions and two GET IDENTITY allocate nothing more [LG-13], and fails if V1 passes
  4 KB or V2 passes 4.5 KB.
- **Stack** comes from the converted CAP: each method header gives the words the card's VM
  reserves (arguments, locals, operand stack). The script follows the call graph from
  `process()` to the deepest path, which is a SUCI computation (PREPARE_SUCI or GET IDENTITY)
  through Encaps and SHAKE into the Keccak permutation (`Keccak.permute` alone takes 200 B: 94 locals, the unrolled round). The per-frame overhead depends on
  the VM; native API code (SHA-256, AES, RNG) is not counted.
- Compared with the design estimate for the Balanced profile (3,656 B), V1 uses 362 B more:
  209 B are the applet's own buffers (m and K 64 B, KDF/HMAC scratch 128 B, flags 1 B,
  session key 16 B), which the estimate left out, 105 B are PQ-SUCI, and 48 B are in the library workspace.
- Not included: the APDU buffer and per-object headers, which the platform owns. On most
  cards the Java stack is a separate area and does not count against
  `getAvailableMemory(MEMORY_TYPE_TRANSIENT_DESELECT)`; the transient figure is what that
  call must return at install.
- NVM data, for comparison: 5,836 B (V1) and 5,888 B plus a 32 B issuer key (V2).
- **No NVM writes during a session.** ENCAPS, GET_CT, ENCRYPT, PREPARE_SUCI, GET IDENTITY and
  GET RESPONSE use the Java Card 3.0.5 one-shot objects (`MessageDigest.OneShot`,
  `Cipher.OneShot`, `RandomData.OneShot`), opened for one operation and closed in a `finally`
  block, instead of persistent objects from `getInstance`, whose state many cards keep in NVM.
  V2 keeps one persistent `MessageDigest`, for the issuer HMAC of COMMIT_EK and SET_SUPI only.
  `NvmWriteTest` rewrites the card bytecode to report every persistent write and checks that
  these commands make none. jCardSim 2.2.2 has no one-shot classes, so the build adds strict
  simulator versions from `src/simext` (no `update`, one operation per open).

## Encaps time

No card was available, so the time is **estimated from measured bytecode counts**.
`gradle time` runs `EncapsTimeTest` under a Java agent (`src/prof`) that counts every
bytecode the card classes execute in jCardSim, per source line and per Encaps call site.
`scripts/cap-time.py` maps those counts, line by line, onto the Java Card bytecode of the
converted CAP. The script then weights each bytecode by class and divides by an assumed
speed. Reports: `build/reports/time/time-v*.txt`. They give:
- totals;
- the bytecode mix;
- the cost of each kernel, method and Encaps phase;
- native calls;
- registration.

The profile and the optimisations are explained in
`docs/profiling-and-optimisation.md` (and `.pdf`).

| One ENCAPS command | V1 first build | **V1 now** | V2 first build | **V2 now** |
|---|---|---|---|---|
| Java Card bytecodes executed (measured) | 3,553,052 | **1,629,994** | 3,607,651 | **1,762,207** |
| Weighted units (V2: slowest of 20 runs) | 6.66 M | **2.23 M** | 6.73 M | **2.37 M** |
| Time at 2 M simple bytecodes/s | 3.3 s | **1.1 s** | 3.4 s | **1.2 s** |
| Time at 1 M simple bytecodes/s | 6.7 s | **2.2 s** | 6.7 s | **2.4 s** |
| Time at 0.5 M simple bytecodes/s | 13.3 s | **4.5 s** | 13.5 s | **4.7 s** |
| Peer-key registration, one-off, at 1 M/s | 18.2 s | **4.7 s** | 18.8 s | **4.8 s** |
| Transient RAM + worst-case stack | 4,317 B | **4,464 B** | 4,485 B | **4,632 B** |
| GET IDENTITY with a new SUCI, weighted units | – | **2.24 M** | – | **2.37 M** |
| GET IDENTITY at 2 / 1 / 0.5 M/s | – | **1.1 / 2.2 / 4.5 s** | – | **1.2 / 2.4 / 4.7 s** |

The "now" columns include PQ-SUCI. It costs Encaps a few dozen units (V1 2,246,301 against
2,246,240 before; V2 2,387,368 against 2,387,302), and the RAM + stack row now holds the
SUCI path (before it: 4,301 B and 4,473 B). A SUCI adds 2,533 (V1) and 2,873 (V2) units of
bytecode to its Encaps, plus native SHA-256 over about 2.2 KB for the KDF; PREPARE_SUCI
lets the ME take that time while idle. Moving the V2-only helpers into `Sec` and computing the
shuffled NTT's layer size from the layer index (instead of a `log2` call) later took V2
from 2,387,368 to 2,383,297 units; V1 is unchanged. The code review (Keccak position kept in a
local, sponge state in RAM) then took V1 from 2,246,301 to 2,233,543 units and V2 to 2,370,550. The one-shot crypto
objects (native calls, not counted as bytecodes) leave them at 2,233,633 and 2,370,684.

- **Weights, in simple bytecodes** (assumed): local and short operations 1, `int` operations 2,
  multiply 3, array access 3, field access 2, invoke 10, return 3. The 0.5 to 2 M/s speed is
  the design doc's assumption. Phase 0 measures the real speed, weights and native costs on
  the target card. The bytecode counts are measured. Without weights, V1 executes 2.2 times
  fewer bytecodes than its first build; with them, it does 3.0 times less work.
- **Mapping check.** Every method of both CAPs decodes to exactly its body size, and no
  executed instruction falls on a source line that has no Java Card code. The test fails if
  the agent cannot instrument a card class.
- **What changed** (all bit-exact, both suites pass):
  - Keccak works on 16-bit words with no method calls; its round is generated by
    `scripts/gen-keccak.py`. A permutation costs 126,000 units instead of 497,000.
  - The Montgomery and Barrett reductions are written out in the NTT, the base
    multiplication and the compression.
  - Base multiplication does 3 reductions per pair instead of 5.
  - Each row of Â (or t̂) is multiplied in one pass, with one reduction per output and Â read
    inline from NVM. V2 computes the row's three Fletcher checksums in the same pass, four
    coefficients at a time, and checks them before the row is used further.
  - The inverse NTT reduces lazily, in 2 layers of 7, in both builds. V2's shuffled order
    runs group by group: the groups in a random affine order, the butterflies of each group in
    a second one, so the zeta is read once per group and each butterfly's slot in time stays
    uniform over the layer.
  - CBD works on 16-bit words.
- **Where the time goes now (V1):** Keccak 45 %, NTT and inverse NTT 27 %, row products 15 %,
  compression 7 %, CBD 3 %. Method calls are below 1 % of the units (22 % before).
- **V2 now costs 6.1 % more than V1** (6.3 % before the debug-code cleanup, 23 % before its own
  optimisation, 2.77 M units).
  The rest is mostly the shuffled NTT order (SC-08): a forward NTT costs 93,600 units against
  82,400 in V1, an inverse NTT 101,000 against 89,700. The inline checksums (FI-06) cost about
  7,400 units per row, and the shuffled CBD 21,000 units in all.
- **Code size** grew to 12,720 B (V1) and 15,106 B (V2) of loaded code, mostly the unrolled
  Keccak round (6,572 B). RAM did not grow. With PQ-SUCI, the cleanup, the code review and the one-shot
  crypto objects it is now 14,698 B and 17,272 B.
- **Not included:**
  - the APDU transfer: GET_CT returns 1,088 B, which takes about 0.1 s at 115 kbit/s
    (contact T=1) and about 1.2 s at 9,600 bit/s;
  - NVM wait states;
  - the platform's own overhead per APDU.

## Loading through the ISD (GlobalPlatform)

`scripts/gp-load.sh` drives GlobalPlatformPro (`tools/gp.jar`, downloaded on first use):

```
scripts/gp-load.sh v1 install --key <ISD key>             # delete old copy, LOAD, INSTALL
MLKEM_ISSUER_KEY=<64 hex> scripts/gp-load.sh v2 install --key <ISD key>
scripts/gp-load.sh v2 load                                # package only
MLKEM_ISSUER_KEY=<64 hex> scripts/gp-load.sh v2 instance  # instance from a loaded package
scripts/gp-load.sh v1 smoke                               # SELECT + GET_INFO
scripts/gp-load.sh v1 list | delete
scripts/gp-load.sh v2 install --dry-run                   # print the gp commands only
```

Without `--key`, gp uses its default test key (`404142...4F`), which only works on
development cards. V2's issuer key goes in the `C9` install parameters; the applet
accepts it with or without the `C9` tag. Never commit an issuer key or an ISD key.

## Host tool and end-to-end card test

`build/libs/mlkem-host.jar` talks to the applet through a PC/SC reader:

```
java -jar build/libs/mlkem-host.jar keygen peer             # peer.ek.hex, peer.dk.hex
java -jar build/libs/mlkem-host.jar perso --ek peer.ek.hex [--lock]   # V2: MLKEM_ISSUER_KEY
java -jar build/libs/mlkem-host.jar check --dk peer.dk.hex --runs 10
java -jar build/libs/mlkem-host.jar info | encaps
# PQ-SUCI: the peer key is the home network key
java -jar build/libs/mlkem-host.jar perso --ek peer.ek.hex --mcc 001 --mnc 01 --msin 0123456789 [--lock]
java -jar build/libs/mlkem-host.jar get-identity                    # SUCI in hex
java -jar build/libs/mlkem-host.jar suci-check --dk peer.dk.hex --imsi 001010123456789
java -jar build/libs/mlkem-host.jar deconceal --dk peer.dk.hex --suci HEX   # SIDF, no card
```

`scripts/card-test.sh v1|v2 [--key ISD] [--reader NAME] [--lock] [--keep]` runs it all:
build, install through the ISD, smoke test, fresh peer key, personalisation with a test
SUPI, Encaps checked against host Decaps, SUCIs de-concealed on the host, then delete. With `--lock`, V2's peer key is locked for good.

## APDU interface (CLA 80)

| INS | Command | Data | V1 | V2 |
|---|---|---|---|---|
| 10 | LOAD_EK | P1P2 = offset, chunk of ek | yes | INSTALLED/PERSONALISED only |
| 12 | COMMIT_EK | V2: HMAC-SHA-256(issuer key, ek), 32 B | yes | MAC verified in constant time |
| 14 | LOCK | — | — | PERSONALISED → LOCKED |
| 20 | ENCAPS | — | yes | yes |
| 22 | GET_CT | P1P2 = offset; returns min(Le, left, 255) bytes | yes | after the output gate only |
| 24 | ENCAPS_DET | m, 32 B | debug | 6D00 |
| 26 | GET_K | — | debug | 6D00 |
| 30 | ENCRYPT | n × 16 B, max 240 | AES-128-CBC, zero IV | same |
| 40 | GET_INFO | — | version, state, attack counter | same |
| 16 | SET_SUPI | MCC/MNC 3 B, RI 2 B, MSIN BCD 5 B, key id, scheme 0x0C | yes | + issuer HMAC 32 B; before LOCK only |
| 78 | GET IDENTITY | P1 00, P2 01; returns 255 B of the 1,109 B SUCI, then 61xx | yes | after SUPI checksum and output gate |
| C0 | GET RESPONSE | CLA 00 or 80; next part of the SUCI | yes | same |
| 7A | PREPARE_SUCI | — : computes the next SUCI in advance | yes | same |
| 7C | SUCI_DET | m, 32 B: prepares a deterministic SUCI | debug | 6D00 |

A SUCI is sent once: after its last byte, or any V2 error, it is gone; GET IDENTITY then
computes a new one. K is never sent (except by the V1 debug command). The session key is the first 16
bytes of SHA-256(K ‖ 01) and is held in a transient AES key object.

V2 install parameters: the application data must be the 32-byte issuer HMAC key.

## V2 countermeasures implemented (catalogue IDs)

| ID | Measure | Where |
|---|---|---|
| SC-08 | Shuffling: NTT/invNTT butterflies per layer, CBD words, encode groups, message bytes, polynomial order | `Poly`, `Sampler`, `MLKEM768` |
| SC-09 | Random dummy delays between steps | `Sec.delay` |
| SC-05 | Constant-time MAC compare | `MLKEMApplet.verifyIssuerMac` |
| SC-12, SE-06 | Wipe all secrets after Encaps and on any error; K zeroed in V2 | `wipeSecrets`, `wipeSession` |
| FI-01 | Hardened booleans and states (0x5AA5 / 0xA55A, 0x1E87 …) | `Sec`, `MLKEMApplet` |
| FI-02 | Double checks on states, MAC and control flow | throughout |
| FI-03 | Control-flow counter checked against `CF_EXPECTED` | `MLKEM768.encaps` |
| FI-06, SE-09 | Fletcher checksums of Â and t̂ in NVM, verified on every use, in the same pass as the row product | `MLKEM768.mulRow`, `Sec.checksum` |
| FI-07, FI-10 | Output gate opens last; GET_CT refuses while closed | `MLKEM768`, `getCt` |
| FI-09 | Attack counter in a transaction; terminate and wipe after 3 events | `onAttack` |
| FI-12, LG-14 | Single exception path; unknown errors → 6F00 after a wipe | `process` |
| LG-01, LG-15 | Strict length/offset checks before any arithmetic | all handlers |
| LG-02, LG-05, SE-08 | One-way life cycle INSTALLED → PERSONALISED → LOCKED, TERMINATED | `requireState`, `lock` |
| LG-03, SE-07 | Issuer-authenticated peer key | `commitEk` |
| LG-06 | Slot becomes valid last, atomically | `commitEk` |
| LG-12, SE-03 | Debug commands compiled out | `dispatch` |
| SE-02 | Keys held in Key objects | issuer key, session key |
| SE-05 | RNG output non-constant check | `checkRandom` |
| — | CBD non-zero count check (stuck noise sampler) | `MLKEM768.sampleNoise` |
| FI-06 | PQ-SUCI: SUPI record checksum, checked before each SUCI | `Suci.build` |
| FI-03, FI-04, FI-05 | PQ-SUCI: control-flow counter over KDF, AES, MAC and header; tag computed twice; encrypted MSIN ≠ plain MSIN | `Suci.build` |
| FI-10 | PQ-SUCI: SUCI released only once every check passed | `Suci.send` |
| LG-03, LG-05 | PQ-SUCI: SET_SUPI under the issuer HMAC, refused after LOCK | `setSupi` |

## Documents

Design document, countermeasure catalogue, both slide decks, the PQ-SUCI design, the
code-structure guide, the build-from-scratch guide and the test and coverage report: see [`docs/`](docs/README.md).

## Limitations (read before any evaluation)

- **Not measured on a card.** jCardSim runs on a JVM. The RAM figures and the executed
  bytecode counts come from it, but the Encaps time still rests on an assumed bytecode speed,
  and no side-channel figure can come from these tests.
- **Not tested on a card or through a real ISD.** The GP scripts and `card-test.sh` need a
  Java Card with `int` support and a PC/SC reader. Here, the host tool's flow is tested
  over the simulator, and the scripts in `--dry-run` mode and with ShellCheck.
- **Issuer authentication is HMAC-SHA-256**, not ECDSA or SCP03, because jCardSim 2.2.2
  has neither ECDSA-SHA256 nor HMACKey. The 32-byte key is stored in an `AESKey`
  (256-bit) object. On a real card, prefer the platform's signature or SCP03.
- **Shuffling is an affine permutation** `(start + i·stride) mod n` with odd stride:
  cheap, but weaker than a full random permutation.
- **No masking** (catalogue SC-06, SC-07): that is the optional V2.1.
- Only the **Balanced** memory profile is implemented; the int-free ShortLimb backend is not.
- Detected faults on the library alone throw ISOException 6FA0; counting and
  termination live in the applet.
- The jCardSim 2.2.2 APDU class reports Le = 256 on every short APDU, so GET_CT
  returns up to 255 bytes and the host reads whatever length comes back.
