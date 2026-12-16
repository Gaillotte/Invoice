package org.pqc.mlkem;

import javacard.framework.ISOException;

/**
 * Countermeasure hooks (catalogue IDs in brackets).
 *
 * <p>Every call site is written {@code if (Config.HARDENED) Sec.x(...)}, so the
 * V1 build contains none of this code. The V2 build uses:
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
            x = Poly.fqmul(x, (short) 1353);
        }
        return x; // returned, not stored: a static field would cost an NVM write
    }
}
