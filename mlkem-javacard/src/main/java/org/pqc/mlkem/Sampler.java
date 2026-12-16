package org.pqc.mlkem;

/** SampleNTT (rejection sampling with SHAKE128) and SamplePolyCBD for eta = 2. */
public final class Sampler {

    private Sampler() { }

    /**
     * SampleNTT(rho || j || i) into out[off..off+255]. Public data only: it runs
     * at peer-key registration to fill the cached matrix.
     *
     * @param blk scratch of at least 168 bytes
     */
    public static void sampleNtt(Keccak xof, byte[] rho, short rhoOff, byte j, byte i,
                                 short[] out, short off, byte[] blk) {
        xof.init(Keccak.RATE_SHAKE128, Keccak.SHAKE);
        xof.absorb(rho, rhoOff, (short) 32);
        xof.absorbByte(j);
        xof.absorbByte(i);
        short n = 0;
        while (n < Poly.N) {
            xof.squeeze(blk, (short) 0, Keccak.RATE_SHAKE128);
            for (short p = 0; p < Keccak.RATE_SHAKE128 && n < Poly.N; p += 3) {
                short b0 = (short) (blk[p] & 0xFF);
                short b1 = (short) (blk[(short) (p + 1)] & 0xFF);
                short b2 = (short) (blk[(short) (p + 2)] & 0xFF);
                short d1 = (short) (b0 | ((b1 & 0x0F) << 8));
                short d2 = (short) ((b1 >> 4) | (b2 << 4));
                if (d1 < Poly.Q) {
                    out[(short) (off + n)] = d1;
                    n++;
                }
                if (d2 < Poly.Q && n < Poly.N) {
                    out[(short) (off + n)] = d2;
                    n++;
                }
            }
        }
    }

    /** PRF_2(sigma, nonce) = SHAKE256(sigma || nonce, 128 bytes) into blk. */
    public static void prf(Keccak xof, byte[] sigma, short sOff, byte nonce, byte[] blk) {
        xof.init(Keccak.RATE_SHAKE256, Keccak.SHAKE);
        xof.absorb(sigma, sOff, (short) 32);
        xof.absorbByte(nonce);
        xof.squeeze(blk, (short) 0, (short) 128);
    }

    /**
     * SamplePolyCBD_2 from 128 bytes of blk. Constant time: bit counts with masks,
     * one byte (two coefficients) at a time in 16-bit arithmetic.
     * V2 visits the 32 four-byte words in a random affine order (SC-08).
     *
     * @param add true to add into out instead of overwriting
     * @return V2: number of non-zero coefficients produced, for the fault check; V1: 0
     */
    public static short cbd2(byte[] blk, short[] out, short off, boolean add, byte permStart, byte permStride) {
        short start = 0;
        short stride = 1;
        if (Config.HARDENED) {
            start = (short) (permStart & 0x1F);
            stride = (short) ((permStride & 0x1F) | 1);
        }
        short nonZero = 0;
        for (short i = 0; i < (short) 32; i++) {
            short w = Config.HARDENED ? (short) ((start + i * stride) & 0x1F) : i;
            short p = (short) (w << 2);
            short idx = (short) (off + (short) (w << 3));
            short stop = (short) (p + 4);
            for (; p < stop; p++) {
                short v = (short) (blk[p] & 0xFF);
                short d = (short) ((v & 0x55) + ((v >> 1) & 0x55));
                short c0 = (short) ((d & 3) - ((d >> 2) & 3));
                short c1 = (short) (((d >> 4) & 3) - ((d >> 6) & 3));
                short idx1 = (short) (idx + 1);
                if (add) {
                    out[idx] += c0;
                    out[idx1] += c1;
                } else {
                    out[idx] = c0;
                    out[idx1] = c1;
                }
                if (Config.HARDENED) {
                    nonZero += (short) (((c0 | (short) -c0) >> 15) & 1);
                    nonZero += (short) (((c1 | (short) -c1) >> 15) & 1);
                }
                idx = (short) (idx + 2);
            }
        }
        return nonZero;
    }
}
