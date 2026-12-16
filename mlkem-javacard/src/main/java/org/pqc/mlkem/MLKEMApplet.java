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
import javacard.security.RandomData;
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

    /** Life-cycle states, hardened values [FI-01]. */
    static final short ST_INSTALLED = (short) 0x1E87;
    static final short ST_PERSONALISED = (short) 0x2D96;
    static final short ST_LOCKED = (short) 0x4BB4;
    static final short ST_TERMINATED = (short) 0x7887;

    static final short HMAC_LEN = (short) 32;
    static final short CHUNK_MAX = (short) 255;

    // persistent
    private final byte[] ek;
    private final byte[] ahat;
    private final short[] chk;
    private final MLKEM768 kem;
    private short lifeCycle;
    private short attackCount;
    private final AESKey issuerKey;     // V2: 32-byte HMAC key, kept in a Key object [SE-02]

    // transient
    private final byte[] mk;            // m (32 B) and K (32 B)
    private final byte[] scratch;       // KDF and HMAC working space
    private final byte[] flags;         // [0] = an Encaps has completed
    private final AESKey sessionKey;
    private final Cipher aes;
    private final MessageDigest sha256;
    private final RandomData rng;

    private MLKEMApplet(byte[] bArray, short bOffset, byte bLength) {
        ek = new byte[MLKEM768.EK_LEN];
        ahat = new byte[MLKEM768.AHAT_LEN];
        chk = new short[MLKEM768.CHK_LEN];
        byte[] hek = new byte[MLKEM768.K_LEN];

        byte[] ct = JCSystem.makeTransientByteArray(MLKEM768.CT_LEN, JCSystem.CLEAR_ON_DESELECT);
        byte[] rhat = JCSystem.makeTransientByteArray(MLKEM768.RHAT_LEN, JCSystem.CLEAR_ON_DESELECT);
        byte[] blk = JCSystem.makeTransientByteArray(MLKEM768.BLK_LEN, JCSystem.CLEAR_ON_DESELECT);
        byte[] g = JCSystem.makeTransientByteArray(MLKEM768.G_LEN, JCSystem.CLEAR_ON_DESELECT);
        short[] acc = JCSystem.makeTransientShortArray(Poly.N, JCSystem.CLEAR_ON_DESELECT);
        short[] work = JCSystem.makeTransientShortArray(Poly.N, JCSystem.CLEAR_ON_DESELECT);
        short[] keccak = JCSystem.makeTransientShortArray((short) 100, JCSystem.CLEAR_ON_DESELECT);
        short[] state = JCSystem.makeTransientShortArray(Sec.STATE_LEN, JCSystem.CLEAR_ON_DESELECT);
        byte[] rnd = null;
        if (Config.HARDENED) {
            rnd = JCSystem.makeTransientByteArray(MLKEM768.RND_LEN, JCSystem.CLEAR_ON_DESELECT);
        }
        mk = JCSystem.makeTransientByteArray((short) 64, JCSystem.CLEAR_ON_DESELECT);
        scratch = JCSystem.makeTransientByteArray((short) 128, JCSystem.CLEAR_ON_DESELECT);
        flags = JCSystem.makeTransientByteArray((short) 1, JCSystem.CLEAR_ON_DESELECT);

        rng = RandomData.getInstance(RandomData.ALG_SECURE_RANDOM);
        sha256 = MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false);
        aes = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_CBC_NOPAD, false);
        sessionKey = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES_TRANSIENT_DESELECT,
                KeyBuilder.LENGTH_AES_128, false);

        kem = new MLKEM768(ek, hek, ahat, chk, ct, rhat, blk, g, rnd, acc, work, keccak, state,
                Config.HARDENED ? rng : null);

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
        kem.wipe();
        Util.arrayFillNonAtomic(mk, (short) 0, (short) 64, (byte) 0);
    }

    public void process(APDU apdu) {
        if (selectingApplet()) {
            return;
        }
        if (!Config.HARDENED) {
            dispatch(apdu);
            return;
        }
        try {
            dispatch(apdu);
        } catch (ISOException e) {
            short sw = e.getReason();
            if (sw == Sec.SW_ATTACK) {
                onAttack();
            }
            if (sw != ISO7816.SW_NO_ERROR) {
                wipeSession();
            }
            ISOException.throwIt(sw);
        } catch (RuntimeException e) {
            // any other failure: wipe, then answer with one fixed status word [FI-12, LG-14]
            wipeSession();
            ISOException.throwIt(ISO7816.SW_UNKNOWN);
        }
    }

    private void dispatch(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        if (buf[ISO7816.OFFSET_CLA] != CLA) {
            ISOException.throwIt(ISO7816.SW_CLA_NOT_SUPPORTED);
        }
        byte ins = buf[ISO7816.OFFSET_INS];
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
            case INS_LOCK:
                if (Config.HARDENED) {
                    lock(apdu);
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
                    getK(apdu);           // debug command, compiled out of V2 [SE-03]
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
            requireState(ST_INSTALLED, ST_PERSONALISED);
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
            JCSystem.commitTransaction();
            flags[0] = 0;
            kem.wipe();
        }
        Util.arrayCopy(buf, ISO7816.OFFSET_CDATA, ek, off, len);
    }

    private void commitEk(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (buf[ISO7816.OFFSET_P1] != 0 || buf[ISO7816.OFFSET_P2] != 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        if (Config.HARDENED) {
            requireState(ST_INSTALLED, ST_INSTALLED);
            if (len != HMAC_LEN || (short) (buf[ISO7816.OFFSET_LC] & 0xFF) != HMAC_LEN) {
                ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
            }
            verifyIssuerMac(buf, ISO7816.OFFSET_CDATA);
        } else if (len != 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (!kem.registerPeer()) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        JCSystem.beginTransaction();
        lifeCycle = ST_PERSONALISED;      // slot becomes valid last, atomically [LG-06]
        JCSystem.commitTransaction();
    }

    private void lock(APDU apdu) {
        checkNoData(apdu);
        requireState(ST_PERSONALISED, ST_PERSONALISED);
        JCSystem.beginTransaction();
        lifeCycle = ST_LOCKED;
        JCSystem.commitTransaction();
    }

    private void encaps(APDU apdu, boolean deterministic) {
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (buf[ISO7816.OFFSET_P1] != 0 || buf[ISO7816.OFFSET_P2] != 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        if (Config.HARDENED) {
            requireState(ST_PERSONALISED, ST_LOCKED);
        } else if (lifeCycle != ST_PERSONALISED) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        flags[0] = 0;
        if (deterministic) {
            if (len != MLKEM768.M_LEN) {
                ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
            }
            Util.arrayCopyNonAtomic(buf, ISO7816.OFFSET_CDATA, mk, (short) 0, MLKEM768.M_LEN);
        } else {
            if (len != 0) {
                ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
            }
            Util.arrayFillNonAtomic(mk, (short) 0, MLKEM768.M_LEN, (byte) 0);
            rng.generateData(mk, (short) 0, MLKEM768.M_LEN);
            if (Config.HARDENED) {
                checkRandom();
            }
        }

        kem.encaps(mk, (short) 0, mk, MLKEM768.M_LEN);

        // session key = first 16 bytes of SHA-256(K || 0x01); K itself is never output
        Util.arrayCopyNonAtomic(mk, MLKEM768.M_LEN, scratch, (short) 0, MLKEM768.K_LEN);
        scratch[MLKEM768.K_LEN] = (byte) 0x01;
        sha256.doFinal(scratch, (short) 0, (short) (MLKEM768.K_LEN + 1), scratch, (short) 64);
        sessionKey.setKey(scratch, (short) 64);
        Util.arrayFillNonAtomic(scratch, (short) 0, (short) 128, (byte) 0);
        Util.arrayFillNonAtomic(mk, (short) 0, MLKEM768.M_LEN, (byte) 0);          // m
        if (Config.HARDENED) {
            Util.arrayFillNonAtomic(mk, MLKEM768.M_LEN, MLKEM768.K_LEN, (byte) 0); // K [SE-06]
        }
        flags[0] = 1;
    }

    private void getCt(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        if (flags[0] != 1) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        if (Config.HARDENED) {
            Sec.checkTrue(kem.gate());        // ciphertext released only after all checks [FI-10]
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
        if (n > (short) 255) {
            n = (short) 255;
        }
        apdu.setOutgoingLength(n);
        apdu.sendBytesLong(kem.ciphertext(), off, n);
    }

    private void getK(APDU apdu) {
        if (flags[0] != 1) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        byte[] buf = apdu.getBuffer();
        Util.arrayCopyNonAtomic(mk, MLKEM768.M_LEN, buf, (short) 0, MLKEM768.K_LEN);
        apdu.setOutgoingAndSend((short) 0, MLKEM768.K_LEN);
    }

    private void encrypt(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (buf[ISO7816.OFFSET_P1] != 0 || buf[ISO7816.OFFSET_P2] != 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        if (len == 0 || (len & 0x0F) != 0 || len > (short) 240) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (flags[0] != 1 || !sessionKey.isInitialized()) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        aes.init(sessionKey, Cipher.MODE_ENCRYPT);
        short out = aes.doFinal(buf, ISO7816.OFFSET_CDATA, len, buf, (short) 0);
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
        apdu.setOutgoingAndSend((short) 0, (short) 5);
    }

    // ------------------------------------------------------------- helpers

    private void checkNoData(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        if (buf[ISO7816.OFFSET_P1] != 0 || buf[ISO7816.OFFSET_P2] != 0) {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
        }
        if (apdu.setIncomingAndReceive() != 0) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
    }

    /** V2: the life cycle must be one of two states, checked twice [FI-02, LG-02]. */
    private void requireState(short a, short b) {
        short s = lifeCycle;
        if (s != a && s != b) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        if (!(s == a || s == b)) {
            Sec.attack();
        }
    }

    /** V2: HMAC-SHA-256(issuer key, ek), compared in constant time, twice [LG-03, SC-05, FI-02]. */
    private void verifyIssuerMac(byte[] tag, short tagOff) {
        // scratch[0..63] = key block, [64..95] = inner hash, [96..127] = key
        issuerKey.getKey(scratch, (short) 96);
        Util.arrayFillNonAtomic(scratch, (short) 0, (short) 64, (byte) 0x36);
        for (short i = 0; i < HMAC_LEN; i++) {
            scratch[i] ^= scratch[(short) (96 + i)];
        }
        sha256.reset();
        sha256.update(scratch, (short) 0, (short) 64);
        sha256.doFinal(ek, (short) 0, MLKEM768.EK_LEN, scratch, (short) 64);
        Util.arrayFillNonAtomic(scratch, (short) 0, (short) 64, (byte) 0x5C);
        for (short i = 0; i < HMAC_LEN; i++) {
            scratch[i] ^= scratch[(short) (96 + i)];
        }
        sha256.update(scratch, (short) 0, (short) 64);
        sha256.doFinal(scratch, (short) 64, HMAC_LEN, scratch, (short) 64);
        short diff = 0;
        for (short i = 0; i < HMAC_LEN; i++) {
            diff |= (short) (scratch[(short) (64 + i)] ^ tag[(short) (tagOff + i)]);
        }
        Util.arrayFillNonAtomic(scratch, (short) 0, (short) 128, (byte) 0);
        if (diff != 0) {
            ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
        }
        if (!(diff == 0)) {
            Sec.attack();
        }
    }

    /** V2: the RNG output must not be constant [SE-05]. */
    private void checkRandom() {
        short diff = 0;
        for (short i = 1; i < MLKEM768.M_LEN; i++) {
            diff |= (short) (mk[i] ^ mk[0]);
        }
        if (diff == 0) {
            Sec.attack();
        }
    }

    private void wipeSession() {
        kem.wipe();
        Util.arrayFillNonAtomic(mk, (short) 0, (short) 64, (byte) 0);
        Util.arrayFillNonAtomic(scratch, (short) 0, (short) 128, (byte) 0);
        sessionKey.clearKey();
        flags[0] = 0;
    }

    /** V2 attack response: wipe, count, terminate after Config.MAX_ATTACKS events [FI-09]. */
    private void onAttack() {
        wipeSession();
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
