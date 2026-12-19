# ML-KEM-768 Java Card: code structure and file guide

Dec 18, 2026 · @Yannick COURQUIN

## Overview

The project lives in the `mlkem-javacard` folder of the repository. Everything in it belongs to one of two worlds:

- **On the card.** The ML-KEM-768 library (Keccak, polynomial arithmetic, encodings, sampling, Encaps) and the applet that exposes it over APDUs. This code is compiled to Java 8 class files, converted to a CAP file by the Oracle Java Card SDK converter, and loaded into the card through the Issuer Security Domain (ISD).
- **On the host.** Everything that builds, tests, measures and drives the card: the Gradle build, the JUnit test suite that runs the applet in the jCardSim simulator, the BouncyCastle reference used as the decapsulating peer, the host command-line tool for a real PC/SC reader, the profiling agent, and the Python and shell scripts.

One source tree produces two card builds. `src/main` holds all the card code and is never compiled on its own. The V1 build (functional, no countermeasures) adds `src/v1`; the V2 build (secured) adds `src/v2`. The only files that differ are `Config.java`, `Sec.java` (countermeasures, real in V2) and `Debug.java` (debug commands, real in V1), so the same tests run unchanged against both builds.

| Question | Folder |
| --- | --- |
| Where is the code that runs on the card? | `src/main/java/org/pqc/mlkem` (library and applet) |
| Where is the V1 / V2 switch? | `src/v1/java/...` and `src/v2/java/...` (`Config`, `Sec`) |
| Where are the tests? | `src/test/java/org/pqc/mlkem`, test vectors in `src/test/resources` |
| Where is the host tool for a real reader? | `src/host/java/org/pqc/host` |
| Where are the scripts? | `scripts/` |
| Where do the CAP files come out? | `build/cap/` |
| Where is the documentation? | `docs/` and `README.md` |

## Repository map

*Diagram: Card code sits in three folders; everything else runs on the host (repository map · card folders and host folders)*

The picture shows the source folders. The tree below lists every file under version control, with its role. Paths are relative to `mlkem-javacard/`.

```
mlkem-javacard/
├── build.gradle        build: source sets, tests, CAP, profiling, coverage
├── settings.gradle     project name
├── .gitignore          ignores build/ .gradle/ .jcsdk/ tools/
├── README.md           quick start, measured size, RAM, time
├── src/
│   ├── main/java/org/pqc/mlkem/ CARD: library + applet
│   │   ├── Keccak.java          SHA3-256/512, SHAKE128/256
│   │   ├── Poly.java            NTT, inverse NTT, reductions
│   │   ├── Codec.java           encodings, Compress
│   │   ├── Sampler.java         SampleNTT, PRF, CBD (eta = 2)
│   │   ├── MLKEM768.java        peer-key registration, Encaps
│   │   ├── Hmac.java            one-shot SHA-256 and HMAC
│   │   ├── Suci.java            PQ-SUCI builder and output
│   │   └── MLKEMApplet.java     APDU commands, life cycle
│   ├── v1/java/org/pqc/mlkem/   CARD, V1 only
│   │   ├── Config.java          HARDENED = false
│   │   ├── Debug.java           debug commands (K export, fixed m)
│   │   └── Sec.java             empty stand-in, not in the CAP
│   ├── v2/java/org/pqc/mlkem/   CARD, V2 only
│   │   ├── Config.java          HARDENED = true
│   │   ├── Debug.java           empty stand-in, not in the CAP
│   │   └── Sec.java             countermeasure helpers
│   ├── test/java/org/pqc/mlkem/ HOST: JUnit suite
│   ├── test/java/org/pqc/nvm/   HOST: NVM write probe
│   ├── simext/java/             HOST: 3.0.5 one-shot classes for jCardSim
│   ├── test/resources/          NIST ACVP vectors
│   ├── oracle/java/.../oracle/  HOST: BouncyCastle peer
│   ├── host/java/.../host/      HOST: mlkem-host CLI, SIDF
│   └── prof/java/.../prof/      HOST: profiler agent
├── scripts/            HOST: shell and Python tools
├── docs/               documents (Markdown + PDF)
└── build/              generated, not committed
```

Three folders are created on first use and are also ignored by git: `.gradle/` (Gradle cache), `.jcsdk/` (the Oracle Java Card SDK jars downloaded by `fetchJcSdk`) and `tools/` (`gp.jar`, GlobalPlatformPro, fetched by `gp-load.sh`).

## On the card: library and applet

Folder: `src/main/java/org/pqc/mlkem/`, Java package `org.pqc.mlkem`. These eight files are the card code. They use only the Java Card 3.0.5 API (`javacard.framework`, `javacard.security`, `javacardx.crypto`) and compile to Java 8 class files for the converter. One CAP file holds the library, the PQ-SUCI code and the applet, in one package.

### Library

The library is the five classes that compute ML-KEM-768 Encaps (FIPS 203, Algorithms 14 and 17). It has no APDU code, so another applet could reuse it.

| File | Lines | Purpose | Main entry points |
| --- | --- | --- | --- |
| `Keccak.java` | 786 | Keccak-f\[1600\] sponge in SHA3-256, SHA3-512, SHAKE128 and SHAKE256 modes. The state is a transient `short[104]`: the 100 words of the 1,600-bit state (Java Card has no transient int arrays), then the sponge’s rate, position, domain and phase, so the sponge writes no NVM. The round function is straight-line code generated by `scripts/gen-keccak.py`: edit the script, not the round. | `init`, `absorb`, `absorbByte`, `squeeze`, `permute`, `wipe` |
| `Poly.java` | 234 | Polynomial arithmetic modulo q = 3329 on `short` coefficients: Montgomery and Barrett reduction, forward NTT and inverse NTT. The inverse NTT reduces lazily. V2 walks the butterflies in a random group-wise order. | `ntt`, `invNtt`, `montRed`, `barrett` |
| `Codec.java` | 77 | Byte encodings of FIPS 203: 12-bit packing, Compress\_d without division on secrets, and the modulus check of the peer key. | `get12`, `put12`, `compress`, `compressQ`, `modulusOk` |
| `Sampler.java` | 92 | SampleNTT (rejection sampling of matrix A from SHAKE128), the PRF (SHAKE256) and the centred binomial distribution CBD with eta = 2. | `sampleNtt`, `prf`, `cbd2` |
| `MLKEM768.java` | 490 | Encaps to one fixed peer key. `registerPeer` checks the key, hashes it and stores Â in NVM (with Fletcher checksums in V2). `encaps` derives (K, r), samples the noise, computes u and v with the fused row product, and encodes the 1,088-byte ciphertext. It owns every RAM buffer of the computation. | `registerPeer`, `encaps`, `ciphertext`, `wipeSecrets`, `wipe`; private `mulRow`, `encodeU`, `addMessage`, `encodeV`, `sampleNoise` |

### Applet

`MLKEMApplet.java` (571 lines) is the applet. It installs the library, holds the peer key and the session key, and serves these commands (CLA 0x80; GET RESPONSE also CLA 0x00). AID: `F0504F53544D4C4B454D01`. Every command runs under one error handler: in V2 a security error first counts an attack, then both builds wipe the session (SUCI, Encaps state, keys) and return the status word. LOAD\_EK parts must arrive in order, and a part at offset 0 restarts the load. The constructor checks that the card has enough transient RAM before it allocates any.

| INS | Command | Role |
| --- | --- | --- |
| 10 | LOAD\_EK | Load part of the 1,184-byte peer key (P1P2 = offset) |
| 12 | COMMIT\_EK | Register the loaded key. V2 needs an HMAC-SHA-256 of the key under the issuer key |
| 14 | LOCK | V2 only: no more registration, for good |
| 16 | SET\_SUPI | PQ-SUCI: store the 12-byte SUPI record (MCC/MNC, routing indicator, MSIN, key id, scheme). V2: with the issuer HMAC, before LOCK |
| 20 | ENCAPS | One Encaps with a fresh m from the card RNG; K becomes the session key |
| 22 | GET\_CT | Read the 1,088-byte ciphertext (P1P2 = offset) |
| 24 | ENCAPS\_DET | V1 debug only: Encaps with a given m (test vectors) |
| 26 | GET\_K | V1 debug only: return K |
| 30 | ENCRYPT | AES-128-CBC under a key derived from K |
| 40 | GET\_INFO | Version, life-cycle state, attack counter |
| 78 | GET IDENTITY | PQ-SUCI: P2 = 01; returns the 1,109-byte SUCI, first 255 B then `61xx` |
| 7A | PREPARE\_SUCI | PQ-SUCI: compute the next SUCI ahead of GET IDENTITY |
| 7C | SUCI\_DET | V1 debug only: prepare a SUCI with a given m (known-answer tests) |
| C0 | GET RESPONSE | PQ-SUCI: next part of the SUCI |

In V2 the applet also applies the catalogue’s logical countermeasures: authenticated registration, a one-way life cycle, strict parsing, K never output, output gating, hardened state values, an attack counter with self-termination, and wiping on every exception.

### PQ-SUCI

Two more classes in the same folder implement the post-quantum SUCI of `docs/pq-suci-design.pdf` (profile PQ-A): ML-KEM-768 Encaps to the home network key, X9.63 KDF, AES-128-CTR of the MSIN and an 8-byte HMAC tag, returned by GET IDENTITY.

| File | Lines | Purpose | Main entry points |
| --- | --- | --- | --- |
| `Suci.java` | 312 | Holds the SUPI record and builds one SUCI: Encaps through the library, the KDF over K and c, the MSIN encryption, the tag and the header. Streams the 1,109 bytes from the library’s ciphertext buffer and a 21-byte header-and-tail buffer, 255 B per APDU, and forgets the SUCI once sent. V2 adds the SUPI checksum, the control-flow steps, the double tag and the output gate. | `setSupi`, `build`, `send`, `drop`, `fresh`, `pending` |
| `Hmac.java` | 42 | HMAC-SHA-256 on the platform SHA-256, for cards without a native HMAC. Used by the SUCI tag in both builds and by the V2 issuer MAC checks (`Sec.verifyHmac`). | `compute` |

### What the card code depends on

`MLKEMApplet` → `Suci` → `MLKEM768` → `Sampler`, `Poly`, `Codec`, `Keccak`, and `MLKEMApplet` → `MLKEM768` for ENCAPS. `Suci` and `Sec` (V2) use `Hmac`. `MLKEMApplet`, `Suci`, `MLKEM768`, `Poly` and `Sampler` also read `Config.HARDENED` and call `Sec`, which come from the V1 or V2 folder described next. `Keccak`, `Codec` and `Hmac` are the same in both builds.

## On the card: the V1 and V2 variants

The two builds differ only by the folder that Gradle adds to `src/main`:

| Build | Source folders | CAP file |
| --- | --- | --- |
| V1, functional | `src/main` + `src/v1` | `build/cap/mlkem-v1.cap` |
| V2, secured | `src/main` + `src/v2` | `build/cap/mlkem-v2.cap` |

Each variant folder holds the same three classes, in package `org.pqc.mlkem`:

| File | V1 (`src/v1/java/org/pqc/mlkem/`) | V2 (`src/v2/java/org/pqc/mlkem/`) |
| --- | --- | --- |
| `Config.java` | `HARDENED = false`, `VERSION = 0x01` | `HARDENED = true`, `VERSION = 0x02`, `MAX_ATTACKS = 3` |
| `Sec.java` | Empty stand-in with the same method names, so the shared code compiles. It is left out of the V1 CAP. | The countermeasure helpers: `checkEq`, `checkAtLeast`, `checkTrue` (fault checks), `step` (control-flow counter), `delay` (random delays), `checksum` (Fletcher checksums of Â and t̂), `requireState` (life cycle), `verifyHmac` (authenticated registration), `checkRandom` (RNG check), `attack` (attack counter) |
| `Debug.java` | The debug code: takeM (m from the command, for ENCAPS\_DET and SUCI\_DET) and getK (K export). Test keys only. | Empty stand-in with the same method names, so the shared code compiles. It is left out of the V2 CAP and jar, so the V2 card holds no code that outputs K or takes m from a command. |

### How the switch works

`Config.HARDENED` is a `static final` constant. In the shared code every countermeasure sits inside `if (Config.HARDENED) { ... }`, and every debug call inside `if (!Config.HARDENED) { ... }`. javac removes the blocks whose condition is false, so the V1 class files contain no call to `Sec` and no countermeasure code, and the V2 class files contain no call to `Debug`.

javac removes code inside a method, but the converter keeps every method of every class. So a helper only one build calls must not live in a shared class: V2-only helpers live in `Sec`, V1-only debug code in `Debug`.

Two Gradle tasks, both part of `gradle check` and of the CAP builds, check this. `checkV1Clean` scans every V1 class file and fails if one refers to `Sec`. `checkV2Clean` does the same for V2 and `Debug`.

### Where to change what

- An algorithm change that applies to both builds goes in `src/main`.
- A new countermeasure goes in `src/main` inside `if (Config.HARDENED)`, with its helper in `src/v2/.../Sec.java`. Add a stub of the same name to `src/v1/.../Sec.java` so V1 still compiles.
- A V1-only debug command goes in `src/main` inside `if (!Config.HARDENED)`, with its code in `src/v1/.../Debug.java`. Add a stub of the same name to `src/v2/.../Debug.java` so V2 still compiles.
- A build constant (version byte, attack limit) goes in the two `Config.java` files.

## On the host: test app, reference peer, host tool and profiler

None of this code goes to the card. It is compiled for Java 17.

### Test suite: `src/test/java/org/pqc/mlkem/`

A JUnit 5 suite that runs the applet and the library inside the jCardSim 2.2.2 simulator, plus the Java Card 3.0.5 one-shot classes of src/simext (jCardSim 2.2.2 has none; the build adds them to an unsigned copy of its jar, the simJar task). The same classes run twice: `gradle testV1` against the V1 build and `gradle testV2` against the V2 build. Tests whose name starts with `v1` or `v2` run only in that build. The tests sit in the same package as the card code, so they can reach package-private methods such as `Poly.montRed`.

| File | Kind | What it covers |
| --- | --- | --- |
| `CardSim.java` | Harness | Starts jCardSim, installs the applet under its AID and sends APDUs. Used by every applet-level test. |
| `TestSupport.java` | Harness | Hex helpers, the ACVP vector reader, and the bridge to the BouncyCastle oracle in its own class loader. |
| `KeccakTest.java` | Unit | SHA3 against the JDK, SHAKE against known answers and BouncyCastle. |
| `ArithmeticTest.java` | Unit | Reductions, NTT round trip, Compress for every value, 12-bit packing, and the shuffled NTT for all 65,536 random pairs. |
| `EncapsTest.java` | Known-answer | Library Encaps against the NIST ACVP vectors in `src/test/resources/acvp-mlkem768-encap.txt`. Passing in both builds proves V1 and V2 give the same ciphertext. |
| `AppletTest.java` | Applet | Every APDU command: state checks, lengths, bad keys, Encaps then Decaps by the peer then AES; V1 debug commands; V2 issuer MAC, lock, absent debug commands, self-termination. |
| `CountermeasureTest.java` | Fault simulation | Corrupts Â, t̂ and checksums: V2 must refuse to output, V1 silently gives a wrong result. Also checks that randomisation does not change the result and that the control-flow counter reaches its expected value. |
| `SuciTest.java` | PQ-SUCI | KDF against BouncyCastle, SUPI encoding, V1 known answers from ACVP vectors, round trip through the host SIDF, tampering, single use, GET RESPONSE chaining, precomputation, command errors, V2 issuer MAC and LOCK, corrupted SUPI (V2: 6FA0). |
| `ApduErrorTest.java` | Applet | Every command’s refusal paths (wrong P1-P2, length, state), V1 debug command checks, V2 LOCK and COMMIT\_EK lengths, V2 stuck RNG detection (the random generator is replaced through OneShots.random), Keccak.absorbByte across the rate. Added from the coverage analysis. |
| `TearingTest.java` | Applet | Power cuts: between any two personalisation commands (the key load then restarts cleanly), and while a SUCI is prepared or partly read (it is dropped). A cut is a jCardSim reset that also clears the transient memory, which the simulator does not do by itself. Added by the code review. |
| `HostFlowTest.java` | End-to-end | The host tool’s flow (`MlkemCard`, `Check`, `SuciCheck`) over the simulator instead of a reader: personalise then check, wrong peer key, wrong issuer key, personalise with a SUPI then `suci-check`. |
| `RamUsageTest.java` | Measurement | Counts every transient (RAM) and persistent (NVM) array and Key object the applet allocates, and checks that Encaps and GET IDENTITY allocate nothing more. NvmWriteTest (next row) checks that they write nothing to NVM. Writes `build/reports/ram/ram-v1.txt` and `ram-v2.txt`. |
| `NvmWriteTest.java` | NVM writes | Runs ENCAPS, GET\_CT, ENCRYPT, PREPARE\_SUCI, GET IDENTITY and GET RESPONSE on a bytecode-rewritten copy of the applet and fails on any persistent array or field store, allocation, transaction, key update or call on a persistent crypto object; also checks that every one-shot crypto object is closed. A second test checks that the probe does see the personalisation writes. Uses NvmLoader and NvmProbe in src/test/java/org/pqc/nvm/. |
| `EncapsTimeTest.java` | Measurement | Runs Encaps, SET\_SUPI, GET IDENTITY and GET RESPONSE under the profiling agent; skipped in the normal suites. Feeds the time estimate. |

### Reference peer: `src/oracle/java/org/pqc/oracle/`

`MlKemOracle.java` wraps BouncyCastle’s ML-KEM. It plays the decapsulating peer: it generates key pairs and runs Decaps on the card’s ciphertext. It is loaded in its own class loader, because jCardSim bundles an old BouncyCastle in the same packages; only Strings cross that boundary.

### Host tool for a real card: `src/host/java/org/pqc/host/`

Built by `gradle hostJar` into `build/libs/mlkem-host.jar` (with the oracle and BouncyCastle). It talks to a real card through a PC/SC reader.

| File | Purpose |
| --- | --- |
| `HostCli.java` | Command line: `keygen`, `info`, `perso` (register the peer key, optionally the SUPI, optional `--lock`), `encaps`, `check`; PQ-SUCI: `suci-perso`, `get-identity`, `suci-check`, `deconceal`. In V2, `perso` and `suci-perso` need the issuer key from `MLKEM_ISSUER_KEY` or `--issuer-key-file`. |
| `MlkemCard.java` | Card client: AID, the APDU of each command, state values, response parsing, GET RESPONSE chaining. |
| `Check.java` | End-to-end check: Encaps on the card, Decaps by the peer, then an AES block encrypted by the card and decrypted on the host. |
| `Suci.java` | PQ-SUCI host side, plain JDK: SUPI record encoding, SUCI parsing, X9.63 KDF, the expected SUCI for (K, c), and the home network SIDF (de-concealment, with Decaps passed in). |
| `SuciCheck.java` | End-to-end check: GET IDENTITY on the card, de-concealment on the host, expected IMSI, every SUCI different. |
| `Transport.java` | Interface for sending an APDU. The tests implement it over jCardSim. |
| `PcscTransport.java` | `Transport` over `javax.smartcardio` (PC/SC). |

### Profiler: `src/prof/java/org/pqc/prof/`

Used only by `gradle profileV1` / `profileV2` / `time`.

| File | Purpose |
| --- | --- |
| `Agent.java` | Java agent (ASM) that instruments the card classes: before every bytecode it calls a counter tagged with method, source line and opcode. In coverage mode (system property prof.coverage, used by gradle coverage) it counts from the start and also counts the fall-through of each conditional jump. |
| `Prof.java` | The counters, the coverage dump to build/reports/coverage/exec-v\*.tsv, and the dump to `build/reports/time/prof-v1.tsv` and `prof-v2.tsv`. |

## On the host: build and scripts

### `build.gradle` and `settings.gradle`

`settings.gradle` only names the project. `build.gradle` declares one source set per folder (`v1`, `v2`, `oracle`, `host`, `prof`, simext, `test`) and these tasks:

| Task | What it does | Output |
| --- | --- | --- |
| `testV1`, `testV2` | Run the test suite against one build | `build/reports/tests/`, `build/test-results/` |
| `check` | `testV1` + `testV2` + `checkV1Clean` + `checkV2Clean` |  |
| `checkV1Clean` | Fail if a V1 class refers to `Sec` |  |
| `checkV2Clean` | Fail if a V2 class refers to `Debug` |  |
| `fetchJcSdk` | Download the five Oracle Java Card SDK jars (the fifth, api\_classic-3.0.5.jar, is the API the card code compiles against) over HTTPS (no git), check each against its pinned SHA-256, and put them in `.jcsdk/`, unless `jcHome` or `JC_HOME` is set | `.jcsdk/` |
| `simJar` | Unsigned copy of the jCardSim 2.2.2 jar with the one-shot classes of src/simext added (MessageDigest.OneShot, Cipher.OneShot, RandomData.OneShot); the tests run on it | `build/libs/` |
| `capV1`, `capV2`, `cap` | Convert the classes to a CAP (Java Card 3.0.5), run the off-card verifier, write the SHA-256 | `build/cap/mlkem-v1.cap`, `mlkem-v2.cap`, `.sha256` |
| `convertDebugV1/V2` | Convert with debug information, for the stack and time tools | `build/cap-debug/` |
| `stackV1/V2`, `stack` | Worst-case stack from the debug CAP (`scripts/cap-stack.py`) | `build/reports/ram/stack-v*.txt` |
| `profileV1/V2` | Run `EncapsTimeTest` under the profiling agent | `build/reports/time/prof-v*.tsv` |
| `timeV1/V2`, `time` | Encaps time estimate (`scripts/cap-time.py`) | `build/reports/time/time-v*.txt` |
| `coverage` | Code coverage of both builds: JaCoCo reports (coverageV1, coverageV2, coverageHost), the exact agent counts (profileCoverageV1/V2), then `scripts/coverage-summary.py` | `build/reports/coverage/` |
| `jarV1`, `jarV2` | Jars of the card classes (for other host projects) | `build/libs/` |
| `hostJar` | Runnable host tool with BouncyCastle | `build/libs/mlkem-host.jar` |
| `assemble` | `jarV1`, `jarV2`, `hostJar`, `cap` |  |

Common runs: `gradle check cap` (tests and CAP files), `gradle time stack` (measurements). The RAM report is written by `RamUsageTest` during `testV1` / `testV2`.

### `scripts/`

| File | Language | Purpose |
| --- | --- | --- |
| `gp-load.sh` | Bash | Loads the CAP into a real card through the ISD with GlobalPlatformPro (`tools/gp.jar`, downloaded on first use). Actions: `list`, `load`, `install`, `instance`, `delete`, `smoke`. Options: `--key` (ISD key), `--reader`, `--cap`, `--gp`, `--dry-run`. V2 install takes the issuer key from `MLKEM_ISSUER_KEY` or `--issuer-key-file`. |
| `card-test.sh` | Bash | End-to-end test on a real card: `gradle cap hostJar`, then install with `gp-load.sh`, `mlkem-host keygen`, `perso`, `check`, `info`, suci-check (PQ-SUCI with the test SUPI 001-01-0123456789), and delete unless `--keep`. |
| `cap-time.py` | Python | Encaps time estimate: maps the profiler’s bytecode counts onto the Java Card bytecode of the debug CAP and applies a weighted cost model. Called by `gradle timeV1/V2`. |
| `cap-stack.py` | Python | Worst-case Java Card stack: frame sizes from the CAP method headers, call graph from the class files. Called by `gradle stackV1/V2`. |
| `gen-keccak.py` | Python | Generates the straight-line Keccak round inside `Keccak.java`, between the BEGIN GENERATED and END GENERATED markers. Run it by hand after changing the generator. |
| `coverage-summary.py` | Python | Code coverage summary: exact line, instruction, branch and method coverage per class from the agent counts, V1 and V2 merged, a JaCoCo cross-check, host coverage, and the list of lines not run. Called by gradle coverage. |

Keys are never stored in the repository. Pass the ISD key with `--key` and the V2 issuer key through `MLKEM_ISSUER_KEY` or a key file.

## Build outputs, reports and documentation

### `build/` (generated, not committed)

| Folder | Contents |
| --- | --- |
| `build/cap/` | The deliverables: `mlkem-v1.cap`, `mlkem-v2.cap` and their `.sha256` |
| `build/cap-debug/v1`, `v2` | CAPs with debug information, used only by the stack and time tools |
| `build/libs/` | `mlkem-host.jar`, `mlkem-javacard-v1.jar`, `mlkem-javacard-v2.jar`, `mlkem-prof-agent.jar` |
| `build/reports/tests/` | HTML test reports per suite (`testV1`, `testV2`, `profileV1`, `profileV2`) |
| `build/reports/ram/` | `ram-v*.txt` (RAM and NVM allocation), `stack-v*.txt` (worst-case stack) |
| `build/reports/time/` | `prof-v*.tsv` (bytecode counts), `time-v*.txt` (Encaps time estimate) |
| `build/test-results/` | JUnit XML results |
| `build/jc-exports/` | Java Card 3.0.5 API export files for the converter |
| `build/classes/`, `cap-classes/`, `cap-work/`, `tmp/` | Intermediate files |

### `docs/` (committed)

Each document is kept as Markdown and PDF. `docs/README.md` is the index.

| File | Contents |
| --- | --- |
| `design-document.md` / `.pdf` | Design, memory layout, RAM/NVM needs, V1/V2 definition, development plan, KPIs |
| `design-slides.pdf` | The design as slides |
| `countermeasure-catalogue.md` / `.pdf` | Countermeasures for certification and lab evaluation, by ID |
| `countermeasure-slides.pdf` | The catalogue as slides |
| `profiling-and-optimisation.md` / `.pdf` | V1 and V2 profile, cost model, optimisations and their gains |
| `pq-suci-design.md` / `.pdf` | PQ-SUCI: ML-KEM-768 SUCI with GET IDENTITY, design, implementation notes and measured KPIs |
| `build-from-scratch.md` / `.pdf` | Setting up the full environment and building from a fresh clone |
| `code-structure.md` / `.pdf` | This guide |

### `README.md` (project root)

Quick start, measured code size, RAM and Encaps time of V1 and V2, how to load through the ISD, and the countermeasure table.

## Where to look: common tasks

| I want to... | Go to |
| --- | --- |
| Change the ML-KEM computation (Encaps steps, buffers) | `src/main/java/org/pqc/mlkem/MLKEM768.java` |
| Change the NTT or the reductions | `src/main/java/org/pqc/mlkem/Poly.java` |
| Change the Keccak round | `scripts/gen-keccak.py`, then run it on `Keccak.java` |
| Add or change an APDU command | `src/main/java/org/pqc/mlkem/MLKEMApplet.java`, and `src/host/.../MlkemCard.java` for the host side |
| Add a countermeasure | `src/main` inside `if (Config.HARDENED)`, helper in `src/v2/.../Sec.java`, stub in `src/v1/.../Sec.java`, test in `CountermeasureTest.java` |
| Change the version byte or the attack limit | `src/v1/.../Config.java` and `src/v2/.../Config.java` |
| Run all tests | `gradle check` |
| Add a known-answer vector | `src/test/resources/acvp-mlkem768-encap.txt` |
| Build the CAP files | `gradle cap` → `build/cap/` |
| Load the applet into a card | `scripts/gp-load.sh v1\|v2 install --key <ISD key>` |
| Test a real card end to end | `scripts/card-test.sh v1\|v2` |
| Personalise or drive a card by hand | `java -jar build/libs/mlkem-host.jar ...` (`src/host`) |
| Measure RAM and stack | `gradle testV1 testV2 stack` → `build/reports/ram/` |
| Estimate Encaps time | `gradle time` → `build/reports/time/`; cost model in `scripts/cap-time.py` |
| Read the design or the countermeasures | `docs/` |
| Change the PQ-SUCI scheme or GET IDENTITY | src/main/java/org/pqc/mlkem/Suci.java (card), src/host/.../Suci.java (SIDF); tests in SuciTest.java |
| Measure code coverage | `gradle coverage` → `build/reports/coverage/coverage-summary.txt`; report in docs/test-and-coverage.pdf |
