package org.pqc.mlkem;

/**
 * Build configuration for V1, the functional release.
 *
 * <p>V1 adds no countermeasures. It keeps only what the design has at no cost
 * (constant-time kernels, length checks, transient workspace) and it contains
 * the debug commands (derandomised Encaps, K export). It must only ever hold
 * test keys.
 */
public final class Config {
    /** Compile-time switch. javac removes every {@code if (Config.HARDENED)} block. */
    public static final boolean HARDENED = false;
    /** Version byte reported by GET_INFO. */
    public static final byte VERSION = (byte) 0x01;
    /** Unused in V1 (no attack response); defined so the shared code compiles. */
    public static final short MAX_ATTACKS = (short) 3;

    private Config() { }
}
