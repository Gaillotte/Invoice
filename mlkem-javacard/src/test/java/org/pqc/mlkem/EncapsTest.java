package org.pqc.mlkem;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.pqc.mlkem.TestSupport.hex;

import java.security.SecureRandom;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.stream.Stream;

/**
 * Library-level Encaps, run against each build. Passing in both builds with the
 * same m proves V1 and V2 give byte-identical ciphertexts (the V1/V2 differential test).
 */
class EncapsTest {

    @TestFactory
    Stream<DynamicTest> nistAcvpEncapsulation() {
        return TestSupport.encapVectors().stream().map(v -> DynamicTest.dynamicTest("ACVP tcId " + v.tcId(), () -> {
            TestSupport.Lib lib = new TestSupport.Lib();
            assertEquals(true, lib.register(TestSupport.hex(v.ek())));
            byte[][] ck = lib.encaps(TestSupport.hex(v.m()));
            assertEquals(v.c(), hex(ck[0]), "ciphertext");
            assertEquals(v.k(), hex(ck[1]), "shared secret");
        }));
    }

    @TestFactory
    Stream<DynamicTest> nistAcvpKeyCheck() {
        return TestSupport.keyCheckVectors().stream().map(v -> DynamicTest.dynamicTest("ACVP tcId " + v.tcId(), () -> {
            TestSupport.Lib lib = new TestSupport.Lib();
            assertEquals(v.passed(), lib.register(TestSupport.hex(v.ek())));
        }));
    }

    @Test
    void matchesBouncyCastleAndDecapsulates() {
        SecureRandom sr = new SecureRandom();
        for (int t = 0; t < 20; t++) {
            String[] kp = TestSupport.oracleKeyPair();
            TestSupport.Lib lib = new TestSupport.Lib();
            assertEquals(true, lib.register(TestSupport.hex(kp[0])));
            for (int e = 0; e < 3; e++) {
                byte[] m = new byte[32];
                sr.nextBytes(m);
                byte[][] ck = lib.encaps(m);
                String[] ref = TestSupport.oracleEncaps(kp[0], hex(m));
                assertEquals(ref[0], hex(ck[0]), "ciphertext equals the reference");
                assertEquals(ref[1], hex(ck[1]), "K equals the reference");
                assertEquals(hex(ck[1]), TestSupport.oracleDecaps(kp[1], hex(ck[0])), "peer decapsulates K");
            }
        }
    }
}
