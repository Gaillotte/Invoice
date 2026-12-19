package org.pqc.mlkem;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntSupplier;

import org.junit.jupiter.api.Test;

/**
 * Power cuts [TST-05, JC-06]. jCardSim cannot cut power inside a command, so the cut
 * falls between two commands: a card reset, which clears the CLEAR_ON_RESET arrays and
 * deselects the applet. At every point of the personalisation the persistent state must
 * be one of the defined states, a half-built peer key must never be used, and the
 * personalisation must be able to go on. Cuts inside a command need the real card
 * (TST-10); the code is written for them (non-atomic writes only while the slot is invalid,
 * the state and the load position written last).
 */
class TearingTest {

    private static final int OK = 0x9000;

    /**
     * A power cut: every transient array is cleared, as a card does at the next reset. jCardSim
     * 2.2.2 keeps the CLEAR_ON_RESET arrays in a list but never clears them, so the test does it.
     */
    private static void powerCut(CardSim card) throws ReflectiveOperationException {
        card.sim.reset();
        Field tmf = Class.forName("com.licel.jcardsim.base.SimulatorSystem").getDeclaredField("transientMemory");
        tmf.setAccessible(true);
        Object tm = tmf.get(null);
        for (String list : new String[] { "clearOnReset", "clearOnDeselect" }) {
            Field lf = tm.getClass().getDeclaredField(list);
            lf.setAccessible(true);
            for (Object a : (List<?>) lf.get(tm)) {
                if (a instanceof byte[] b) {
                    Arrays.fill(b, (byte) 0);
                } else if (a instanceof short[] sh) {
                    Arrays.fill(sh, (short) 0);
                } else if (a instanceof boolean[] bo) {
                    Arrays.fill(bo, false);
                } else if (a instanceof Object[] o) {
                    Arrays.fill(o, null);
                }
            }
        }
        card.sim.selectApplet(card.aid);
    }

    /** The personalisation as a list of commands: LOAD_EK parts, COMMIT_EK, SET_SUPI, V2 LOCK. */
    private static List<IntSupplier> personalisation(CardSim card, byte[] ek) {
        List<IntSupplier> steps = new ArrayList<>();
        for (int off = 0; off < ek.length; off += 200) {
            final int o = off;
            final byte[] part = Arrays.copyOfRange(ek, off, Math.min(ek.length, off + 200));
            steps.add(() -> card.send(MLKEMApplet.INS_LOAD_EK, o >> 8, o & 0xFF, part, -1).sw());
        }
        final byte[] mac = TestSupport.hardened() ? CardSim.hmac(CardSim.ISSUER_KEY, ek) : null;
        steps.add(() -> card.send(MLKEMApplet.INS_COMMIT_EK, 0, 0, mac, -1).sw());
        steps.add(() -> SuciTest.setSupi(card, SuciTest.SUPI));
        if (TestSupport.hardened()) {
            steps.add(() -> card.send(MLKEMApplet.INS_LOCK, 0, 0, null, -1).sw());
        }
        return steps;
    }

    @Test
    void personalisationSurvivesAPowerCutBetweenAnyTwoCommands() throws Exception {
        String[] kp = TestSupport.oracleKeyPair();
        byte[] ek = TestSupport.hex(kp[0]);
        int n = personalisation(new CardSim(), ek).size();
        for (int cut = 0; cut <= n; cut++) {
            CardSim card = new CardSim();
            List<IntSupplier> steps = personalisation(card, ek);
            for (int i = 0; i < cut; i++) {
                assertEquals(OK, steps.get(i).getAsInt(), "step " + i);
            }
            powerCut(card);

            int state = card.info()[1];
            boolean registered = state == (MLKEMApplet.ST_PERSONALISED & 0xFFFF)
                    || state == (MLKEMApplet.ST_LOCKED & 0xFFFF);
            assertTrue(registered || state == (MLKEMApplet.ST_INSTALLED & 0xFFFF), "cut " + cut + ": state");
            // before COMMIT_EK the half-built key is never used
            assertEquals(cut > n - (TestSupport.hardened() ? 3 : 2), registered, "cut " + cut);
            if (!registered) {
                assertEquals(0x6985, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());
            }

            // the personalisation goes on where it stopped
            for (int i = cut; i < n; i++) {
                assertEquals(OK, steps.get(i).getAsInt(), "cut " + cut + ", step " + i);
            }
            assertEquals(OK, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());
            byte[] ct = card.getCt();
            assertEquals(32, TestSupport.hex(TestSupport.oracleDecaps(kp[1], TestSupport.hex(ct))).length);
            byte[] suci = SuciTest.getIdentity(card);
            assertEquals(SuciTest.IMSI, org.pqc.host.Suci.deconceal(suci, SuciTest.sidf(kp[1])).imsi());
        }
    }

    /** A SUCI lives in CLEAR_ON_RESET RAM: a power cut loses it, and the next one is new and valid. */
    @Test
    void aPowerCutDropsThePreparedOrPartlySentSuci() throws Exception {
        String[] kp = TestSupport.oracleKeyPair();
        CardSim card = SuciTest.personalised(kp[0], SuciTest.SUPI, true);
        assertEquals(OK, card.send(MLKEMApplet.INS_PREPARE_SUCI, 0, 0, null, -1).sw());
        powerCut(card);
        assertEquals(0x6985, card.raw(new byte[] { 0x00, (byte) 0xC0, 0, 0, 0 }).sw());

        CardSim.Resp first = card.send(MLKEMApplet.INS_GET_IDENTITY, 0, MLKEMApplet.ID_SUCI, null, 0);
        assertEquals(0x6100, first.sw() & 0xFF00);
        powerCut(card);
        assertEquals(0x6985, card.raw(new byte[] { 0x00, (byte) 0xC0, 0, 0, 0 }).sw());

        byte[] suci = SuciTest.getIdentity(card);
        assertEquals(SuciTest.IMSI, org.pqc.host.Suci.deconceal(suci, SuciTest.sidf(kp[1])).imsi());
        assertTrue(!Arrays.equals(Arrays.copyOf(first.data(), 200), Arrays.copyOf(suci, 200))
                || first.data().length < 200, "a new SUCI after the cut");
        assertArrayEquals(Arrays.copyOf(first.data(), 8), Arrays.copyOf(suci, 8), "same header");
    }
}
