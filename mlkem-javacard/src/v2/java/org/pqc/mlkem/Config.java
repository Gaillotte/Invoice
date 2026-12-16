package org.pqc.mlkem;

/**
 * Build configuration for V2, the secured release.
 *
 * <p>V2 enables the countermeasures of the catalogue at hardening levels A and B:
 * fault checks, control-flow counter, shuffling, random delays, integrity checks
 * of the stored peer key, authenticated registration, life cycle and K confinement.
 * The debug commands are compiled out.
 */
public final class Config {
    /** Compile-time switch. javac keeps every {@code if (Config.HARDENED)} block. */
    public static final boolean HARDENED = true;
    /** Version byte reported by GET_INFO. */
    public static final byte VERSION = (byte) 0x02;
    /** Attack events tolerated before the applet terminates itself (FI-09). */
    public static final short MAX_ATTACKS = (short) 3;

    private Config() { }
}
