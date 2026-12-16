package org.pqc.host;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.function.BiFunction;

/**
 * End-to-end check of a personalised card: ENCAPS on the card, Decaps by the peer, then the
 * card encrypts a random block under the derived session key and the peer decrypts it.
 */
public final class Check {

    private Check() {
    }

    /**
     * Runs {@code runs} sessions. {@code decaps} is the peer: (dk, c) -> K.
     * Returns a one-line report; throws on any mismatch.
     */
    public static String run(MlkemCard card, byte[] dk, int runs, BiFunction<byte[], byte[], byte[]> decaps)
            throws Exception {
        SecureRandom rnd = new SecureRandom();
        byte[] previous = null;
        long totalNs = 0;
        for (int i = 0; i < runs; i++) {
            long t0 = System.nanoTime();
            byte[] c = card.encaps();
            totalNs += System.nanoTime() - t0;
            if (previous != null && Arrays.equals(previous, c)) {
                throw new IllegalStateException("run " + i + ": the card repeated a ciphertext");
            }
            previous = c;
            byte[] k = decaps.apply(dk, c);
            byte[] plain = new byte[32];
            rnd.nextBytes(plain);
            byte[] back = MlkemCard.peerDecrypt(k, card.encrypt(plain));
            if (!Arrays.equals(plain, back)) {
                throw new IllegalStateException("run " + i + ": the peer's K does not match the card's");
            }
        }
        return String.format("PASS: %d sessions, card and peer agree on K; ENCAPS + GET_CT %.0f ms on average",
                runs, totalNs / 1e6 / runs);
    }
}
