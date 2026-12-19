package org.pqc.mlkem;

import javacard.framework.Util;
import javacard.security.MessageDigest;

/**
 * SHA-256 and HMAC-SHA-256 (RFC 2104) on the platform's one-shot SHA-256
 * ({@code MessageDigest.OneShot}, Java Card 3.0.5), for cards without
 * {@code Signature.ALG_HMAC_SHA_256}. Used by ENCAPS (session key) and by the PQ-SUCI
 * KDF and tag in both builds.
 *
 * <p>A one-shot object is opened, used for one {@code doFinal} and closed, also when the
 * operation throws: no hash state is kept in a persistent object, so these paths write no
 * NVM [PERF-09]. Only {@code doFinal} is called on a one-shot object, never {@code update}
 * (not every platform supports it there), so each hash input is contiguous.
 */
public final class Hmac {

    public static final short KEY_LEN = (short) 32;
    public static final short OUT_LEN = (short) 32;
    public static final short PAD_LEN = (short) 64;
    /** Working space {@link #compute} needs for a message of len bytes: 64 + max(len, 32). */
    public static final short WORK_MIN = (short) (PAD_LEN + OUT_LEN);

    private Hmac() { }

    /** out[outOff..+32] = SHA-256(in[off..+len]), on a one-shot digest. out may overlap in. */
    public static void sha256(byte[] in, short off, short len, byte[] out, short outOff) {
        MessageDigest.OneShot md = MessageDigest.OneShot.open(MessageDigest.ALG_SHA_256);
        try {
            md.doFinal(in, off, len, out, outOff);
        } finally {
            md.close();
        }
    }

    /**
     * out[outOff..+32] = HMAC-SHA-256(key[keyOff..+32], data[off..+len]).
     * w[wOff..+64+max(len,32)] is working space, wiped on return; it must not overlap key,
     * data or out. Each of the two hashes takes one contiguous input: pad || message.
     */
    public static void compute(byte[] key, short keyOff, byte[] data, short off, short len,
                               byte[] w, short wOff, byte[] out, short outOff) {
        short msg = (short) (wOff + PAD_LEN);
        fill(key, keyOff, w, wOff, (byte) 0x36);
        Util.arrayCopyNonAtomic(data, off, w, msg, len);
        sha256(w, wOff, (short) (PAD_LEN + len), out, outOff);
        fill(key, keyOff, w, wOff, (byte) 0x5C);
        Util.arrayCopyNonAtomic(out, outOff, w, msg, OUT_LEN);
        sha256(w, wOff, WORK_MIN, out, outOff);
        Util.arrayFillNonAtomic(w, wOff, (short) (PAD_LEN + (len > OUT_LEN ? len : OUT_LEN)), (byte) 0);
    }

    /** pad = (key zero-padded to 64 bytes) XOR v. Also used by the V2 HMAC check (Sec). */
    static void fill(byte[] key, short keyOff, byte[] pad, short padOff, byte v) {
        Util.arrayFillNonAtomic(pad, padOff, PAD_LEN, v);
        for (short i = 0; i < KEY_LEN; i++) {
            pad[(short) (padOff + i)] ^= key[(short) (keyOff + i)];
        }
    }
}
