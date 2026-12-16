package org.pqc.mlkem;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.Test;
import org.pqc.host.Check;
import org.pqc.host.MlkemCard;
import org.pqc.host.Transport;

/**
 * The host tool's flow (what scripts/card-test.sh runs on a real card), here over the
 * simulator instead of a PC/SC reader.
 */
class HostFlowTest {

    private static MlkemCard host(CardSim sim) throws Exception {
        // jCardSim 2.2.2 passes SELECT to the applet; a card's runtime handles it, so do that here
        Transport t = cmd -> {
            if (cmd[0] == 0 && cmd[1] == (byte) 0xA4 && cmd[2] == 4) {
                byte[] aid = java.util.Arrays.copyOfRange(cmd, 5, 5 + cmd[4]);
                return java.util.Arrays.equals(aid, CardSim.AID_BYTES) && sim.sim.selectApplet(sim.aid)
                        ? new byte[] { (byte) 0x90, 0 } : new byte[] { 0x6A, (byte) 0x82 };
            }
            return sim.sim.transmitCommand(cmd);
        };
        MlkemCard card = new MlkemCard(t);
        card.select();
        return card;
    }

    @Test
    void personaliseThenCheck() throws Exception {
        String[] kp = TestSupport.oracleKeyPair();
        CardSim sim = new CardSim();
        MlkemCard card = host(sim);
        assertEquals(TestSupport.version(), card.info().version);
        byte[] issuerKey = TestSupport.hardened() ? CardSim.ISSUER_KEY : null;
        card.personalise(TestSupport.hex(kp[0]), issuerKey, TestSupport.hardened());
        assertEquals(TestSupport.hardened() ? MlkemCard.ST_LOCKED : MlkemCard.ST_PERSONALISED, card.info().state);

        String report = Check.run(card, TestSupport.hex(kp[1]), 4,
                (dk, c) -> TestSupport.hex(TestSupport.oracleDecaps(TestSupport.hex(dk), TestSupport.hex(c))));
        assertTrue(report.startsWith("PASS"), report);
    }

    @Test
    void checkFailsWithTheWrongPeerKey() throws Exception {
        String[] kp = TestSupport.oracleKeyPair();
        String[] other = TestSupport.oracleKeyPair();
        MlkemCard card = host(new CardSim());
        card.personalise(TestSupport.hex(kp[0]), TestSupport.hardened() ? CardSim.ISSUER_KEY : null, false);
        Exception e = assertThrows(IllegalStateException.class, () -> Check.run(card, TestSupport.hex(other[1]), 1,
                (dk, c) -> TestSupport.hex(TestSupport.oracleDecaps(TestSupport.hex(dk), TestSupport.hex(c)))));
        assertTrue(e.getMessage().contains("does not match"));
    }

    @Test
    void v2PersoWithTheWrongIssuerKeyIsRefused() throws Exception {
        assumeTrue(TestSupport.hardened());
        MlkemCard card = host(new CardSim());
        byte[] wrong = new byte[32];
        MlkemCard.CardError e = assertThrows(MlkemCard.CardError.class,
                () -> card.personalise(TestSupport.hex(TestSupport.oracleKeyPair()[0]), wrong, false));
        assertEquals(0x6982, e.sw);
    }
}
