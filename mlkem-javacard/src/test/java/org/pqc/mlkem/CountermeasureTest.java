package org.pqc.mlkem;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javacard.framework.ISOException;

/**
 * Library-level fault simulation. V2 must refuse to produce output; V1 has no checks and
 * silently produces a wrong ciphertext, which is the difference the two versions document.
 */
class CountermeasureTest {

    private static TestSupport.Encap vector() {
        return TestSupport.encapVectors().get(1);
    }

    private static TestSupport.Lib registered() {
        TestSupport.Lib lib = new TestSupport.Lib();
        if (!lib.register(TestSupport.hex(vector().ek()))) {
            throw new AssertionError("registration failed");
        }
        return lib;
    }

    @Test
    void corruptedMatrix() {
        TestSupport.Lib lib = registered();
        lib.ahat[1234] ^= 0x10;
        byte[] m = TestSupport.hex(vector().m());
        if (TestSupport.hardened()) {
            ISOException e = assertThrows(ISOException.class, () -> lib.encaps(m));
            assertEquals(Sec.SW_ATTACK, e.getReason());
            assertNotEquals(Sec.TRUE_H, lib.kem.state[Sec.GATE], "output gate stays closed");
        } else {
            assertNotEquals(vector().c(), TestSupport.hex(lib.encaps(m)[0]));
        }
    }

    @Test
    void corruptedPublicVector() {
        TestSupport.Lib lib = registered();
        lib.ek[100] ^= 0x01;   // t̂ is decoded from ek at every Encaps
        byte[] m = TestSupport.hex(vector().m());
        if (TestSupport.hardened()) {
            ISOException e = assertThrows(ISOException.class, () -> lib.encaps(m));
            assertEquals(Sec.SW_ATTACK, e.getReason());
        } else {
            assertNotEquals(vector().c(), TestSupport.hex(lib.encaps(m)[0]));
        }
    }

    @Test
    void v2CorruptedChecksumIsDetected() {
        assumeTrue(TestSupport.hardened());
        TestSupport.Lib lib = registered();
        lib.chk[3] ^= 0x0100;
        ISOException e = assertThrows(ISOException.class, () -> lib.encaps(TestSupport.hex(vector().m())));
        assertEquals(Sec.SW_ATTACK, e.getReason());
    }

    /**
     * The row product checks the checksums of all three polynomials of a row in the
     * same pass: a fault in any of the 9 Â polynomials (first or last coefficient)
     * or the 3 t̂ polynomials must stop Encaps.
     */
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11})
    void v2DetectsFaultInEveryRowPolynomial(int poly) {
        assumeTrue(TestSupport.hardened());
        byte[] m = TestSupport.hex(vector().m());
        for (int at : new int[] {0, 255}) {
            TestSupport.Lib lib = registered();
            if (poly < 9) {
                lib.ahat[poly * 512 + 2 * at + 1] ^= 0x01;
            } else {
                lib.ek[(poly - 9) * 384 + at * 3 / 2] ^= 0x01;
            }
            ISOException e = assertThrows(ISOException.class, () -> lib.encaps(m), "poly " + poly + " at " + at);
            assertEquals(Sec.SW_ATTACK, e.getReason());
        }
    }

    /** Every stored checksum word is checked at every Encaps. */
    @Test
    void v2EveryChecksumWordIsChecked() {
        assumeTrue(TestSupport.hardened());
        byte[] m = TestSupport.hex(vector().m());
        for (int w = 0; w < MLKEM768.CHK_LEN; w++) {
            TestSupport.Lib lib = registered();
            lib.chk[w] ^= 0x0001;
            final int word = w;
            ISOException e = assertThrows(ISOException.class, () -> lib.encaps(m), "word " + word);
            assertEquals(Sec.SW_ATTACK, e.getReason());
        }
    }

    /** Swapping two coefficients of a group of four keeps the sum; the second checksum catches it. */
    @Test
    void v2DetectsSwappedCoefficients() {
        assumeTrue(TestSupport.hardened());
        TestSupport.Lib lib = registered();
        int p = 4 * 512 + 2 * 40;   // row 1, column 1, coefficients 40 and 41
        byte b0 = lib.ahat[p];
        byte b1 = lib.ahat[p + 1];
        lib.ahat[p] = lib.ahat[p + 2];
        lib.ahat[p + 1] = lib.ahat[p + 3];
        lib.ahat[p + 2] = b0;
        lib.ahat[p + 3] = b1;
        org.junit.jupiter.api.Assumptions.assumeFalse(lib.ahat[p] == b0 && lib.ahat[p + 1] == b1);
        ISOException e = assertThrows(ISOException.class, () -> lib.encaps(TestSupport.hex(vector().m())));
        assertEquals(Sec.SW_ATTACK, e.getReason());
    }

    /** After a detected fault and a clean NVM, the library recovers and is still correct. */
    @Test
    void v2RecoversAfterRepair() {
        assumeTrue(TestSupport.hardened());
        TestSupport.Lib lib = registered();
        byte[] m = TestSupport.hex(vector().m());
        lib.ahat[10] ^= 1;
        assertThrows(ISOException.class, () -> lib.encaps(m));
        lib.ahat[10] ^= 1;
        byte[][] r = lib.encaps(m);
        assertEquals(vector().c(), TestSupport.hex(r[0]));
        assertEquals(vector().k(), TestSupport.hex(r[1]));
    }

    /** Shuffling and delays draw fresh randomness, but the result never depends on it. */
    @Test
    void randomisationDoesNotChangeTheResult() {
        TestSupport.Lib lib = registered();
        byte[] m = TestSupport.hex(vector().m());
        byte[][] first = lib.encaps(m);
        for (int i = 0; i < 10; i++) {
            byte[][] again = lib.encaps(m);
            assertArrayEquals(first[0], again[0]);
            assertArrayEquals(first[1], again[1]);
        }
        assertEquals(vector().c(), TestSupport.hex(first[0]));
    }

    /** The control-flow counter ends at its expected value after a full Encaps. */
    @Test
    void v2ControlFlowCounterReachesExpectedValue() {
        assumeTrue(TestSupport.hardened());
        TestSupport.Lib lib = registered();
        lib.encaps(TestSupport.hex(vector().m()));
        assertEquals(MLKEM768.CF_EXPECTED, lib.state[Sec.CF]);
        assertEquals(Sec.TRUE_H, lib.state[Sec.GATE]);
    }
}
