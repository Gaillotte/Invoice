package org.pqc.mlkem;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Random;

import org.junit.jupiter.api.Test;

/** NTT, reductions and compression against their mathematical definitions. */
class ArithmeticTest {

    private static final int Q = 3329;

    private static int mod(int a) {
        return ((a % Q) + Q) % Q;
    }

    @Test
    void reductionsAreExact() {
        for (int a = -32768; a <= 32767; a++) {
            assertEquals(mod(a), mod(Poly.barrett((short) a)), "barrett " + a);
        }
        Random r = new Random(3);
        int rInv = 169;   // 2^-16 mod q
        for (int i = 0; i < 200_000; i++) {
            int a = r.nextInt(2 * Q * 32768) - Q * 32768;
            assertEquals(mod(mod(a) * rInv), mod(Poly.montRed(a)), "montRed " + a);
        }
    }

    @Test
    void nttRoundTripMultipliesByMontgomeryFactor() {
        Random r = new Random(4);
        for (int t = 0; t < 50; t++) {
            short[] a = new short[256];
            int[] orig = new int[256];
            for (int i = 0; i < 256; i++) {
                orig[i] = r.nextInt(Q);
                a[i] = (short) orig[i];
            }
            assertEquals(896, Poly.ntt(a, (short) 0, null, (short) 0));
            assertEquals(896, Poly.invNtt(a, (short) 0, null, (short) 0));
            for (int i = 0; i < 256; i++) {
                assertEquals(mod(orig[i] * 2285), mod(a[i]), "coefficient " + i);
            }
        }
    }

    @Test
    void shuffledNttGivesTheSameResult() {
        Random r = new Random(5);
        for (int t = 0; t < 50; t++) {
            short[] a = new short[256];
            for (int i = 0; i < 256; i++) {
                a[i] = (short) r.nextInt(Q);
            }
            short[] b = a.clone();
            byte[] perm = new byte[14];
            r.nextBytes(perm);
            Poly.ntt(a, (short) 0, null, (short) 0);
            Poly.ntt(b, (short) 0, perm, (short) 0);   // V2 shuffles; V1 ignores perm
            assertArrayEquals(a, b);
            Poly.invNtt(a, (short) 0, null, (short) 0);
            Poly.invNtt(b, (short) 0, perm, (short) 0);
            for (int i = 0; i < 256; i++) {
                assertEquals(mod(a[i]), mod(b[i]));
            }
        }
    }

    @Test
    void compressMatchesDefinitionForEveryValue() {
        for (int d : new int[] { 1, 4, 10 }) {
            for (int x = 0; x < Q; x++) {
                // round(2^d * x / q) mod 2^d, with exact integer rounding
                int expected = (int) (((2L * (x << d) + Q) / (2L * Q)) % (1 << d));
                assertEquals(expected, Codec.compress((short) x, (short) d), "d=" + d + " x=" + x);
            }
        }
    }

    @Test
    void packing12BitsRoundTrips() {
        byte[] buf = new byte[384];
        Random r = new Random(6);
        short[] v = new short[256];
        for (int i = 0; i < 256; i += 2) {
            v[i] = (short) r.nextInt(4096);
            v[i + 1] = (short) r.nextInt(4096);
            Codec.put12(buf, (short) 0, (short) (i / 2), v[i], v[i + 1]);
        }
        for (int i = 0; i < 256; i++) {
            assertEquals(v[i], Codec.get12(buf, (short) 0, (short) i));
        }
    }
}
