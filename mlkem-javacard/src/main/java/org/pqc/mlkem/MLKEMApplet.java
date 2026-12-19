package org.pqc.mlkem;

import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.Util;
import javacard.security.AESKey;
import javacard.security.KeyBuilder;
import javacard.security.MessageDigest;
import javacardx.crypto.Cipher;

/**
 * Demonstration applet: ML-KEM-768 encapsulation to one registered peer key.
 *
 * <p>Commands (CLA 0x80):
 * <pre>
 * 10 LOAD_EK     P1P2 = offset, data = part of ek (1,184 B in total)
 * 12 COMMIT_EK   V1: no data. V2: data = HMAC-SHA-256(issuer key, ek), 32 B
 * 14 LOCK        V2 only: no more registration
 * 20 ENCAPS      fresh m from the RNG; K goes into the session key
 * 22 GET_CT      P1P2 = offset, Le = length: read the 1,088-byte ciphertext
 * 24 ENCAPS_DET  V1 debug only: data = m, 32 B
 * 26 GET_K       V1 debug only: returns K
 * 30 ENCRYPT     AES-128-CBC (zero IV) under the session key KDF(K), data = n x 16 B
 * 40 GET_INFO    version, state, attack counter
 *
 * PQ-SUCI (profile PQ-A, see {@link Suci}):
 * 16 SET_SUPI      data = MCC/MNC (3) || RI (2) || MSIN BCD (5) || HN key id || scheme 0x0C;
 *                  V2: followed by HMAC-SHA-256(issuer key, those 12 bytes), refused after LOCK
 * 78 GET IDENTITY  P1 = 00, P2 = 01 (SUCI): returns the 1,109-byte SUCI, first part + 61xx
 * C0 GET RESPONSE  CLA 00 or 80: next part of the SUCI
 * 7A PREPARE_SUCI  computes the next SUCI ahead of GET IDENTITY
 * 7C SUCI_DET      V1 debug only: data = m, 32 B; prepares a deterministic SUCI
 * </pre>
 *
 * <p>V2 adds, by catalogue ID: authenticated registration [LG-03, SE-07], a one-way
 * life cycle [LG-05, SE-08], strict parsing [LG-01], K never output [SE-03],
 * session key in a Key object [SE-02], output gating [FI-10], hardened state
 * values [FI-01], attack counter and self-termination [FI-09], exception
 * hygiene with wipe [FI-12, SC-12] and an RNG check [SE-05].
 */
public final class MLKEMApplet extends Applet {

    static final byte CLA = (byte) 0x80;
    static final byte INS_LOAD_EK = (byte) 0x10;
    static final byte INS_COMMIT_EK = (byte) 0x12;
    static final byte INS_LOCK = (byte) 0x14;
    static final byte INS_ENCAPS = (byte) 0x20;
    static final byte INS_GET_CT = (byte) 0x22;
    static final byte INS_ENCAPS_DET = (byte) 0x24;
    static final byte INS_GET_K = (byte) 0x26;
    static final byte INS_ENCRYPT = (byte) 0x30;
    static final byte INS_GET_INFO = (byte) 0x40;
    static final byte INS_SET_SUPI = (byte) 0x16;
    static final byte INS_GET_IDENTITY = (byte) 0x78;
    static final byte INS_PREPARE_SUCI = (byte) 0x7A;
    static final byte INS_SUCI_DET = (byte) 0x7C;
    static final byte INS_GET_RESPONSE = (byte) 0xC0;
    /** GET IDENTITY P2: identity context SUCI. */
    static final byte ID_SUCI = (byte) 0x01;

    /** Life-cycle states, hardened values [FI-01]. */
    static final short ST_INSTALLED = (short) 0x1E87;
    static final short ST_PERSONALISED = (short) 0x2D96;
    static final short ST_LOCKED = (short) 0x4BB4;
    static final short ST_TERMINATED = (short) 0x7887;

    static final short HMAC_LEN = (short) 32;
    /** Largest response segment on a short APDU (GET_CT, GET IDENTITY, GET RESPONSE). */
    static final short CHUNK_MAX = (short) 255;
    /** Largest ENCRYPT input: 15 AES blocks, so that the output fits one short response. */
    static final short ENCRYPT_MAX = (short) 240;
    /** AES block size. */
    static final short AES_BLOCK = (short) 16;
    /** GET_INFO response: version (1), life cycle (2), attack counter (2). */
    static final short INFO_LEN = (short) 5;

    /** mk: m [0..31] then K [32..63]. */
    static final short MK_LEN = (short) (MLKEM768.M_LEN + MLKEM768.K_LEN);
    /** KDF and HMAC working space: HMAC key block (64), two 32-byte digests. */
    static final short SCRATCH_LEN = (short) 128;
    /** Offset in scratch of the session-key digest. */
    static final short SCRATCH_DIGEST = (short) 64;
    static final short FLAGS_LEN = (short) 1;

    /** Transient RAM the applet allocates, cleared on deselect and on reset [JC-08, MEM-01]. */
    static final short RAM_DESELECT = (short) (MLKEM768.RHAT_LEN + MLKEM768.BLK_LEN + MLKEM768.G_LEN
            + 2 * Poly.N * 2 + 2 * Keccak.STATE_LEN + MK_LEN + SCRATCH_LEN + FLAGS_LEN + Suci.KDF_LEN
            + (Config.HARDENED ? 2 * MLKEM768.STATE_LEN + MLKEM768.RND_LEN : 0));
    static final short RAM_RESET = (short) (MLKEM768.CT_LEN + Suci.IO_LEN + 2 * Suci.ST_LEN);

    // persistent
    private final byte[] ek;
    private final byte[] ahat;
    private final short[] chk;
    private final MLKEM768 kem;
    private final Suci suci;
    private short lifeCycle;
    private short attackCount;
    private short loaded;               // bytes of ek received in order since the last LOAD_EK at 0
    private final AESKey issuerKey;     // V2: 32-byte HMAC key, kept in a Key object [SE-02]
    /** V2: digest for the personalisation HMAC checks only; null in V1. The other paths use one-shot objects. */
    private final MessageDigest sha256;

    // transient
    private final byte[] mk;            // m (32 B) and K (32 B)
    private final byte[] scratch;       // KDF and HMAC working space
    private final byte[] flags;         // [0] = an Encaps has completed
    private final AESKey sessionKey;

    private MLKEMApplet(byte[] bArray, short bOffset, byte bLength) {
        // fail the install, not a later command, when the card has too little RAM [JC-08]
        if (JCSystem.getAvailableMemory(JCSystem.MEMORY_TYPE_TRANSIENT_DESELECT) < RAM_DESELECT
                || JCSystem.getAvailableMemory(JCSystem.MEMORY_TYPE_TRANSIENT_RESET) < RAM_RESET) {
            ISOException.throwIt(ISO7816.SW_FILE_FULL);
        }
        ek = new byte[MLKEM768.EK_LEN];
        ahat = new byte[MLKEM768.AHAT_LEN];
        chk = Config.HARDENED ? new short[MLKEM768.CHK_LEN] : null;   // V2 matrix checksums
        byte[] hek = new byte[MLKEM768.K_LEN];

        // clear on reset, not on deselect: a prepared SUCI survives a reselect (deselect() wipes
        // the ciphertext when no SUCI is waiting)
        byte[] ct = JCSystem.makeTransientByteArray(MLKEM768.CT_LEN, JCSystem.CLEAR_ON_RESET);
        byte[] rhat = JCSystem.makeTransientByteArray(MLKEM768.RHAT_LEN, JCSystem.CLEAR_ON_DESELECT);
        byte[] blk = JCSystem.makeTransientByteArray(MLKEM768.BLK_LEN, JCSystem.CLEAR_ON_DESELECT);
        byte[] g = JCSystem.makeTransientByteArray(MLKEM768.G_LEN, JCSystem.CLEAR_ON_DESELECT);
        short[] acc = JCSystem.makeTransientShortArray(Poly.N, JCSystem.CLEAR_ON_DESELECT);
        short[] work = JCSystem.makeTransientShortArray(Poly.N, JCSystem.CLEAR_ON_DESELECT);
        short[] keccak = JCSystem.makeTransientShortArray(Keccak.STATE_LEN, JCSystem.CLEAR_ON_DESELECT);
        short[] state = null;
        byte[] rnd = null;
        if (Config.HARDENED) {
            state = JCSystem.makeTransientShortArray(Sec.STATE_LEN, JCSystem.CLEAR_ON_DESELECT);
            rnd = JCSystem.makeTransientByteArray(MLKEM768.RND_LEN, JCSystem.CLEAR_ON_DESELECT);
        }
        mk = JCSystem.makeTransientByteArray(MK_LEN, JCSystem.CLEAR_ON_DESELECT);
        scratch = JCSystem.makeTransientByteArray(SCRATCH_LEN, JCSystem.CLEAR_ON_DESELECT);
        flags = JCSystem.makeTransientByteArray(FLAGS_LEN, JCSystem.CLEAR_ON_DESELECT);

        // no persistent Cipher or RandomData, and in V1 no persistent digest: ENCAPS, ENCRYPT and
        // the PQ-SUCI commands use one-shot objects (Java Card 3.0.5) and write no NVM [PERF-09]
        sha256 = Config.HARDENED ? MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false) : null;
        sessionKey = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES_TRANSIENT_DESELECT,
                KeyBuilder.LENGTH_AES_128, false);

        kem = new MLKEM768(ek, hek, ahat, chk, ct, rhat, blk, g, rnd, acc, work, keccak, state);
        suci = new Suci(kem, sessionKey, scratch);

        if (Config.HARDENED) {
            // install parameters: the 32-byte issuer HMAC key in the application data
            short p = bOffset;
            p += (short) (1 + bArray[p]);           // instance AID
            p += (short) (1 + bArray[p]);           // privileges
            short dataLen = (short) (bArray[p] & 0xFF);
            p++;
            // GlobalPlatform INSTALL [for install] puts the key in the C9 application parameters;
            // some cards pass the C9 value, others the whole C9 TLV: accept both forms
            if (dataLen == (short) (HMAC_LEN + 2) && bArray[p] == (byte) 0xC9
                    && bArray[(short) (p + 1)] == (byte) HMAC_LEN) {
                p += 2;
                dataLen = HMAC_LEN;
            }
            if (dataLen != HMAC_LEN) {
                ISOException.throwIt(ISO7816.SW_WRONG_DATA);
            }
            issuerKey = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES, KeyBuilder.LENGTH_AES_256, false);
            issuerKey.setKey(bArray, p);
        } else {
            issuerKey = null;
        }
        lifeCycle = ST_INSTALLED;
    }

    public static void install(byte[] bArray, short bOffset, byte bLength) {
        new MLKEMApplet(bArray, bOffset, bLength).register(bArray, (short) (bOffset + 1), bArray[bOffset]);
    }

    public void deselect() {
        if (suci.ready()) {
            kem.wipeSecrets();      // keep the ciphertext of the waiting SUCI
        } else {
            kem.wipe();
        }
        Util.arrayFillNonAtomic(mk, (short) 0, MK_LEN, (byte) 0);
    }

    /**
     * One exception handler for every command, in both builds [ROB-05]: on any error the
     * session is wiped and one status word is returned. Unexpected runtime exceptions all
     * become 6F00 [ROB-06]. In V2 a detected attack is counted before anything else [JC-07].
     */
    public void process(APDU apdu) {
        if (selectingApplet()) {
            return;
        }
        short sw = ISO7816.SW_NO_ERROR;
        try {
            dispatch(apdu);
        } catch (ISOException e) {
            sw = e.getReason();
        } catch (RuntimeException e) {
            sw = ISO7816.SW_UNKNOWN;
        }
        if (sw == ISO7816.SW_NO_ERROR) {
            return;
        }
        if ((short) (sw & (short) 0xFF00) == ISO7816.SW_BYTES_REMAINING_00) {
            ISOException.throwIt(sw);     // more SUCI bytes for GET RESPONSE: not an error
        }
        if (Config.HARDENED) {
            if (sw == Sec.SW_ATTACK) {
                // attack response [FI-09]: counted before anything else, terminate after
                // Config.MAX_ATTACKS events; inline, so that V1 carries no method for it
                JCSystem.beginTransaction();
                attackCount++;
                if (attackCount >= Config.MAX_ATTACKS) {
                    lifeCycle = ST_TERMINATED;
                }
                JCSystem.commitTransaction();
                if (lifeCycle == ST_TERMINATED) {
                    issuerKey.clearKey();
                    Util.arrayFillNonAtomic(ahat, (short) 0, MLKEM768.AHAT_LEN, (byte) 0);
                }
            }
        }
        wipeSession();
        ISOException.throwIt(sw);
    }

    /** Ends the session: SUCI, workspace, m and K, scratch and session key [SEC-04]. */
    private void wipeSession() {
        suci.drop();
        kem.wipe();
        Util.arrayFillNonAtomic(mk, (short) 0, MK_LEN, (byte) 0);
        Util.arrayFillNonAtomic(scratch, (short) 0, SCRATCH_LEN, (byte) 0);
        sessionKey.clearKey();
        flags[0] = 0;
    }

    private void dispatch(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        byte ins = buf[ISO7816.OFFSET_INS];
        // GET RESPONSE is an interindustry command: CLA 00 as well as 80
        if (buf[ISO7816.OFFSET_CLA] != CLA && !(ins == INS_GET_RESPONSE && buf[ISO7816.OFFSET_CLA] == 0)) {
            ISOException.throwIt(ISO7816.SW_CLA_NOT_SUPPORTED);
        }
        if (Config.HARDENED && lifeCycle == ST_TERMINATED && ins != INS_GET_INFO) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        switch (ins) {
            case INS_LOAD_EK:
                loadEk(apdu);
                return;
            case INS_COMMIT_EK:
                commitEk(apdu);
                return;
            case INS_ENCAPS:
                encaps(apdu, false);
                return;
            case INS_GET_CT:
                getCt(apdu);
                return;
            case INS_ENCRYPT:
                encrypt(apdu);
                return;
            case INS_GET_INFO:
                getInfo(apdu);
                return;
            case INS_SET_SUPI:
                setSupi(apdu);
                return;
            case INS_GET_IDENTITY:
                getIdentity(apdu);
                return;
            case INS_GET_RESPONSE:
                getResponse(apdu);
                return;
            case INS_PREPARE_SUCI:
                prepareSuci(apdu, false);
                return;
            case INS_SUCI_DET:
                if (!Config.HARDENED) {
                    prepareSuci(apdu, true);  // debug command, compiled out of V2 [LG-12]
                    return;
                }
                break;
            case INS_LOCK:
                if (Config.HARDENED) {
                    // personalisation ends, registration is refused from now on [LG-05]; inline,
                    // so that V1 carries no method for it [BLD-06]
                    if (buf[ISO7816.OFFSET_P1] != 0 || buf[ISO7816.OFFSET_P2] != 0) {
                        ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
                    }
                    if (apdu.setIncomingAndReceive() != 0) {
                        ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
                    }
                    Sec.requireState(lifeCycle, ST_PERSONALISED, ST_PERSONALISED);
                    JCSystem.beginTransaction();
                    lifeCycle = ST_LOCKED;
                    JCSystem.commitTransaction();
                    return;
                }
                break;
            case INS_ENCAPS_DET:
                if (!Config.HARDENED) {
                    encaps(apdu, true);   // debug command, compiled out of V2 [LG-12]
                    return;
                }
                break;
            case INS_GET_K:
                if (!Config.HARDENED) {
                    Debug.getK(apdu, flags[0], mk);   // debug command, V1 only [SE-03]
                    return;
                }
                break;
            default:
                break;
        }
        ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
    }

    // ------------------------------------------------------------ commands

    private void loadEk(APDU apdu) {
        if (Config.HARDENED) {
            Sec.requireState(lifeCycle, ST_INSTALLED, ST_PERSONALISED);
        }
        byte[] buf = apdu.getBuffer();
        short off = Util.getShort(buf, ISO7816.OFFSET_P1);
        short len = apdu.setIncomingAndReceive();
        short lc = (short) (buf[ISO7816.OFFSET_LC] & 0xFF);
        // strict bounds [LG-01, LG-15]: checked before any short addition can wrap
        if (len != lc || len == 0 || off < 0 || off > MLKEM768.EK_LEN
                || len > (short) (MLKEM768.EK_LEN - off)) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (off == 0) {
            // a new key invalidates the slot until COMMIT_EK succeeds
            JCSystem.beginTransaction();
            lifeCycle = ST_INSTALLED;
            loaded = 0;
            JCSystem.commitTransaction();
            flags[0] = 0;
            suci.drop();
        } else if (lifeCycle != ST_INSTALLED || off != loaded) {
            // parts arrive in order, after a LOAD_EK at offset 0 [ROB-04]
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        // not atomic: the slot is invalid (ST_INSTALLED) until COMMIT_EK, so a torn write
        // is never used [JC-05, JC-06]
        Util.arrayCopyNonAtomic(buf, ISO7816.OFFSET_CDATA, ek, off, len);
        loaded = (short) (off + len);   // written last: a torn part is sent again [JC-06]
    }

    private void commitEk(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (buf[ISO7816.OFFSET_P1] != 0 || buf[ISO7816.OFFSET_P2] != 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        if (Config.HARDENED) {
            Sec.requireState(lifeCycle, ST_INSTALLED, ST_INSTALLED);
            if (len != HMAC_LEN || (short) (buf[ISO7816.OFFSET_LC] & 0xFF) != HMAC_LEN) {
                ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
            }
        } else if (len != 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (lifeCycle != ST_INSTALLED || loaded != MLKEM768.EK_LEN) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);   // the whole key first [ROB-04]
        }
        if (Config.HARDENED) {
            Sec.verifyHmac(issuerKey, sha256, scratch, ek, MLKEM768.EK_LEN, buf, ISO7816.OFFSET_CDATA);
        }
        if (!kem.registerPeer()) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        JCSystem.beginTransaction();
        lifeCycle = ST_PERSONALISED;      // slot becomes valid last, atomically [LG-06]
        JCSystem.commitTransaction();
    }

    private void encaps(APDU apdu, boolean deterministic) {
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (buf[ISO7816.OFFSET_P1] != 0 || buf[ISO7816.OFFSET_P2] != 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        if (Config.HARDENED) {
            Sec.requireState(lifeCycle, ST_PERSONALISED, ST_LOCKED);
        } else if (lifeCycle != ST_PERSONALISED) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        flags[0] = 0;
        suci.drop();                      // the ciphertext buffer is reused: a waiting SUCI is lost
        drawM(buf, len, deterministic);

        kem.encaps(mk, (short) 0, mk, MLKEM768.M_LEN);

        // session key = first 16 bytes of SHA-256(K || 0x01); K itself is never output
        Util.arrayCopyNonAtomic(mk, MLKEM768.M_LEN, scratch, (short) 0, MLKEM768.K_LEN);
        scratch[MLKEM768.K_LEN] = (byte) 0x01;
        Hmac.sha256(scratch, (short) 0, (short) (MLKEM768.K_LEN + 1), scratch, SCRATCH_DIGEST);
        sessionKey.setKey(scratch, SCRATCH_DIGEST);
        Util.arrayFillNonAtomic(scratch, (short) 0, SCRATCH_LEN, (byte) 0);
        Util.arrayFillNonAtomic(mk, (short) 0, MLKEM768.M_LEN, (byte) 0);          // m
        if (Config.HARDENED) {
            Util.arrayFillNonAtomic(mk, MLKEM768.M_LEN, MLKEM768.K_LEN, (byte) 0); // K [SE-06]
        }
        flags[0] = 1;
    }

    /**
     * m into mk[0..31]: from the RNG, or in V1 from the command data (debug). In V2
     * {@code !Config.HARDENED && deterministic} is false at compile time: javac drops that
     * branch, so no V2 code takes m from the command [LG-12].
     */
    private void drawM(byte[] buf, short len, boolean deterministic) {
        if (!Config.HARDENED && deterministic) {
            Debug.takeM(buf, len, mk);
        } else {
            if (len != 0) {
                ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
            }
            Util.arrayFillNonAtomic(mk, (short) 0, MLKEM768.M_LEN, (byte) 0);
            MLKEM768.random(mk, (short) 0, MLKEM768.M_LEN);
            if (Config.HARDENED) {
                Sec.checkRandom(mk, (short) 0, MLKEM768.M_LEN);
            }
        }
    }

    // ------------------------------------------------------------ PQ-SUCI

    private void setSupi(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (buf[ISO7816.OFFSET_P1] != 0 || buf[ISO7816.OFFSET_P2] != 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        short want = Config.HARDENED ? (short) (Suci.SUPI_LEN + HMAC_LEN) : Suci.SUPI_LEN;
        if (len != want || (short) (buf[ISO7816.OFFSET_LC] & 0xFF) != want) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (Config.HARDENED) {
            // personalisation only, before LOCK, under the issuer key [LG-03, LG-05]
            Sec.requireState(lifeCycle, ST_INSTALLED, ST_PERSONALISED);
            Util.arrayCopyNonAtomic(buf, ISO7816.OFFSET_CDATA, mk, (short) 0, Suci.SUPI_LEN);
            Sec.verifyHmac(issuerKey, sha256, scratch, mk, Suci.SUPI_LEN, buf,
                    (short) (ISO7816.OFFSET_CDATA + Suci.SUPI_LEN));
            Util.arrayFillNonAtomic(mk, (short) 0, Suci.SUPI_LEN, (byte) 0);
        }
        flags[0] = 0;
        suci.setSupi(buf, ISO7816.OFFSET_CDATA);
    }

    /** A SUCI needs a registered peer key and a SUPI. */
    private void requireSuci() {
        if (Config.HARDENED) {
            Sec.requireState(lifeCycle, ST_PERSONALISED, ST_LOCKED);
        } else if (lifeCycle != ST_PERSONALISED) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        if (!suci.hasSupi()) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
    }

    private void newSuci(byte[] buf, short len, boolean deterministic) {
        flags[0] = 0;                     // the Encaps session, if any, ends here
        suci.drop();
        drawM(buf, len, deterministic);
        suci.build(mk);
    }

    private void prepareSuci(APDU apdu, boolean deterministic) {
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (buf[ISO7816.OFFSET_P1] != 0 || buf[ISO7816.OFFSET_P2] != 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        requireSuci();
        newSuci(buf, len, deterministic);
    }

    private void getIdentity(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        // case 2 command: P3 is Le
        if (buf[ISO7816.OFFSET_P1] != 0 || buf[ISO7816.OFFSET_P2] != ID_SUCI) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        requireSuci();
        if (!suci.fresh()) {
            newSuci(buf, (short) 0, false);   // none prepared, or one partly read: a new one
        }
        suci.send(apdu);
    }

    private void getResponse(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        if (buf[ISO7816.OFFSET_P1] != 0 || buf[ISO7816.OFFSET_P2] != 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        if (!suci.pending()) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        suci.send(apdu);
    }

    // ------------------------------------------------------------ session

    private void getCt(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        if (flags[0] != 1) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        if (Config.HARDENED) {
            Sec.checkTrue(kem.state[Sec.GATE]);        // ciphertext released only after all checks [FI-10]
        }
        short off = Util.getShort(buf, ISO7816.OFFSET_P1);
        short le = apdu.setOutgoing();
        if (off < 0 || off >= MLKEM768.CT_LEN || le == 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        // send min(Le, bytes left, 255): Le = 00 means 256 on a short APDU
        short n = (short) (MLKEM768.CT_LEN - off);
        if (le < n) {
            n = le;
        }
        if (n > CHUNK_MAX) {
            n = CHUNK_MAX;
        }
        apdu.setOutgoingLength(n);
        apdu.sendBytesLong(kem.ciphertext(), off, n);
    }

    private void encrypt(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (buf[ISO7816.OFFSET_P1] != 0 || buf[ISO7816.OFFSET_P2] != 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        if (len == 0 || (short) (len & (short) (AES_BLOCK - 1)) != 0 || len > ENCRYPT_MAX) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (flags[0] != 1 || !sessionKey.isInitialized()) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        short out;
        Cipher.OneShot aes = Cipher.OneShot.open(Cipher.CIPHER_AES_CBC, Cipher.PAD_NOPAD);
        try {
            aes.init(sessionKey, Cipher.MODE_ENCRYPT);
            out = aes.doFinal(buf, ISO7816.OFFSET_CDATA, len, buf, (short) 0);
        } finally {
            aes.close();
        }
        apdu.setOutgoingAndSend((short) 0, out);
    }

    private void getInfo(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        // case 2 command: P3 is Le, so no data is received
        if (buf[ISO7816.OFFSET_P1] != 0 || buf[ISO7816.OFFSET_P2] != 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        buf[0] = Config.VERSION;
        Util.setShort(buf, (short) 1, lifeCycle);
        Util.setShort(buf, (short) 3, attackCount);
        apdu.setOutgoingAndSend((short) 0, INFO_LEN);
    }
}
