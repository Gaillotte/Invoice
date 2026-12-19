package org.pqc.mlkem;

import javacard.framework.Util;
import javacard.security.MessageDigest;

/**
 * HMAC-SHA-256 (RFC 2104) on the platform SHA-256, for cards without
 * {@code Signature.ALG_HMAC_SHA_256}. Used by the PQ-SUCI tag (both builds) and by
 * the V2 authenticated commands.
 */
public final class Hmac {

    public static final short KEY_LEN = (short) 32;
    public static final short OUT_LEN = (short) 32;
    public static final short PAD_LEN = (short) 64;

    private Hmac() { }

    /**
     * out[outOff..+32] = HMAC-SHA-256(key[keyOff..+32], data[off..+len]).
     * pad[padOff..+64] is working space, wiped on return. out must not overlap pad or data.
     */
    public static void compute(MessageDigest md, byte[] key, short keyOff, byte[] data, short off, short len,
                               byte[] pad, short padOff, byte[] out, short outOff) {
        fill(key, keyOff, pad, padOff, (byte) 0x36);
        md.reset();
        md.update(pad, padOff, PAD_LEN);
        md.doFinal(data, off, len, out, outOff);
        fill(key, keyOff, pad, padOff, (byte) 0x5C);
        md.update(pad, padOff, PAD_LEN);
        md.doFinal(out, outOff, OUT_LEN, out, outOff);
        Util.arrayFillNonAtomic(pad, padOff, PAD_LEN, (byte) 0);
    }

    /** pad = (key zero-padded to 64 bytes) XOR v. */
    private static void fill(byte[] key, short keyOff, byte[] pad, short padOff, byte v) {
        Util.arrayFillNonAtomic(pad, padOff, PAD_LEN, v);
        for (short i = 0; i < KEY_LEN; i++) {
            pad[(short) (padOff + i)] ^= key[(short) (keyOff + i)];
        }
    }
}
