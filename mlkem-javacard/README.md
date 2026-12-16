# ML-KEM-768 Encaps for Java Card — V1 and V2

An ML-KEM-768 (FIPS 203) **encapsulation-only** library and applet for Java Card
Classic 3.0.4+ with `int` support. The card encapsulates to one fixed peer key
registered at personalisation.

Both versions are built from one source tree:

| | V1 (baseline) | V2 (hardened) |
|---|---|---|
| Sources | `src/main` + `src/v1` | `src/main` + `src/v2` |
| `Config.HARDENED` | `false` | `true` |
| Peer key registration | `LOAD_EK` + `COMMIT_EK` | `LOAD_EK` + `COMMIT_EK` with issuer HMAC-SHA-256 + `LOCK` |
| Debug commands | `ENCAPS_DET`, `GET_K` | removed by the compiler |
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

## Build and test

Gradle 8 and JDK 17+:

```
gradle testV1 testV2      # both test suites in jCardSim
gradle cap                # build/cap/mlkem-v1.cap and mlkem-v2.cap, verified off card
gradle stack              # worst-case Java Card stack of both CAPs (build/reports/ram/)
gradle assemble           # the CAP files, build/libs/mlkem-host.jar and the class jars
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

`AppletTest` also installs V2 with the issuer key wrapped in a `C9` TLV, as some cards
pass the GlobalPlatform install parameters.

Current result: **testV1 66 tests, 0 failed (10 V2-only skipped); testV2 66 tests, 0 failed (1 V1-only skipped).**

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
| Method (bytecode) | 5,054 B | 6,401 B | +1,347 B |
| ConstantPool | 497 B | 561 B | +64 B |
| RefLocation | 485 B | 635 B | +150 B |
| StaticField (NTT and Keccak tables) | 545 B | 545 B | 0 |
| Header, Directory, Import, Applet, Class | 224 B | 234 B | +10 B |
| **Loaded code** | **6,805 B** | **8,376 B** | **+1,571 B (+23 %)** |

The `.cap` files themselves are larger (about 40 KB for V1, 47 KB for V2) because they
also carry the class files and the Descriptor component, which GlobalPlatformPro does
not send to the card. On top of the code, an installed instance holds about 5.8 KB of
persistent data (ek, Â, H(ek)); V2 adds 48 B of matrix checksums.

The SDK comes from `-PjcHome=<kit dir>` or `$JC_HOME`; otherwise the build fetches
`jc320v25.1_kit` once, at a pinned commit, from github.com/martinpaljak/oracle_javacard_sdks
into `.jcsdk/`. The converter needs JDK 17 or later. The card must support `int`
(the converter warns: "This package requires int support").

The two builds share one package AID: install one or the other on a card, not both.
The AIDs use a proprietary RID (`F0...`); register your own RID before production.

## RAM usage

Measured with `gradle testV1 testV2` (RamUsageTest, report in `build/reports/ram/ram-v*.txt`)
and `gradle stack` (`scripts/cap-stack.py`, report in `build/reports/ram/stack-v*.txt`):

| | V1 | V2 |
|---|---|---|
| Transient arrays, clear on deselect | 3,889 B | 4,053 B |
| Session key (AES-128, transient) | 16 B | 16 B |
| **Transient RAM allocated by the applet** | **3,905 B** | **4,069 B** |
| Java Card stack, worst case (frames only) | 346 B, 11 frames | 350 B, 11 frames |
| Stack with 6 B VM overhead per frame | about 412 B | about 416 B |
| **Transient RAM + stack** | **about 4.3 KB** | **about 4.5 KB** |

- **Transient RAM** is read from jCardSim: it records every transient array, and the test
  names each one through the applet's fields. V2 adds `rnd` (160 B of random bytes drawn per Encaps for
  the countermeasures: shuffled order, delays, randomised loops) and the 4 B control-flow and output-gate state. The test
  also checks that three full sessions allocate nothing more [LG-13], and fails if V1 passes
  4 KB or V2 passes 4.5 KB.
- **Stack** comes from the converted CAP: each method header gives the words the card's VM
  reserves (arguments, locals, operand stack). The script follows the call graph from
  `process()` to the deepest path, which is an Encaps through SHAKE into the Keccak
  permutation (`Keccak.permute` alone takes 118 B). The per-frame overhead depends on
  the VM; native API code (SHA-256, AES, RNG) is not counted.
- Compared with the design estimate for the Balanced profile (3,656 B), V1 uses 249 B more:
  209 B are the applet's own buffers (m and K 64 B, KDF/HMAC scratch 128 B, flags 1 B,
  session key 16 B), which the estimate left out, and 40 B are in the library workspace.
- Not included: the APDU buffer and per-object headers, which the platform owns. On most
  cards the Java stack is a separate area and does not count against
  `getAvailableMemory(MEMORY_TYPE_TRANSIENT_DESELECT)`; the transient figure is what that
  call must return at install.
- NVM data, for comparison: 5,824 B (V1) and 5,872 B plus a 32 B issuer key (V2).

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
```

`scripts/card-test.sh v1|v2 [--key ISD] [--reader NAME] [--lock] [--keep]` runs it all:
build, install through the ISD, smoke test, fresh peer key, personalisation, Encaps
checked against host Decaps, then delete. With `--lock`, V2's peer key is locked for good.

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

K is never sent (except by the V1 debug command). The session key is the first 16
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
| FI-06, SE-09 | Fletcher checksums of Â and t̂ in NVM, verified on every use | `MLKEM768.loadA`, `decodeT` |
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

## Documents

Design document, countermeasure catalogue and both slide decks: see [`docs/`](docs/README.md).

## Limitations (read before any evaluation)

- **Not measured on a card.** jCardSim runs on a JVM: no timing, RAM or side-channel
  figures can come from these tests. The KPI tables in the design doc are estimates.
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
