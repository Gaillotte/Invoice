package org.pqc.sim;

import java.util.HashMap;
import java.util.Map;

import javacard.security.CryptoException;

/**
 * Bookkeeping of the Java Card 3.0.5 one-shot objects that src/simext adds to jCardSim 2.2.2
 * (MessageDigest.OneShot, Cipher.OneShot, RandomData.OneShot), for the tests.
 *
 * <p>These classes are stricter than the specification requires, so that code passing the
 * tests runs on any 3.0.5 card: at most one object of a kind open at a time, one operation
 * ({@code doFinal} or {@code nextBytes}) per open, no {@code update}, and every call after
 * {@code close} refused with {@code CryptoException.ILLEGAL_USE}.
 */
public final class OneShots {

    /** Replacement for the random generator's output, set by a test. */
    public interface Fill {
        void fill(byte[] buf, short off, short len);
    }

    /** When not null, RandomData.OneShot fills its output with this instead of jCardSim's RNG. */
    public static volatile Fill random;

    private static final Map<String, Integer> openNow = new HashMap<>();
    private static final Map<String, Integer> opened = new HashMap<>();

    private OneShots() { }

    /** Called by open(): refuses a second open object of the same kind. */
    public static synchronized void opening(String kind) {
        if (openNow.getOrDefault(kind, 0) > 0) {
            CryptoException.throwIt(CryptoException.ILLEGAL_USE);
        }
        openNow.put(kind, 1);
        opened.merge(kind, 1, Integer::sum);
    }

    /** Called by the first close(). */
    public static synchronized void closing(String kind) {
        openNow.put(kind, 0);
    }

    /** One-shot objects open now, all kinds: 0 between commands when every open has its close. */
    public static synchronized int openNow() {
        int n = 0;
        for (int v : openNow.values()) {
            n += v;
        }
        return n;
    }

    /** Objects of this kind ("MessageDigest", "Cipher", "RandomData") opened since {@link #reset()}. */
    public static synchronized int opened(String kind) {
        return opened.getOrDefault(kind, 0);
    }

    public static synchronized void reset() {
        openNow.clear();
        opened.clear();
        random = null;
    }

    /** CryptoException.ILLEGAL_USE unless ok. */
    public static void require(boolean ok) {
        if (!ok) {
            CryptoException.throwIt(CryptoException.ILLEGAL_USE);
        }
    }
}
