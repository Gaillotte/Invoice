package org.pqc.mlkem;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Counts the bytecodes one Encaps executes, for the time estimate of
 * scripts/cap-time.py. Runs only under the profiling agent (gradle profileV1,
 * profileV2), which instruments the card classes; skipped in the normal suites.
 *
 * <p>Columns written to build/reports/time/prof-v1.tsv or prof-v2.tsv: the peer-key
 * registration, then each ENCAPS command, then the GET_CT commands of one session.
 */
class EncapsTimeTest {

    static final int RUNS = 20;

    @Test
    void countEncapsBytecodes() throws Exception {
        Class<?> prof;
        try {
            prof = Class.forName("org.pqc.prof.Prof");
        } catch (ClassNotFoundException e) {
            prof = null;
        }
        assumeTrue(prof != null, "needs the profiling agent: gradle profileV1 profileV2");
        Field on = prof.getField("on");
        Method reset = prof.getMethod("reset");
        Method snapshot = prof.getMethod("snapshot");
        Method write = prof.getMethod("write", String.class, List.class, List.class);

        String[] kp = TestSupport.oracleKeyPair();
        CardSim card = new CardSim();
        List<String> names = new ArrayList<>();
        List<Object> cols = new ArrayList<>();

        reset.invoke(null);
        on.setBoolean(null, true);
        assertEquals(0x9000, card.register(TestSupport.hex(kp[0])));
        on.setBoolean(null, false);
        names.add("register");
        cols.add(snapshot.invoke(null));

        for (int run = 1; run <= RUNS; run++) {
            reset.invoke(null);
            on.setBoolean(null, true);
            assertEquals(0x9000, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());
            on.setBoolean(null, false);
            names.add("encaps" + run);
            cols.add(snapshot.invoke(null));

            reset.invoke(null);
            on.setBoolean(null, true);
            byte[] ct = card.getCt();
            on.setBoolean(null, false);
            if (run == 1) {
                names.add("getct");
                cols.add(snapshot.invoke(null));
            }
            // the instrumented card still computes a ciphertext the peer can decapsulate
            byte[] k = TestSupport.hex(TestSupport.oracleDecaps(kp[1], TestSupport.hex(ct)));
            byte[] plain = new byte[16];
            CardSim.Resp r = card.send(MLKEMApplet.INS_ENCRYPT, 0, 0, plain, 0);
            assertEquals(0x9000, r.sw());
            assertArrayEquals(plain, CardSim.hostDecrypt(k, r.data()));
        }
        // PQ-SUCI: SET_SUPI, then GET IDENTITY (builds the SUCI, sends 255 B) and the four
        // GET RESPONSE commands that send the rest
        byte[] supi = SuciTest.SUPI;
        reset.invoke(null);
        on.setBoolean(null, true);
        assertEquals(0x9000, SuciTest.setSupi(card, supi));
        on.setBoolean(null, false);
        names.add("setsupi");
        cols.add(snapshot.invoke(null));
        for (int run = 1; run <= 3; run++) {
            reset.invoke(null);
            on.setBoolean(null, true);
            CardSim.Resp r = card.send(MLKEMApplet.INS_GET_IDENTITY, 0, MLKEMApplet.ID_SUCI, null, 0);
            on.setBoolean(null, false);
            assertEquals(0x6100, r.sw());
            names.add("getidentity" + run);
            cols.add(snapshot.invoke(null));
            reset.invoke(null);
            on.setBoolean(null, true);
            while ((r.sw() & 0xFF00) == 0x6100) {
                r = card.raw(new byte[] { 0, (byte) 0xC0, 0, 0, (byte) r.sw() });
            }
            on.setBoolean(null, false);
            assertEquals(0x9000, r.sw());
            if (run == 1) {
                names.add("getresponse");
                cols.add(snapshot.invoke(null));
            }
        }
        // a card class the agent could not instrument would leave its bytecodes uncounted
        assertEquals(List.of(), prof.getField("failed").get(null), "classes not instrumented");
        String out = System.getProperty("prof.out", "build/reports/time/prof-v" + TestSupport.version() + ".tsv");
        write.invoke(null, out, names, cols);
    }
}
