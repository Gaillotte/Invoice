package org.pqc.mlkem;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.pqc.nvm.NvmLoader;
import org.pqc.nvm.NvmProbe;
import org.pqc.sim.OneShots;

import javacard.framework.Applet;

/**
 * The session commands write no NVM: ENCAPS, GET_CT, ENCRYPT, PREPARE_SUCI, GET IDENTITY and
 * GET RESPONSE, and the reselect between sessions [PERF-09].
 *
 * <p>The applet runs as a copy whose bytecode {@link NvmLoader} rewrote: every array store,
 * field store, allocation, Util copy or fill, transaction, key update and crypto call goes
 * through {@link NvmProbe}, which records each one that reaches persistent memory, including
 * any use of a persistent Cipher, MessageDigest or RandomData object (the platform may keep
 * their state in NVM; the session commands use the 3.0.5 one-shot objects instead). Writes
 * inside the platform's own one-shot objects are the platform's and are not seen here.
 */
class NvmWriteTest {

    private static Class<? extends Applet> applet;

    @BeforeEach
    void reset() {
        OneShots.reset();
    }

    @SuppressWarnings("unchecked")
    private static synchronized Class<? extends Applet> instrumented() throws Exception {
        if (applet == null) {
            applet = (Class<? extends Applet>) NvmLoader.instrumented(MLKEMApplet.class);
        }
        return applet;
    }

    /** A card of the instrumented applet with the peer key and the SUPI; V2 also LOCKed. */
    private static CardSim personalised() throws Exception {
        CardSim card = new CardSim(instrumented());
        assertEquals(0x9000, card.register(TestSupport.hex(TestSupport.oracleKeyPair()[0])));
        assertEquals(0x9000, SuciTest.setSupi(card, SuciTest.SUPI));
        if (TestSupport.hardened()) {
            assertEquals(0x9000, card.send(MLKEMApplet.INS_LOCK, 0, 0, null, -1).sw());
        }
        return card;
    }

    /** Runs one command (or chain) armed; returns what it wrote to NVM. Checks every one-shot object is closed. */
    private static List<String> armed(Runnable command) {
        List<String> w;
        NvmProbe.arm();
        try {
            command.run();
        } finally {
            w = NvmProbe.disarm();
        }
        assertEquals(0, OneShots.openNow(), "a one-shot object was left open");
        return w;
    }

    @Test
    void sessionCommandsWriteNoNvm() throws Exception {
        CardSim card = personalised();
        Map<String, List<String>> writes = new LinkedHashMap<>();
        for (int round = 0; round < 2; round++) {
            writes.put("ENCAPS", armed(() ->
                    assertEquals(0x9000, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw())));
            writes.put("GET_CT", armed(() -> assertEquals(MLKEM768.CT_LEN, card.getCt().length)));
            writes.put("ENCRYPT", armed(() ->
                    assertEquals(0x9000, card.send(MLKEMApplet.INS_ENCRYPT, 0, 0, new byte[32], 0).sw())));
            writes.put("PREPARE_SUCI", armed(() ->
                    assertEquals(0x9000, card.send(MLKEMApplet.INS_PREPARE_SUCI, 0, 0, null, -1).sw())));
            writes.put("reselect", armed(() -> assertTrue(card.sim.selectApplet(card.aid))));
            writes.put("GET IDENTITY + GET RESPONSE, prepared", armed(() ->
                    assertEquals(Suci.LEN, SuciTest.getIdentity(card).length)));
            writes.put("GET IDENTITY + GET RESPONSE, built on the spot", armed(() ->
                    assertEquals(Suci.LEN, SuciTest.getIdentity(card).length)));
            writes.put("GET IDENTITY + GET RESPONSE, Le = 0x80, CLA 80", armed(() ->
                    assertEquals(Suci.LEN, SuciTest.getIdentity(card, 0x80, 0x80).length)));
            List<String> bad = new ArrayList<>();
            writes.forEach((cmd, w) -> w.forEach(x -> bad.add(cmd + ": " + x)));
            assertTrue(bad.isEmpty(), "NVM writes:\n" + String.join("\n", bad));
        }
        // the crypto ran on one-shot objects
        assertTrue(OneShots.opened("RandomData") >= 2, "RandomData.OneShot");
        assertTrue(OneShots.opened("MessageDigest") >= 2 + 2 * 3 * (2 + 2 * (TestSupport.hardened() ? 2 : 1)),
                "MessageDigest.OneShot");
        assertTrue(OneShots.opened("Cipher") >= 2 * (1 + 3), "Cipher.OneShot");
    }

    /** The probe sees writes: personalisation writes NVM by design (ek, matrix, SUPI, life cycle). */
    @Test
    void probeSeesThePersonalisationWrites() throws Exception {
        CardSim card = new CardSim(instrumented());
        List<String> ek = armed(() ->
                assertEquals(0x9000, card.register(TestSupport.hex(TestSupport.oracleKeyPair()[0]))));
        assertTrue(ek.stream().anyMatch(w -> w.startsWith("Util.arrayCopy") && w.contains("loadEk")), ek.toString());
        assertTrue(ek.stream().anyMatch(w -> w.contains("field store MLKEMApplet.lifeCycle")), ek.toString());
        assertTrue(ek.stream().anyMatch(w -> w.startsWith("transaction")), ek.toString());
        List<String> supi = armed(() -> assertEquals(0x9000, SuciTest.setSupi(card, SuciTest.SUPI)));
        assertTrue(supi.stream().anyMatch(w -> w.contains("field store Suci.supiSet")), supi.toString());
        if (TestSupport.hardened()) {
            // the personalisation HMAC runs on the V2 persistent digest
            assertTrue(supi.stream().anyMatch(w -> w.startsWith("call on a persistent")), supi.toString());
        } else {
            assertFalse(supi.stream().anyMatch(w -> w.startsWith("call on a persistent")), supi.toString());
        }
    }
}
