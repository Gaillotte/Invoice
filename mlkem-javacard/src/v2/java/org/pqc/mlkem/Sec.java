package org.pqc.mlkem;

import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.Util;
import javacard.security.AESKey;
import javacard.security.MessageDigest;

/**
 * Countermeasure code of V2 (catalogue IDs in brackets). This class exists only
 * in the V2 source tree: V1 has a stand-in with the same names and no code,
 * which the build leaves out of the V1 CAP.
 *
 * <p>Every call site is written {@code if (Config.HARDENED) Sec.x(...)}, so the
 * V1 classes never refer to this class. The V2 build uses:
 * hardened flag values [FI-01], double inverted checks [FI-02], a control-flow
 * counter [FI-03], random delays [SC-09] and a dedicated status word that the
 * applet turns into an attack response [FI-09].
 */
public final class Sec {

    /** Hardened booleans: large Hamming distance, any other value is an attack [FI-01]. */
    public static final short TRUE_H = (short) 0x5AA5;
    public static final short FALSE_H = (short) 0xA55A;

    /** Status word raised when a check detects a fault or a corruption. */
    public static final short SW_ATTACK = (short) 0x6FA0;

    /** Index of the control-flow counter in the transient state array. */
    public static final short CF = 0;
    /** Index of the output gate flag in the transient state array [FI-10]. */
    public static final short GATE = 1;
    /** Size of the transient state array. */
    public static final short STATE_LEN = 2;

    // verifyHmac scratch layout: [0..63] HMAC key block, [64..95] MAC, [96..127] key
    private static final short X_MAC = (short) 64;
    private static final short X_KEY = (short) 96;
    private static final short X_LEN = (short) 128;

    private Sec() { }

    public static void attack() {
        ISOException.throwIt(SW_ATTACK);
    }

    /** Fails unless a == b, tested twice with inverted logic [FI-02]. */
    public static void checkEq(short a, short b) {
        if (a != b) {
            attack();
        }
        if (!(a == b)) {
            attack();
        }
    }

    /** Fails unless v >= min, tested twice [FI-02]. */
    public static void checkAtLeast(short v, short min) {
        if (v < min) {
            attack();
        }
        if (!(v >= min)) {
            attack();
        }
    }

    /** Fails unless flag holds TRUE_H; any other value is treated as a fault. */
    public static void checkTrue(short flag) {
        if (flag != TRUE_H) {
            attack();
        }
        if ((short) (flag ^ TRUE_H) != 0) {
            attack();
        }
    }

    /** Control-flow counter step [FI-03]. */
    public static void step(short[] state, short amount) {
        state[CF] = (short) (state[CF] + amount);
    }

    /** Random-length dummy computation [SC-09]: 0 to 15 iterations. */
    public static short delay(byte r) {
        short n = (short) (r & 0x0F);
        short x = (short) r;
        for (short i = 0; i < n; i++) {
            x = Poly.montRed(x * 1353);
        }
        return x; // returned, not stored: a static field would cost an NVM write
    }

    /** Fletcher-style checksum of the 256 values in w, into out[o], out[o+1] [FI-06]. */
    public static void checksum(short[] w, short[] out, short o) {
        short s1 = 0;
        short s2 = 0;
        for (short k = 0; k < Poly.N; k++) {
            s1 = (short) (s1 + w[k]);
            s2 = (short) (s2 + s1);
        }
        out[o] = s1;
        out[(short) (o + 1)] = s2;
    }


    /** Fletcher-style checksum of the bytes b[0..len), into out[0], out[1] (SUPI record) [FI-06]. */
    public static void checksumBytes(byte[] b, short len, short[] out) {
        short s1 = 0;
        short s2 = 0;
        for (short i = 0; i < len; i++) {
            s1 = (short) (s1 + (b[i] & 0xFF));
            s2 = (short) (s2 + s1);
        }
        out[0] = s1;
        out[1] = s2;
    }

    /** The life cycle s must be a or b, checked twice [FI-02, LG-02]. */
    public static void requireState(short s, short a, short b) {
        if (s != a && s != b) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        if (!(s == a || s == b)) {
            attack();
        }
    }

    /**
     * HMAC-SHA-256(key, data) compared with tag in constant time, twice [LG-03, SC-05, FI-02].
     * scratch needs 128 bytes: [0..63] key block, [64..95] hash, [96..127] key. It is wiped.
     */
    public static void verifyHmac(AESKey key, MessageDigest sha256, byte[] scratch,
                                  byte[] data, short dataLen, byte[] tag, short tagOff) {
        // personalisation only (COMMIT_EK, SET_SUPI): data may be the 1,184-byte ek, too long
        // to copy behind the pad for a one-shot hash, so this HMAC runs on a persistent digest
        key.getKey(scratch, X_KEY);
        Hmac.fill(scratch, X_KEY, scratch, (short) 0, (byte) 0x36);
        sha256.reset();
        sha256.update(scratch, (short) 0, Hmac.PAD_LEN);
        sha256.doFinal(data, (short) 0, dataLen, scratch, X_MAC);
        Hmac.fill(scratch, X_KEY, scratch, (short) 0, (byte) 0x5C);
        sha256.update(scratch, (short) 0, Hmac.PAD_LEN);
        sha256.doFinal(scratch, X_MAC, Hmac.OUT_LEN, scratch, X_MAC);
        short diff = 0;
        for (short i = 0; i < Hmac.OUT_LEN; i++) {
            diff |= (short) (scratch[(short) (X_MAC + i)] ^ tag[(short) (tagOff + i)]);
        }
        Util.arrayFillNonAtomic(scratch, (short) 0, X_LEN, (byte) 0);
        if (diff != 0) {
            ISOException.throwIt(ISO7816.SW_SECURITY_STATUS_NOT_SATISFIED);
        }
        if (!(diff == 0)) {
            attack();
        }
    }

    /** The RNG output must not be constant [SE-05]. */
    public static void checkRandom(byte[] m, short off, short len) {
        short diff = 0;
        for (short i = 1; i < len; i++) {
            diff |= (short) (m[(short) (off + i)] ^ m[off]);
        }
        if (diff == 0) {
            attack();
        }
    }
}
