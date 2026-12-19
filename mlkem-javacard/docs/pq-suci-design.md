# PQ-SUCI on Java Card: ML-KEM-768 SUCI with GET IDENTITY

Dec 19, 2026 · @Yannick COURQUIN

## Goal and scope

In 5G the subscriber’s permanent identity (SUPI, usually the IMSI) is never sent in clear over the radio. The UE sends a concealed form, the SUCI, encrypted under the home network’s public key with elliptic-curve ECIES. A large quantum computer would break that elliptic-curve step and reveal the SUPI from recorded traffic (“harvest now, decrypt later”).

This document proposes a **post-quantum SUCI (PQ-SUCI)** that replaces the ECIES key agreement with **ML-KEM-768** (FIPS 203), computed on the card by the existing Java Card library, and returned by an emulation of the standardised **GET IDENTITY** command.

The library already fits this use well: it encapsulates to one fixed peer key, and in a SUCI scheme the peer is always the same home network public key.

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
| Home network SIDF | A host emulator built on BouncyCastle ML-KEM (`src/oracle`) | HN private key `dk` |

The card side reuses the library unchanged: the home network key is the “fixed peer” that `registerPeer` checks and stores, with Â precomputed in NVM. Each SUCI is one `encaps` call with a fresh `m`, so two SUCIs of the same subscriber are unlinkable.

The new work on the card is around the library: building the SUCI (KDF, AES-CTR, HMAC, encoding) and the GET IDENTITY command.

## Card design

### Commands

The existing commands stay. The applet gains one standard command and two proprietary ones (CLA 0x80; INS values chosen to be free in the current applet):

| INS | Command | Data in | Data out | Notes |
| --- | --- | --- | --- | --- |
| 78 | GET IDENTITY | none; P1 = 00, P2 = SUCI identity context | SUCI (about 1,109 B) | Emulates TS 31.102 §7.5. Returns the precomputed SUCI if one is ready, otherwise computes it first |
| C0 | GET RESPONSE | none | Next part of the SUCI | Needed when the response does not fit one APDU (see below) |
| 16 | SET\_SUPI | MCC+MNC (3 B), routing indicator (2 B), MSIN in BCD (5 B), HN key identifier (1 B), scheme identifier (1 B) | none | Personalisation. V2: followed by an HMAC-SHA-256 under the issuer key, refused after LOCK |
| 7A | PREPARE\_SUCI | none | none | Optional: computes the next SUCI in advance, while the ME is idle |

The home network public key is loaded with the existing LOAD\_EK and COMMIT\_EK commands, so its checks (modulus check, Â precomputation, V2 issuer MAC) apply unchanged.

The exact P2 coding of the SUCI context and the response format of GET IDENTITY must follow the TS 31.102 release the target ME implements; the emulation keeps them in two constants so they can be aligned without touching the rest of the code.

### Sending a 1.1 KB response

A short APDU response carries at most 256 bytes, so the SUCI needs more than one exchange:

- **Extended length** (T=1, or contactless): if the platform supports `javacardx.apdu.ExtendedLength`, GET IDENTITY returns the whole SUCI at once (Le = 0x000000).
- **Otherwise** (T=0, short APDUs only): GET IDENTITY returns the first 256 bytes with status `61xx` (more data); the ME fetches the rest with GET RESPONSE, as it does for any long USIM response. The applet keeps the read position in a 2-byte transient counter.

Both paths read from the same buffer, so the build supports both.

### Building the SUCI on the card

1. Check the state: the HN key is committed and SET\_SUPI is done (V2: also the integrity of the stored data).
2. `m` ← 32 bytes from the card RNG; `(K, c) ← kem.encaps(m)`. The library writes `c` into its existing 1,088-byte ciphertext buffer.
3. KDF: `SHA-256(K ‖ 00000001 ‖ c)` and `SHA-256(K ‖ 00000002 ‖ c)` give 64 bytes: AES key, ICB, MAC key. `MessageDigest.ALG_SHA_256` is native, so hashing `c` twice is fast.
4. Encrypt the MSIN: one AES block of keystream. The applet already has an `ALG_AES_BLOCK_128_CBC_NOPAD` cipher; CBC of one block with a zero IV equals AES-ECB, so `AES(key, ICB)` needs no new Cipher object. XOR the 5 MSIN bytes with the keystream.
5. MAC: HMAC-SHA-256 over the 5 encrypted bytes, keep 8 bytes. The software HMAC of `Sec.verifyHmac` moves to a shared helper that computes a tag, so V1 and V2 use the same code.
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

| Item | Kind | Size | Note |
| --- | --- | --- | --- |
| HN public key `ek`, Â, H(ek) | NVM | 5,824 B | Existing peer-key storage, unchanged |
| SUPI data (MCC, MNC, routing indicator, MSIN, key id, scheme id) | NVM | 12 B (+ 6 B checksum in V2) | New |
| SUCI ready flag, read position | RAM | 3 B | New |
| KDF output and keystream | RAM | 80 B | New; wiped after each SUCI |
| Header and tail of the SUCI | RAM | 21 B | New |
| Ciphertext `c` | RAM | 1,088 B | Existing buffer, now CLEAR\_ON\_RESET |
| Optional NVM copy of the SUCI | NVM | 1,109 B | Only for the survives-power-off variant |
| Optional second HN key, for key rollover | NVM | 5,824 B | Only if two HN keys must be active at once |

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

### Home network SIDF emulator (`src/oracle`)

A new `SuciSidf` class next to `MlKemOracle`, on BouncyCastle and the JDK:

- parses the SUCI header (SUPI type, MCC/MNC, routing indicator, scheme identifier, key identifier) and selects the private key `dk` by key identifier;
- `K = ML-KEM.Decaps(dk, c)`, X9.63 KDF with SHA-256, HMAC-SHA-256 tag check in constant time, AES-128-CTR decryption;
- returns the SUPI (IMSI digits), or a rejection reason (unknown scheme, unknown key, bad tag).

It stays behind the existing class-loader boundary, so only Strings cross it, as for `MlKemOracle`.

### Host tool (`src/host`)

| New command | What it does |
| --- | --- |
| `mlkem-host keygen PREFIX` | Existing: also serves as the home network key pair (`PREFIX.ek.hex`, `PREFIX.dk.hex`) |
| `mlkem-host suci-perso --ek FILE --mcc 001 --mnc 01 --msin 0123456789 --ri 0 --key-id 1` | LOAD\_EK, COMMIT\_EK and SET\_SUPI (V2: with the issuer MACs) |
| `mlkem-host get-identity` | GET IDENTITY, with GET RESPONSE chaining when needed; prints the SUCI in hex |
| `mlkem-host deconceal --dk FILE --suci HEX` | SIDF emulation: prints the SUPI or the rejection reason |
| `mlkem-host suci-check --dk FILE --runs N` | N rounds of GET IDENTITY then de-concealment; checks the SUPI, that every SUCI differs, and reports the time per SUCI |

`MlkemCard` gets a `getIdentity()` method that hides the chaining, and `scripts/card-test.sh` gets a `--suci` option that runs the SUCI round on a real card.

### Test plan (jCardSim, both builds)

| Test | Checks | Build |
| --- | --- | --- |
| Symmetric part against the standard | The KDF, AES-CTR and HMAC pipeline reproduces the Profile A test data of TS 33.501 Annex C.4 when fed its shared secret | both |
| Known answer | With a given `m` (debug command) and an ACVP key, the SUCI equals the one computed on the host from the ACVP `K` and `c` | V1 |
| Round trip | 100 SUCIs from the card, each de-concealed by the SIDF to the right SUPI | both |
| Unlinkability | All SUCIs differ; only the header repeats | both |
| Tampering | Any changed byte in `c`, the encrypted MSIN or the tag is rejected by the SIDF | both |
| Single use | A precomputed SUCI is returned once; the next GET IDENTITY returns a new one | both |
| Long response | Extended-length and 61xx/GET RESPONSE paths give the same bytes; wrong offsets are refused | both |
| Personalisation | SET\_SUPI format checks; V2 needs the issuer MAC and refuses after LOCK | both / V2 |
| Fault simulation | Corrupted Â, corrupted SUPI data, skipped encryption or MAC: no SUCI leaves the card, the attack counter grows | V2 |
| Debug absent | The deterministic SUCI command does not exist | V2 |
| RAM and time | `RamUsageTest` and the time estimate cover the SUCI path | both |

## Estimated KPIs

The starting point is the applet as measured today (V1 / V2). The SUCI additions are **estimates** until the implementation is measured with the same tools (`RamUsageTest`, `gradle stack`, `gradle time`, CAP sizes).

| KPI | Today, measured (V1 / V2) | With PQ-SUCI, estimated (V1 / V2) | Basis of the estimate |
| --- | --- | --- | --- |
| Loaded code | 12,720 B / 15,106 B | +1.5 to 2.5 KB / +2 to 3 KB | SUCI builder, KDF, HMAC helper, 3 commands, chaining; V2 adds checks and gating |
| Transient RAM | 3,905 B / 4,069 B | about 4,025 B / 4,190 B (+3 %) | 80 B KDF and keystream, 21 B header and tail, 3 B state, 16 B AES key; `c` reuses the existing buffer |
| Stack | 396 B / 404 B | about +32 B | One more call level for the SUCI builder |
| NVM data | 5,824 B / 5,904 B | +12 B / +18 B | SUPI data, and its checksum in V2 |
| NVM, optional |  | +1,109 B; +5,824 B | SUCI kept across power-off; a second HN key for rollover |
| Time per SUCI at 2 / 1 / 0.5 M units/s | Encaps: 1.12 / 2.25 / 4.50 s and 1.20 / 2.40 / 4.79 s | Encaps + under 0.1 s | The added work is native SHA-256 over about 2.3 KB, one AES block and a short HMAC, plus a few thousand bytecode units of glue |
| Time seen by the ME with precomputation |  | about one APDU round trip per 256 B | The SUCI is ready before GET IDENTITY |
| APDU exchanges for one SUCI |  | 1 (extended length) or 5 (256 B chunks) | 1,109 B response |
| SUCI size on the air | Profile A: 53 B | 1,109 B (PQ-A), 1,142 B (PQ-B) | See the sizes table |

The RAM stays well inside the “current RAM + 10 %” budget used for the earlier optimisations. The card time is dominated by Encaps, which is why precomputation matters: with it, the ME only waits for the transfer of 1.1 KB.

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

Each step ends with the full suite green in both builds (`gradle check cap`), as for the earlier work.

| Step | Work | Deliverable | Done when |
| --- | --- | --- | --- |
| S1 | Host SIDF emulator and the symmetric pipeline (X9.63 KDF, AES-CTR, HMAC) | `SuciSidf` in `src/oracle`, SUCI parser | It reproduces the Profile A test data of TS 33.501 Annex C.4 from its shared secret |
| S2 | SUCI builder on the card, V1 | KDF, AES-CTR, shared HMAC helper, SUCI encoding around the ciphertext buffer; deterministic SUCI debug command | Known-answer test against ACVP-based expected SUCIs; 100-SUCI round trip through the SIDF |
| S3 | Commands | GET IDENTITY, GET RESPONSE chaining and extended length, SET\_SUPI, PREPARE\_SUCI, single use | Long-response, personalisation and single-use tests pass |
| S4 | V2 hardening | SET\_SUPI under issuer MAC, SUPI checksum, control-flow counter over the SUCI path, verify after compute, output gating | Fault-simulation tests: no SUCI leaves the card after any injected fault; `checkV1Clean` still passes |
| S5 | Measurements and docs | RAM, stack, time and code size of the SUCI path; this document updated with measured values; design doc, catalogue and slides updated | Measured KPIs inside the budget (RAM + 10 %) |
| S6 | Host tool and real card | `suci-perso`, `get-identity`, `deconceal`, `suci-check`; `card-test.sh --suci` | SUCI round trip on a real card through a PC/SC reader |
| S7 (option) | Extensions | PQ-B hybrid with P-256 ECDH; SUCI kept in NVM across power-off; second HN key slot | Same tests extended to the options |

S1 to S4 can be done fully in the simulator. S6 needs the reader and a card with int support, as listed in the build-from-scratch guide. The open points 1 to 3 (GET IDENTITY coding, long responses on the ME, radio message size) need a real ME and a lab network and are best checked in parallel with S3.
