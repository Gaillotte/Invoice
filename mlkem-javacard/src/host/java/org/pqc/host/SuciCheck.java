package org.pqc.host;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;

/**
 * End-to-end check of PQ-SUCI: GET IDENTITY on the card, de-concealment by the home
 * network (SIDF) on the host, and the identity found must be the expected IMSI.
 */
public final class SuciCheck {

    private SuciCheck() {
    }

    /**
     * Runs {@code runs} GET IDENTITY commands. {@code decaps} is the home network: c -> K.
     * Returns a one-line report; throws on any mismatch.
     */
    public static String run(MlkemCard card, String imsi, int runs, Function<byte[], byte[]> decaps)
            throws Exception {
        Set<String> seen = new HashSet<>();
        long totalNs = 0;
        for (int i = 0; i < runs; i++) {
            long t0 = System.nanoTime();
            byte[] suci = card.getIdentity();
            totalNs += System.nanoTime() - t0;
            if (suci.length != Suci.LEN) {
                throw new IllegalStateException("run " + i + ": SUCI of " + suci.length + " bytes");
            }
            if (!seen.add(MlkemCard.hex(Arrays.copyOfRange(suci, Suci.HEAD_LEN, Suci.LEN)))) {
                throw new IllegalStateException("run " + i + ": the card repeated a SUCI");
            }
            Suci.Supi supi = Suci.deconceal(suci, decaps);
            if (imsi != null && !supi.imsi().equals(imsi)) {
                throw new IllegalStateException("run " + i + ": de-concealed " + supi.imsi() + ", expected " + imsi);
            }
        }
        return String.format("PASS: %d SUCIs, all distinct, all de-concealed to the expected SUPI;"
                + " GET IDENTITY + GET RESPONSE %.0f ms on average", runs, totalNs / 1e6 / runs);
    }
}
