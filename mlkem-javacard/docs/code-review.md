# Code review against the coding guidelines

Dec 19, 2026 · @Yannick COURQUIN

## Summary

The card code of the ML-KEM-768 applet (library, applet, PQ-SUCI, V1 and V2 classes) was reviewed rule by rule against *Coding guidelines for efficient and robust embedded and Java Card code* (`docs/coding-guidelines.pdf`). **Ten findings were fixed, seven deviations are kept with a reason, and four tests were added.** Both builds pass 107 tests each (was 103), both CAP files pass the off-card verifier, and both build checks (`checkV1Clean`, `checkV2Clean`) pass.

The most important finding was invisible in the simulator. The Keccak sponge kept its position, rate, domain and phase in fields of a persistent object. Every absorbed or squeezed byte therefore wrote NVM: about 1,300 writes per Encaps. On a real card that costs time and wears the memory out. Those four values now live in the transient Keccak state array (+8 B of RAM).

The other fixes make error handling the same in both builds, enforce the order of personalisation commands, check the RAM at install, remove a `%` from the V2 shuffle, and name every buffer size. The cost is small: +288 B of code in V1, +160 B in V2, +8 B of RAM. Encaps got 0.6 % faster in V1 and 0.5 % faster in V2.

## Findings fixed

All fixes apply to both builds unless the row says V2. Rule IDs refer to the guidelines.

| # | Rule | Where | Finding | Change |
| --- | --- | --- | --- | --- |
| 1 | JC-02, PERF-09 | `Keccak` | Sponge position, rate, domain and phase were fields of a persistent object: about 1,300 NVM writes per Encaps. | The four values move into the transient state array (`Keccak.STATE_LEN` = 104 shorts). The loops keep the position in a local and store it once per call. |
| 2 | ROB-05, SEC-04 | `MLKEMApplet.process` | V1 had no exception handler: an error left m, K, the session key and the workspace in RAM until deselect. | One handler for both builds: any error wipes the session (SUCI, workspace, m and K, scratch, session key) and returns one status word; unexpected runtime exceptions become 6F00. |
| 3 | JC-07 | `MLKEMApplet.process` (V2) | The attack counter was incremented after the wipes, which widened the window for a power cut before the count. | The counter is now updated first, in a transaction, before any other work. |
| 4 | ROB-04, GEN-10 | `loadEk`, `commitEk` | Key parts were accepted in any order, COMMIT\_EK accepted a partial key, and a LOAD\_EK part after COMMIT\_EK changed a registered key without invalidating it (V1 then used a stale H(ek)). | A persistent `loaded` position: parts arrive in order after a part at offset 0, written last; COMMIT\_EK needs all 1,184 bytes and the INSTALLED state. |
| 5 | ROB-04 | `commitEk` (V2) | The issuer HMAC was checked before the key was complete, so an incomplete key gave a security error instead of a state error. | State and completeness are checked first, then the HMAC. |
| 6 | JC-08 | Applet constructor | No check of the transient RAM at install. | Install fails with 6A84 if `getAvailableMemory` reports less than the RAM the applet allocates (`RAM_DESELECT`, `RAM_RESET`, computed from the buffer sizes). |
| 7 | JC-05, PERF-09 | `loadEk`, `registerPeer` | Atomic `Util.arrayCopy` for ek, H(ek) and the matrix cache, although the slot stays invalid until COMMIT\_EK. | Non-atomic copies; the state and load position are written last, so a torn write is never used. |
| 8 | SEC-01, PERF-07 | `MLKEM768.encaps` (V2) | The shuffle order was drawn with `% 6` on a random byte; `%` is slow and its timing can depend on the operand. | Multiply and shift: `((r & 0xFF) * 6) >> 8`, same range and bias. |
| 9 | BLD-10 | Applet, `Suci`, `Sec`, `Keccak` | Buffer sizes, offsets and status words written as numbers (64, 96, 100, 128, 240, 255, 0x6100…). | Named constants (`MK_LEN`, `SCRATCH_LEN`, `CHUNK_MAX`, `ENCRYPT_MAX`, `Keccak.STATE_LEN`, `ISO7816.SW_BYTES_REMAINING_00`…). |
| 10 | GEN-04 | `Suci.build` | 75 lines with three jobs. | MSIN encryption and the MAC tag move into `encryptMsin()` and `macTag()`; neither is on the deepest stack path. |

## Deviations kept

These rules are not applied as written. Each deviation has a reason that a measurement or the design supports, as the guidelines require.

| Rule | Where | Why it is kept |
| --- | --- | --- |
| GEN-04 (Should): about 60 lines per function | `Keccak.permute` (653 lines), `Poly.ntt` / `invNtt`, `MLKEM768.mulRow` / `encaps`, `MLKEMApplet.dispatch` | The kernels are inlined and unrolled on purpose (PERF-04, PERF-05): splitting them would add calls on the hottest path and frames on the deepest stack path. `dispatch` is a flat switch whose V2 blocks stay inline so that V1 carries no dead methods (BLD-06). |
| BLD-04 (Must): no debug commands in a release CAP | V1 CAP: ENCAPS\_DET, SUCI\_DET, GET\_K | V1 is the lab and reference build. It must never hold a production key (design document). The release CAP is V2, and `checkV2Clean` proves it holds no debug code. |
| SEC-05 (Must): RNG checked at start-up | V1 | V2 checks every draw (SE-05). V1 is the lab build and keeps no countermeasure code by design. |
| SEC-11 (Must): authenticated key and life-cycle changes | V1 | Same reason: V2 authenticates COMMIT\_EK and SET\_SUPI with the issuer HMAC and locks the slot. |
| GEN-11 (Should): runtime assertions | V1 | V2 has the double checks, step counter and checksums (SEC-06 to SEC-08); V1 relies on the tests and the V1/V2 differential test. |
| GEN-05 (Must): check every return value | `Cipher.doFinal`, `MessageDigest.doFinal` | Java Card reports crypto errors by exception, which the single handler catches; the returned length is fixed by the algorithm (16 or 32 B). |
| JC-12 (Must): reset the session on select | No `select()` override | All session data is CLEAR\_ON\_DESELECT, so the platform resets it. The prepared SUCI is CLEAR\_ON\_RESET on purpose: it survives a reselect, as the PQ-SUCI design requires. |

JC-11 (Should) is met at load time rather than at install: the CAP declares `int` support, so a card without it refuses the package. The `short`-only fallback of the design is not built.

## Tests added

Four tests were added, so that a later change cannot quietly undo the fixes. One existing test changed: `lengthAndParameterChecks` now expects V1 to end the session after an error, like V2.

| Test | Rules | What it checks |
| --- | --- | --- |
| `AppletTest.keyPartsMustArriveInOrder` | ROB-04 | A part out of order, a commit of a partial key, and a part or commit after registration are all refused with 6985; loading resumes in order after an error. |
| `AppletTest.perCommandStateIsTransient` | JC-02, PERF-09 | No card class has a mutable field except the four personalisation values (`lifeCycle`, `attackCount`, `loaded`, `supiSet`). A new per-command field fails the build. |
| `TearingTest.personalisationSurvivesAPowerCutBetweenAnyTwoCommands` | TST-05, JC-06 | A power cut after each of the 9 (V1) or 10 (V2) personalisation commands: the state is always a defined one, the half-built key is never used, the personalisation resumes, and Encaps and GET IDENTITY then decapsulate correctly. |
| `TearingTest.aPowerCutDropsThePreparedOrPartlySentSuci` | TST-05 | A prepared or partly sent SUCI is lost at a power cut; GET RESPONSE is refused; the next SUCI is new and valid. |

**Simulator limit found.** jCardSim 2.2.2 registers CLEAR\_ON\_RESET arrays but never clears them on reset. The tearing test clears every transient array itself, as a card does at power-up. jCardSim also cannot cut power inside a command; those cuts are left to the real card (next section).

## Measured impact

All figures come from the same build tasks as before (`gradle check cap stack time coverage`), V1 / V2.

| Measure | Before the review | After the review | Change |
| --- | --- | --- | --- |
| Loaded code | 14,262 / 16,895 B | 14,550 / 17,055 B | +288 / +160 B |
| V2 − V1 code | +2,633 B (+18 %) | +2,505 B (+17 %) | −128 B |
| .cap file on disk | 65,760 / 75,961 B | 67,700 / 77,450 B | +1.9 / +1.5 KB |
| Transient RAM | 4,010 / 4,174 B | 4,018 / 4,182 B | +8 B (sponge variables) |
| Stack, frames, worst case | 388 / 398 B | 384 / 388 B | −4 / −10 B |
| Stack with VM overhead | about 448 / 458 B | about 444 / 448 B |  |
| NVM data | 5,836 / 5,888 B + 32 B key | unchanged |  |
| NVM writes per Encaps (Keccak fields) | about 1,300 | 0 | not seen by jCardSim |
| Encaps, weighted units | 2,246,301 / 2,383,297 max | 2,233,543 / 2,370,550 max | −0.6 / −0.5 % |
| Java Card bytecodes per Encaps | 1,635,807 / 1,768,012 max | 1,629,969 / 1,762,170 max |  |
| Encaps at 0.5–2 M units/s | 1.1–4.5 / 1.2–4.8 s | 1.1–4.5 / 1.2–4.8 s | V2 overhead 6.1 % |
| GET IDENTITY, weighted units | 2,248,834 / about 2,386,832 | 2,236,133 / about 2,374,121 |  |
| Peer-key registration at 1 M/s | 4.83 / 4.92 s | 4.74 / 4.83 s | −2 % |
| Tests per build (skipped V1 / V2) | 103 (29 / 4) | 107 (29 / 4) | +4 |
| Card line coverage, merged | 1,614 / 1,637 (98.6 %) | 1,634 / 1,659 (98.5 %) |  |

The code grew mainly from the single exception handler in V1 and the load-order checks. V2 grew less because it already had the handler. The two new lines that no test runs are the install refusal when RAM is short (jCardSim always reports enough RAM) and the generic runtime-exception branch. These figures are those of the review; the follow-up below gives the current ones.

## Follow-up: no NVM writes during a session

An audit after the review looked for NVM writes during ENCAPS and GET IDENTITY. The applet wrote no persistent array or field, but it ran its crypto on objects from `getInstance`: a persistent Cipher, RandomData and, in V1 and V2, a MessageDigest. On many cards such objects keep state in EEPROM or flash, so each session could wear NVM.

**Change.** The session paths now use the Java Card 3.0.5 one-shot objects: `MessageDigest.OneShot` for SHA-256 (the H(K ‖ c) of ENCAPS and the KDF and HMAC of the PQ-SUCI), `Cipher.OneShot` for AES-CBC, `RandomData.OneShot` for m and the V2 masks. Each one is opened, used for one operation and closed in a `finally` block. The KDF and HMAC inputs are made contiguous in the library’s free workspace, so each hash is a single `doFinal`. V1 has no persistent crypto object left. V2 keeps one persistent MessageDigest, used only by COMMIT\_EK and SET\_SUPI to check the issuer HMAC over the 1,184-byte key, which is too long for the workspace.

**Test.** `NvmWriteTest` loads the card classes through a class loader that rewrites their bytecode to report every persistent store, allocation, transaction, key update and call on a persistent crypto object. Two rounds of ENCAPS, GET\_CT, ENCRYPT, PREPARE\_SUCI and three GET IDENTITY + GET RESPONSE chains report none, in both builds. A second test checks that the probe does report the personalisation writes. Injecting a persistent store into SET\_SUPI’s session path, or a persistent key update into Encaps, made the test fail.

**Caveat.** Oracle’s 3.0.5 javadoc was not reachable from the build machine, so the code takes the strictest reading of the one-shot rules: no `update`, one operation per open, one open object per kind. jCardSim 2.2.2 has no one-shot classes; the build adds simulator versions that enforce these rules (`src/simext`).

| Measure | After the review | After the one-shot change |
| --- | --- | --- |
| Loaded code V1 / V2 | see above | 14,698 / 17,272 B (V2 +18 %) |
| CAP file V1 / V2 | see above | 68,739 / 78,756 B |
| Stack, with frames | see above | about 446 / 450 B |
| RAM V1 / V2 | 4,018 / 4,182 B | unchanged |
| Encaps units V1 / V2 | see above | 2,233,633 / 2,370,684 (2.24 / 2.38 s at 1 M/s) |
| Tests per build (skipped V1 / V2) | 107 (29 / 4) | 109 (29 / 4) |
| Card line coverage, merged | 1,634 / 1,659 (98.5 %) | 1,653 / 1,678 (98.5 %) |

## What remains for the real card

The simulator cannot check these rules; they belong to Phase 0 and the pre-evaluation campaign (TST-10).

- [ ] Power cuts inside LOAD\_EK, COMMIT\_EK, SET\_SUPI and the attack-counter update, with a tearing tool (TST-05, JC-06).
- [ ] Encaps and GET IDENTITY time on the card, to replace the assumed 0.5 to 2 M units per second.
- [ ] RAM and NVM left after install (`getAvailableMemory`), and the install refusal when RAM is short (JC-08).
- [ ] V2 timing leakage (TVLA) and fault campaigns on the target (SEC-01, SEC-06 to SEC-10).
- [ ] APDU fuzzing on the card (TST-11).
