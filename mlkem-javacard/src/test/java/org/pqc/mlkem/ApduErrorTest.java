package org.pqc.mlkem;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.Test;

/**
 * Every command's refusal paths: wrong P1-P2, wrong length, wrong state. Added from the coverage
 * analysis (docs/test-and-coverage), which showed these checks were compiled but never executed.
 */
class ApduErrorTest {

    private static final int P1P2 = 0x6A86;
    private static final int LEN = 0x6700;
    private static final int STATE = 0x6985;

    private static CardSim registered() {
        CardSim card = new CardSim();
        assertEquals(0x9000, card.register(TestSupport.hex(TestSupport.oracleKeyPair()[0])));
        return card;
    }

    @Test
    void wrongP1P2IsRefusedByEveryCommand() {
        CardSim card = registered();
        assertEquals(P1P2, card.send(MLKEMApplet.INS_COMMIT_EK, 0, 1, null, -1).sw());
        assertEquals(P1P2, card.send(MLKEMApplet.INS_ENCRYPT, 1, 0, new byte[16], 0).sw());
        assertEquals(P1P2, card.send(MLKEMApplet.INS_GET_INFO, 0, 1, null, 5).sw());
        assertEquals(P1P2, card.send(MLKEMApplet.INS_SET_SUPI, 1, 0, new byte[12], -1).sw());
        assertEquals(P1P2, card.send(MLKEMApplet.INS_PREPARE_SUCI, 0, 1, null, -1).sw());
        assertEquals(P1P2, card.send(MLKEMApplet.INS_GET_IDENTITY, 0, 0, null, 0).sw());
        assertEquals(P1P2, card.send(MLKEMApplet.INS_GET_RESPONSE, 1, 0, null, 0).sw());
        if (TestSupport.hardened()) {
            assertEquals(P1P2, card.send(MLKEMApplet.INS_LOCK, 0, 1, null, -1).sw());
        }
    }

    @Test
    void wrongLengthsAreRefused() {
        CardSim card = registered();
        // LOAD_EK: Lc absent, offset past the end of ek
        assertEquals(LEN, card.raw(new byte[] { (byte) 0x80, MLKEMApplet.INS_LOAD_EK, 0, 0 }).sw());
        assertEquals(LEN, card.send(MLKEMApplet.INS_LOAD_EK, 0x7F, 0xFF, new byte[1], -1).sw());
        // ENCRYPT with no data
        card = registered();
        assertEquals(0x9000, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());
        assertEquals(LEN, card.send(MLKEMApplet.INS_ENCRYPT, 0, 0, null, 0).sw());
        // ENCAPS with data
        card = registered();
        assertEquals(LEN, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, new byte[32], -1).sw());
        // SET_SUPI with a short record
        assertEquals(LEN, card.send(MLKEMApplet.INS_SET_SUPI, 0, 0, new byte[11], -1).sw());
        // GET_CT at offset 0 with Le absent is Le = 256 in jCardSim; offset past c
        assertEquals(0x9000, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());
        assertEquals(LEN, card.send(MLKEMApplet.INS_GET_CT, 0x7F, 0x00, null, 0).sw());
    }

    @Test
    void commandsOutOfOrderAreRefused() {
        CardSim card = registered();
        // nothing encapsulated yet
        assertEquals(STATE, card.send(MLKEMApplet.INS_GET_CT, 0, 0, null, 0).sw());
        assertEquals(STATE, card.send(MLKEMApplet.INS_ENCRYPT, 0, 0, new byte[16], 0).sw());
        // no SUPI yet, no SUCI pending
        assertEquals(STATE, card.send(MLKEMApplet.INS_PREPARE_SUCI, 0, 0, null, -1).sw());
        assertEquals(STATE, card.send(MLKEMApplet.INS_GET_RESPONSE, 0, 0, null, 0).sw());
        // CLA 00 is GET RESPONSE only
        assertEquals(STATE, card.raw(new byte[] { 0x00, MLKEMApplet.INS_GET_RESPONSE, 0, 0, 0 }).sw());
        assertEquals(0x6E00, card.raw(new byte[] { 0x00, MLKEMApplet.INS_GET_INFO, 0, 0, 5 }).sw());
    }

    @Test
    void v1DebugCommandChecks() {
        assumeFalse(TestSupport.hardened());
        CardSim card = registered();
        assertEquals(STATE, card.send(MLKEMApplet.INS_GET_K, 0, 0, null, 32).sw());
        assertEquals(LEN, card.send(MLKEMApplet.INS_ENCAPS_DET, 0, 0, new byte[31], -1).sw());
        assertEquals(LEN, card.send(MLKEMApplet.INS_COMMIT_EK, 0, 0, new byte[1], -1).sw());
        // V1 ENCAPS before registration
        CardSim fresh = new CardSim();
        assertEquals(STATE, fresh.send(MLKEMApplet.INS_ENCAPS_DET, 0, 0, new byte[32], -1).sw());
    }

    @Test
    void v2LockAndCommitLengths() {
        assumeTrue(TestSupport.hardened());
        CardSim card = registered();
        assertEquals(LEN, card.send(MLKEMApplet.INS_LOCK, 0, 0, new byte[1], -1).sw());
        // COMMIT_EK needs exactly the 32-byte MAC
        CardSim loading = new CardSim();
        assertEquals(0x9000, loading.loadEk(TestSupport.hex(TestSupport.oracleKeyPair()[0])));
        assertEquals(LEN, loading.send(MLKEMApplet.INS_COMMIT_EK, 0, 0, new byte[31], -1).sw());
    }

    /** A random generator stuck on one value is an attack [SE-05]: no ciphertext, counter +1. */
    @Test
    void v2StuckRandomGeneratorIsDetected() throws Exception {
        assumeTrue(TestSupport.hardened());
        CardSim card = registered();
        java.lang.reflect.Field f = MLKEMApplet.class.getDeclaredField("rng");
        f.setAccessible(true);
        f.set(card.applet(), new javacard.security.RandomData() {
            @Override
            public void generateData(byte[] buf, short off, short len) {
                java.util.Arrays.fill(buf, off, off + len, (byte) 0x55);
            }

            @Override
            public void setSeed(byte[] buf, short off, short len) {
            }
        });
        assertEquals(Sec.SW_ATTACK & 0xFFFF, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());
        assertEquals(STATE, card.send(MLKEMApplet.INS_GET_CT, 0, 0, null, 16).sw());
        assertEquals(1, card.info()[2]);
    }

    /** Keccak.absorbByte across a rate boundary (the samplers never feed more than 34 bytes). */
    @Test
    void absorbByteAcrossTheRate() {
        byte[] in = new byte[Keccak.RATE_SHAKE128 + 5];
        for (int i = 0; i < in.length; i++) {
            in[i] = (byte) (i * 7);
        }
        Keccak a = new Keccak(new short[Keccak.STATE_LEN]);
        Keccak b = new Keccak(new short[Keccak.STATE_LEN]);
        a.init(Keccak.RATE_SHAKE128, Keccak.SHAKE);
        b.init(Keccak.RATE_SHAKE128, Keccak.SHAKE);
        a.absorb(in, (short) 0, (short) in.length);
        for (byte x : in) {
            b.absorbByte(x);
        }
        byte[] oa = new byte[64];
        byte[] ob = new byte[64];
        a.squeeze(oa, (short) 0, (short) 64);
        b.squeeze(ob, (short) 0, (short) 64);
        assertArrayEquals(oa, ob);
    }
}
