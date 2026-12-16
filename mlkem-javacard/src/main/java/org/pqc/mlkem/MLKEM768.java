package org.pqc.mlkem;

import javacard.framework.Util;
import javacard.security.RandomData;

/**
 * ML-KEM-768 encapsulation to one fixed peer key (FIPS 203, Algorithms 14 and 17).
 *
 * <p>Memory layout, Balanced profile:
 * <ul>
 * <li>Persistent: ek (1,184 B), H(ek) (32 B), the cached matrix in transposed
 * order, at[i][j] = SampleNTT(rho || i || j), unpacked as 16-bit values
 * (4,608 B), and 24 checksum words (V2).</li>
 * <li>Transient: ciphertext c (1,088 B), r-hat packed to 12 bits (1,152 B),
 * accumulator and work polynomials (2 x 512 B), Keccak state (200 B), SHAKE block
 * (168 B), G output (64 B), control state (8 B); V2 adds 160 B of random bytes.</li>
 * </ul>
 *
 * <p>Each u[i] is computed column by column into one accumulator, e1[i] is
 * added on the fly and the result is compressed straight into c. t-hat is
 * decoded from ek when v is computed, so no second copy is kept.
 */
public final class MLKEM768 {

    public static final short EK_LEN = (short) 1184;
    public static final short CT_LEN = (short) 1088;
    public static final short K_LEN = (short) 32;
    public static final short M_LEN = (short) 32;
    static final short RHO_OFF = (short) 1152;
    static final short POLY12_LEN = (short) 384;
    static final short POLY16_LEN = (short) 512;
    public static final short AHAT_LEN = (short) (9 * 512);
    public static final short CHK_LEN = (short) 24;
    public static final short RHAT_LEN = (short) 1152;
    public static final short BLK_LEN = (short) 168;
    public static final short G_LEN = (short) 64;
    public static final short RND_LEN = (short) 160;
    static final short V_OFF = (short) 960;

    /** Expected control-flow count of one V2 Encaps [FI-03]. */
    public static final short CF_EXPECTED = (short) (1
            + 3 * (1 + 896 + 1)
            + 3 * (3 * 64 + 896 + 1 + 64)
            + (3 * 64 + 896 + 1 + 32 + 128));

    /** Minimum non-zero coefficients in a CBD sample; a fault that zeroes r or e falls below [FI]. */
    static final short MIN_NONZERO = (short) 64;

    /** The six orders of three polynomials, for shuffling [SC-08]. */
    private static final byte[] ORDERS = { 0, 1, 2, 0, 2, 1, 1, 0, 2, 1, 2, 0, 2, 0, 1, 2, 1, 0 };

    // random byte layout (V2)
    private static final short R_ORDER_Y = 0;
    private static final short R_ORDER_U = 1;
    private static final short R_DELAY = 2;      // 12 bytes
    private static final short R_NTT = 16;       // 7 transforms x 14 bytes
    private static final short R_CBD = 114;      // 7 polynomials x 2 bytes
    private static final short R_ENC = 128;      // 3 x 2 for u, 2 for v, 2 for m

    // persistent peer key store
    private final byte[] ek;
    private final byte[] hek;
    private final byte[] ahat;
    private final short[] chk;

    // transient workspace
    private final byte[] ct;
    private final byte[] rhat;
    private final byte[] blk;
    private final byte[] g;
    private final byte[] rnd;
    private final short[] acc;
    private final short[] work;
    private final short[] state;
    private final Keccak xof;
    private final RandomData rng;

    /**
     * All arrays are allocated by the caller, once, at install time.
     * {@code rnd} and {@code rng} may be null in V1.
     */
    public MLKEM768(byte[] ek, byte[] hek, byte[] ahat, short[] chk,
                    byte[] ct, byte[] rhat, byte[] blk, byte[] g, byte[] rnd,
                    short[] acc, short[] work, short[] keccakState, short[] state,
                    RandomData rng) {
        this.ek = ek;
        this.hek = hek;
        this.ahat = ahat;
        this.chk = chk;
        this.ct = ct;
        this.rhat = rhat;
        this.blk = blk;
        this.g = g;
        this.rnd = rnd;
        this.acc = acc;
        this.work = work;
        this.state = state;
        this.xof = new Keccak(keccakState);
        this.rng = rng;
    }

    public byte[] ciphertext() {
        return ct;
    }

    public byte[] encapsulationKey() {
        return ek;
    }

    public short gate() {
        return state[Sec.GATE];
    }

    // ------------------------------------------------------------ register

    /**
     * Checks the peer key already written to {@code ek} and builds H(ek), the
     * matrix cache and (V2) the integrity checksums. Public data only.
     *
     * @return false if ek fails the FIPS 203 modulus check
     */
    public boolean registerPeer() {
        for (short p = 0; p < (short) 3; p++) {
            if (!Codec.modulusOk(ek, (short) (p * POLY12_LEN))) {
                return false;
            }
        }
        xof.init(Keccak.RATE_SHA3_256, Keccak.SHA3);
        xof.absorb(ek, (short) 0, EK_LEN);
        xof.squeeze(g, (short) 0, K_LEN);
        Util.arrayCopy(g, (short) 0, hek, (short) 0, K_LEN);

        for (short i = 0; i < (short) 3; i++) {
            for (short j = 0; j < (short) 3; j++) {
                Sampler.sampleNtt(xof, ek, RHO_OFF, (byte) i, (byte) j, work, (short) 0, blk);
                for (short k = 0; k < Poly.N; k++) {
                    Util.setShort(ct, (short) (k << 1), work[k]);
                }
                short p = (short) (i * 3 + j);
                Util.arrayCopy(ct, (short) 0, ahat, (short) (p * POLY16_LEN), POLY16_LEN);
                if (Config.HARDENED) {
                    checksum(work, chk, (short) (p << 1));
                }
            }
        }
        if (Config.HARDENED) {
            for (short j = 0; j < (short) 3; j++) {
                decodeT(j);
                checksum(work, chk, (short) (18 + (j << 1)));
            }
        }
        wipe();
        return true;
    }

    // -------------------------------------------------------------- encaps

    /**
     * Encaps with the given 32-byte message m (FIPS 203 ML-KEM.Encaps_internal).
     * The ciphertext is left in {@link #ciphertext()}; K is written to kOut.
     * The caller draws m from the TRNG and wipes it afterwards.
     */
    public void encaps(byte[] m, short mOff, byte[] kOut, short kOff) {
        short oy = 0;
        short ou = 0;
        if (Config.HARDENED) {
            rng.generateData(rnd, (short) 0, RND_LEN);
            state[Sec.CF] = 0;
            state[Sec.GATE] = Sec.FALSE_H;
            oy = (short) ((short) ((rnd[R_ORDER_Y] & 0xFF) % 6) * 3);
            ou = (short) ((short) ((rnd[R_ORDER_U] & 0xFF) % 6) * 3);
        }

        // (K, sigma) = G(m || H(ek))
        xof.init(Keccak.RATE_SHA3_512, Keccak.SHA3);
        xof.absorb(m, mOff, M_LEN);
        xof.absorb(hek, (short) 0, K_LEN);
        xof.squeeze(g, (short) 0, G_LEN);
        if (Config.HARDENED) {
            Sec.step(state, (short) 1);
            Sec.delay(rnd[R_DELAY]);
        }

        // y-hat = NTT(CBD(PRF(sigma, i))), packed to 12 bits
        for (short t = 0; t < (short) 3; t++) {
            short i = Config.HARDENED ? ORDERS[(short) (oy + t)] : t;
            sampleNoise(i, false);
            short cnt = Poly.ntt(work, (short) 0, rnd, (short) (R_NTT + 14 * i));
            if (Config.HARDENED) {
                Sec.step(state, cnt);
            }
            short off = (short) (i * POLY12_LEN);
            for (short k = 0; k < (short) 128; k++) {
                Codec.put12(rhat, off, k, work[(short) (k << 1)], work[(short) ((k << 1) + 1)]);
            }
            if (Config.HARDENED) {
                Sec.step(state, (short) 1);
                Sec.delay(rnd[(short) (R_DELAY + 1 + t)]);
            }
        }

        // u[i] = invNTT(sum_j at[i][j] o y-hat[j]) + e1[i], compressed to 10 bits
        for (short t = 0; t < (short) 3; t++) {
            short i = Config.HARDENED ? ORDERS[(short) (ou + t)] : t;
            for (short j = 0; j < (short) 3; j++) {
                loadA(i, j);
                short cnt = basemulAcc(j);
                if (Config.HARDENED) {
                    Sec.step(state, cnt);
                }
            }
            reduceAcc();
            short cnt = Poly.invNtt(acc, (short) 0, rnd, (short) (R_NTT + 14 * (3 + i)));
            if (Config.HARDENED) {
                Sec.step(state, cnt);
            }
            sampleNoise((short) (3 + i), true);
            cnt = encodeU(i);
            if (Config.HARDENED) {
                Sec.step(state, cnt);
                Sec.delay(rnd[(short) (R_DELAY + 4 + t)]);
            }
        }

        // v = invNTT(t-hat o y-hat) + e2 + Decompress_1(m), compressed to 4 bits
        for (short j = 0; j < (short) 3; j++) {
            decodeT(j);
            if (Config.HARDENED) {
                verifyChecksum((short) (18 + (j << 1)));
            }
            short cnt = basemulAcc(j);
            if (Config.HARDENED) {
                Sec.step(state, cnt);
            }
        }
        reduceAcc();
        short cnt = Poly.invNtt(acc, (short) 0, rnd, (short) (R_NTT + 14 * 6));
        if (Config.HARDENED) {
            Sec.step(state, cnt);
        }
        sampleNoise((short) 6, true);
        cnt = addMessage(m, mOff);
        if (Config.HARDENED) {
            Sec.step(state, cnt);
        }
        cnt = encodeV();
        if (Config.HARDENED) {
            Sec.step(state, cnt);
            Sec.delay(rnd[(short) (R_DELAY + 7)]);
            // every step ran exactly once [FI-03], checked twice [FI-02]
            Sec.checkEq(state[Sec.CF], CF_EXPECTED);
        }

        Util.arrayCopyNonAtomic(g, (short) 0, kOut, kOff, K_LEN);
        if (Config.HARDENED) {
            Sec.checkEq(state[Sec.CF], CF_EXPECTED);
            state[Sec.GATE] = Sec.TRUE_H;   // output gate opens last [FI-07, FI-10]
        }
        wipeSecrets();
    }

    // ----------------------------------------------------------- internals

    /** CBD noise from PRF(sigma, nonce): into work (overwrite) or added to acc. */
    private void sampleNoise(short nonce, boolean addToAcc) {
        Sampler.prf(xof, g, K_LEN, (byte) nonce, blk);
        byte ps = 0;
        byte pt = 0;
        if (Config.HARDENED) {
            ps = rnd[(short) (R_CBD + (nonce << 1))];
            pt = rnd[(short) (R_CBD + (nonce << 1) + 1)];
        }
        short nz = Sampler.cbd2(blk, addToAcc ? acc : work, (short) 0, addToAcc, ps, pt);
        if (Config.HARDENED) {
            Sec.checkAtLeast(nz, MIN_NONZERO);   // a zeroed r or e would reveal m
            Sec.step(state, (short) 1);
        }
    }

    /** Loads at[i][j] from NVM into work; V2 verifies its checksum on the way [FI-06]. */
    private void loadA(short i, short j) {
        short p = (short) (i * 3 + j);
        short base = (short) (p * POLY16_LEN);
        for (short k = 0; k < Poly.N; k++) {
            work[k] = Util.getShort(ahat, (short) (base + (short) (k << 1)));
        }
        if (Config.HARDENED) {
            verifyChecksum((short) (p << 1));
        }
    }

    /** t-hat[j] = ByteDecode_12 of ek, into work. */
    private void decodeT(short j) {
        short off = (short) (j * POLY12_LEN);
        for (short k = 0; k < Poly.N; k++) {
            work[k] = Codec.get12(ek, off, k);
        }
    }

    /** acc (+)= work o y-hat[j] in the NTT domain. Returns 64, the pair count. */
    private short basemulAcc(short j) {
        boolean first = j == 0;
        short rOff = (short) (j * POLY12_LEN);
        short pairs = 0;
        for (short i = 0; i < (short) 64; i++) {
            short zeta = Poly.ZETAS[(short) (64 + i)];
            short k = (short) (i << 2);
            basemul(k, rOff, zeta, first);
            basemul((short) (k + 2), rOff, (short) -zeta, first);
            pairs++;
        }
        return pairs;
    }

    private void basemul(short k, short rOff, short zeta, boolean first) {
        short a0 = work[k];
        short a1 = work[(short) (k + 1)];
        short b0 = Codec.get12(rhat, rOff, k);
        short b1 = Codec.get12(rhat, rOff, (short) (k + 1));
        short r0 = (short) (Poly.fqmul(Poly.fqmul(a1, b1), zeta) + Poly.fqmul(a0, b0));
        short r1 = (short) (Poly.fqmul(a0, b1) + Poly.fqmul(a1, b0));
        if (first) {
            acc[k] = r0;
            acc[(short) (k + 1)] = r1;
        } else {
            acc[k] += r0;
            acc[(short) (k + 1)] += r1;
        }
    }

    private void reduceAcc() {
        for (short k = 0; k < Poly.N; k++) {
            acc[k] = Poly.barrett(acc[k]);
        }
    }

    /** Compress_10 and ByteEncode_10 of acc into c[i*320 ..]. Returns 64, the group count. */
    private short encodeU(short i) {
        short start = 0;
        short stride = 1;
        if (Config.HARDENED) {
            start = (short) (rnd[(short) (R_ENC + (i << 1))] & 0x3F);
            stride = (short) ((rnd[(short) (R_ENC + (i << 1) + 1)] & 0x3F) | 1);
        }
        short base = (short) (i * 320);
        short groups = 0;
        for (short n = 0; n < (short) 64; n++) {
            short gi = (short) ((start + n * stride) & 0x3F);
            short k = (short) (gi << 2);
            short c0 = Codec.compress(Poly.toPositive(Poly.barrett(acc[k])), (short) 10);
            short c1 = Codec.compress(Poly.toPositive(Poly.barrett(acc[(short) (k + 1)])), (short) 10);
            short c2 = Codec.compress(Poly.toPositive(Poly.barrett(acc[(short) (k + 2)])), (short) 10);
            short c3 = Codec.compress(Poly.toPositive(Poly.barrett(acc[(short) (k + 3)])), (short) 10);
            short p = (short) (base + (short) (gi * 5));
            ct[p] = (byte) c0;
            ct[(short) (p + 1)] = (byte) ((c0 >> 8) | (c1 << 2));
            ct[(short) (p + 2)] = (byte) ((c1 >> 6) | (c2 << 4));
            ct[(short) (p + 3)] = (byte) ((c2 >> 4) | (c3 << 6));
            ct[(short) (p + 4)] = (byte) (c3 >> 2);
            groups++;
        }
        return groups;
    }

    /** acc += Decompress_1(ByteDecode_1(m)), with masks only. Returns 32, the byte count. */
    private short addMessage(byte[] m, short mOff) {
        short start = 0;
        short stride = 1;
        if (Config.HARDENED) {
            start = (short) (rnd[(short) (R_ENC + 8)] & 0x1F);
            stride = (short) ((rnd[(short) (R_ENC + 9)] & 0x1F) | 1);
        }
        short bytes = 0;
        for (short n = 0; n < (short) 32; n++) {
            short bi = (short) ((start + n * stride) & 0x1F);
            short mb = (short) (m[(short) (mOff + bi)] & 0xFF);
            short base = (short) (bi << 3);
            for (short b = 0; b < (short) 8; b++) {
                short bit = (short) ((mb >> b) & 1);
                acc[(short) (base + b)] += (short) ((short) -bit & Poly.HALF_Q);
            }
            bytes++;
        }
        return bytes;
    }

    /** Compress_4 and ByteEncode_4 of acc into c[960 ..]. Returns 128, the byte count. */
    private short encodeV() {
        short start = 0;
        short stride = 1;
        if (Config.HARDENED) {
            start = (short) (rnd[(short) (R_ENC + 6)] & 0x7F);
            stride = (short) ((rnd[(short) (R_ENC + 7)] & 0x7F) | 1);
        }
        short bytes = 0;
        for (short n = 0; n < (short) 128; n++) {
            short bi = (short) ((start + n * stride) & 0x7F);
            short k = (short) (bi << 1);
            short c0 = Codec.compress(Poly.toPositive(Poly.barrett(acc[k])), (short) 4);
            short c1 = Codec.compress(Poly.toPositive(Poly.barrett(acc[(short) (k + 1)])), (short) 4);
            ct[(short) (V_OFF + bi)] = (byte) (c0 | (c1 << 4));
            bytes++;
        }
        return bytes;
    }

    /** Fletcher-style checksum of the 256 values in work, into out[o], out[o+1]. */
    private static void checksum(short[] w, short[] out, short o) {
        short s1 = 0;
        short s2 = 0;
        for (short k = 0; k < Poly.N; k++) {
            s1 = (short) (s1 + w[k]);
            s2 = (short) (s2 + s1);
        }
        out[o] = s1;
        out[(short) (o + 1)] = s2;
    }

    /** Recomputes the checksum of work and compares it with the stored one [FI-06, SE-09]. */
    private void verifyChecksum(short o) {
        short s1 = 0;
        short s2 = 0;
        for (short k = 0; k < Poly.N; k++) {
            s1 = (short) (s1 + work[k]);
            s2 = (short) (s2 + s1);
        }
        Sec.checkEq(s1, chk[o]);
        Sec.checkEq(s2, chk[(short) (o + 1)]);
    }

    /** Wipes every secret of the workspace [SE-06, SC-12]. The ciphertext is public and stays. */
    public void wipeSecrets() {
        Util.arrayFillNonAtomic(g, (short) 0, G_LEN, (byte) 0);
        Util.arrayFillNonAtomic(rhat, (short) 0, RHAT_LEN, (byte) 0);
        Util.arrayFillNonAtomic(blk, (short) 0, BLK_LEN, (byte) 0);
        if (rnd != null) {
            Util.arrayFillNonAtomic(rnd, (short) 0, RND_LEN, (byte) 0);
        }
        for (short k = 0; k < Poly.N; k++) {
            acc[k] = 0;
            work[k] = 0;
        }
        xof.wipe();
    }

    /** Wipes the secrets and the ciphertext, and closes the output gate. */
    public void wipe() {
        wipeSecrets();
        Util.arrayFillNonAtomic(ct, (short) 0, CT_LEN, (byte) 0);
        state[Sec.CF] = 0;
        state[Sec.GATE] = Sec.FALSE_H;
    }
}
