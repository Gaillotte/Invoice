package org.pqc.mlkem;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.pqc.host.Suci;

/**
 * PQ-SUCI (profile PQ-A): SET_SUPI, GET IDENTITY with GET RESPONSE chaining, the scheme
 * against an independent host implementation, de-concealment by the home network, and
 * the V2 countermeasures.
 */
class SuciTest {

    static final byte[] SUPI = Suci.encodeSupi("001", "01", "0123456789", "0", 1);
    static final String IMSI = "001010123456789";

    // ------------------------------------------------------------ helpers

    /** A card with a registered peer key and the SUPI; V2 also LOCKed. */
    static CardSim personalised(String ek, byte[] supi, boolean lock) {
        CardSim card = new CardSim();
        assertEquals(0x9000, card.register(TestSupport.hex(ek)));
        assertEquals(0x9000, setSupi(card, supi));
        if (lock && TestSupport.hardened()) {
            assertEquals(0x9000, card.send(MLKEMApplet.INS_LOCK, 0, 0, null, -1).sw());
        }
        return card;
    }

    static int setSupi(CardSim card, byte[] supi) {
        byte[] data = supi;
        if (TestSupport.hardened()) {
            data = Arrays.copyOf(supi, supi.length + 32);
            System.arraycopy(CardSim.hmac(CardSim.ISSUER_KEY, supi), 0, data, supi.length, 32);
        }
        return card.send(MLKEMApplet.INS_SET_SUPI, 0, 0, data, -1).sw();
    }

    /** GET IDENTITY with Le, then GET RESPONSE (CLA cla) with Le = the count the card gives. */
    static byte[] getIdentity(CardSim card, int le, int cla) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        CardSim.Resp r = card.send(MLKEMApplet.INS_GET_IDENTITY, 0, MLKEMApplet.ID_SUCI, null, le);
        int guard = 0;
        while ((r.sw() & 0xFF00) == 0x6100) {
            out.write(r.data(), 0, r.data().length);
            assertTrue(++guard < 64);
            int next = r.sw() & 0xFF;
            int n = le == 0 ? next : Math.min(le, next == 0 ? 256 : next);
            r = card.raw(new byte[] { (byte) cla, (byte) 0xC0, 0, 0, (byte) n });
        }
        assertEquals(0x9000, r.sw(), "GET IDENTITY / GET RESPONSE");
        out.write(r.data(), 0, r.data().length);
        return out.toByteArray();
    }

    static byte[] getIdentity(CardSim card) {
        return getIdentity(card, 0, 0x00);
    }

    static Function<byte[], byte[]> sidf(String dk) {
        return c -> TestSupport.hex(TestSupport.oracleDecaps(dk, TestSupport.hex(c)));
    }

    // ------------------------------------------------------------ scheme

    @Test
    void kdfMatchesBouncyCastleX963() throws Exception {
        java.util.Random r = new java.util.Random(7);
        for (int i = 0; i < 5; i++) {
            byte[] z = new byte[32];
            byte[] info = new byte[i == 0 ? 0 : 1088];
            r.nextBytes(z);
            r.nextBytes(info);
            String ref = (String) TestSupport.oracle("x963", TestSupport.hex(z), TestSupport.hex(info), 64);
            assertEquals(ref, TestSupport.hex(Suci.x963(z, info, 64)));
        }
    }

    @Test
    void supiEncoding() {
        assertEquals("00f110" + "f0ff" + "1032547698" + "01" + "0c", TestSupport.hex(SUPI));
        byte[] three = Suci.encodeSupi("310", "260", "123456789", "1234", 7);
        assertEquals("130062" + "2143" + "21436587f9" + "07" + "0c", TestSupport.hex(three));
        assertThrows(IllegalArgumentException.class, () -> Suci.encodeSupi("01", "01", "0123456789", "0", 1));
    }

    /** V1 debug command: deterministic SUCI equals the host's, built on the ACVP Encaps vectors. */
    @Test
    void knownAnswerFromAcvpVectors() throws Exception {
        assumeTrue(!TestSupport.hardened(), "SUCI_DET is a V1 debug command");
        int n = 0;
        for (TestSupport.Encap v : TestSupport.encapVectors()) {
            if (n++ >= 5) {
                break;
            }
            CardSim card = personalised(v.ek(), SUPI, false);
            assertEquals(0x9000, card.send(MLKEMApplet.INS_SUCI_DET, 0, 0, TestSupport.hex(v.m()), -1).sw());
            byte[] suci = getIdentity(card);
            byte[] want = Suci.expected(SUPI, TestSupport.hex(v.k()), TestSupport.hex(v.c()));
            assertArrayEquals(want, suci, "tcId " + v.tcId());
        }
    }

    @Test
    void roundTripThroughTheSidf() throws Exception {
        String[] kp = TestSupport.oracleKeyPair();
        CardSim card = personalised(kp[0], SUPI, true);
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 20; i++) {
            byte[] suci = getIdentity(card);
            assertEquals(Suci.LEN, suci.length);
            assertEquals("0100f110f0ff0c01", TestSupport.hex(Arrays.copyOf(suci, 8)));
            Suci.Supi s = Suci.deconceal(suci, sidf(kp[1]));
            assertEquals(IMSI, s.imsi());
            assertEquals("0", s.header.routingIndicator);
            // unlinkable: c, encMSIN and tag all change from one SUCI to the next
            assertTrue(seen.add(TestSupport.hex(Arrays.copyOfRange(suci, 8, 1096))));
            assertTrue(seen.add(TestSupport.hex(Arrays.copyOfRange(suci, 1096, 1109))));
        }
    }

    @Test
    void modifiedCiphertextOrTailIsRejected() throws Exception {
        String[] kp = TestSupport.oracleKeyPair();
        CardSim card = personalised(kp[0], SUPI, true);
        byte[] suci = getIdentity(card);
        // the tail and positions spread over c: the implicit-rejection K changes, so does the tag
        for (int pos : new int[] { 8, 100, 700, 1095, 1096, 1100, 1101, 1108 }) {
            byte[] bad = suci.clone();
            bad[pos] ^= 0x01;
            assertThrows(SecurityException.class, () -> Suci.deconceal(bad, sidf(kp[1])), "byte " + pos);
        }
        // the wrong home network key
        String[] other = TestSupport.oracleKeyPair();
        assertThrows(SecurityException.class, () -> Suci.deconceal(suci, sidf(other[1])));
    }

    // ------------------------------------------------------------ APDU flow

    @Test
    void neverSentTwice() {
        String[] kp = TestSupport.oracleKeyPair();
        CardSim card = personalised(kp[0], SUPI, true);
        getIdentity(card);
        // nothing pending: GET RESPONSE refused
        assertEquals(0x6985, card.raw(new byte[] { 0, (byte) 0xC0, 0, 0, 0 }).sw());
        // a partial read, then GET IDENTITY again: a new SUCI, not the rest of the old one
        CardSim.Resp first = card.send(MLKEMApplet.INS_GET_IDENTITY, 0, 1, null, 0);
        assertEquals(0x6100, first.sw());
        assertEquals(255, first.data().length);
        byte[] again = getIdentity(card);
        assertFalse(Arrays.equals(first.data(), Arrays.copyOf(again, 255)));
    }

    @Test
    void chainingWithShortLe() throws Exception {
        String[] kp = TestSupport.oracleKeyPair();
        CardSim card = personalised(kp[0], SUPI, true);
        for (int le : new int[] { 0, 255, 100, 37 }) {
            for (int cla : new int[] { 0x00, 0x80 }) {
                byte[] suci = getIdentity(card, le, cla);
                assertEquals(Suci.LEN, suci.length, "Le " + le);
                assertEquals(IMSI, Suci.deconceal(suci, sidf(kp[1])).imsi());
            }
        }
        // the 61xx counts: 1,109 = 4 x 255 + 89, 61 00 while 256 or more remain
        CardSim.Resp r = card.send(MLKEMApplet.INS_GET_IDENTITY, 0, 1, null, 0);
        assertEquals(0x6100, r.sw());
        for (int i = 0; i < 2; i++) {
            r = card.raw(new byte[] { 0, (byte) 0xC0, 0, 0, 0 });
            assertEquals(0x6100, r.sw());
        }
        r = card.raw(new byte[] { 0, (byte) 0xC0, 0, 0, 0 });
        assertEquals(0x6159, r.sw());
        r = card.raw(new byte[] { 0, (byte) 0xC0, 0, 0, 0x59 });
        assertEquals(0x9000, r.sw());
        assertEquals(0x59, r.data().length);
    }

    @Test
    void preparedSuciIsReturnedAndSurvivesReselect() throws Exception {
        String[] kp = TestSupport.oracleKeyPair();
        CardSim card = personalised(kp[0], SUPI, true);
        assertEquals(0x9000, card.send(MLKEMApplet.INS_PREPARE_SUCI, 0, 0, null, -1).sw());
        byte[] c = ct(card).clone();
        card.sim.selectApplet(card.aid);           // deselect + select
        byte[] suci = getIdentity(card);
        assertArrayEquals(c, Arrays.copyOfRange(suci, 8, 1096), "the prepared SUCI is the one sent");
        assertEquals(IMSI, Suci.deconceal(suci, sidf(kp[1])).imsi());
    }

    @Test
    void encapsInvalidatesAPreparedSuci() throws Exception {
        String[] kp = TestSupport.oracleKeyPair();
        CardSim card = personalised(kp[0], SUPI, true);
        assertEquals(0x9000, card.send(MLKEMApplet.INS_PREPARE_SUCI, 0, 0, null, -1).sw());
        byte[] prepared = ct(card).clone();
        assertEquals(0x9000, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());
        byte[] encCt = card.getCt();
        byte[] suci = getIdentity(card);
        assertFalse(Arrays.equals(prepared, Arrays.copyOfRange(suci, 8, 1096)));
        assertFalse(Arrays.equals(encCt, Arrays.copyOfRange(suci, 8, 1096)));
        assertEquals(IMSI, Suci.deconceal(suci, sidf(kp[1])).imsi());
        // and a SUCI ends the Encaps session
        assertEquals(0x6985, card.send(MLKEMApplet.INS_ENCRYPT, 0, 0, new byte[16], 0).sw());
    }

    @Test
    void commandErrors() {
        String[] kp = TestSupport.oracleKeyPair();
        CardSim card = new CardSim();
        // no peer key, no SUPI
        assertEquals(0x6985, card.send(MLKEMApplet.INS_GET_IDENTITY, 0, 1, null, 0).sw());
        assertEquals(0x9000, card.register(TestSupport.hex(kp[0])));
        assertEquals(0x6985, card.send(MLKEMApplet.INS_GET_IDENTITY, 0, 1, null, 0).sw());
        assertEquals(0x6985, card.send(MLKEMApplet.INS_PREPARE_SUCI, 0, 0, null, -1).sw());
        // bad SET_SUPI records
        byte[] scheme = SUPI.clone();
        scheme[11] = 0x01;                                         // profile A is not this applet's
        assertEquals(0x6A80, setSupi(card, scheme));
        byte[] digit = SUPI.clone();
        digit[6] = (byte) 0xA1;                                    // nibble A is not a digit
        assertEquals(0x6A80, setSupi(card, digit));
        assertEquals(0x6700, card.send(MLKEMApplet.INS_SET_SUPI, 0, 0, new byte[11], -1).sw());
        assertEquals(0x9000, setSupi(card, SUPI));
        // GET IDENTITY: only P1 = 00, P2 = 01 (SUCI)
        assertEquals(0x6A86, card.send(MLKEMApplet.INS_GET_IDENTITY, 0, 2, null, 0).sw());
        assertEquals(0x6A86, card.send(MLKEMApplet.INS_GET_IDENTITY, 1, 1, null, 0).sw());
        // CLA 00 only for GET RESPONSE
        assertEquals(0x6E00, card.raw(new byte[] { 0, MLKEMApplet.INS_GET_IDENTITY, 0, 1, 0 }).sw());
        assertEquals(0x6985, card.raw(new byte[] { 0, (byte) 0xC0, 0, 0, 0 }).sw());
    }

    // ------------------------------------------------------------ V1 / V2

    @Test
    void v2SetSupiNeedsTheIssuerMacAndIsRefusedAfterLock() {
        assumeTrue(TestSupport.hardened());
        String[] kp = TestSupport.oracleKeyPair();
        CardSim card = new CardSim();
        assertEquals(0x9000, card.register(TestSupport.hex(kp[0])));
        byte[] data = Arrays.copyOf(SUPI, 44);                     // zero MAC
        assertEquals(0x6982, card.send(MLKEMApplet.INS_SET_SUPI, 0, 0, data, -1).sw());
        assertEquals(0x6700, card.send(MLKEMApplet.INS_SET_SUPI, 0, 0, SUPI, -1).sw());   // V1 form
        assertEquals(0x9000, setSupi(card, SUPI));
        assertEquals(0x9000, card.send(MLKEMApplet.INS_LOCK, 0, 0, null, -1).sw());
        assertEquals(0x6985, setSupi(card, Suci.encodeSupi("001", "01", "9999999999", "0", 1)));
        assertEquals(0x9000, card.send(MLKEMApplet.INS_PREPARE_SUCI, 0, 0, null, -1).sw());
        assertEquals(0x6D00, card.send(MLKEMApplet.INS_SUCI_DET, 0, 0, new byte[32], -1).sw());
    }

    @Test
    void corruptedSupi() throws Exception {
        String[] kp = TestSupport.oracleKeyPair();
        CardSim card = personalised(kp[0], SUPI, true);
        byte[] supi = supiArray(card);
        supi[7] ^= 0x10;                                          // one MSIN digit, in NVM
        CardSim.Resp r = card.send(MLKEMApplet.INS_GET_IDENTITY, 0, 1, null, 0);
        if (TestSupport.hardened()) {
            // V2: the SUPI checksum catches it before any output [FI-06]
            assertEquals(0x6FA0, r.sw());
            assertEquals(0, r.data().length);
            assertEquals(1, card.info()[2]);
        } else {
            // V1: no check, the card conceals the wrong identity
            assertEquals(0x6100, r.sw());
            byte[] rest = getIdentity(card);
            assertNotEquals(IMSI, Suci.deconceal(rest, sidf(kp[1])).imsi());
        }
    }

    @Test
    void v2ErrorDropsTheSuci() {
        assumeTrue(TestSupport.hardened());
        String[] kp = TestSupport.oracleKeyPair();
        CardSim card = personalised(kp[0], SUPI, true);
        assertEquals(0x6100, card.send(MLKEMApplet.INS_GET_IDENTITY, 0, 1, null, 0).sw());
        assertEquals(0x6D00, card.send(0x7E, 0, 0, null, -1).sw());
        assertEquals(0x6985, card.raw(new byte[] { 0, (byte) 0xC0, 0, 0, 0 }).sw());
    }

    // ------------------------------------------------------------ reflection

    private static Object suci(CardSim card) throws Exception {
        Field f = MLKEMApplet.class.getDeclaredField("suci");
        f.setAccessible(true);
        return f.get(card.applet());
    }

    private static byte[] supiArray(CardSim card) throws Exception {
        Object s = suci(card);
        Field f = s.getClass().getDeclaredField("supi");
        f.setAccessible(true);
        return (byte[]) f.get(s);
    }

    private static byte[] ct(CardSim card) {
        try {
            Field f = MLKEMApplet.class.getDeclaredField("kem");
            f.setAccessible(true);
            return ((MLKEM768) f.get(card.applet())).ciphertext();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
