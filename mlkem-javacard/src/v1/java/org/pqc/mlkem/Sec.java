package org.pqc.mlkem;

import javacard.security.AESKey;
import javacard.security.MessageDigest;

/**
 * V1 stand-in for the V2 countermeasure class. It holds no code: it exists only
 * so that the shared sources compile. Every call to it sits inside an
 * {@code if (Config.HARDENED)} block, which javac removes from V1, so no V1
 * class refers to it. The constants are compile-time constants, copied into
 * the code that uses them. The build leaves this class out of the V1 CAP and
 * fails if any other V1 class names it (task checkV1Clean).
 */
public final class Sec {
    public static final short TRUE_H = (short) 0x5AA5;
    public static final short FALSE_H = (short) 0xA55A;
    public static final short SW_ATTACK = (short) 0x6FA0;
    public static final short CF = 0;
    public static final short GATE = 1;
    public static final short STATE_LEN = 2;

    private Sec() { }

    public static void attack() { }

    public static void checkEq(short a, short b) { }

    public static void checkAtLeast(short v, short min) { }

    public static void checkTrue(short flag) { }

    public static void step(short[] state, short amount) { }

    public static short delay(byte r) {
        return 0;
    }

    public static void checksum(short[] w, short[] out, short o) { }

    public static void checksumBytes(byte[] b, short len, short[] out) { }

    public static void requireState(short s, short a, short b) { }

    public static void verifyHmac(AESKey key, MessageDigest sha256, byte[] scratch,
                                  byte[] data, short dataLen, byte[] tag, short tagOff) { }

    public static void checkRandom(byte[] m, short off, short len) { }
}
