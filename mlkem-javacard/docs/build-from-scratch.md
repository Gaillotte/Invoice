# ML-KEM-768 Java Card: building the full environment from scratch

Dec 18, 2026 · @Yannick COURQUIN

## Overview

This guide takes a clean machine to a working ML-KEM-768 Java Card environment: the tests passing in the simulator, the two CAP files (V1 and V2), the measurements, and, if you have a reader and a card, the applet loaded and checked on a real card.

Everything except the real-card step runs on the host with no card attached. The build fetches its own dependencies (jCardSim, BouncyCastle, JUnit, ASM, the Oracle Java Card SDK) on first use, so after the prerequisites are installed there is nothing to download by hand.

| Step | What you get | Command | Time on first run\* |
| --- | --- | --- | --- |
| 1. Get the source | The repository | `git clone` | seconds |
| 2. Java Card SDK | `.jcsdk/` (fetched by the build) | automatic, or `-PjcHome=` | included in step 3 |
| 3. Build and test | V1 and V2 suites in jCardSim | `gradle check` | about 20 s with steps 2 and 4 |
| 4. CAP files and host tool | `build/cap/*.cap`, `build/libs/mlkem-host.jar` | `gradle cap hostJar` | (with step 3) |
| 5. Measurements | RAM, stack, Encaps time reports | `gradle time stack` | about 15 s |
| 6. Real card (optional) | Applet installed, personalised, checked | `scripts/card-test.sh v1` | about a minute |

\*Measured on 18 December 2026 with a fresh clone, an empty SDK folder and Gradle’s dependency cache already filled. With an empty Gradle cache, add the time to download about 30 MB of dependencies, plus about 1.6 MB for the five SDK jars.

The whole sequence, once the prerequisites are installed:

```
git clone https://github.com/Gaillotte/Invoice.git
cd Invoice
git checkout claude/nifty-cerf-bqu8z7
cd mlkem-javacard
gradle check cap hostJar      # tests, CAP files, host tool
gradle time stack             # measurements
```

## Prerequisites

### Software on the host

| Tool | Version | Why | Tested with |
| --- | --- | --- | --- |
| JDK | 17 or later (21 recommended) | Compiles everything; the host code and tests target Java 17, the card code Java 8 (`--release 8`); the SDK 3.2 converter needs 17+; `javap` is used by the stack tool | OpenJDK 21.0.13 |
| Gradle | 8.x | The build. The repository has no Gradle wrapper, so Gradle must be installed | Gradle 8.14.3 |
| git | any recent | Clone the repository (the build itself does not use git) | git 2.43 |
| Python | 3.8 or later, standard library only | `scripts/cap-time.py`, `cap-stack.py`, `gen-keccak.py` | Python 3.13 |
| curl | any | `scripts/gp-load.sh` downloads GlobalPlatformPro once |  |
| Bash | 4 or later | `scripts/gp-load.sh`, `scripts/card-test.sh` |  |

Any OS that runs these works for steps 1 to 5. The guide uses Linux commands; on Windows, use WSL or Git Bash for the shell scripts.

Install on Ubuntu or Debian:

```
sudo apt-get update
sudo apt-get install -y openjdk-21-jdk git python3 curl unzip
# Gradle: the Ubuntu package is too old; install 8.x from gradle.org or with SDKMAN
curl -s https://get.sdkman.io | bash
sdk install gradle 8.14.3
```

On macOS: `brew install openjdk@21 gradle git python`.

Check the versions:

```
java -version        # 17 or later
gradle --version     # 8.x, and "Launcher JVM" 17 or later
python3 --version    # 3.8 or later
```

### Network access on first run

| Host | Used for |
| --- | --- |
| `github.com` | The repository, the GlobalPlatformPro release |
| `raw.githubusercontent.com` | The five Java Card SDK jars (`martinpaljak/oracle_javacard_sdks`, pinned commit) |
| `objects.githubusercontent.com`, `release-assets.githubusercontent.com` | The `gp.jar` download (GitHub release redirect) |
| `maven-central.storage-download.googleapis.com`, `repo1.maven.org` | jCardSim 2.2.2, BouncyCastle 1.87, JUnit 5.11, ASM 9.8 |
| `plugins.gradle.org`, `services.gradle.org` | Gradle itself, if installed through the network |

Behind a corporate proxy, set it for Gradle in `~/.gradle/gradle.properties` (`systemProp.https.proxyHost`, `systemProp.https.proxyPort`) and for git and curl in the usual way. Offline, see the SDK step for a local SDK.

### Hardware, only for the real-card step

- **A PC/SC smart-card reader** (contact or contactless). On Linux install the PC/SC daemon: `sudo apt-get install -y pcscd libpcsclite1 pcsc-tools`, then check the reader with `pcsc_scan`. Windows and macOS have PC/SC built in.
- **A Java Card** that is GlobalPlatform-compliant and supports:
  - Java Card 3.0.5 or later, **with 32-bit int support** (the converter warns: “This package requires int support”; a card without it refuses the CAP);
  - about 4.1 KB of transient RAM (CLEAR\_ON\_DESELECT) for the applet, plus the stack (about 0.4 KB);
  - about 21 KB of NVM: 12.7 KB (V1) or 15.1 KB (V2) of loaded code, plus 5.9 KB of persistent data;
  - SHA-256, AES-128 and a secure random generator (standard Java Card API).
- **The card’s ISD keys.** Development cards often use the default test key `404142...4F`. A production card needs its own ISD key, which you pass to the scripts with `--key`.
- **For V2 only:** a 32-byte issuer HMAC key, which you create yourself (step 6).

## Step 1: get the source

The project is the `mlkem-javacard` folder of the `Gaillotte/Invoice` repository. The work is on the branch `claude/nifty-cerf-bqu8z7`; it is not merged into `main` yet.

```
git clone https://github.com/Gaillotte/Invoice.git
cd Invoice
git checkout claude/nifty-cerf-bqu8z7
cd mlkem-javacard
```

All later commands run from `mlkem-javacard/`. What you should see:

```
README.md  build.gradle  docs/  scripts/  settings.gradle  src/
```

`docs/code-structure.pdf` explains what each folder and file is for.

### Optional: add a Gradle wrapper

The repository has no wrapper. To pin the Gradle version for your team, create one once and commit it:

```
gradle wrapper --gradle-version 8.14.3
./gradlew check        # from then on, ./gradlew instead of gradle
```

## Step 2: the Oracle Java Card SDK

The CAP conversion and the off-card verifier come from the Oracle Java Card SDK 3.2 (kit `jc320v25.1_kit`). The build finds it in this order:

1. `gradle -PjcHome=<kit folder> ...`, a kit you already have;
2. the `JC_HOME` environment variable;
3. otherwise the task `fetchJcSdk` downloads the five jars the build needs, once, into `.jcsdk/jc320v25.1_kit/lib/`, from `raw.githubusercontent.com/martinpaljak/oracle_javacard_sdks` at a pinned commit (`b8a59c0e...`), and checks each against a SHA-256 pinned in `build.gradle`.

### Automatic (default)

Nothing to do. The first `gradle cap` (or `time`, `stack`) runs `fetchJcSdk`. It downloads only `tools.jar`, `json.jar`, `jctasks_tools.jar` and `commons-cli-1.9.0.jar` for the converter, plus api\_classic-3.0.5.jar, the Java Card 3.0.5 API the card code compiles against (about 1.6 MB in all), over HTTPS, with no git and no external process. Each jar must match its pinned SHA-256: a mismatch fails the build and keeps nothing, and a damaged jar is downloaded again on the next run. Later runs reuse the jars. `.jcsdk/` is ignored by git.

To fetch it on its own:

```
gradle fetchJcSdk
ls .jcsdk/jc320v25.1_kit/lib/tools.jar     # must exist
```

### Your own copy (offline machine, or an SDK from Oracle)

Download Java Card SDK 3.2 from Oracle (licence acceptance needed), unpack it, and point the build at the kit folder, the one that holds `lib/tools.jar`:

```
export JC_HOME=/opt/javacard/jc320v25.1_kit
gradle cap
# or, for one run:
gradle -PjcHome=/opt/javacard/jc320v25.1_kit cap
```

With `jcHome` or `JC_HOME` set, the build never fetches anything for the SDK.

### What the build uses from the SDK

| From the kit | Used for |
| --- | --- |
| `lib/tools.jar` and its companions | The converter (`com.sun.javacard.converter.Main`), run with `-target 3.0.5 -i` (int support) |
| `api_export_files_3.0.5` inside `tools.jar` | Export files of the Java Card 3.0.5 API, copied to `build/jc-exports/` |
| The off-card verifier | Checks each CAP file (`verifyCapV1`, `verifyCapV2`) |

The Java Card API used to *compile* the card code comes from jCardSim (a Maven dependency), not from the SDK. So the tests run even before the SDK is fetched; only the CAP and measurement tasks need it.

## Step 3: build and run the tests

```
gradle check
```

`check` compiles both builds and runs:

| Task | What it does |
| --- | --- |
| `testV1` | The JUnit suite against V1 (`src/main` + `src/v1`) in jCardSim |
| `testV2` | The same suite against V2 (`src/main` + `src/v2`) |
| `checkV1Clean` | Fails if any V1 class refers to the V2-only class `Sec` |
| `checkV2Clean` | Fails if any V2 class refers to the V1 debug class `Debug` |
| `coverage` | Code coverage of both builds (JaCoCo and exact agent counts), summary in `build/reports/coverage/coverage-summary.txt`; about 3 minutes |

The first run downloads jCardSim 2.2.2, BouncyCastle 1.87, JUnit 5.11 and ASM 9.8 into the Gradle cache (`~/.gradle/caches`, about 30 MB). It does not need the Java Card SDK.

Expected result:

| Suite | Tests | Skipped | Failures |
| --- | --- | --- | --- |
| testV1 | 96 | 27 | 0 |
| testV2 | 96 | 3 | 0 |

The skips are expected: tests named `v2...` are skipped in V1 and `v1...` in V2, and `EncapsTimeTest` runs only under the profiler.

Reports: `build/reports/tests/testV1/index.html` and `testV2/index.html` (open in a browser); JUnit XML in `build/test-results/`. `RamUsageTest` also writes the RAM report to `build/reports/ram/ram-v1.txt` and `ram-v2.txt`.

Useful variants:

```
gradle testV2 --tests '*CountermeasureTest*'   # one class
gradle testV1 --rerun                          # run again without changes
gradle check --info                            # show each test
```

## Step 4: build the CAP files and the host tool

```
gradle cap hostJar
# or everything: CAP files, host tool and the class jars
gradle assemble
```

`gradle cap` runs, for V1 and V2: stage the card classes, convert them with the SDK 3.2 converter (`-target 3.0.5 -i`), run the off-card verifier, and write a SHA-256 of each CAP.

The converter prints one warning, which is expected: “This package requires int support”. The verifier must end with “Verification completed with 0 warnings and 0 errors”.

Outputs:

| File | What it is |
| --- | --- |
| `build/cap/mlkem-v1.cap` (+ `.sha256`) | V1 CAP file, about 67.1 KB on disk, 14,698 B loaded |
| `build/cap/mlkem-v2.cap` (+ `.sha256`) | V2 CAP file, about 76.9 KB on disk, 17,272 B loaded |
| `build/libs/mlkem-host.jar` | Runnable host tool, BouncyCastle included |
| `build/libs/mlkem-javacard-v1.jar`, `-v2.jar` | Card classes as plain jars (from `assemble`) |

Package AID `F0504F53544D4C4B454D`, applet AID `F0504F53544D4C4B454D01`.

Check the host tool:

```
java -jar build/libs/mlkem-host.jar
# prints: usage: mlkem-host keygen PREFIX ... info ... perso ... encaps ... check
```

## Step 5: measurements

These tasks need the SDK (step 2), Python 3 and `javap` (part of the JDK).

```
gradle testV1 testV2     # RAM and NVM allocation (RamUsageTest)
gradle stack             # worst-case Java Card stack
gradle time              # Encaps time estimate
```

| Measurement | Task | How | Report |
| --- | --- | --- | --- |
| RAM and NVM data | `testV1`, `testV2` | `RamUsageTest` lists every transient and persistent array and Key object the applet allocates in jCardSim | `build/reports/ram/ram-v1.txt`, `ram-v2.txt` |
| Stack | `stackV1/V2`, `stack` | Builds a debug CAP (`convertDebugV1/V2`), then `scripts/cap-stack.py` reads the frame sizes from the CAP and the call graph from the class files | `build/reports/ram/stack-v1.txt`, `stack-v2.txt` |
| Encaps time | `timeV1/V2`, `time` | `profileV1/V2` runs `EncapsTimeTest` under the bytecode-counting agent (`src/prof`); `scripts/cap-time.py` maps the counts onto the debug CAP and applies the cost model | `build/reports/time/time-v1.txt`, `time-v2.txt` (counts in `prof-v*.tsv`) |

Expected figures (the values in the docs and README):

|  | V1 | V2 |
| --- | --- | --- |
| Transient RAM (applet) | 4,018 B | 4,182 B |
| Worst-case stack | 446 B | 450 B |
| Weighted units per Encaps | 2,233,633 | 2,370,684 |
| Encaps estimate at 2 / 1 / 0.5 M units/s | 1.12 / 2.25 / 4.50 s | 1.20 / 2.40 / 4.79 s |
| Weighted units per GET IDENTITY (new PQ-SUCI) | 2,248,834 | about 2,390,000 (varies with the shuffling) |

The estimate depends only on the code, so these figures should match exactly on any machine. The registration figure in the time report varies a little from run to run, because each run uses a fresh peer key and the rejection sampling of Â depends on it. Real-card timing needs a card (step 6).

## Step 6: real card (optional)

This step needs the reader and card from the prerequisites. Plug in the reader, insert the card, and check that the reader is seen (Linux: `pcsc_scan`).

### 6.1 Get GlobalPlatformPro

`scripts/gp-load.sh` downloads `gp.jar` into `tools/` on first use (from the GlobalPlatformPro GitHub releases). To fetch it beforehand, or on a machine with no direct access, put the jar there yourself:

```
mkdir -p tools
curl -fsSL -o tools/gp.jar https://github.com/martinpaljak/GlobalPlatformPro/releases/latest/download/gp.jar
java -jar tools/gp.jar --list      # lists the card content: ISD access works
```

If `--list` fails with an authentication error, the card does not use the default test key: pass the ISD key with `--key`.

### 6.2 Load and install the applet

```
# see the commands without sending anything
scripts/gp-load.sh v1 install --dry-run

# V1: install through the ISD (development card with the default key)
scripts/gp-load.sh v1 install
scripts/gp-load.sh v1 smoke             # SELECT + GET_INFO

# with a card-specific ISD key and a named reader
scripts/gp-load.sh v1 install --key <ISD key, hex> --reader "<part of the reader name>"
```

Other actions: `list`, `load` (package only), `instance` (applet from a loaded package), `delete`.

### 6.3 V2: the issuer key

V2 accepts a peer key only with an HMAC-SHA-256 under a 32-byte issuer key, which is given to the applet at install time. Create one and keep it outside the repository:

```
# 32 random bytes as 64 hex digits
openssl rand -hex 32 > ~/mlkem-issuer.key
chmod 600 ~/mlkem-issuer.key
export MLKEM_ISSUER_KEY=$(cat ~/mlkem-issuer.key)
scripts/gp-load.sh v2 install --key <ISD key, hex>
```

The install parameters carry the issuer key over the ISD secure channel, so use a card whose ISD keys are not the defaults. Never commit the issuer key or the ISD key.

### 6.4 Personalise and check

```
alias mlkem-host='java -jar build/libs/mlkem-host.jar'

# fresh peer key pair: /tmp/peer.ek.hex, /tmp/peer.dk.hex
mlkem-host keygen /tmp/peer

# register the peer key (V2: needs MLKEM_ISSUER_KEY;
# --lock makes it permanent)
mlkem-host perso --ek /tmp/peer.ek.hex

# Encaps on the card, Decaps on the host, AES check
mlkem-host check --dk /tmp/peer.dk.hex --runs 5

# version, state, attack counter
mlkem-host info
```

### 6.5 Or all of it in one command

```
scripts/card-test.sh v1 [--key <ISD key>] [--reader <name>]

export MLKEM_ISSUER_KEY=$(cat ~/mlkem-issuer.key)
scripts/card-test.sh v2 --key <ISD key>
```

`card-test.sh` builds the CAP and host tool, installs, smoke-tests, creates a fresh peer key, personalises, runs `check`, prints `info`, and deletes the applet and package at the end unless you pass `--keep`. Do not pass `--lock` on a card you want to reuse: a locked V2 applet cannot be personalised again.

Note: the scripts and the host tool are tested here only against the simulator (`HostFlowTest`) and with `--dry-run`; this guide has not been run against a physical card.

## Verifying the setup

Run the whole host chain from a clean state:

```
gradle clean
gradle check cap hostJar time stack
```

The setup is correct when all of the following hold:

| Check | Where | Expected |
| --- | --- | --- |
| Build result | console | `BUILD SUCCESSFUL` |
| Tests | `build/test-results/testV1`, `testV2` | 109 tests each, 0 failures (29 and 4 skipped) |
| V1 is clean | console | `checkV1Clean: no V1 class refers to Sec` |
| V2 is clean | console | `checkV2Clean: no V2 class refers to Debug` |
| CAP files | `build/cap/` | `mlkem-v1.cap`, `mlkem-v2.cap` and two `.sha256` files |
| Off-card verifier | console | `Verification completed with 0 warnings and 0 errors`, once per CAP |
| RAM | `build/reports/ram/ram-v*.txt` | “Transient RAM, applet total” 4010 B (V1), 4174 B (V2) |
| Stack | `build/reports/ram/stack-v*.txt` | “about 446 B” (V1), “about 450 B” (V2) |
| Time | `build/reports/time/time-v*.txt` | weighted units, slowest run: 2,233,633 (V1), 2,370,684 (V2) |
| Host tool | `java -jar build/libs/mlkem-host.jar` | prints its usage |

This exact sequence was last run on 19 December 2026, with PQ-SUCI, on a fresh clone with an empty `.jcsdk/`: `check cap hostJar` took about 20 s and `time stack` about 15 s, every check above passed, and the figures matched.

The RAM, stack and time figures come from the code alone (the Encaps cost does not depend on the random values, even with V2’s shuffling), so a different value means the source differs from the branch. The `.sha256` of the CAP files can differ between machines and SDK copies; compare the CAP contents, not the hash.

On a real card, the setup is correct when `card-test.sh` ends with `check` reporting every run as OK and `info` showing the personalised state and an attack counter of 0.

## Troubleshooting

| Symptom | Cause | Fix |
| --- | --- | --- |
| `gradle: command not found`, or Gradle 4.x / 6.x | Distribution package too old or missing | Install Gradle 8.x (SDKMAN, Homebrew or gradle.org), or use a wrapper (step 1) |
| `invalid source release: 17` or `release version 17 not supported` | Gradle runs on JDK 8 or 11 | Set `JAVA_HOME` to JDK 17+; check “Launcher JVM” in `gradle --version` |
| Dependency download fails (`Could not resolve com.licel:jcardsim`) | No access to Maven Central or its Google mirror; proxy | Allow the hosts in the prerequisites, or set the proxy in `~/.gradle/gradle.properties` |
| `fetchJcSdk` fails (connection error, or `SHA-256 ... does not match the pinned ...`) | No access to raw.githubusercontent.com (proxy, firewall), or a download altered on the way | Allow raw.githubusercontent.com or set the proxy, then run again; or use a local SDK with `JC_HOME` / `-PjcHome`. Never edit a pinned SHA-256 to make a download pass |
| `tools.jar` not found | `JC_HOME` points to the SDK root, not to the kit | Point it to the folder that holds `lib/tools.jar` (e.g. `.../jc320v25.1_kit`) |
| Converter: “This package requires int support” | Expected: Keccak and the NTT use int | No fix needed; the card must support int |
| Verifier errors | Wrong SDK version or modified export files | Use SDK 3.2 `jc320v25.1_kit` with target 3.0.5 |
| `gradle time` or `stack` fails with `python3: not found` or `javap` not found | Python 3 missing, or a JRE instead of a JDK | Install Python 3 and a full JDK |
| Tests fail after editing the Keccak round | The round is generated | Edit `scripts/gen-keccak.py`, then run `python3 scripts/gen-keccak.py src/main/java/org/pqc/mlkem/Keccak.java` |
| `checkV1Clean` fails | A V1 class calls `Sec` outside `if (Config.HARDENED)` | Put the call inside the `HARDENED` block |
| `checkV2Clean` fails | A V2 class calls `Debug` outside `if (!Config.HARDENED)` | Put the call inside the `!HARDENED` block |
| Card: `No reader found` / `SCARD_E_NO_SERVICE` | PC/SC daemon not running (Linux) | `sudo systemctl start pcscd`; check with `pcsc_scan` |
| Java: `SCARD_E_NO_SERVICE` but `pcsc_scan` works | Java cannot find `libpcsclite` | Run with `-Dsun.security.smartcardio.library=/usr/lib/x86_64-linux-gnu/libpcsclite.so.1` |
| gp: authentication failed | Wrong ISD key | Pass the card’s ISD key with `--key`; repeated failures can lock the card, so stop after one or two tries |
| gp: load refused (`6A80`, `6985` or similar) | Card without int support, too little NVM, or an older Java Card version | Check the card against the hardware prerequisites |
| V2 install refused | No issuer key in the install parameters | Set `MLKEM_ISSUER_KEY` (64 hex digits) or pass `--issuer-key-file` |
| V2 `perso` refused | Issuer key differs from the one given at install, or the applet is locked | Use the same issuer key; reinstall if locked (V2 `LOCK` is permanent) |
| Applet answered `6FA0`, then `6985` to every command but GET\_INFO | V2 detected an attack or a fault (6FA0); after 3 such events it terminated itself and erased its keys | Delete and reinstall the applet |
