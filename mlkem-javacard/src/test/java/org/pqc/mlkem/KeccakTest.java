package org.pqc.mlkem;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.pqc.mlkem.TestSupport.hex;

import java.security.MessageDigest;
import java.util.Random;

import org.junit.jupiter.api.Test;

/** Keccak against the JDK (SHA3-256, SHA3-512) and BouncyCastle (SHAKE128, SHAKE256). */
class KeccakTest {

    private final Keccak k = new Keccak(new short[Keccak.STATE_LEN]);

    private byte[] run(short rate, byte domain, byte[] in, int outLen, int chunk) {
        k.init(rate, domain);
        for (int o = 0; o < in.length; o += chunk) {
            int n = Math.min(chunk, in.length - o);
            k.absorb(in, (short) o, (short) n);
        }
        byte[] out = new byte[outLen];
        int o = 0;
        while (o < outLen) {          // squeeze in uneven pieces to cross block boundaries
            int n = Math.min(37, outLen - o);
            k.squeeze(out, (short) o, (short) n);
            o += n;
        }
        return out;
    }

    @Test
    void sha3MatchesJdk() throws Exception {
        Random r = new Random(1);
        for (int len = 0; len <= 400; len += 7) {
            byte[] in = new byte[len];
            r.nextBytes(in);
            assertEquals(hex(MessageDigest.getInstance("SHA3-256").digest(in)),
                    hex(run(Keccak.RATE_SHA3_256, Keccak.SHA3, in, 32, 1 + len % 50)), "SHA3-256 len " + len);
            assertEquals(hex(MessageDigest.getInstance("SHA3-512").digest(in)),
                    hex(run(Keccak.RATE_SHA3_512, Keccak.SHA3, in, 64, 1 + len % 50)), "SHA3-512 len " + len);
        }
    }

    @Test
    void shakeKnownAnswers() {
        assertEquals("7f9c2ba4e88f827d616045507605853ed73b8093f6efbc88eb1a6eacfa66ef26",
                hex(run(Keccak.RATE_SHAKE128, Keccak.SHAKE, new byte[0], 32, 1)));
        assertEquals("46b9dd2b0ba88d13233b3feb743eeb243fcd52ea62b81b82b50c27646ed5762f",
                hex(run(Keccak.RATE_SHAKE256, Keccak.SHAKE, new byte[0], 32, 1)));
    }

    @Test
    void shakeMatchesBouncyCastle() {
        Random r = new Random(2);
        for (int len = 0; len <= 340; len += 17) {
            byte[] in = new byte[len];
            r.nextBytes(in);
            assertEquals(TestSupport.oracle("shake", 128, hex(in), 504),
                    hex(run(Keccak.RATE_SHAKE128, Keccak.SHAKE, in, 504, 13)), "SHAKE128 len " + len);
            assertEquals(TestSupport.oracle("shake", 256, hex(in), 300),
                    hex(run(Keccak.RATE_SHAKE256, Keccak.SHAKE, in, 300, 13)), "SHAKE256 len " + len);
        }
    }
}
