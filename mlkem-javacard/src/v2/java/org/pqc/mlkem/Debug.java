package org.pqc.mlkem;

import javacard.framework.APDU;

/**
 * V2 stand-in for the V1 debug class. It holds no code: it exists only so that the
 * shared sources compile. Every call to it sits inside an {@code if (!Config.HARDENED)}
 * block, which javac removes from V2, so no V2 class refers to it. The build leaves
 * this class out of the V2 CAP and jar, and fails if any other V2 class names it
 * (task checkV2Clean) [LG-12, SE-03].
 */
final class Debug {

    private Debug() { }

    static void takeM(byte[] buf, short len, byte[] mk) { }

    static void getK(APDU apdu, byte valid, byte[] mk) { }
}
