package org.pqc.mlkem;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.lang.reflect.Field;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import org.pqc.mlkem.CardSim.Resp;

/** APDU-level tests of MLKEMApplet in jCardSim, for whichever version is on the classpath. */
class AppletTest {

    private static final int OK = 0x9000;

    @Test
    void getInfoReportsVersionAndState() {
        CardSim card = new CardSim();
        int[] info = card.info();
        assertEquals(TestSupport.version(), info[0]);
        assertEquals(MLKEMApplet.ST_INSTALLED & 0xFFFF, info[1]);
        assertEquals(0, info[2]);
    }

    @Test
    void encapsBeforeRegistrationIsRefused() {
        CardSim card = new CardSim();
        assertEquals(0x6985, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());
        assertEquals(0x6985, card.send(MLKEMApplet.INS_GET_CT, 0, 0, null, 16).sw());
    }

    /** Full flow: register, ENCAPS, GET_CT; the host decapsulates with BC and checks the AES channel. */
    @Test
    void encapsulateDecapsulateAndEncrypt() {
        String[] kp = TestSupport.oracleKeyPair();
        CardSim card = new CardSim();
        assertEquals(OK, card.register(TestSupport.hex(kp[0])));
        assertEquals(MLKEMApplet.ST_PERSONALISED & 0xFFFF, card.info()[1]);

        byte[] previous = null;
        for (int run = 0; run < 3; run++) {
            assertEquals(OK, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());
            byte[] ct = card.getCt();
            assertNotEquals(TestSupport.hex(previous == null ? new byte[0] : previous), TestSupport.hex(ct));
            previous = ct;
            byte[] k = TestSupport.hex(TestSupport.oracleDecaps(kp[1], TestSupport.hex(ct)));

            byte[] plain = new byte[48];
            for (int i = 0; i < plain.length; i++) {
                plain[i] = (byte) (i * 7 + run);
            }
            Resp r = card.send(MLKEMApplet.INS_ENCRYPT, 0, 0, plain, 0);
            assertEquals(OK, r.sw());
            assertArrayEquals(plain, CardSim.hostDecrypt(k, r.data()));
        }
    }

    @Test
    void lengthAndParameterChecks() {
        String[] kp = TestSupport.oracleKeyPair();
        CardSim card = new CardSim();
        byte[] ek = TestSupport.hex(kp[0]);
        // a chunk running past the end of ek
        assertEquals(0x6700, card.send(MLKEMApplet.INS_LOAD_EK, 0x04, 0x98, new byte[16], -1).sw());
        assertEquals(OK, card.register(ek));
        assertEquals(0x6A86, card.send(MLKEMApplet.INS_ENCAPS, 1, 0, null, -1).sw());
        assertEquals(OK, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());
        // GET_CT returns at most 255 bytes per command and stops at the end of c
        assertEquals(64, card.send(MLKEMApplet.INS_GET_CT, 0x04, 0x00, null, 0).data().length);
        // GET_CT past the end
        assertEquals(0x6700, card.send(MLKEMApplet.INS_GET_CT, 0x04, 0x40, null, 16).sw());
        // ENCRYPT needs whole blocks
        assertEquals(0x6700, card.send(MLKEMApplet.INS_ENCRYPT, 0, 0, new byte[15], 0).sw());
        // V2 wipes the session after any error [FI-12]; V1 keeps it
        assertEquals(TestSupport.hardened() ? 0x6985 : 0x9000,
                card.send(MLKEMApplet.INS_GET_CT, 0, 0, null, 0).sw());
        assertEquals(0x6E00, card.raw(new byte[] { 0x00, 0x20, 0, 0 }).sw());
        assertEquals(0x6D00, card.send(0x7E, 0, 0, null, -1).sw());
    }

    @Test
    void invalidKeyIsRejected() {
        TestSupport.KeyCheck bad = TestSupport.keyCheckVectors().stream()
                .filter(v -> !v.passed()).findFirst().orElseThrow();
        CardSim card = new CardSim();
        assertEquals(0x6A80, card.register(TestSupport.hex(bad.ek())));
        assertEquals(0x6985, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());
    }

    // ------------------------------------------------------------- V1 only

    /** V1 debug path: ENCAPS_DET with a NIST m, GET_K, compared with the ACVP vector. */
    @Test
    void v1DeterministicEncapsMatchesAcvp() {
        assumeFalse(TestSupport.hardened());
        TestSupport.Encap v = TestSupport.encapVectors().get(0);
        CardSim card = new CardSim();
        assertEquals(OK, card.register(TestSupport.hex(v.ek())));
        assertEquals(OK, card.send(MLKEMApplet.INS_ENCAPS_DET, 0, 0, TestSupport.hex(v.m()), -1).sw());
        assertEquals(v.c(), TestSupport.hex(card.getCt()));
        Resp k = card.send(MLKEMApplet.INS_GET_K, 0, 0, null, 32);
        assertEquals(OK, k.sw());
        assertEquals(v.k(), TestSupport.hex(k.data()));
    }

    // ------------------------------------------------------------- V2 only

    @Test
    void v2DebugCommandsAreAbsent() {
        assumeTrue(TestSupport.hardened());
        TestSupport.Encap v = TestSupport.encapVectors().get(0);
        CardSim card = new CardSim();
        assertEquals(OK, card.register(TestSupport.hex(v.ek())));
        assertEquals(0x6D00, card.send(MLKEMApplet.INS_ENCAPS_DET, 0, 0, TestSupport.hex(v.m()), -1).sw());
        assertEquals(OK, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());
        assertEquals(0x6D00, card.send(MLKEMApplet.INS_GET_K, 0, 0, null, 32).sw());
    }

    @Test
    void v2RejectsKeyWithoutIssuerMac() {
        assumeTrue(TestSupport.hardened());
        byte[] ek = TestSupport.hex(TestSupport.oracleKeyPair()[0]);
        CardSim card = new CardSim();
        assertEquals(OK, card.loadEk(ek));
        byte[] mac = CardSim.hmac(CardSim.ISSUER_KEY, ek);
        mac[5] ^= 1;
        assertEquals(0x6982, card.send(MLKEMApplet.INS_COMMIT_EK, 0, 0, mac, -1).sw());
        assertEquals(0x6700, card.send(MLKEMApplet.INS_COMMIT_EK, 0, 0, null, -1).sw());
        assertEquals(0x6985, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());
        // a MAC over a different key does not authorise this one
        byte[] other = TestSupport.hex(TestSupport.oracleKeyPair()[0]);
        assertEquals(0x6982,
                card.send(MLKEMApplet.INS_COMMIT_EK, 0, 0, CardSim.hmac(CardSim.ISSUER_KEY, other), -1).sw());
        assertEquals(OK, card.send(MLKEMApplet.INS_COMMIT_EK, 0, 0, CardSim.hmac(CardSim.ISSUER_KEY, ek), -1).sw());
        assertEquals(0, card.info()[2], "a wrong MAC is a refusal, not an attack event");
    }

    @Test
    void v2LockMakesThePeerKeyPermanent() {
        assumeTrue(TestSupport.hardened());
        byte[] ek = TestSupport.hex(TestSupport.oracleKeyPair()[0]);
        CardSim card = new CardSim();
        assertEquals(0x6985, card.send(MLKEMApplet.INS_LOCK, 0, 0, null, -1).sw());
        assertEquals(OK, card.register(ek));
        assertEquals(OK, card.send(MLKEMApplet.INS_LOCK, 0, 0, null, -1).sw());
        assertEquals(MLKEMApplet.ST_LOCKED & 0xFFFF, card.info()[1]);
        assertEquals(0x6985, card.send(MLKEMApplet.INS_LOAD_EK, 0, 0, Arrays.copyOf(ek, 100), -1).sw());
        assertEquals(OK, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());
        card.getCt();
    }

    @Test
    void v2InstallNeedsIssuerKey() {
        assumeTrue(TestSupport.hardened());
        // CardSim installs correctly; a short key must make install fail
        com.licel.jcardsim.base.Simulator sim = new com.licel.jcardsim.base.Simulator();
        byte[] a = CardSim.AID_BYTES;
        byte[] p = new byte[a.length + 3 + 1 + 16];
        p[0] = (byte) a.length;
        System.arraycopy(a, 0, p, 1, a.length);
        p[a.length + 1] = 1;
        p[a.length + 3] = 16;
        javacard.framework.AID aid = new javacard.framework.AID(a, (short) 0, (byte) a.length);
        Exception e = org.junit.jupiter.api.Assertions.assertThrows(Exception.class,
                () -> sim.installApplet(aid, MLKEMApplet.class, p, (short) 0, (byte) p.length));
        org.junit.jupiter.api.Assertions.assertNotNull(e);
    }

    /** gp --params puts the key in a C9 TLV; cards may pass that TLV whole. */
    @Test
    void v2InstallAcceptsIssuerKeyInC9Tlv() {
        assumeTrue(TestSupport.hardened());
        byte[] tlv = new byte[34];
        tlv[0] = (byte) 0xC9;
        tlv[1] = 32;
        System.arraycopy(CardSim.ISSUER_KEY, 0, tlv, 2, 32);
        CardSim card = new CardSim(tlv);
        byte[] ek = TestSupport.hex(TestSupport.oracleKeyPair()[0]);
        assertEquals(OK, card.register(ek), "the key from the C9 TLV verifies the issuer MAC");
    }

    /**
     * Fault injection on NVM: corrupt the stored Â. The checksum check must refuse the ciphertext,
     * count the event, and terminate the applet after three events.
     */
    @Test
    void v2DetectsCorruptedMatrixAndTerminates() throws Exception {
        assumeTrue(TestSupport.hardened());
        byte[] ek = TestSupport.hex(TestSupport.oracleKeyPair()[0]);
        CardSim card = new CardSim();
        assertEquals(OK, card.register(ek));
        assertEquals(OK, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());

        Field f = MLKEMApplet.class.getDeclaredField("ahat");
        f.setAccessible(true);
        byte[] ahat = (byte[]) f.get(card.applet());

        for (int event = 1; event <= Config.MAX_ATTACKS; event++) {
            ahat[700 + event] ^= 0x01;   // one bit flip per event
            assertEquals(Sec.SW_ATTACK & 0xFFFF, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());
            assertEquals(0x6985, card.send(MLKEMApplet.INS_GET_CT, 0, 0, null, 16).sw(),
                    "no ciphertext after a detected fault");
            assertEquals(event, card.info()[2]);
        }
        int[] info = card.info();
        assertEquals(MLKEMApplet.ST_TERMINATED & 0xFFFF, info[1]);
        // terminated: every command but GET_INFO is refused, and Â is wiped
        assertEquals(0x6985, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());
        assertEquals(0x6985, card.send(MLKEMApplet.INS_LOAD_EK, 0, 0, Arrays.copyOf(ek, 64), -1).sw());
        for (byte b : ahat) {
            assertEquals(0, b);
        }
    }
}
