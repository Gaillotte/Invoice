# ML-KEM-768 Java Card V1: profiling and optimisation

Dec 16, 2026 · @Yannick COURQUIN

## Summary

The optimised V1 runs an ML-KEM-768 Encaps in an estimated **2.25 s at 1 M simple bytecodes per second**, **3.0 times faster** than the first V1 (6.67 s). It uses **the same 3,905 B of transient RAM**. The stack is 16 B smaller, so 4,301 B in all, against a budget of 4,749 B (10 % over the original 4,317 B).

|  | Before | After |
| --- | --- | --- |
| Java Card bytecodes per Encaps (measured) | 3.55 M | 1.64 M |
| Weighted units per Encaps | 6.66 M | 2.25 M |
| Estimated Encaps time, 0.5 to 2 M units/s | 3.3 to 13.3 s | 1.1 to 4.5 s |
| Transient RAM + stack | 4,317 B | 4,301 B |
| Loaded code | 6.8 KB | 13.3 KB |

- **Where the time went.** Keccak took 60 % of the original Encaps, and method calls 22 % of all work. The Keccak state lives in a `short[100]`, and every lane access went through a helper method that rebuilt 32-bit values. The NTT and base multiplication also called a reduction helper for every product.
- **What changed.** Six changes, all bit-exact and tested:
  - Keccak works on 16-bit words, with the round generated and unrolled;
  - the reductions are written out where they are used;
  - the base multiplication does fewer reductions;
  - V1 processes each row of Â in one pass;
  - the inverse NTT reduces lazily.

  Keccak alone saved 2.8 M units.
- **Trade-off.** The code nearly doubles, from 6.8 KB to 12.7 KB, still inside the design estimate of 11 to 18 KB. V2 gains 2.8 times and, after a second round of its own, costs 6.3 % more than V1.
- **What is assumed.** The bytecode counts are measured in jCardSim. The speed and the per-bytecode weights are assumed, so the seconds are estimates until the Phase 0 micro-benchmark runs on the target card.

## How V1 was profiled

The profile counts every Java Card bytecode that one ENCAPS command executes. The counts are measured; the time per bytecode is assumed. No card was available, so the run uses the jCardSim simulator. The method has three steps.

1. **Count.** A Java agent (`src/prof`) instruments the eight card classes. Before every instruction it adds a counter that records the method, the source line and the opcode. It also counts each call into the Java Card API, which runs as native code on a card. `EncapsTimeTest` registers a peer key and runs 20 Encaps commands. The host decapsulates every ciphertext, so the instrumented code is checked to still be correct.
2. **Map to the card’s bytecode.** The converter rewrites class-file bytecode before the card sees it: for example, `iadd` + `i2s` becomes `sadd`, and a short `i++` becomes `sinc`. `scripts/cap-time.py` reads the CAP built with `-debug`, decodes every method and uses its line table. The average execution count of each source line is applied to the Java Card instructions of that line. Every method decodes to exactly its size in the CAP, and no executed instruction falls on a line without card code.
3. **Weigh and convert to time.** Each bytecode gets a weight in *units*, where one unit is one simple bytecode (a local load or a short add):

| Bytecode class | Weight (units) | Why |
| --- | --- | --- |
| Local variable and `short` operations | 1 | Native word size of the VM |
| `int` operations | 2 | Two stack slots, 32-bit work on a 16-bit VM model |
| Multiply, divide | 3 | Longer microcode |
| Array load or store | 3 | Bounds check, type check, transient or persistent lookup |
| Field and static access | 2 | Object lookup |
| Invoke | 10 | Frame set-up, argument copy, firewall check |
| Return | 3 | Frame tear-down |

Time = units ÷ speed, plus the cost of the native calls. The speed range, 0.5 to 2 M units per second, comes from the design document. Phase 0 of the plan measures the speed, the weights and the native costs on the target card. The next section gives the method in full. The bytecode counts and the ratios between versions do not depend on these assumptions.

`gradle time` reproduces every number in this document from a clean build. Its reports go to `build/reports/time/`.

## How the time is estimated

No card was timed. The time of a command is computed from what it executes, with one formula:

**time = weighted units ÷ speed + native call cost**

The weighted units come from measured bytecode counts; the speed, the weights and the native costs are assumptions. `gradle time` runs the whole chain for each build: `convertDebugV1/V2`, then `profileV1/V2`, then `scripts/cap-time.py`.

### Inputs

| Input | Produced by | What it holds |
| --- | --- | --- |
| Debug CAP, `build/cap-debug/` | `gradle convertDebugV1/V2` (the Oracle converter with `-debug`) | The Java Card bytecode of every method (Method component) and each method’s line-number table (Debug component) |
| Execution counts, `build/reports/time/prof-v1.tsv` and `prof-v2.tsv` | `gradle profileV1/V2`: `EncapsTimeTest` under the agent of `src/prof` | For each class-file instruction of the card classes: method, source line, opcode, called method, the Encaps line running at the time, and how often it ran in each command. One extra row per Java Card API method called. |

`EncapsTimeTest` runs, in this order: peer-key registration, 20 ENCAPS commands, GET\_CT, SET\_SUPI, three GET IDENTITY with a new SUCI and a GET RESPONSE. Each command gets its own column of counts. The host decapsulates every ciphertext, so the instrumented code is checked to still compute the right result.

### Step 1: count the class-file bytecodes

The agent rewrites the card classes when jCardSim loads them, with ASM. Before every instruction it inserts a call to a counter keyed by (method, source line, opcode, context). The context is the line of `MLKEM768.encaps` or `MLKEMApplet.encaps` that is running, which gives the per-phase split. Calls into the Java Card API are counted per API method, because on a card they run as native code, not as bytecode. The counting does not change what the card code computes.

### Step 2: map the counts to the card’s bytecode

The card does not run the class files. The converter rewrites them: `iadd` + `i2s` becomes `sadd`, a short `i++` becomes `sinc`, `aload_0` + `getfield` becomes `getfield_s_this`, and so on. A class-file count is therefore not a card count: for V1, 1,803,511 class-file bytecodes per Encaps become 1,629,994 Java Card bytecodes.

`cap-time.py` decodes every method body of the debug CAP with the opcode table of the JCVM 3.0.5 specification, and checks that each body decodes to exactly its length. Each Java Card instruction gets its source line from the method’s line table and its class from its opcode. Then, for every (method, line):

**Java Card executions of the line = (class-file executions on the line ÷ class-file instructions on the line) × Java Card instructions on the line, per class**

In words, the mean execution count of the line’s class-file instructions is applied to the line’s Java Card instructions. This is exact for straight-line code. On a loop header, which mixes instructions run once (the initialisation) with instructions run on each pass (the test and the increment), it is close but not exact. The report gives the share of executed class-file bytecodes on lines with no card code: 0.000 % for both builds, so nothing is dropped.

### Step 3: weight the bytecodes

A *unit* is the time of one simple bytecode, such as a local load or a short add. Each Java Card bytecode class gets a weight in units. One V1 ENCAPS:

| Bytecode class | Opcodes | Weight | Executed | Units |
| --- | --- | --- | --- | --- |
| Local variable and `short` operations | `sload`, `sstore`, `sadd`, `sconst`, `sinc`, `dup`, … | 1 | 1,186,071 | 1,186,071 |
| `int` operations | `iload`, `iadd`, `ishl`, `s2i`, `i2s`, `icmp`, … | 2 | 222,592 | 445,184 |
| Multiply, divide | `smul`, `imul`, `sdiv`, `irem`, … | 3 | 44,274 | 132,823 |
| Array load or store | `baload`, `sastore`, `arraylength`, … | 3 | 133,786 | 401,357 |
| Field and static access | `getfield_*`, `putstatic_*`, … | 2 | 9,125 | 18,249 |
| Branches | `if*`, `goto`, switches | 1 | 31,285 | 31,285 |
| Invoke | `invokevirtual`, `invokestatic`, … | 10 | 1,438 | 14,385 |
| Return | `return`, `sreturn`, `areturn`, … | 3 | 1,422 | 4,266 |
| Other | `new`, `newarray`, `athrow`, `checkcast`, … | 20 | 1 | 13 |
| **Total** |  |  | **1,629,994** | **2,233,633** |

The executed counts are fractional per line (they are means), so the totals are rounded.

### Step 4: add the native calls

Each Java Card API call gets an assumed cost per call, as a low and a high value. The transfer of the APDU itself is not included.

| API call | Cost per call (assumed) |
| --- | --- |
| `MessageDigest.doFinal` or `update` (SHA-256, one or two blocks) | 0.3 to 3 ms |
| `RandomData.nextBytes` or `generateData` | 0.5 to 5 ms |
| `Cipher.doFinal` (AES-128, one block) | 0.1 to 1 ms |
| `Cipher.init` | 0.05 to 0.5 ms |
| `AESKey.setKey` | 0.1 to 1 ms |
| `Util.arrayCopyNonAtomic`, `arrayFillNonAtomic` | 10 to 60 µs |
| `Util.arrayCopy` (atomic, NVM write with backup) | 0.5 to 3 ms |
| `JCSystem.beginTransaction` / `commitTransaction` | 0.1 to 1 ms / 1 to 10 ms |
| `Util.getShort`, `setShort` | 1 to 5 µs |
| Any other call (APDU methods, one-shot `open` and `close`, …) | 20 to 100 µs |

A one-shot object’s operation costs as the plain object’s (`MessageDigest.OneShot.doFinal` as `MessageDigest.doFinal`). One V1 ENCAPS makes 18 API calls, for 1.1 to 10.2 ms in all; the SHA-256 and the random m make most of it.

### Step 5: convert to seconds

The units are divided by the card’s speed in units per second, and the native cost is added. The speed range, 0.5 to 2 M units per second, is the design document’s. The native cost goes with the speed: its high value at 0.5 M/s, its middle at 1 M/s, its low value at 2 M/s.

| One V1 ENCAPS | 0.5 M units/s | 1 M units/s | 2 M units/s |
| --- | --- | --- | --- |
| Bytecode part | 4.467 s | 2.234 s | 1.117 s |
| Native calls | 10.2 ms | 5.6 ms | 1.1 ms |
| **Estimate** | **4.48 s** | **2.24 s** | **1.12 s** |

V1 executes the same bytecodes on every run, so its 20 runs give one figure. V2 varies slightly with its shuffling and random delays; the estimate uses the slowest of its 20 runs (2,370,684 units, 2.38 s at 1 M/s). The other commands are estimated the same way, at 1 M/s with the middle native cost: registration 4.74 s, GET IDENTITY with a new SUCI 2.25 s, GET\_CT, SET\_SUPI and GET RESPONSE about 0.01 s.

### What the report contains

`build/reports/time/time-v1.txt` and `time-v2.txt` give, for the slowest run: the class-file, Java Card and weighted counts (min, mean, max over the 20 runs); the table by bytecode class; the split by component (Keccak, NTT, sampling, …); the 16 most expensive methods with their calls and units per call; the share of method calls; units per Keccak permutation and per NTT; the split by Encaps call site; the native calls; the time table; and the other commands.

### What is measured and what is assumed

- **Measured**: the bytecode counts, executed by the real card code in jCardSim and mapped onto the real CAP. They do not depend on any assumption, nor do the ratios between versions counted without weights.
- **Assumed**: the nine class weights, the speed and the native call costs.
- **Not included**: the APDU transfer (GET\_CT returns 1,088 B: about 0.1 s at 115 kbit/s), card-specific VM overheads such as firewall checks beyond the invoke weight, transient-versus-persistent array differences, and garbage collection.

Phase 0 replaces the assumptions with figures timed on the target card: a calibration loop per bytecode class gives the weights and the speed, and timed SHA-256, AES and RNG calls give the native costs. Rerunning `cap-time.py` with them needs no new profile, because the counts stay the same. Until then, read the result as a range (1.1 to 4.5 s for V1, 1.2 to 4.7 s for V2), not as one figure.

## Where the time goes, phase by phase

*Chart: Noise sampling took 55 % of V1 Encaps; every phase got cheaper (gradle time, V1 ENCAPS command in jCardSim, units per call site of Encaps (build/reports/time/time-v1.txt), first V1 and optimised V1)*

The seven SHAKE256 noise samplings dominated the original Encaps: each is one Keccak permutation followed by a CBD pass, and the permutation was the expensive part. The matrix product Â·r̂ and the four inverse NTTs come next. After the changes, sampling still leads at 42 %, followed by the NTTs. Compression of u changed least, because it was already one pass with few calls.

## Kernel and method profile of V1

In the V1 code as first built, the five Keccak lane helpers (`set`, `hi`, `lo`, `setRot`, `xorLane`) alone take 43 % of all units. Each Keccak permutation costs 497,364 units, about six times the 80,000 units the design estimate implied (40 to 150 ms). The table lists the 12 most expensive methods of one Encaps, by units spent in the method itself.

| Method | Calls per Encaps | Units per call | Units | Share |
| --- | --- | --- | --- | --- |
| `Keccak.set` | 14,400 | 61 | 878,400 | 13.2 % |
| `Keccak.permute` | 8 | 109,211 | 873,684 | 13.1 % |
| `Keccak.hi` | 19,392 | 37 | 717,504 | 10.8 % |
| `Keccak.lo` | 19,392 | 35 | 678,720 | 10.2 % |
| `Poly.montRed` | 14,976 | 31 | 464,256 | 7.0 % |
| `Poly.invNtt` | 4 | 98,388 | 393,552 | 5.9 % |
| `Keccak.setRot` | 4,608 | 81 | 375,168 | 5.6 % |
| `Poly.fqmul` | 14,976 | 22 | 329,472 | 4.9 % |
| `Poly.ntt` | 3 | 93,524 | 280,572 | 4.2 % |
| `Keccak.xorLane` | 4,992 | 47 | 234,624 | 3.5 % |
| `Poly.barrett` | 6,400 | 35 | 224,000 | 3.4 % |
| `MLKEM768.basemul` | 1,536 | 139 | 213,504 | 3.2 % |

What the profile shows, kernel by kernel:

- **Keccak.** The 1,600-bit state is a `short[100]`, because Java Card has no transient `int` arrays. Each round rebuilds 32-bit halves from two shorts through `hi()` and `lo()`, and writes them back through `set()`. That is 57,792 helper calls per Encaps. Each call pays an invoke and a return (13 units) plus the `int` assembly at 2 units per operation. The permutation body itself is only 22 % of the Keccak cost.
- **NTT and inverse NTT.** Every butterfly calls `fqmul`, which calls `montRed`: 14,976 calls of each per Encaps. V1 also runs the index arithmetic that only V2’s shuffling needs (`start + i · stride`, `log2`, a group shift) on all 896 butterflies of each transform.
- **Base multiplication.** `basemul` runs 1,536 times. Each call makes 5 Montgomery reductions through `fqmul` and 2 calls to `Codec.get12`, which unpacks a single 12-bit coefficient per call (3,840 calls in all).
- **Compression.** Each of the 1,024 compressed coefficients costs three calls: `barrett`, `toPositive` and `compress`.
- **Sampling.** `cbd2` builds a 32-bit word from four bytes and works in `int`, at 24,703 units per polynomial.
- **Reading Â.** `loadA` copies the cached matrix from NVM through 2,304 native `Util.getShort` calls, then `basemul` reads it again from RAM.

## Bytecode mix, call overhead and native calls

Method calls are the single largest overhead in the original V1: invokes and returns take 1,454,456 units, 21.8 % of an Encaps. The second is `int` arithmetic, used even where 16 bits are enough. The table compares the bytecode mix of one Encaps before and after the optimisations of the next section.

| Bytecode class | Executed, before | Units, before | Executed, after | Units, after |
| --- | --- | --- | --- | --- |
| Local variable and `short` operations | 1,688,041 | 1,688,041 | 1,184,836 | 1,184,836 |
| `int` operations | 1,089,664 | 2,179,328 | 222,592 | 445,184 |
| Multiply, divide | 77,406 | 232,218 | 44,274 | 132,823 |
| Array load or store | 223,904 | 671,713 | 133,650 | 400,950 |
| Field and static access | 181,859 | 363,717 | 16,306 | 32,611 |
| Branches | 69,663 | 69,663 | 31,274 | 31,274 |
| Invoke | 112,416 | 1,124,159 | 1,431 | 14,309 |
| Return | 110,099 | 330,297 | 1,418 | 4,254 |
| **Total** | **3,553,052** | **6,659,136** | **1,635,781** | **2,246,240** |

- **The converter already removes 12 % of the bytecodes.** The class files execute 4,033,022 bytecodes per Encaps and the CAP 3,553,052, because the converter turns `iadd` + `i2s` into `sadd`, a short `i++` into `sinc`, and so on. The time estimate therefore uses the CAP’s bytecodes, not the class files’.
- **A call adds about half again to the work it wraps.** A call to `Keccak.lo` costs about 47 units: 10 for the invoke, 2 for its argument, 3 for the return and 32 for the work, which only reads two shorts and joins them. Helpers called per coefficient or per lane cannot pay for themselves on a card.
- **Field access disappears with the calls.** Each helper read `this.st` again, so field accesses fell from 181,859 to 16,306 once the hot code took the array into a local.
- **`int` operations fall by 80 %.** Keccak and the CBD sampler now run on 16-bit words. The remaining `int` work is in the Montgomery and Barrett reductions, which need a 32-bit product.
- **The gain does not depend on the weights.** Counted without weights, the executed bytecodes fall from 3.55 M to 1.64 M, which is 2.2 times fewer. With the weights the gain is 3.0 times, because the removed bytecodes were mostly the expensive ones (calls and `int` operations).

Native API calls are small either way. Before, they cost an estimated 3.3 to 21.3 ms per Encaps, mostly the 2,304 `Util.getShort` calls that copied Â out of NVM. After, Â is read inline and the remaining calls (random m, SHA-256 of K, AES key, buffer fills) cost about 1.0 to 9.8 ms.

## Improvements within the RAM budget

Six changes, all implemented and measured, cut V1 from 6.66 M to 2.25 M units per Encaps and use no extra transient RAM. The budget allowed 10 % more, that is 4,295 B instead of 3,905 B; none of it was needed. Every change keeps the output bit-exact: both test suites pass after each step, including the NIST ACVP vectors and 60 runs against BouncyCastle.

| # | Change | Units saved per Encaps (measured) | Transient RAM |
| --- | --- | --- | --- |
| 1 | Keccak on 16-bit words, generated and unrolled, no method calls | 2,822,037 | 0 |
| 2 | Reductions written out in the NTT and inverse NTT; V1 runs the natural butterfly order with the zeta read once per group | 554,466 | 0 |
| 3 | Base multiplication with 3 Montgomery reductions instead of 5, 12-bit unpacking written out | 517,551 | 0 |
| 4 | Small kernels: CBD on 16-bit words, one fused call for Barrett + `toPositive` + compress, r̂ packing written out | 146,214 | 0 |
| 5 | V1 only: one pass per row of Â (or t̂); the three products are summed in `int` and reduced once; Â read inline from NVM | 163,147 | 0 |
| 6 | Keccak χ unrolled, ρ-π without copies, squeeze without a call; lazy Barrett reduction in the inverse NTT (2 layers of 7) | 209,543 | 0 |
|  | **Total** | **4,412,960** | **0** |

Rows 1, 2 to 4 together, and 5 to 6 together were measured as three steps (2,822,037, 1,218,231 and 372,692 units). The split inside a step comes from the per-phase and per-method counts of the runs before and after it.

How each change works:

1. **Keccak on 16-bit words.** `scripts/gen-keccak.py` writes the round. The state stays a `short[100]`; every operation works on 16-bit words, so the converter emits only `short` bytecodes. A 64-bit rotation by n becomes a swap of words by n / 16 and a 16-bit shift by n mod 16, with constant masks. Theta’s column parities live in 20 locals and are accumulated while χ writes the state, so the state is read twice per round instead of three times. One permutation, absorb and squeeze included, now costs 126,230 units instead of 497,364.
2. **NTT.** The Montgomery reduction is written out in each butterfly instead of two nested calls. V1 runs the butterflies group by group, the reference order, and reads each zeta once per group. V2 keeps its shuffled order (SC-08) with the reductions also written out.
3. **Base multiplication.** `r0 = mont(mont(a1 b1) · ζ + a0 b0)` and `r1 = mont(a0 b1 + a1 b0)` give the same result as five separate `fqmul` calls with three reductions. The bounds stay below q · 2¹⁵, the Montgomery input limit.
4. **Small kernels.** The CBD sampler takes one byte, two coefficients, at a time in 16-bit arithmetic. Compression is one call per coefficient instead of three.
5. **Fused rows.** For each group of four output coefficients, V1 sums the three products of a row in `int` and reduces once: 5 reductions per coefficient pair instead of 9, no copy of Â into RAM, no read-modify-write of the accumulator, no separate reduction pass. The sums stay below 3 × 2q² = 66.5 M, inside the limit of q · 2¹⁵ = 109 M. V2 keeps the row-by-row path, because it verifies each Â polynomial’s checksum in RAM (FI-06).
6. **Fine tuning.** Unrolling χ removes the row index additions; alternating two sets of locals along the π cycle removes 96 copies per round. In the inverse NTT, inputs below q at most double per layer, so a Barrett reduction is needed only in layers 3 and 6: 256 reductions instead of 896.

Options considered but not taken:

| Option | Extra RAM | Expected effect | Why not taken |
| --- | --- | --- | --- |
| Store r̂ unpacked (`short[768]` instead of 1,152 B packed) | +384 B | About 35,000 units less (1.5 %), from the unpacking in the row products | Uses the whole budget for a small gain |
| Keep the whole Keccak state in locals during a round | about +280 B of stack (a frame of about 240 locals) | Keccak array traffic removed; estimated at a third to a half of the Keccak cost | At the edge of the budget, and many cards cap the size of one frame; try only on a card whose stack allows it |
| Merge two NTT layers per pass | 0 | About 10 % of the NTT cost, from half the array loads and stores | More code for a modest gain; next candidate |
| Native SHAKE and SHA-3 on cards that offer them | 0 | Removes the Keccak share, 45 % of what is left | Depends on the card; keep the software path as fallback |

## Results after the improvements

V1 runs 3.0 times faster with the same transient RAM: an estimated 2.25 s per Encaps at 1 M simple bytecodes per second, against 6.67 s before. The price is code size, which nearly doubles to 12.7 KB, mostly the unrolled Keccak round. V2 gains 2.8 times: 2.4 from the changes it shares with V1, then 14 % more from a second round of its own (see V2 second round below).

| One ENCAPS command | V1 before | V1 after | V2 before | V2 after |
| --- | --- | --- | --- | --- |
| Java Card bytecodes executed (measured) | 3,553,052 | 1,635,781 | 3,607,651 | 1,770,501 |
| Weighted units (V2: slowest of 20 runs) | 6,659,136 | 2,246,240 | 6,725,488 | 2,387,302 |
| Time at 2 M units/s | 3.33 s | **1.12 s** | 3.37 s | **1.20 s** |
| Time at 1 M units/s | 6.67 s | **2.25 s** | 6.74 s | **2.40 s** |
| Time at 0.5 M units/s | 13.34 s | **4.50 s** | 13.48 s | **4.79 s** |
| Peer-key registration, one-off, at 1 M units/s | 18.19 s | 4.83 s | 18.82 s | 4.92 s |
| Transient RAM (jCardSim) | 3,905 B | 3,905 B | 4,069 B | 4,069 B |
| Stack, worst case with 6 B per frame | 412 B (11 frames) | 396 B (8 frames) | 416 B (11 frames) | 404 B (8 frames) |
| **Transient RAM + stack** | **4,317 B** | **4,301 B** | **4,485 B** | **4,473 B** |
| Loaded code (CAP, without Descriptor) | 6,805 B | 12,720 B | 8,376 B | 15,106 B |
| Tests (both suites, 82 each) | pass | pass | pass | pass |

- **RAM stays flat.** No transient array was added or enlarged. The Keccak frame grows to 94 locals (200 B), but the calls it replaced no longer stack up, so the worst-case stack falls by 16 B in V1.
- **Code nearly doubles.** `Keccak.permute` is 6,572 B of bytecode, against 855 B before. A version with χ in a loop is 4,728 B and 14 % slower in the permutation (about 6 % on Encaps). V2’s second round removed the methods that only one build called (loadA, basemulAcc, reduceAcc), which took 590 B off V1 and 430 B off V2; the group-wise shuffle then added 145 B to V2.
- **Registration is 3.8 times faster.** It runs about 30 SHAKE128 permutations to expand Â, so it gains the most from the Keccak rewrite.
- **V2 now costs 6.3 % more than V1**, against 1 % before. After the shared changes it was 23 % slower, because V1 had three changes V2 did not: the natural butterfly order, the fused rows and the lazy inverse NTT. The second round gave V2 the last two without weakening a countermeasure; only the butterfly shuffling (SC-08) remains as a cost.
- **The 3 s target is now met at 1 M units/s or more.** At the slow end of the assumed range, 0.5 M units/s, V1 still needs 4.5 s.

### V2 second round

After the shared changes V2 still cost 23 % more than V1. Three V2-only changes took that down to 6.3 % with the same RAM and stack, and every countermeasure in place.

| V2, one ENCAPS (slowest of 20 runs) | After shared changes | + fused rows, lazy inverse NTT | + group-wise shuffle |
| --- | --- | --- | --- |
| Java Card bytecodes executed | 1,999,281 | 1,805,002 | 1,770,501 |
| Weighted units | 2,765,793 | 2,438,051 | 2,387,302 (−14 %) |
| Row products (4 rows), with checksums | 524,000 (copy, multiply, reduce, verify) | 360,448 | 360,448 |
| Forward NTT, per transform | 111,798 | 101,032 | 93,604 |
| Inverse NTT, per transform | 134,682 | 108,068 | 100,952 |
| Time at 1 M units/s | 2.78 s | 2.45 s | 2.40 s |
| Over V1 | +23 % | +8.5 % | +6.3 % |
| Loaded code | 15,391 B | 14,961 B | 15,106 B |

- **Fused rows with inline checksums (FI-06).** V2 now uses V1’s one-pass row product. The Fletcher checksums of the row’s three polynomials are computed in the same pass, four coefficients at a time (s₂ += 4s₁ + 4a₀ + 3a₁ + 2a₂ + a₃, s₁ += a₀ + a₁ + a₂ + a₃), and checked against the stored ones before the row is used further. This costs about 7,400 units per row; the copy of Â into RAM and the separate verify loop are gone. A corrupted row still stops Encaps before any output.
- **Lazy shuffled inverse NTT.** The inverse transform reduces only in the len 8 and 64 layers, as V1 does: the bounds hold layer by layer whatever the order inside a layer.
- **Group-wise shuffle (SC-08 kept).** Per layer, the groups run in a random affine order (random start, random odd step) and the butterflies of each group in a second one, both from the same 2 random bytes per layer as before. The zeta is read once per group and the address is base + c, instead of address and zeta arithmetic on every butterfly. Each butterfly’s slot in time stays uniform over the 128 slots of its layer; a layer has 4,096 to 8,192 possible orders (8,192 before).
- **New tests.** A bit flip in each of the 12 row polynomials (9 of Â, 3 of t̂), a flip in each of the 24 checksum words, and a swap of two coefficients inside a group of four are all detected. Both transforms are run for every one of the 65,536 random byte pairs and checked against the natural order. Both suites now have 82 tests.
- **What is left.** The shuffle costs about 11,000 units per transform over V1’s natural order (19,000 before the group-wise walk), and the shuffled CBD about 21,000 units in all. Rotating each group by a random start instead of a random step would save about 5,000 more per transform, but leaves only 128 orders for the first forward layer; it was not done.

All figures are reproduced by `gradle time cap stack` and the RAM test; the reports are in `build/reports/time/`, `build/reports/ram/` and `build/cap/`.

### Figures since this report

The tables above record the optimisation as it was measured. Three later changes moved the figures:

- **PQ-SUCI** added an emulated GET IDENTITY command that conceals the SUPI with ML-KEM-768 (see the PQ-SUCI design document).
- **Cleanup**: V2’s debug code (derandomised m, K export) moved to a V1-only class left out of the V2 CAP, and dead helpers were removed. Then the review against the coding guidelines (see the code review report) kept the Keccak sponge position in a local and moved the sponge’s four variables from NVM fields into its transient state: V1 Encaps fell by 12,758 units and about 1,300 NVM writes per Encaps went away; named constants, one error handler and in-order key loading added a little code.

| Measured now | V1 | V2 |
| --- | --- | --- |
| Loaded code | 14,698 B | 17,272 B (+2,574 B, +18 %) |
| Transient RAM | 4,018 B | 4,182 B |
| Stack, worst case (GET IDENTITY path) | 386 B in 10 frames, about 446 B with VM overhead | 390 B in 10 frames, about 450 B |
| Encaps, weighted units | 2,233,633 | 2,370,684 at most |
| Java Card bytecodes per Encaps | 1,629,994 | 1,762,207 at most |
| Encaps at 0.5–2 M units/s | 1.1–4.5 s | 1.2–4.7 s (+6.1 %) |
| GET IDENTITY, weighted units | 2,236,331 | about 2,374,457 at most |

## Limits and next steps

The bytecode counts are exact for jCardSim; the seconds are not measured. Three things must be measured on the target card before the times can be quoted:

- **The speed**, in simple bytecodes per second. The 0.5 to 2 M range is the design document’s assumption.
- **The relative cost of each bytecode class.** For example, an array access on a transient array may cost more or less than the 3 units assumed, and `int` operations may cost more on a VM with a 16-bit stack.
- **The cost of native calls** (RNG, SHA-256, AES key set-up).

Other limits:

- **One mapping assumption.** For each source line, every Java Card instruction is taken to run as often as the line’s class-file instructions do on average. This is exact for straight-line code and close for loop headers.
- **Not included.** The time to send the 1,088 B ciphertext (about 0.1 s at 115 kbit/s on contact T=1, about 1.2 s at 9,600 bit/s), the VM’s per-APDU overhead, and any NVM wait states when Â is read.
- **Side channels.** The new Keccak and V1 NTT code keep the constant-time rules: no branch, index or loop bound depends on a secret. They have not been through a leakage test; V2’s countermeasures are kept: the NTT order is still shuffled per layer, now group by group, with each butterfly’s slot uniform over its layer, and the Â and t̂ checksums are still verified at every Encaps, before any output.

Next steps, in order:

- [ ] Phase 0 micro-benchmark on the target card: time the simple, `int`, array, invoke and native classes, then refit the weights and the speed.
- [ ] Time one ENCAPS on the card, using the same CAP, and compare it with the estimate.
- [ ] Move the methods each build does not call into version-specific classes, to recover about 0.9 KB of V1 code.
- [ ] Try two NTT layers per pass, then the all-locals Keccak round if the card’s frame limit allows it.
- [ ] Use the card’s native SHAKE and SHA-3 where it has them.
