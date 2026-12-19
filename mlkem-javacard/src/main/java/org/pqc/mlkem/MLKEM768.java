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
    /** q^-1 mod 2^16 and round(2^26 / q), for the reductions written out in the loops. */
    private static final int QINV = -3327;
    private static final int BARRETT_V = 20159;

    /** Expected control-flow count of one V2 Encaps [FI-03]. */
    public static final short CF_EXPECTED = (short) (1
            + 3 * (1 + 896 + 1)
            + 3 * (3 * 64 + 896 + 1 + 64)
            + (3 * 64 + 896 + 1 + 32 + 128));

    /** Minimum non-zero coefficients in a CBD sample; a fault that zeroes r or e falls below [FI]. */
    /** Shorts in the V2 state array (control-flow counter, output gate); equals Sec.STATE_LEN. */
    static final short STATE_LEN = (short) 2;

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
    /** V2 control-flow counter and output gate; null in V1. Read by the applet and the tests. */
    final short[] state;
    private final Keccak xof;

    /**
     * All arrays are allocated by the caller, once, at install time.
     * {@code chk}, {@code state} and {@code rnd} may be null in V1. V2 draws its
     * countermeasure randomness from a one-shot generator ({@code RandomData.OneShot}).
     */
    public MLKEM768(byte[] ek, byte[] hek, byte[] ahat, short[] chk,
                    byte[] ct, byte[] rhat, byte[] blk, byte[] g, byte[] rnd,
                    short[] acc, short[] work, short[] keccakState, short[] state) {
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
    }

    /**
     * buf[off..+len] from the platform RNG, on a one-shot generator opened and closed here,
     * also when it throws: no generator state is kept in a persistent object [PERF-09].
     * ALG_SECURE_RANDOM is deprecated in 3.0.5 but present on every card, unlike the
     * optional ALG_TRNG and ALG_KEYGENERATION that replace it.
     */
    @SuppressWarnings("deprecation")
    public static void random(byte[] buf, short off, short len) {
        RandomData.OneShot r = RandomData.OneShot.open(RandomData.ALG_SECURE_RANDOM);
        try {
            r.nextBytes(buf, off, len);
        } finally {
            r.close();
        }
    }

    /**
     * The 1,152-byte r-hat buffer, zero between operations: Encaps and the wipes clear it.
     * A caller may use it as working space after Encaps and must wipe it after use.
     */
    public byte[] workspace() {
        return rhat;
    }

    public byte[] ciphertext() {
        return ct;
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
        Util.arrayCopyNonAtomic(g, (short) 0, hek, (short) 0, K_LEN);   // slot still invalid: no atomicity needed [JC-05]

        for (short i = 0; i < (short) 3; i++) {
            for (short j = 0; j < (short) 3; j++) {
                Sampler.sampleNtt(xof, ek, RHO_OFF, (byte) i, (byte) j, work, (short) 0, blk);
                for (short k = 0; k < Poly.N; k++) {
                    Util.setShort(ct, (short) (k << 1), work[k]);
                }
                short p = (short) (i * 3 + j);
                Util.arrayCopyNonAtomic(ct, (short) 0, ahat, (short) (p * POLY16_LEN), POLY16_LEN);
                if (Config.HARDENED) {
                    Sec.checksum(work, chk, (short) (p << 1));
                }
            }
        }
        if (Config.HARDENED) {
            // t-hat[j] = ByteDecode_12 of ek, into work; inline so that V1 carries no copy
            short p = 0;
            for (short j = 0; j < (short) 3; j++) {
                for (short k = 0; k < Poly.N; k = (short) (k + 2)) {
                    short x0 = (short) (ek[p] & 0xFF);
                    short x1 = (short) (ek[(short) (p + 1)] & 0xFF);
                    short x2 = (short) (ek[(short) (p + 2)] & 0xFF);
                    work[k] = (short) (x0 | ((x1 & 0x0F) << 8));
                    work[(short) (k + 1)] = (short) ((x1 >> 4) | (x2 << 4));
                    p = (short) (p + 3);
                }
                Sec.checksum(work, chk, (short) (18 + (j << 1)));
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
            random(rnd, (short) 0, RND_LEN);
            state[Sec.CF] = 0;
            state[Sec.GATE] = Sec.FALSE_H;
            // a random order 0..5 by multiply and shift: no % on a secret-dependent value [SEC-01, PERF-07]
            oy = (short) ((short) (((rnd[R_ORDER_Y] & 0xFF) * 6) >> 8) * 3);
            ou = (short) ((short) (((rnd[R_ORDER_U] & 0xFF) * 6) >> 8) * 3);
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
            for (short k = 0; k < Poly.N; k = (short) (k + 2)) {   // ByteEncode_12, inline
                short a0 = work[k];
                short a1 = work[(short) (k + 1)];
                rhat[off] = (byte) a0;
                rhat[(short) (off + 1)] = (byte) ((a0 >> 8) | (a1 << 4));
                rhat[(short) (off + 2)] = (byte) (a1 >> 4);
                off = (short) (off + 3);
            }
            if (Config.HARDENED) {
                Sec.step(state, (short) 1);
                Sec.delay(rnd[(short) (R_DELAY + 1 + t)]);
            }
        }

        // u[i] = invNTT(sum_j at[i][j] o y-hat[j]) + e1[i], compressed to 10 bits
        for (short t = 0; t < (short) 3; t++) {
            short i = Config.HARDENED ? ORDERS[(short) (ou + t)] : t;
            short cnt = mulRow(i);
            if (Config.HARDENED) {
                Sec.step(state, cnt);
            }
            cnt = Poly.invNtt(acc, (short) 0, rnd, (short) (R_NTT + 14 * (3 + i)));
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
        short cnt = mulRow((short) 3);
        if (Config.HARDENED) {
            Sec.step(state, cnt);
        }
        cnt = Poly.invNtt(acc, (short) 0, rnd, (short) (R_NTT + 14 * 6));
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

    /**
     * acc = sum over j of row[j] o y-hat[j], one pass for the whole row. row is
     * the cached A-hat row i (16-bit big-endian words in NVM) for i < 3, or t-hat
     * (12-bit packed in ek) for i = 3. For each group of four coefficients the three
     * products are summed in int and reduced once: 5 Montgomery reductions per pair
     * of coefficients instead of 9, no copy of A-hat into RAM, no read-modify-write
     * of acc, no separate reduction pass. Every factor is in [0, q), so each sum
     * stays below 3 * 2 q^2 < q 2^15, and the result is below q in absolute value.
     *
     * <p>V2 computes the Fletcher checksums of the three row polynomials in the same
     * pass, four coefficients at a time, and checks them against the ones stored at
     * registration before the row is used any further [FI-06, SE-09]. A corrupted
     * row therefore stops Encaps before any output, without a second read of A-hat.
     *
     * @return in V2, the number of coefficient groups processed (192), for the
     *         control-flow counter; 0 in V1
     */
    private short mulRow(short i) {
        final byte[] r = rhat;
        final byte[] a = i < (short) 3 ? ahat : ek;
        final short[] out = acc;
        final boolean wide = i < (short) 3;
        final short base = wide ? (short) (i * 3 * POLY16_LEN) : 0;
        short f10 = 0;   // V2 checksums of row[0], row[1], row[2]: s1 and s2 of each
        short f20 = 0;
        short f11 = 0;
        short f21 = 0;
        short f12 = 0;
        short f22 = 0;
        short groups = 0;
        for (short k = 0; k < Poly.N; k = (short) (k + 4)) {
            short zeta = Poly.ZETAS[(short) (64 + (k >> 2))];
            short packed = (short) (k + (short) (k >> 1));    // byte offset of coefficient k at 12 bits
            int s0 = 0;
            int s1 = 0;
            int s2 = 0;
            int s3 = 0;
            for (short j = 0; j < (short) 3; j++) {
                short p = (short) (j * POLY12_LEN + packed);
                short x0 = (short) (r[p] & 0xFF);
                short x1 = (short) (r[(short) (p + 1)] & 0xFF);
                short x2 = (short) (r[(short) (p + 2)] & 0xFF);
                short b0 = (short) (x0 | ((x1 & 0x0F) << 8));
                short b1 = (short) ((x1 >> 4) | (x2 << 4));
                x0 = (short) (r[(short) (p + 3)] & 0xFF);
                x1 = (short) (r[(short) (p + 4)] & 0xFF);
                x2 = (short) (r[(short) (p + 5)] & 0xFF);
                short b2 = (short) (x0 | ((x1 & 0x0F) << 8));
                short b3 = (short) ((x1 >> 4) | (x2 << 4));
                short a0;
                short a1;
                short a2;
                short a3;
                if (wide) {
                    short q = (short) (base + j * POLY16_LEN + (short) (k << 1));
                    a0 = (short) ((a[q] << 8) | (a[(short) (q + 1)] & 0xFF));
                    a1 = (short) ((a[(short) (q + 2)] << 8) | (a[(short) (q + 3)] & 0xFF));
                    a2 = (short) ((a[(short) (q + 4)] << 8) | (a[(short) (q + 5)] & 0xFF));
                    a3 = (short) ((a[(short) (q + 6)] << 8) | (a[(short) (q + 7)] & 0xFF));
                } else {
                    x0 = (short) (a[p] & 0xFF);
                    x1 = (short) (a[(short) (p + 1)] & 0xFF);
                    x2 = (short) (a[(short) (p + 2)] & 0xFF);
                    a0 = (short) (x0 | ((x1 & 0x0F) << 8));
                    a1 = (short) ((x1 >> 4) | (x2 << 4));
                    x0 = (short) (a[(short) (p + 3)] & 0xFF);
                    x1 = (short) (a[(short) (p + 4)] & 0xFF);
                    x2 = (short) (a[(short) (p + 5)] & 0xFF);
                    a2 = (short) (x0 | ((x1 & 0x0F) << 8));
                    a3 = (short) ((x1 >> 4) | (x2 << 4));
                }
                if (Config.HARDENED) {
                    // Fletcher over a0..a3 at once: s2 += 4 s1 + 4 a0 + 3 a1 + 2 a2 + a3
                    short t2 = (short) (a0 + a1);
                    short t3 = (short) (t2 + a2);
                    short t4 = (short) (t3 + a3);
                    short w = (short) ((short) (a0 + t2) + (short) (t3 + t4));
                    if (j == 0) {
                        f20 = (short) (f20 + (short) (f10 << 2) + w);
                        f10 = (short) (f10 + t4);
                    } else if (j == 1) {
                        f21 = (short) (f21 + (short) (f11 << 2) + w);
                        f11 = (short) (f11 + t4);
                    } else {
                        f22 = (short) (f22 + (short) (f12 << 2) + w);
                        f12 = (short) (f12 + t4);
                    }
                    groups++;
                }
                int m = a1 * b1;
                s0 += (short) ((m - (short) (m * QINV) * Poly.Q) >> 16) * zeta + a0 * b0;
                s1 += a0 * b1 + a1 * b0;
                m = a3 * b3;
                s2 += (short) ((m - (short) (m * QINV) * Poly.Q) >> 16) * (short) -zeta + a2 * b2;
                s3 += a2 * b3 + a3 * b2;
            }
            out[k] = (short) ((s0 - (short) (s0 * QINV) * Poly.Q) >> 16);
            out[(short) (k + 1)] = (short) ((s1 - (short) (s1 * QINV) * Poly.Q) >> 16);
            out[(short) (k + 2)] = (short) ((s2 - (short) (s2 * QINV) * Poly.Q) >> 16);
            out[(short) (k + 3)] = (short) ((s3 - (short) (s3 * QINV) * Poly.Q) >> 16);
        }
        if (Config.HARDENED) {
            short o = wide ? (short) (i * 6) : (short) 18;
            Sec.checkEq(f10, chk[o]);
            Sec.checkEq(f20, chk[(short) (o + 1)]);
            Sec.checkEq(f11, chk[(short) (o + 2)]);
            Sec.checkEq(f21, chk[(short) (o + 3)]);
            Sec.checkEq(f12, chk[(short) (o + 4)]);
            Sec.checkEq(f22, chk[(short) (o + 5)]);
        }
        return groups;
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
            short c0 = Codec.compressQ(acc[k], (short) 10);
            short c1 = Codec.compressQ(acc[(short) (k + 1)], (short) 10);
            short c2 = Codec.compressQ(acc[(short) (k + 2)], (short) 10);
            short c3 = Codec.compressQ(acc[(short) (k + 3)], (short) 10);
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
            short c0 = Codec.compressQ(acc[k], (short) 4);
            short c1 = Codec.compressQ(acc[(short) (k + 1)], (short) 4);
            ct[(short) (V_OFF + bi)] = (byte) (c0 | (c1 << 4));
            bytes++;
        }
        return bytes;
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
        if (Config.HARDENED) {
            state[Sec.CF] = 0;
            state[Sec.GATE] = Sec.FALSE_H;
        }
    }
}
