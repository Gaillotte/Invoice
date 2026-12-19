# PQ-SUCI on Java Card: ML-KEM-768 SUCI with GET IDENTITY

Dec 19, 2026 · @Yannick COURQUIN

## Goal and scope

In 5G the subscriber’s permanent identity (SUPI, usually the IMSI) is never sent in clear over the radio. The UE sends a concealed form, the SUCI, encrypted under the home network’s public key with elliptic-curve ECIES. A large quantum computer would break that elliptic-curve step and reveal the SUPI from recorded traffic (“harvest now, decrypt later”).

This document proposes a **post-quantum SUCI (PQ-SUCI)** that replaces the ECIES key agreement with **ML-KEM-768** (FIPS 203), computed on the card by the existing Java Card library, and returned by an emulation of the standardised **GET IDENTITY** command.

The library already fits this use well: it encapsulates to one fixed peer key, and in a SUCI scheme the peer is always the same home network public key.

**Status, 19 December 2026: implemented in V1 and V2.** Profile PQ-A, the commands below and the host SIDF are in the repository and pass 109 tests in each build (96 when first implemented). The KPIs are now measured (see *Measured KPIs*). Where the build differs from the first proposal, the section says so: 255-byte chunks with GET RESPONSE, no extended length; the SIDF in `src/host` instead of `src/oracle`; the KDF checked against BouncyCastle instead of the TS 33.501 Annex C.4 data.

**In scope**

- A KEM-based protection scheme with the same structure as Profiles A and B: same key derivation, encryption and MAC, ML-KEM in place of ECDH.
- Extending `MLKEMApplet` with GET IDENTITY (SUCI context), the personalisation of the SUPI data, and precomputation of the next SUCI.
- V1 (functional) and V2 (countermeasures) builds, as for the current applet.
- A home network de-concealment emulator (SIDF) on the host, and the tests that tie card and network together.

**Out of scope**

- A full USIM: no file system, no AKA authentication, no OTA. The applet emulates only the SUCI part of a USIM.
- Changes to the 3GPP core network or to the radio protocols. The design uses a proprietary protection scheme identifier, which the standard allows today.
- A standardised PQ profile: 3GPP has not defined one yet; this design can serve as input to that work.

## Background: the 5G SUCI today

References: 3GPP TS 23.003 (SUCI format), TS 33.501 Annex C (protection schemes), TS 24.501 (5GS mobile identity IE), TS 31.102 (USIM, GET IDENTITY and the SUCI files).

### SUCI fields

| Field | Content | Size (typical) |
| --- | --- | --- |
| SUPI type | IMSI or network-specific identifier | 3 bits |
| Home network identifier | MCC + MNC (for an IMSI) | 3 bytes |
| Routing indicator | 1 to 4 digits, lets the network pick the right UDM/SIDF | 2 bytes |
| Protection scheme identifier | Which scheme concealed the MSIN | 4 bits |
| Home network public key identifier | Which home network key was used | 1 byte |
| Scheme output | The concealed MSIN, produced by the scheme | depends on the scheme |

Only the MSIN (the subscriber part of the IMSI, typically 9 or 10 digits, BCD-coded in 5 bytes) is concealed. MCC, MNC and the routing indicator stay in clear so the network can route the SUCI to the right home network.

### Protection schemes defined today

| Identifier | Scheme | Key agreement |
| --- | --- | --- |
| `0x0` | Null scheme | none: MSIN in clear |
| `0x1` | Profile A | ECIES with X25519 |
| `0x2` | Profile B | ECIES with NIST P-256 |
| `0x3` to `0xB` | Reserved for future standardised schemes |  |
| `0xC` to `0xF` | Reserved for home-network proprietary schemes |  |

### How Profile A and B work

For each SUCI the UE (or the USIM, if the USIM computes the SUCI):

1. generates a fresh ephemeral key pair;
2. computes a shared secret by ECDH between the ephemeral private key and the home network public key;
3. derives keys from it with the ANSI X9.63 KDF (SHA-256), with the ephemeral public key as SharedInfo: an AES-128 encryption key (16 B), an initial counter block (16 B) and a MAC key (32 B);
4. encrypts the MSIN with AES-128 in CTR mode;
5. computes HMAC-SHA-256 over the ciphertext and keeps the first 8 bytes as the MAC tag.

Scheme output = ephemeral public key ‖ encrypted MSIN ‖ MAC tag. For Profile A that is 32 + 5 + 8 = 45 bytes for a 10-digit MSIN.

The home network’s SIDF does the reverse with its private key: ECDH, KDF, check the tag, decrypt the MSIN.

### Why it is not quantum-safe

The confidentiality of the MSIN rests entirely on ECDH. Shor’s algorithm recovers the shared secret from the ephemeral public key, which is sent in clear, so recorded SUCIs could be de-concealed later. Replacing the key agreement with a post-quantum KEM removes that weakness; AES-128 and HMAC-SHA-256 keep an adequate margin against quantum attacks for this use (Grover only halves the effective key length).

## Proposed PQ protection scheme

The design keeps everything of Profile A except the key agreement: the ECDH step becomes an ML-KEM-768 encapsulation to the home network public key. The KDF, AES-128-CTR, HMAC-SHA-256 with an 8-byte tag, and the SIDF processing stay the same. This keeps the change small for the network side and reuses code the card already has.

### Profile PQ-A (pure ML-KEM)

| Parameter | Value |
| --- | --- |
| Protection scheme identifier | `0xC` (home-network proprietary range) until a standard value exists |
| Home network key | ML-KEM-768 encapsulation key `ek` (1,184 B), with its 1-byte key identifier |
| Key agreement | `(K, c) = ML-KEM.Encaps(ek)` with a fresh 32-byte `m` from the card RNG; `K` is 32 B, `c` is 1,088 B |
| KDF | ANSI X9.63, SHA-256, `Z = K`, `SharedInfo1 = c` (as Profile A uses the ephemeral public key) |
| Derived keys | AES key 16 B ‖ ICB 16 B ‖ MAC key 32 B (64 B of KDF output, 2 SHA-256 blocks) |
| Encryption | AES-128-CTR of the BCD-coded MSIN, starting at the ICB |
| MAC | HMAC-SHA-256 over the encrypted MSIN, first 8 bytes |
| Scheme output | `c` ‖ encrypted MSIN ‖ MAC tag |

The SIDF de-conceals with `K = ML-KEM.Decaps(dk, c)`, then the same KDF, tag check and decryption as Profile A. ML-KEM’s implicit rejection means a damaged `c` gives a random `K`, so the tag check fails and the SUCI is rejected.

**Why `c` goes into the KDF.** In ML-KEM the shared key `K` depends on `m` and the hash of `ek`, not on `c`. Feeding `c` into the KDF binds the derived keys to the exact ciphertext sent, like Profile A binds them to the ephemeral public key.

### Profile PQ-B (hybrid, option)

For a transition period an operator may want security that holds if either algorithm holds. PQ-B combines Profile B and ML-KEM:

| Parameter | Value |
| --- | --- |
| Protection scheme identifier | `0xD` (proprietary) |
| Key agreement | ECDH P-256 with a fresh ephemeral key, and ML-KEM-768 Encaps |
| KDF input | `Z = Z_ecdh ‖ K`, `SharedInfo1 = ephemeral EC public key (33 B, compressed) ‖ c` |
| Scheme output | ephemeral EC key ‖ `c` ‖ encrypted MSIN ‖ MAC tag |

P-256 is chosen over X25519 because Java Card platforms commonly provide P-256 ECDH (`KeyAgreement.ALG_EC_SVDP_DH_PLAIN`) and rarely X25519. PQ-B is a second phase; PQ-A comes first.

### Sizes

| Item | Profile A (today) | PQ-A | PQ-B |
| --- | --- | --- | --- |
| Key agreement part of the scheme output | 32 B | 1,088 B | 1,121 B |
| Encrypted MSIN (10 digits) | 5 B | 5 B | 5 B |
| MAC tag | 8 B | 8 B | 8 B |
| Scheme output | 45 B | 1,101 B | 1,134 B |
| SUCI with an 8-byte header\* | 53 B | 1,109 B | 1,142 B |

\*Header: SUPI format and type, MCC+MNC, routing indicator, protection scheme identifier, home network public key identifier, as in the 5GS mobile identity IE. The exact bytes follow TS 24.501.

The SUCI grows about 21 times. The 5GS mobile identity IE in the NAS Registration Request has a 2-byte length, so it can carry it; the radio side needs to be checked (see the open points).

## Architecture and message flow

*Diagram: The card conceals the SUPI with ML-KEM; only the home network can recover it (PQ-SUCI flow · personalisation, GET IDENTITY, registration, de-concealment)*

The roles are those of 5G when the USIM computes the SUCI (the option where the ME asks the USIM with GET IDENTITY instead of computing the SUCI itself):

| Role | In this project | Holds |
| --- | --- | --- |
| Card applet | `MLKEMApplet` extended with PQ-SUCI, V1 or V2 | HN public key `ek` (and the precomputed Â), key identifier, MCC, MNC, routing indicator, MSIN |
| ME | The phone; here the host tool `mlkem-host` over PC/SC, or the jCardSim tests | Nothing secret |
| Serving network | Not emulated: it only forwards the SUCI | Nothing secret |
| Home network SIDF | A host emulator, `org.pqc.host.Suci` (`src/host`), with BouncyCastle ML-KEM Decaps | HN private key `dk` |

The card side reuses the library unchanged: the home network key is the “fixed peer” that `registerPeer` checks and stores, with Â precomputed in NVM. Each SUCI is one `encaps` call with a fresh `m`, so two SUCIs of the same subscriber are unlinkable.

The new work on the card is around the library: building the SUCI (KDF, AES-CTR, HMAC, encoding) and the GET IDENTITY command.

## Card design

### Commands

The existing commands stay. The applet gains one standard command and two proprietary ones (CLA 0x80; INS values chosen to be free in the current applet):

| INS | Command | Data in | Data out | Notes |
| --- | --- | --- | --- | --- |
| 78 | GET IDENTITY | none; P1 = 00, P2 = 01 (SUCI context) | SUCI, 1,109 B: first 255 B, then `61xx` | Emulates TS 31.102 §7.5. Returns the prepared SUCI if one is waiting and unread, otherwise computes a new one first. Other P1/P2: 6A86 |
| C0 | GET RESPONSE | none; CLA 00 or 80 | Next part of the SUCI, up to 255 B | Refused (6985) when no SUCI is partly read |
| 16 | SET\_SUPI | MCC+MNC (3 B), routing indicator (2 B), MSIN in BCD (5 B), HN key identifier (1 B), scheme identifier 0x0C (1 B) | none | Personalisation. BCD digits 0–9 or filler F, else 6A80. V2: followed by an HMAC-SHA-256 under the issuer key, refused after LOCK |
| 7A | PREPARE\_SUCI | none | none | Computes the next SUCI in advance, while the ME is idle |
| 7C | SUCI\_DET | m (32 B) | none | V1 debug only: prepares the SUCI for a given m, for known-answer tests. Absent from V2 (6D00) |

The home network public key is loaded with the existing LOAD\_EK and COMMIT\_EK commands, so its checks (modulus check, Â precomputation, V2 issuer MAC) apply unchanged. LOAD\_EK parts must arrive in order; a part at offset 0 restarts the load, so a power cut during personalisation is recovered by starting again.

The exact P2 coding of the SUCI context and the response format of GET IDENTITY must follow the TS 31.102 release the target ME implements; the emulation keeps them in two constants so they can be aligned without touching the rest of the code.

### Sending a 1.1 KB response

A short APDU response carries at most 256 bytes, so the SUCI needs more than one exchange. **As built**, GET IDENTITY sends the first 255 bytes with status `61xx` (xx = bytes left, `00` while 256 or more remain), and the ME fetches the rest with GET RESPONSE, as for any long USIM response: 1,109 B = 4 × 255 + 89, so five exchanges. A 2-byte transient counter keeps the read position. Responses are capped at 255 bytes, like GET\_CT: jCardSim refuses a 256-byte response, and ISO 7816-4 allows a card to return fewer bytes than Le=00 asks for.

**Extended length is not built.** The `javacardx.apdu.ExtendedLength` path of the proposal (the whole SUCI in one response on T=1 or contactless) needs a platform and reader that support it and cannot be tested in jCardSim 2.2.2. The chaining path works on every card and reader, so it is the only one for now; extended length can be added in the same `send` method, since both read from the same buffers.

### Building the SUCI on the card

1. Check the state: the HN key is committed and SET\_SUPI is done (V2: also the integrity of the stored data).
2. `m` ← 32 bytes from the card RNG; `(K, c) ← kem.encaps(m)`. The library writes `c` into its existing 1,088-byte ciphertext buffer.
3. KDF: `SHA-256(K ‖ 00000001 ‖ c)` and `SHA-256(K ‖ 00000002 ‖ c)` give 64 bytes: AES key, ICB, MAC key. `MessageDigest.ALG_SHA_256` is native, so hashing `c` twice is fast. Each hash is one doFinal on a one-shot digest (MessageDigest.OneShot, Java Card 3.0.5) over K ‖ counter ‖ c, copied into the library’s free 1,152-byte r̂ workspace, so no hash state goes to NVM.
4. Encrypt the MSIN: one AES block of keystream. The applet uses ENCRYPT’s `ALG_AES_BLOCK_128_CBC_NOPAD` cipher; CBC of one block with a zero IV equals AES-ECB, so `AES(key, ICB)` needs no other algorithm. The card opens it as a one-shot cipher (Cipher.OneShot) for that one block and closes it. XOR the 5 MSIN bytes with the keystream.
5. MAC: HMAC-SHA-256 over the 5 encrypted bytes, keep 8 bytes. The software HMAC of `Sec.verifyHmac` becomes a shared helper, Hmac.compute, so V1 and V2 use the same code. It hashes pad ‖ message with one doFinal per hash, in the r̂ workspace. The V2 personalisation check over the 1,184-byte ek keeps a multi-part HMAC in Sec.
6. Wipe `m`, `K`, the 64 derived bytes and the keystream.
7. Mark the SUCI ready: header (8 B) ‖ `c` ‖ encrypted MSIN ‖ tag.

The header and the last 13 bytes are written around `c` at output time, so `c` is never copied: the SUCI is streamed from the ciphertext buffer and a 21-byte header-and-tail buffer.

### Precomputation and freshness

Encaps takes about 1.1 to 4.5 s on a card (see the KPIs), which the ME would otherwise wait for at every registration. The applet can therefore keep one SUCI ready:

- PREPARE\_SUCI computes the next SUCI. The ME sends it when idle, for example after a registration; no other command starts a computation, so ordinary commands never take seconds.
- GET IDENTITY returns the ready SUCI and marks it used: **a SUCI is never returned twice**, so two registrations can never be linked by a repeated SUCI.
- The ready SUCI holds no secret (only `c`, the encrypted MSIN and the tag), so it may survive a deselect. The ciphertext buffer becomes `CLEAR_ON_RESET` instead of `CLEAR_ON_DESELECT` in the SUCI build: same RAM, and the SUCI is lost only at a card reset. A variant keeps a copy in NVM (1,109 B) so it also survives power-off, at the cost of one NVM write per SUCI.
- If no SUCI is ready, GET IDENTITY computes one before answering.

### Memory

| Item | Kind | Size, measured | Note |
| --- | --- | --- | --- |
| HN public key `ek`, Â, H(ek) | NVM | 5,824 B (V2: + 48 B checksums) | Existing peer-key storage, unchanged |
| SUPI record (`Suci.supi`) | NVM | 12 B (V2: + 4 B checksum) | New, written by SET\_SUPI in one transaction |
| SUCI ready flag and read position (`Suci.st`) | RAM, clear on reset | 4 B | New |
| KDF output and keystream (`Suci.kdf`) | RAM, clear on deselect | 80 B | New; wiped after each SUCI |
| Header and tail of the SUCI (`Suci.io`) | RAM, clear on reset | 21 B | New |
| Ciphertext `c` | RAM, clear on reset | 1,088 B | Existing buffer, was clear on deselect |
| AES key | RAM, key object | 16 B | The existing session key object, reused and cleared after one block |
| Optional NVM copy of the SUCI | NVM | 1,109 B | Not built: survives-power-off variant |
| Optional second HN key, for key rollover | NVM | 5,824 B | Not built |

## V1 and V2: SUCI-specific security

PQ-SUCI comes in the same two builds as the applet: V1 (functional, for development and known-answer tests) and V2 (with the countermeasures of the catalogue). IDs in brackets refer to the countermeasure catalogue.

### What an attacker wants

| Asset | Threat | Consequence |
| --- | --- | --- |
| HN public key `ek` | Replace it with the attacker’s own key | Every later SUCI can be de-concealed by the attacker: privacy lost for good |
| `m`, `K` and the derived keys of one SUCI | Read them by side channel, or force known values by fault | That SUCI can be de-concealed |
| Randomness of `m` | Weak or repeated RNG output | SUCIs become linkable or predictable |
| Correct computation | Fault that skips the ML-KEM noise, the encryption or the MAC | The scheme output leaks the MSIN, or `m` from which the MSIN follows |
| Stored SUPI data | Change the MSIN, routing indicator or key id | Denial of service, or SUCIs routed to a wrong key |

A fault attack is the main card-specific risk: with the noise of ML-KEM skipped, `c` would reveal `m`, hence `K`, hence the MSIN, while the SUCI still looks valid to the ME. Output gating is therefore essential in V2.

### Countermeasures

| Countermeasure | V1 | V2 |
| --- | --- | --- |
| HN key loaded only with the issuer’s HMAC, then locked \[LG-03, SE-07, SE-08\] | plain load | yes (existing COMMIT\_EK and LOCK) |
| Integrity of Â and t̂ checked at every Encaps \[FI-06, SE-09\] | no | yes (existing checksums) |
| SET\_SUPI under the issuer’s HMAC, refused after LOCK \[SE-07\] | plain | yes |
| Integrity checksum of the stored SUPI data, checked before each SUCI \[FI-06\] | no | yes |
| RNG output check on `m` \[SE-05\] | no | yes (existing) |
| Shuffled NTT, random delays, control-flow counter in Encaps \[SC-08, SC-09, FI-03\] | no | yes (existing) |
| Control-flow counter extended over KDF, encryption, MAC and encoding \[FI-03\] | no | yes |
| Verify after compute: encrypted MSIN differs from the plain MSIN, and the tag is computed twice and compared \[FI-05, FI-02\] | no | yes |
| Output gating: GET IDENTITY releases the SUCI only if every check passed, otherwise answers with the attack status and counts the event \[FI-10, FI-09\] | no | yes |
| A SUCI is returned only once; a used SUCI is wiped \[SC-12\] | yes | yes |
| `m`, `K`, derived keys and keystream wiped after use \[SE-06, SC-12\] | yes | yes |
| AES and SHA-256 by the native, protected implementations \[SC-01\] | yes | yes |
| Deterministic SUCI command for known-answer tests (given `m`) \[LG-12\] | yes (debug) | absent |
| Uniform error status words \[LG-14\] | no | yes |

The design adds no new long-term secret to the card: the HN key is public, and the per-SUCI secrets live only during one computation. The protection effort therefore goes into the integrity of the HN key and SUPI data, the quality of `m`, and fault resistance up to the moment the SUCI leaves the card.

## Host side: SIDF emulator, host tool and tests

### Home network SIDF emulator (`src/host`)

**As built**, the SIDF is the class `org.pqc.host.Suci`, on plain JDK crypto (SHA-256, AES, HmacSHA256), with ML-KEM Decaps passed in as a function `c → K`. The same code then runs with BouncyCastle in `mlkem-host` and with the test oracle in jCardSim, without crossing the oracle’s class-loader boundary with anything but Strings. It:

- encodes the 12-byte SET\_SUPI record from MCC, MNC, MSIN, routing indicator and key id (TS 24.008 PLMN coding, BCD with F filler);
- parses the SUCI header (SUPI type, MCC/MNC, routing indicator, scheme identifier, key identifier);
- de-conceals: `K = Decaps(dk, c)`, X9.63 KDF with SHA-256, HMAC-SHA-256 tag check in constant time, AES-128-CTR decryption; returns the IMSI, or throws on a bad tag or an unknown scheme;
- builds the SUCI a card must return for a given (K, c), for the known-answer tests.

`SuciCheck` runs N rounds of GET IDENTITY and de-concealment on a card, like `Check` does for Encaps. Selecting `dk` by key identifier is left to the caller: the tool takes one key.

### Host tool (`src/host`)

| Command | What it does |
| --- | --- |
| `mlkem-host keygen PREFIX` | Existing: also serves as the home network key pair (`PREFIX.ek.hex`, `PREFIX.dk.hex`) |
| `mlkem-host perso --ek FILE --mcc 001 --mnc 01 --msin 0123456789 [--ri 0] [--key-id 1] [--lock]` | LOAD\_EK, COMMIT\_EK, SET\_SUPI, then LOCK (V2: with the issuer MACs). On V2 the SUPI must be set before LOCK, so this is the usual way |
| `mlkem-host suci-perso --mcc … --mnc … --msin …` | SET\_SUPI alone (V2: refused after LOCK) |
| `mlkem-host get-identity` | GET IDENTITY, with GET RESPONSE chaining; prints the SUCI in hex |
| `mlkem-host deconceal --dk FILE --suci HEX\|FILE` | SIDF only, no card: prints the IMSI and the header, or the rejection reason |
| `mlkem-host suci-check --dk FILE [--imsi DIGITS] [--runs N]` | N rounds of GET IDENTITY then de-concealment; checks the IMSI and that every SUCI differs, and reports the time per SUCI |

`MlkemCard` gains `setSupi`, `prepareSuci` and `getIdentity` (which hides the chaining). `scripts/card-test.sh` always runs the SUCI round on a real card: it personalises the test SUPI 001-01-0123456789 with the peer key, then runs `suci-check` after the Encaps check.

### Test plan (jCardSim, both builds)

All in `SuciTest` and `HostFlowTest`, run in both builds by `gradle check`. Result: 13 SUCI tests in each build (V1: 2 skipped as V2-only; V2: 1 skipped as V1-only) and 1 host-flow test, all passing.

| Test | Checks | Build |
| --- | --- | --- |
| KDF against an independent implementation | The X9.63 KDF matches BouncyCastle `KDF2BytesGenerator` with SHA-256 on random inputs, with and without SharedInfo. Replaces the TS 33.501 Annex C.4 check of the proposal: that test data was not reachable from the build environment, and Annex C.4 covers the ECDH profiles only | both |
| SUPI encoding | PLMN coding for 2- and 3-digit MNC, BCD and filler, bad input refused | both |
| Known answer | For 5 ACVP Encaps vectors, the SUCI from SUCI\_DET equals the one the host computes from the ACVP `K` and `c` | V1 |
| Round trip and unlinkability | 20 SUCIs de-concealed by the SIDF to the right IMSI; c, encrypted MSIN and tag all differ each time | both |
| Tampering | One changed bit in `c`, the encrypted MSIN or the tag is rejected by the SIDF; so is the wrong HN key | both |
| Single use | After a full read GET RESPONSE is refused; a partial read then GET IDENTITY gives a new SUCI | both |
| Chaining | Le 00, 255, 100 and 37, GET RESPONSE with CLA 00 and 80, and the exact `61xx` sequence | both |
| Precomputation | A prepared SUCI is the one returned, also after a reselect | both |
| Encaps interaction | ENCAPS discards a prepared SUCI; a SUCI ends the Encaps session | both |
| Command errors | No HN key or no SUPI: 6985; bad scheme or digit: 6A80; wrong length: 6700; wrong P1/P2: 6A86; CLA 00 only for GET RESPONSE | both |
| Personalisation | V2 needs the issuer MAC, refuses the V1 form and refuses after LOCK; SUCI\_DET absent | V2 |
| Corrupted SUPI in NVM | V2: 6FA0 before any output, attack counter + 1. V1: no check, it conceals the wrong identity | both |
| Error drops the SUCI | Any error between GET IDENTITY and GET RESPONSE discards the partly read SUCI (V2 from the start, V1 since the code review); a power cut drops it too | V2 |
| Host flow | `perso` with the SUPI, `suci-check`, `prepareSuci`, header fields; V2 refuses SET\_SUPI after LOCK | both |
| RAM and time | `RamUsageTest` runs 2 GET IDENTITY and finds no allocation after install; the time profile counts SET\_SUPI, GET IDENTITY and GET RESPONSE | both |

Faults on Â were already covered by the countermeasure tests; skipped encryption or MAC steps are covered by the V2 checks in code (control-flow counter, double tag, encrypted ≠ plain) but have no dedicated fault-injection test yet.

## Measured KPIs

Measured on the built applet with the same tools as before: `RamUsageTest` in jCardSim, `gradle stack` and `gradle time` on the CAP files, and the CAP components as loaded. The proposal’s estimates are kept in the last column for comparison. The time units are deterministic in V1, because the cost does not depend on the random values; V2 varies slightly with its shuffling.

| KPI | Before PQ-SUCI (V1 / V2) | With PQ-SUCI, measured (V1 / V2) | Estimated in the proposal |
| --- | --- | --- | --- |
| Loaded code | 12,720 B / 15,106 B | 14,426 B / 17,039 B (+1,706 B / +1,933 B) | +1.5 to 2.5 KB / +2 to 3 KB |
| Transient RAM | 3,905 B / 4,069 B | 4,010 B / 4,174 B (+105 B, +2.7 % / +2.6 %) | about 4,025 B / 4,190 B |
| Stack, worst case | 396 B / 404 B (Encaps) | 448 B / 458 B (PREPARE\_SUCI or GET IDENTITY, 10 frames) | about +32 B |
| NVM data | 5,824 B / 5,872 B + 32 B key | 5,836 B / 5,888 B + 32 B key (+12 B / +16 B) | +12 B / +18 B |
| ENCAPS, weighted units (slowest run) | 2,246,240 / 2,387,302 | 2,246,301 / 2,387,368 (+61 / +66) | unchanged |
| GET IDENTITY with computation, weighted units | – | 2,248,834 / 2,390,241 | Encaps + a few thousand |
| GET IDENTITY time at 2 / 1 / 0.5 M units/s | – | about 1.1 / 2.3 / 4.5 s (V1); 1.2 / 2.4 / 4.8 s (V2) | Encaps + under 0.1 s |
| SET\_SUPI, weighted units | – | 837 / 3,785 (V2: HMAC check, transaction) | – |
| The four GET RESPONSE, weighted units | – | 7,614 / 7,871 | – |
| APDU exchanges for one SUCI | – | 5 (255 B chunks) | 1 (extended length) or 5 |
| SUCI size on the air | Profile A: 53 B | 1,109 B (PQ-A) | 1,109 B |

The SUCI adds only 2,533 units (V1) and 2,873 units (V2) of bytecode to the Encaps it contains. The rest of the added work is native: SHA-256 over 2 × 1,124 B (about 36 compression blocks) for the KDF, one AES block and an HMAC over 5 bytes (4 more SHA-256 blocks). The time model counts each native call at a fixed cost, so it underestimates the two long hashes; at 10 to 50 µs per block on a card’s SHA-256 engine they add about 0.4 to 2 ms, still far below the Encaps time.

The RAM stays well inside the “current RAM + 10 %” budget used for the earlier optimisations, and V1 stays under its 4 KB target (4,010 B). The stack grows by about 52 B because the SUCI builder adds two call levels above Encaps. The code is inside the estimate. The card time is dominated by Encaps, which is why precomputation matters: with PREPARE\_SUCI sent while the ME is idle, the ME only waits for five APDU exchanges.

**After the code cleanup.** The table records PQ-SUCI as first measured. A later cleanup moved V2’s debug code (derandomised m, K export) into a V1-only class left out of the V2 CAP, and removed dead helpers. The review against the coding guidelines then added named constants, one error handler for both builds, in-order key loading and an install-time RAM check, and moved the Keccak sponge variables into RAM. The loaded code is now **14,698 B for V1 and 17,272 B for V2**; RAM is 4,018 B and 4,182 B, the stack about 446 B and 450 B. ENCAPS takes 2,233,633 units in V1 and at most 2,370,684 in V2; GET IDENTITY with computation about 2,236,331 and 2,374,457. V2 costs 6.1 % more than V1, and NVM is unchanged. These figures include the move to one-shot crypto objects: building and sending a SUCI writes no NVM, which NvmWriteTest checks store by store.

## Standards alignment and open points

### What already fits the standard

- **Proprietary scheme identifiers.** TS 33.501 reserves `0xC` to `0xF` for home-network proprietary schemes, so PQ-A and PQ-B can be used without changing the standard. Only the home network (SIDF) must understand them.
- **SUCI computed by the USIM.** When the USIM computes the SUCI, the ME only forwards it and does not need to know the scheme. A PQ scheme can therefore be rolled out through the card alone, on MEs that support USIM-computed SUCI.
- **Same symmetric pipeline as Profile A.** X9.63 KDF, AES-128-CTR and HMAC-SHA-256 with an 8-byte tag, so the SIDF change is limited to the key agreement.
- **NAS.** The 5GS mobile identity IE has a 2-byte length field, enough for 1.1 KB.

### Open points to settle before a field trial

| # | Open point | Why it matters | Proposed handling |
| --- | --- | --- | --- |
| 1 | Exact GET IDENTITY coding (P2 for the SUCI context, response data object) in the TS 31.102 release of the target MEs | The ME must recognise the response | Keep both in constants; check against the release and a real ME |
| 2 | ME handling of a 1.1 KB GET IDENTITY response (extended length or GET RESPONSE chaining) | An ME may assume a short SUCI | Test with target MEs; keep both transfer paths |
| 3 | Radio side: the Registration Request with a 1.1 KB SUCI is sent at initial access | Message size limits and segmentation on the uplink before security is set up | Check against the RRC specification and with the RAN vendor; measure in a lab network |
| 4 | Signalling of the scheme to the ME (the SUCI calculation information file and USIM service table of a real USIM) | Tells the ME to let the USIM compute the SUCI | Out of scope for the emulation; needed for a full USIM |
| 5 | Home network key rollover | The key identifier lets two keys coexist | One key in phase 1; a second slot (+5.8 KB NVM) if required |
| 6 | SUPI types other than IMSI (NAI) | A longer, variable identifier to encrypt | CTR handles any length; add after IMSI works |
| 7 | 3GPP standardisation of a PQ SUCI profile | A standard profile would replace the proprietary identifier | Follow the 3GPP SA3 work on post-quantum migration; this design can serve as input |
| 8 | KDF choice | X9.63 is kept for symmetry with Profile A; a SHA-3 or HKDF-based KDF is also possible | Keep X9.63 unless the standard work chooses otherwise |

## Development plan

Each step ends with the full suite green in both builds (`gradle check cap`), as for the earlier work. Status on 19 December 2026: S1 to S5 done in the simulator, S6 done except the run on a real card, S7 not started.

| Step | Work | Deliverable | Status |
| --- | --- | --- | --- |
| S1 | Host SIDF emulator and the symmetric pipeline (X9.63 KDF, AES-CTR, HMAC) | `Suci` in `src/host`, SUCI parser | Done. KDF checked against BouncyCastle; the Annex C.4 check is not done (test data not reachable) |
| S2 | SUCI builder on the card, V1 | `Suci` and `Hmac` in `src/main`: KDF, AES-CTR, shared HMAC helper, SUCI streamed around the ciphertext buffer; SUCI\_DET | Done: known-answer test on ACVP vectors, 20-SUCI round trip |
| S3 | Commands | GET IDENTITY, GET RESPONSE chaining, SET\_SUPI, PREPARE\_SUCI, single use | Done, chaining only: extended length not built |
| S4 | V2 hardening | SET\_SUPI under issuer MAC, SUPI checksum, control-flow counter over the SUCI path, verify after compute, output gating | Done; `checkV1Clean` passes |
| S5 | Measurements and docs | RAM, stack, time and code size; this document; README and code-structure guide | Done: measured KPIs above, inside the budget |
| S6 | Host tool and real card | `perso` with SUPI, `suci-perso`, `get-identity`, `deconceal`, `suci-check`; SUCI round in `card-test.sh` | Tool done and tested in the simulator; real-card run not done (no reader here) |
| S7 (option) | Extensions | PQ-B hybrid with P-256 ECDH; SUCI kept in NVM across power-off; second HN key slot; extended length | Not started |

S6 needs a reader and a card with int support, as listed in the build-from-scratch guide. The open points 1 to 3 (GET IDENTITY coding, long responses on the ME, radio message size) need a real ME and a lab network.
