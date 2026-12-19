# ML-KEM-768 Java Card: test suite and code coverage

Dec 19, 2026 · @Yannick COURQUIN

## Summary

This document describes the test suite of the ML-KEM-768 Java Card project and measures how much of the code those tests run. It covers the card library and applet (`src/main`, with `src/v1` and `src/v2`) and the host tools (`src/host`, `src/oracle`). Both builds are covered: V1 (no countermeasures) and V2 (hardened).

|  | V1 | V2 |
| --- | --- | --- |
| JUnit tests run | 109 (29 skipped: V2-only and profiling) | 109 (4 skipped: V1-only and profiling) |
| Failures | 0 | 0 |
| Card lines executed (exact) | 1,374 / 1,389 (98.9 %) | 1,628 / 1,651 (98.6 %) |
| Card bytecode instructions executed | 8,882 / 8,935 (99.4 %) | 10,551 / 10,612 (99.4 %) |
| Branch outcomes seen (both ways of each `if`) | 256 / 282 (90.8 %) | 334 / 374 (89.3 %) |

Merged over both builds, **1,653 of the 1,678 card source lines run (98.5 %)**. The 25 lines that never run fall into five groups, and no command can reach any of them:

- private constructors;
- code javac emits after a call that always throws;
- the second half of V2’s double checks, which only a physical fault can reach;
- the catch-all `RuntimeException` handler, now in both builds;
- the install-time refusal when the card has too little transient RAM.

Every line that a command can reach is executed by at least one test.

The analysis found real gaps, and they are now closed:

- No test sent a wrong P1-P2 to most commands, or tried most of the wrong-length and wrong-state cases.
- No test fed `Keccak.absorbByte` across a block boundary.
- No test ran V2’s stuck-RNG detector.

A new test class, `ApduErrorTest` (7 tests), covers them. Card line coverage went from 97.6 % to 98.5 %, and branch-outcome coverage from 84–85 % to 89 %.

The analysis also found code that a build carried but could never run, and that code has since been removed:

- The V2 CAP held the bytecode of the V1 debug command `GET_K`, which returns the shared key K, and the debug path that takes m from the command. No command could reach either, but an evaluator reading the CAP would see them. They now live in a V1-only class, `Debug`, and the V2 CAP has none of that code. A new build check, `checkV2Clean`, keeps it that way.
- V1 carried four helpers only V2 uses.
- Two methods had no caller.

The cleanup saved 164 B of loaded code in V1 and 144 B in V2, and 4,071 units of V2 Encaps time. All figures in this report are measured after the cleanup and, where the section says so, after the code review. See *Uncovered code analysis*.

The review of the card code against the coding guidelines (see the code review report) then added four tests: `AppletTest.keyPartsMustArriveInOrder`, `AppletTest.perCommandStateIsTransient`, and two power-cut tests in a new class, `TearingTest`. It also added two lines no test can run: the install-time RAM refusal, and the catch-all handler, which both builds now share. The figures in *Coverage results* are measured after the review. The move to Java Card 3.0.5 one-shot crypto objects then added NvmWriteTest (2 tests): the session commands write no NVM. It moved the figures slightly; Coverage results gives them as they stand.

Run everything with `gradle coverage`. It writes `build/reports/coverage/coverage-summary.txt`, a CSV, and JaCoCo HTML reports with the source coloured line by line.

## Test environment

**Simulator.** The card code runs in jCardSim 2.2.2 inside JUnit 5. jCardSim 2.2.2 implements the Java Card 2.2.2 API, so the build adds the three 3.0.5 one-shot classes the card code uses (MessageDigest.OneShot, Cipher.OneShot, RandomData.OneShot, in src/simext) to an unsigned copy of its jar. They are stricter than the specification: one open object of a kind, one operation per open, no update. `CardSim` installs the applet with the GlobalPlatform install parameters a real card would pass (instance AID, privileges, C9 application data). It then drives the applet with raw APDUs, exactly as a host would. Library-level tests call `MLKEM768`, `Poly`, `Keccak` and the other classes directly.

**Oracles.** Every cryptographic result is checked against an independent implementation:

- NIST ACVP vectors for ML-KEM-768: 25 encapsulation cases (tcId 26–50) and 10 encapsulation-key checks (tcId 136–145), in `src/test/resources/acvp-mlkem768-encap.txt`.
- BouncyCastle ML-KEM, Decaps, SHAKE and the X9.63 KDF. It is loaded in a separate class loader (`TestSupport.oracle`), so its classes never mix with the card classes.
- JDK SHA3-256, SHA3-512, HMAC-SHA-256 and AES.
- The host SIDF (`org.pqc.host.Suci.deconceal`). It is code of the project, so it is itself checked against BouncyCastle.

**Two builds.** Each test class runs twice: `testV1` (src/main + src/v1) and `testV2` (src/main + src/v2). Tests that only make sense in one build are guarded by `assumeTrue(TestSupport.hardened())` or `assumeFalse(...)` and show as skipped in the other build. `TestSupport.version()` reads `Config.VERSION`, so the same test code serves both builds.

**What is not simulated.** jCardSim does not model the timing, power or electromagnetic leakage of a real chip, or its NVM write limits. Whether a command writes NVM at all is checked: NvmWriteTest rewrites the card bytecode to report every persistent write. Physical fault injection is simulated by changing the applet’s fields between commands (reflection) or by giving the library a corrupted state.

**How to run.**

| Command | What it does |
| --- | --- |
| `gradle check` | Both test builds, plus `checkV1Clean` (no V2 class in V1) |
| `gradle testV1` / `testV2` | One build; `--tests '*SuciTest'` narrows it |
| `gradle coverage` | Both builds with JaCoCo and with the counting agent, then the summary |
| `gradle time` / `stack` / `cap` | Profiling, stack depth, CAP files (see the profiling and build docs) |
| `scripts/card-test.sh` | The same flows on a real card through PC/SC (not run in CI) |

## Test catalogue

The suite has 12 test classes in `src/test/java/org/pqc/mlkem`. Two classes, `CardSim` and `TestSupport`, are harness code, as are NvmLoader and NvmProbe (package org.pqc.nvm), which NvmWriteTest uses. Build column: **both** = runs in V1 and V2; **V1** / **V2** = skipped in the other build.

### Primitives and arithmetic

| Class / test | Checks | Build |
| --- | --- | --- |
| KeccakTest.sha3MatchesJdk | SHA3-256 and SHA3-512 against the JDK for input lengths 0–400 (step 7), absorbed in uneven pieces | both |
| KeccakTest.shakeKnownAnswers | SHAKE128/256 of the empty string against the FIPS 202 values | both |
| KeccakTest.shakeMatchesBouncyCastle | SHAKE128/256 against BouncyCastle, long outputs squeezed across block boundaries | both |
| ArithmeticTest.reductionsAreExact | Barrett and Montgomery reduction for all 65,536 inputs | both |
| ArithmeticTest.nttRoundTripMultipliesByMontgomeryFactor | NTT then inverse NTT gives the input times the Montgomery factor | both |
| ArithmeticTest.shuffledNttGivesTheSameResult / shuffledNttIsExactForEveryRandomPair | V2’s shuffled NTT gives the same result as the plain one, for random orders | both |
| ArithmeticTest.compressMatchesDefinitionForEveryValue | Compress for d = 1, 4, 10 against the FIPS 203 formula, every value | both |
| ArithmeticTest.packing12BitsRoundTrips | 12-bit encode and decode round trip | both |

### ML-KEM Encaps

| Class / test | Checks | Build |
| --- | --- | --- |
| EncapsTest.nistAcvpEncapsulation (25 dynamic tests) | ACVP tcId 26–50: c and K equal the NIST values for the given ek and m | both |
| EncapsTest.nistAcvpKeyCheck (10 dynamic tests) | ACVP tcId 136–145: ek accepted or rejected as NIST expects (modulus check) | both |
| EncapsTest.matchesBouncyCastleAndDecapsulates | 20 random key pairs, 3 Encaps each: BouncyCastle decapsulates the card’s c to the card’s K | both |

### Applet APDUs

| Class / test | Checks | Build |
| --- | --- | --- |
| AppletTest.getInfoReportsVersionAndState | GET\_INFO returns version, life cycle and attack counter | both |
| AppletTest.encapsBeforeRegistrationIsRefused | ENCAPS with no peer key: 6985 | both |
| AppletTest.encapsulateDecapsulateAndEncrypt | Full flow: LOAD/COMMIT ek, ENCAPS, GET\_CT, Decaps by the oracle, ENCRYPT with K | both |
| AppletTest.lengthAndParameterChecks | Bounds of LOAD\_EK, GET\_CT, ENCRYPT; unknown CLA and INS; an error wipes the session in both builds, so GET\_CT then answers 6985 | both |
| AppletTest.invalidKeyIsRejected | An ACVP-invalid ek fails COMMIT\_EK (6A80) | both |
| AppletTest.v1DeterministicEncapsMatchesAcvp | Debug commands ENCAPS\_DET and GET\_K reproduce an ACVP vector | V1 |
| AppletTest.v2DebugCommandsAreAbsent | ENCAPS\_DET and GET\_K answer 6D00 | V2 |
| AppletTest.v2RejectsKeyWithoutIssuerMac | COMMIT\_EK without or with a wrong issuer HMAC: refused | V2 |
| AppletTest.v2LockMakesThePeerKeyPermanent | After LOCK, LOAD\_EK is refused | V2 |
| AppletTest.v2InstallNeedsIssuerKey / v2InstallAcceptsIssuerKeyInC9Tlv | Install data: no key refused; C9 value and C9 TLV forms accepted | V2 |
| AppletTest.v2DetectsCorruptedMatrixAndTerminates | Bit flips in Â: 6FA0 each time, counter rises, card terminates at the limit, Â wiped | V2 |
| ApduErrorTest.wrongP1P2IsRefusedByEveryCommand | Wrong P1-P2: 6A86 for COMMIT\_EK, ENCRYPT, GET\_INFO, SET\_SUPI, PREPARE\_SUCI, GET IDENTITY, GET RESPONSE, LOCK | both (LOCK: V2) |
| ApduErrorTest.wrongLengthsAreRefused | 6700 for LOAD\_EK without data or past ek, ENCRYPT empty, ENCAPS with data, short SET\_SUPI, GET\_CT past c | both |
| ApduErrorTest.commandsOutOfOrderAreRefused | 6985 for GET\_CT / ENCRYPT before ENCAPS, PREPARE\_SUCI without SUPI, GET RESPONSE with nothing pending; CLA 00 only for GET RESPONSE | both |
| ApduErrorTest.v1DebugCommandChecks | GET\_K before ENCAPS, ENCAPS\_DET length and state, COMMIT\_EK with data | V1 |
| ApduErrorTest.v2LockAndCommitLengths | LOCK with data; COMMIT\_EK with a 31-byte MAC | V2 |
| ApduErrorTest.v2StuckRandomGeneratorIsDetected | A constant RNG output is an attack (6FA0), no ciphertext, counter +1 | V2 |
| ApduErrorTest.absorbByteAcrossTheRate | Keccak.absorbByte across a block boundary equals absorb | both |
| AppletTest.keyPartsMustArriveInOrder | LOAD\_EK parts out of order, or COMMIT\_EK before the whole key: 6985; a part at offset 0 restarts the load | both |
| AppletTest.perCommandStateIsTransient | By reflection: the only non-final fields are the persistent life cycle, attack counter, load offset and SUPI flag; all per-command state is transient | both |
| TearingTest.personalisationSurvivesAPowerCutBetweenAnyTwoCommands | A power cut (reset with transient memory cleared) between any two personalisation commands; restarting the key load then succeeds and Encaps still decapsulates on the host | both |
| TearingTest.aPowerCutDropsThePreparedOrPartlySentSuci | After a power cut, a prepared or partly read SUCI is gone (GET RESPONSE: 6985) and the next GET IDENTITY gives a fresh SUCI that the SIDF deconceals | both |

### Countermeasures (fault simulation)

| Class / test | Checks | Build |
| --- | --- | --- |
| CountermeasureTest.corruptedMatrix / corruptedPublicVector | A corrupted Â or t̂: V2 refuses to output; V1 outputs a wrong c (shows why V2 needs the checks) | both |
| CountermeasureTest.v2DetectsFaultInEveryRowPolynomial (12 cases) | A fault in any of the 9 Â and 3 t̂ polynomials stops Encaps | V2 |
| CountermeasureTest.v2EveryChecksumWordIsChecked | Each stored checksum word is checked at every Encaps | V2 |
| CountermeasureTest.v2DetectsSwappedCoefficients | A swap that keeps the sum is caught by the second checksum | V2 |
| CountermeasureTest.v2CorruptedChecksumIsDetected / v2RecoversAfterRepair | A corrupted checksum is detected; after repair the library is correct again | V2 |
| CountermeasureTest.randomisationDoesNotChangeTheResult | Shuffling and dummy delays never change c or K | both |
| CountermeasureTest.v2ControlFlowCounterReachesExpectedValue | The control-flow counter ends at its expected value | V2 |

### PQ-SUCI

| Class / test | Checks | Build |
| --- | --- | --- |
| SuciTest.kdfMatchesBouncyCastleX963 | The X9.63 KDF against BouncyCastle KDF2 | both |
| SuciTest.supiEncoding | SET\_SUPI record encoding, 2- and 3-digit MNC, bad input refused | both |
| SuciTest.knownAnswerFromAcvpVectors | Deterministic SUCI (SUCI\_DET) equals the host’s, built on ACVP vectors | V1 |
| SuciTest.roundTripThroughTheSidf | 20 SUCIs deconcealed by the host SIDF to the SUPI | both |
| SuciTest.modifiedCiphertextOrTailIsRejected | Any changed byte in c, encMSIN or tag fails the SIDF | both |
| SuciTest.neverSentTwice | A SUCI is single-use; a new GET IDENTITY gives a new one | both |
| SuciTest.chainingWithShortLe | 61xx chaining with short Le and CLA 00/80 GET RESPONSE | both |
| SuciTest.preparedSuciIsReturnedAndSurvivesReselect | PREPARE\_SUCI then GET IDENTITY, across a reselect | both |
| SuciTest.encapsInvalidatesAPreparedSuci | ENCAPS drops a prepared SUCI | both |
| SuciTest.commandErrors | SET\_SUPI scheme and digits, GET IDENTITY with no SUPI, GET RESPONSE out of turn | both |
| SuciTest.corruptedSupi | A changed stored SUPI: V2 detects it (6FA0, no output); V1 conceals the wrong identity | both |
| SuciTest.v2SetSupiNeedsTheIssuerMacAndIsRefusedAfterLock | SET\_SUPI issuer MAC and LOCK | V2 |
| SuciTest.v2ErrorDropsTheSuci | Any error in V2 drops a pending SUCI | V2 |

### Host flows and measurements

| Class / test | Checks | Build |
| --- | --- | --- |
| HostFlowTest.personaliseThenCheck | Host `MlkemCard` personalises the card, then `Check` verifies Encaps against the oracle | both |
| HostFlowTest.checkFailsWithTheWrongPeerKey | `Check` detects a card holding another peer key | both |
| HostFlowTest.v2PersoWithTheWrongIssuerKeyIsRefused | Personalisation with a wrong issuer key fails | V2 |
| HostFlowTest.suciPersoThenCheck | Host SUCI personalisation, then `SuciCheck` deconceals | both |
| RamUsageTest.measureAndReport | RAM, transient and persistent memory, measured after Encaps and two GET IDENTITY | both |
| NvmWriteTest.sessionCommandsWriteNoNvm | Two rounds of ENCAPS, GET\_CT, ENCRYPT, PREPARE\_SUCI, a reselect and three GET IDENTITY + GET RESPONSE chains (prepared, built on the spot, Le = 0x80) on an ASM-rewritten copy of the applet: no store, allocation, transaction, key update or persistent crypto call reaches NVM; every one-shot object is closed after each command, and the crypto ran on one-shot objects | both |
| NvmWriteTest.probeSeesThePersonalisationWrites | The probe does see NVM writes: COMMIT\_EK and SET\_SUPI report their array copies, field stores and transactions (V2 also its persistent HMAC digest) | both |
| EncapsTimeTest.countEncapsBytecodes | Bytecode counts for the profile (runs only in `gradle time`) | profiling |

## Coverage method

Coverage is measured in two independent ways, because the usual tool, JaCoCo, misreads a pattern that is everywhere in Java Card code.

**1. JaCoCo 0.8.12 (reference tool).** The Gradle `jacoco` plugin instruments `testV1` and `testV2`. Three reports are made from the two exec files:

- `coverageV1`: src/main + src/v1, without the V1 `Sec` stand-in, which is not in the V1 CAP;
- `coverageV2`: src/main + src/v2;
- `coverageHost`: src/host + src/oracle, from both runs.

Each report comes as XML and as HTML with coloured source.

JaCoCo records a line as covered when the probe placed *after* it runs. A Java Card applet signals every error by throwing: `ISOException.throwIt`, V2’s `Sec.attack()`, and the `61xx` that ends each GET IDENTITY segment. For a line whose last action throws, the probe never runs, so JaCoCo reports it as missed even though a test executed it. Its figures are therefore a lower bound, and its missed list mostly names lines that do run.

**2. Exact counts (counting agent).** The project already has a bytecode-counting Java agent (`src/prof`) for the performance profile. It now has a coverage mode, enabled with the system property `prof.coverage`.

- Every instruction of the card classes gets a counter that ticks *before* the instruction runs, so a throwing call is counted.
- Each conditional jump also gets a fall-through counter, so both outcomes of every `if` are known: taken = count − fall-through.
- At JVM exit the agent writes `exec-v1.tsv` / `exec-v2.tsv`, one row per instruction: method, line, opcode, count, fall-through.

The tasks `profileCoverageV1` / `profileCoverageV2` run the whole suite under the agent. They leave out only the profiling test.

**Metrics** (computed by `scripts/coverage-summary.py`):

| Metric | Definition |
| --- | --- |
| Line | A source line with code is executed if any of its instructions ran |
| Instruction | Bytecode instructions with a count > 0 |
| Branch outcome | Each conditional jump has two outcomes; an outcome is seen if it happened at least once |
| Method | Its first instruction ran |
| Merged line | Over src/main, a line is code if either build compiles it, executed if either build runs it |

`switch` statements are not counted as branches. Their cases are measured by the lines they contain. A line with a compound condition (`a || b || c`) compiles to several jumps; it is listed as one-sided if any of them went only one way.

**Scope.** The card code is all of src/main plus the build’s own `Config` and its real build-only class: `Sec` in V2, `Debug` in V1. The stand-ins (V1 `Sec`, V2 `Debug`) are left out, as the CAPs leave them out. Static initialisers are left out because the agent does not instrument them. The host code is measured with JaCoCo only: no host code signals errors by throwing on every path, so the lower bound is close to the truth there.

**Running it.** `gradle coverage` runs JaCoCo’s two test builds, the two agent runs and the three reports, then the summary. It takes about 3 minutes. The outputs are in `build/reports/coverage/`:

- `coverage-summary.txt`: tables, merged view and the list of lines not run;
- `coverage-card.csv`;
- `card-v1/`, `card-v2/`, `host/` (HTML);
- the XML and TSV inputs.

## Coverage results

All figures in this section are from the final suite and code (after the cleanup, the code review and the move to one-shot crypto objects, 109 tests per build), with `ApduErrorTest` included.

*Chart: Every card file runs at least 90 % of its lines; only V2's Sec.java is lower (build/reports/coverage/coverage-summary.txt, section 2 · exact counts, 103 tests per build · Config.java (1 line, a private constructor) left out)*

The lowest bar is `Sec.java`, the V2 countermeasure helpers, and it is low by design. Its 9 missed lines are the `attack()` calls behind the *second* test of each double check, plus the private constructor and the closing line of `attack()`. A test can only reach the second test if the first one is skipped, which takes a physical fault (see the next section). Every first test, and every `attack()` behind one, is executed.

### Per class and build (exact)

| Class | V1 lines | V1 branch outcomes | V2 lines | V2 branch outcomes |
| --- | --- | --- | --- | --- |
| Codec | 37/38 | 6/6 | 37/38 | 6/6 |
| Hmac | 18/19 | 3/4 | 18/19 | 3/4 |
| Keccak | 700/700 | 18/18 | 700/700 | 18/18 |
| MLKEM768 | 189/189 | 42/42 | 254/254 | 51/52 |
| MLKEMApplet | 220/228 | 97/114 | 256/263 | 112/134 |
| Poly | 55/56 | 24/24 | 131/132 | 48/48 |
| Sampler | 46/47 | 18/18 | 50/51 | 18/18 |
| Suci | 99/100 | 44/52 | 122/124 | 49/58 |
| Sec | – (stand-in) | – | 60/69 | 29/36 |
| Debug | 10/11 | 4/4 | – (stand-in) | – |
| Config | 0/1 | – | 0/1 | – |
| **Total** | **1,374/1,389 (98.9 %)** | **256/282 (90.8 %)** | **1,628/1,651 (98.6 %)** | **334/374 (89.3 %)** |

Methods executed: V1 69/75, V2 78/84. Every method not run is a private constructor. Each build now compiles only code it can call: V1 carries no V2-only helper, and V2 carries no debug method.

The per-build line figures differ from the merged one because some lines in each build’s bytecode only run in the other build. The chart counts 1,677 lines because it leaves out `Config.java`’s one line, a private constructor. With that line, the merged figure is 1,653/1,678 (98.5 %).

### Effect of the coverage analysis on the suite

|  | Before (96 tests) | After ApduErrorTest (103 tests) | After the code cleanup |
| --- | --- | --- | --- |
| Card lines, merged | 1,605/1,644 (97.6 %) | 1,620/1,644 (98.5 %) | 1,614/1,637 (98.6 %) |
| V1 branch outcomes | 227/270 (84.1 %) | 241/270 (89.3 %) | 241/264 (91.3 %) |
| V2 branch outcomes | 313/368 (85.1 %) | 327/368 (88.9 %) | 324/360 (90.0 %) |
| MLKEMApplet lines, merged | 257/275 (93.5 %) | 269/275 (97.8 %) | 261/267 (97.8 %) |
| Keccak lines | 691/693 | 693/693 | 693/693 |

After the code review (107 tests per build): card lines merged 1,634/1,659 (98.5 %), V1 branch outcomes 255/280 (91.1 %), V2 333/372 (89.5 %), `MLKEMApplet` lines merged 270/278 (97.1 %), Keccak 700/700. The applet lost 0.7 points because the review added two lines no test can reach (the install-time RAM refusal and the shared catch-all handler); the Keccak lines grew with the sponge variables moved into its state array. After the move to one-shot crypto objects (109 tests per build): card lines merged 1,653/1,678 (98.5 %), V1 branch outcomes 256/282 (90.8 %), V2 334/374 (89.3 %), MLKEMApplet lines merged 271/279 (97.1 %). Hmac gained five lines (the one-shot SHA-256 helper and the contiguous HMAC input) and one condition the tests see only one way: the wipe length for a message longer than 32 bytes.

### JaCoCo cross-check

|  | JaCoCo lines | JaCoCo branches | Exact lines |
| --- | --- | --- | --- |
| V1 | 1,340/1,382 (97.0 %) | 269/297 (90.6 %) | 1,374/1,389 (98.9 %) |
| V2 | 1,589/1,644 (96.7 %) | 348/389 (89.5 %) | 1,628/1,651 (98.6 %) |

The two tools agree within 2 points on lines. The difference is the throwing lines that JaCoCo cannot see, as the method section explains. The line totals differ by seven because the tools attribute a few lines differently (javac’s synthetic code after a throw, `switch` tables, the copies javac makes of each finally block). Branch percentages match although the totals differ, because JaCoCo also counts each `switch` case as a branch.

### Host code (JaCoCo)

| Class | Lines | Branches |
| --- | --- | --- |
| MlkemCard (and its records) | 106/122 | 37/52 |
| Suci (host SIDF, with Parsed and Supi) | 99/104 | 31/40 |
| MlKemOracle | 24/24 | – |
| Check | 17/18 | 7/8 |
| SuciCheck | 12/15 | 6/10 |
| HostCli | 0/100 | 0/48 |
| PcscTransport, Transport | 0/26 | 0/16 |
| **Total** | **258/409 (63.1 %)** | **81/174 (46.6 %)** |

Excluding the CLI and PC/SC classes, host coverage is 258/283 lines (91.2 %). `HostCli` only parses arguments and calls `MlkemCard`, `Check` and `SuciCheck`, which the tests do run. `PcscTransport` needs a physical reader, so it is exercised by `scripts/card-test.sh` on a real card, not in CI. Most of the missed lines in `MlkemCard` and the host `Suci` are error messages for malformed card answers.

## Uncovered code analysis

The full list, with source text, is section 5 of `coverage-summary.txt`. The 25 card lines that no test runs fall into five groups:

| Group | Lines | Where | Reachable? | Action |
| --- | --- | --- | --- | --- |
| Private constructors | 7 | Codec 12, Config 19, Hmac 25, Poly 41, Sampler 6, Sec 41 (V2), Debug 17 (V1) | No: they only stop instantiation | None |
| Code after a call that always throws | 7 | MLKEMApplet 231, 277, 306 (V1), 323, 500; Sec 45; Suci 308 | No: javac emits a `return`, `break` or closing `}` after `getIdentity`, `suci.send` or `ISOException.throwIt`, which never return there | None |
| Fault-only second checks (V2) | 8 | Sec 53, 60, 63, 70, 73, 123, 152; Suci 223 | Only by a physical fault that skips the first check, or by one that zeroes the AES keystream (Suci 223) | Laser or glitch campaign at the lab; not reachable in software |
| Catch-all handler (both builds since the code review) | 2 | MLKEMApplet 204–205 | Only if the runtime throws something other than `ISOException`, for example on a corrupted array index | Could be reached by a fault-injection test that corrupts an index; low value |
| Install-time RAM refusal | 1 | MLKEMApplet 117 | Only on a card with less free transient RAM than the applet allocates | Check on the target card with getAvailableMemory |

**One-sided conditions.** 35 executed lines hold a condition that the tests only ever saw go one way. Nearly all are compound checks such as `P1 != 0 || P2 != 0` or `len != lc || len == 0 || off < 0 || …`. The tests make one sub-condition true (usually the first) and never the later ones alone, so the later sub-conditions have no test of their own. The others are:

- V2 double checks, whose second test is fault-only, as above;
- `Suci.send`’s segment arithmetic, where the header always fits in the first segment;
- `MLKEM768`’s `rnd != null`, which is always true in V2; and Hmac.compute’s wipe length, where the message (5 bytes) is never longer than a hash.

None of these hides a reachable line. The risk is that a later edit to one sub-condition goes unnoticed. If a lab asks for full condition coverage, the fix is a table-driven test that makes each sub-condition true on its own.

**Findings for the code, now fixed.** The first analysis showed code that a build compiled but could never call. It counted as “not run”, and some of it should not have been in the CAP at all.

1. **V2 carried the V1 debug code.** `if (!Config.HARDENED)` removed the *call* to the private method `getK` (which copies K into the APDU buffer), but the converter keeps every method, so its bytecode was still in the V2 CAP. So was the `drawM` branch that takes m from the command. Both now live in `Debug`, a class that, like `Sec`, has two versions: the real one in `src/v1`, an empty stand-in in `src/v2`.
   - Every call to `Debug` sits inside `if (!Config.HARDENED)`.
   - The V2 CAP and jar leave the stand-in out.
   - The new task `checkV2Clean` (part of `check` and of the V2 CAP build) fails if any V2 class names `Debug`.
   - `javap` confirms that the V2 `drawM` no longer reads the debug flag.
2. **V1 carried four V2-only helpers.** They are now either inside the `HARDENED` code or in `Sec`, so V1 compiles none of them:
   - `MLKEM768.decodeT` is now inline in the `HARDENED` block of the registration;
   - `Suci.checksum` became `Sec.checksumBytes`;
   - `Poly.fqmul` is replaced by a direct `montRed` call in `Sec.delay`;
   - `Poly.log2` is replaced by the layer index of the shuffled NTT (`7 − layer` forward, `layer + 1` inverse), which is also faster.
3. **Two dead methods were removed**: `MLKEM768.encapsulationKey()` and `Poly.toPositive()`.

| Effect | V1 | V2 |
| --- | --- | --- |
| Loaded code | 14,426 → 14,262 B (−164 B) | 17,039 → 16,895 B (−144 B) |
| Encaps, weighted units (slowest run) | 2,246,301 (unchanged) | 2,387,368 → 2,383,297 (−4,071) |
| Worst-case stack, RAM | unchanged (388 B, 4,010 B) | unchanged (398 B, 4,174 B) |
| Tests | 103, all pass | 103, all pass |

Both CAPs pass the off-card verifier.

**Gaps the analysis closed.** The first run showed some reachable code with no test:

- the P1-P2 checks of COMMIT\_EK, ENCRYPT, GET\_INFO, SET\_SUPI, PREPARE\_SUCI, GET RESPONSE and LOCK;
- the length checks of ENCAPS, ENCAPS\_DET, COMMIT\_EK (V1 with data, V2 with a short MAC) and LOCK;
- GET\_K before ENCAPS;
- the RNG self-check `Sec.checkRandom` (V2);
- `Keccak.absorbByte` at the block boundary. No caller reaches it today, since the samplers absorb at most 34 bytes, but a future caller would.

`ApduErrorTest` now covers all of these.

## Requirements traceability

### Commands

| Command | INS | Normal path | Error paths |
| --- | --- | --- | --- |
| LOAD\_EK | 10 | AppletTest.encapsulateDecapsulateAndEncrypt, HostFlowTest | AppletTest.lengthAndParameterChecks, ApduErrorTest.wrongLengthsAreRefused, AppletTest.v2LockMakesThePeerKeyPermanent, AppletTest.keyPartsMustArriveInOrder, TearingTest |
| COMMIT\_EK | 12 | same | AppletTest.invalidKeyIsRejected, v2RejectsKeyWithoutIssuerMac, ApduErrorTest (P1-P2, length), keyPartsMustArriveInOrder |
| LOCK (V2) | 14 | AppletTest.v2LockMakesThePeerKeyPermanent | ApduErrorTest (P1-P2, length) |
| SET\_SUPI | 16 | SuciTest (all) | SuciTest.commandErrors, v2SetSupiNeedsTheIssuerMacAndIsRefusedAfterLock, ApduErrorTest |
| ENCAPS | 20 | AppletTest, EncapsTest via the library, HostFlowTest | encapsBeforeRegistrationIsRefused, lengthAndParameterChecks, ApduErrorTest, v2DetectsCorruptedMatrixAndTerminates, v2StuckRandomGeneratorIsDetected |
| GET\_CT | 22 | AppletTest, HostFlowTest | lengthAndParameterChecks, ApduErrorTest |
| ENCAPS\_DET, GET\_K (V1) | 24, 26 | v1DeterministicEncapsMatchesAcvp | ApduErrorTest.v1DebugCommandChecks; absent in V2: v2DebugCommandsAreAbsent |
| ENCRYPT | 30 | encapsulateDecapsulateAndEncrypt | lengthAndParameterChecks, ApduErrorTest |
| GET\_INFO | 40 | getInfoReportsVersionAndState | ApduErrorTest (P1-P2, CLA) |
| GET IDENTITY | 78 | SuciTest.roundTripThroughTheSidf, chainingWithShortLe, HostFlowTest.suciPersoThenCheck | SuciTest.commandErrors, corruptedSupi, ApduErrorTest |
| PREPARE\_SUCI | 7A | preparedSuciIsReturnedAndSurvivesReselect, encapsInvalidatesAPreparedSuci | ApduErrorTest |
| SUCI\_DET (V1) | 7C | knownAnswerFromAcvpVectors | – |
| GET RESPONSE | C0 | chainingWithShortLe (CLA 00 and 80) | neverSentTwice, ApduErrorTest |

### Standards conformance

| Requirement | Evidence |
| --- | --- |
| FIPS 203 ML-KEM-768 Encaps | 25 ACVP encapsulation vectors; 60 random Encaps decapsulated by BouncyCastle |
| FIPS 203 encapsulation-key check | 10 ACVP key-check vectors |
| FIPS 202 SHA3 / SHAKE | KeccakTest against the JDK and BouncyCastle |
| PQ-SUCI profile PQ-A (X9.63 KDF, AES-CTR, HMAC tag) | KDF against BouncyCastle; 20 SIDF round trips; known answer on ACVP vectors; tamper tests |
| ISO 7816-4 chaining (61xx, GET RESPONSE) | SuciTest.chainingWithShortLe |

### V2 countermeasures (catalogue IDs)

| ID | Countermeasure | Test that triggers it |
| --- | --- | --- |
| FI-01, FI-09 | Hardened state values, attack counter, self-termination | AppletTest.v2DetectsCorruptedMatrixAndTerminates |
| FI-02 | Double checks | First halves: every V2 attack test. Second halves: fault-only, not testable in software |
| FI-03 | Control-flow counter | CountermeasureTest.v2ControlFlowCounterReachesExpectedValue |
| FI-05 | MSIN never leaves in clear | Indirect: SIDF round trip; the check itself (Suci 185) is fault-only |
| FI-06, SE-09 | Checksums of Â, t̂ and the SUPI | v2DetectsFaultInEveryRowPolynomial, v2EveryChecksumWordIsChecked, v2DetectsSwappedCoefficients, v2CorruptedChecksumIsDetected, SuciTest.corruptedSupi |
| FI-07, FI-10 | Output gate | CountermeasureTest.corruptedMatrix (gate stays closed) |
| FI-12, SC-12, SE-06 | Wipe on error | lengthAndParameterChecks (no session after an error), SuciTest.v2ErrorDropsTheSuci |
| LG-01, LG-15 | Strict APDU parsing | lengthAndParameterChecks, ApduErrorTest |
| LG-02, LG-05, SE-08 | Life cycle | v2LockMakesThePeerKeyPermanent, encapsBeforeRegistrationIsRefused, v2SetSupiNeedsTheIssuerMacAndIsRefusedAfterLock |
| LG-03, SE-07, SC-05 | Issuer-authenticated personalisation | v2RejectsKeyWithoutIssuerMac, v2InstallNeedsIssuerKey, HostFlowTest.v2PersoWithTheWrongIssuerKeyIsRefused |
| LG-12, SE-03 | No debug command, K never output | v2DebugCommandsAreAbsent; build check checkV2Clean (no V2 class names Debug) |
| LG-14 | One status word for unexpected failures | Not triggered (catch-all handler, see above) |
| SC-08, SC-09 | Shuffling, random delays | shuffledNttGivesTheSameResult, randomisationDoesNotChangeTheResult (correctness only; leakage needs a lab) |
| SE-05 | RNG self-check | ApduErrorTest.v2StuckRandomGeneratorIsDetected |

## Limits and next steps

**What coverage does not show.** A line that runs is not a line that is checked. Coverage says which code the tests reach, not whether they assert the right result. Here the asserts are strong, because the crypto is compared byte for byte against NIST vectors and BouncyCastle. They are weaker for error paths: those tests check the status word, not that no other state changed.

**Simulator limits.**

- jCardSim runs the applet on a desktop JVM. It does not reproduce a real card’s transaction rollback on tearing, its RAM limits, or its exception behaviour inside native crypto.
- Side-channel resistance (SC-xx) and fault resistance (FI-xx) can only be shown on a real chip, by a lab.
- The coverage here shows that the countermeasure code runs and does not change the result. It does not show that the countermeasures work against an attacker.

**Tool limits.**

- The agent does not instrument static initialisers.
- It counts `switch` cases by their lines, not as branches.
- Condition coverage of compound expressions is not reported per sub-condition.
- The host CLI and PC/SC transport are not run in CI.

**Next steps, in order of value.**

1. A tearing test: power loss during LOAD\_EK, COMMIT\_EK, LOCK and SET\_SUPI, by aborting jCardSim transactions, to check the atomic state changes (LG-06).
2. A table-driven test that makes each sub-condition of the APDU checks true on its own (full condition coverage).
3. A small `HostCli` test that runs each subcommand against `CardSim` through a test `Transport`. That would bring the host coverage to over 90 %.
4. Make `gradle coverage` fail below a threshold (for example 98 % merged card lines, 90 % branch outcomes), so coverage cannot silently drop.

The cleanup this report first recommended (debug code out of V2, V2 helpers out of V1, dead methods removed) is done; see *Uncovered code analysis*.
