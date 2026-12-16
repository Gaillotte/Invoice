package org.pqc.mlkem;

/**
 * Keccak-f[1600] sponge with SHA3-256, SHA3-512, SHAKE128 and SHAKE256 modes.
 *
 * <p>Java Card has no transient int arrays, so the 1600-bit state lives in a
 * {@code short[100]} (four 16-bit words per lane, little-endian) and each round
 * works on 32-bit halves held in int locals. Requires int support on the card.
 * The permutation is done in place: theta and chi use local columns and rows,
 * rho and pi follow the pi cycle with a single temporary lane, so the sponge
 * needs only the 200-byte state.
 */
public final class Keccak {

    public static final byte SHA3 = (byte) 0x06;
    public static final byte SHAKE = (byte) 0x1F;

    public static final short RATE_SHA3_256 = (short) 136;
    public static final short RATE_SHA3_512 = (short) 72;
    public static final short RATE_SHAKE128 = (short) 168;
    public static final short RATE_SHAKE256 = (short) 136;

    /** Round constants, high and low 32-bit halves. */
    private static final int[] RC_HI = {
        0x00000000, 0x00000000, 0x80000000, 0x80000000, 0x00000000, 0x00000000,
        0x80000000, 0x80000000, 0x00000000, 0x00000000, 0x00000000, 0x00000000,
        0x00000000, 0x80000000, 0x80000000, 0x80000000, 0x80000000, 0x80000000,
        0x00000000, 0x80000000, 0x80000000, 0x80000000, 0x00000000, 0x80000000 };
    private static final int[] RC_LO = {
        0x00000001, 0x00008082, 0x0000808A, 0x80008000, 0x0000808B, 0x80000001,
        0x80008081, 0x00008009, 0x0000008A, 0x00000088, 0x80008009, 0x8000000A,
        0x8000808B, 0x0000008B, 0x00008089, 0x00008003, 0x00008002, 0x00000080,
        0x0000800A, 0x8000000A, 0x80008081, 0x00008080, 0x80000001, 0x80008008 };
    /** Rotation offsets and lane order of the rho-pi cycle. */
    private static final byte[] ROTC = {
        1, 3, 6, 10, 15, 21, 28, 36, 45, 55, 2, 14, 27, 41, 56, 8, 25, 43, 62, 18, 39, 61, 20, 44 };
    private static final byte[] PILN = {
        10, 7, 11, 17, 18, 3, 5, 16, 8, 21, 24, 4, 15, 23, 19, 13, 12, 2, 20, 14, 22, 9, 6, 1 };

    private final short[] st;
    private short rate;
    private short pos;
    private byte domain;
    private boolean squeezing;

    /** @param state transient short[100] owned by the caller */
    public Keccak(short[] state) {
        st = state;
    }

    public void init(short rateBytes, byte domainSuffix) {
        for (short i = 0; i < (short) 100; i++) {
            st[i] = 0;
        }
        rate = rateBytes;
        domain = domainSuffix;
        pos = 0;
        squeezing = false;
    }

    public void absorb(byte[] in, short off, short len) {
        for (short i = 0; i < len; i++) {
            xorByte(pos, in[(short) (off + i)]);
            pos++;
            if (pos == rate) {
                permute();
                pos = 0;
            }
        }
    }

    public void absorbByte(byte b) {
        xorByte(pos, b);
        pos++;
        if (pos == rate) {
            permute();
            pos = 0;
        }
    }

    public void squeeze(byte[] out, short off, short len) {
        if (!squeezing) {
            xorByte(pos, domain);
            xorByte((short) (rate - 1), (byte) 0x80);
            permute();
            pos = 0;
            squeezing = true;
        }
        for (short i = 0; i < len; i++) {
            if (pos == rate) {
                permute();
                pos = 0;
            }
            out[(short) (off + i)] = getByte(pos);
            pos++;
        }
    }

    /** Clears the state (SE-06). */
    public void wipe() {
        for (short i = 0; i < (short) 100; i++) {
            st[i] = 0;
        }
        pos = 0;
    }

    // ---------------------------------------------------------------- lanes

    private void xorByte(short idx, byte b) {
        short w = (short) (((short) (idx >> 3) << 2) + (short) ((idx & 7) >> 1));
        short v = (short) (b & 0xFF);
        if ((idx & 1) != 0) {
            v = (short) (v << 8);
        }
        st[w] ^= v;
    }

    private byte getByte(short idx) {
        short w = (short) (((short) (idx >> 3) << 2) + (short) ((idx & 7) >> 1));
        short v = st[w];
        if ((idx & 1) != 0) {
            v = (short) (v >> 8);
        }
        return (byte) v;
    }

    private int lo(short lane) {
        short b = (short) (lane << 2);
        return (st[b] & 0xFFFF) | (st[(short) (b + 1)] << 16);
    }

    private int hi(short lane) {
        short b = (short) (lane << 2);
        return (st[(short) (b + 2)] & 0xFFFF) | (st[(short) (b + 3)] << 16);
    }

    private void set(short lane, int h, int l) {
        short b = (short) (lane << 2);
        st[b] = (short) l;
        st[(short) (b + 1)] = (short) (l >>> 16);
        st[(short) (b + 2)] = (short) h;
        st[(short) (b + 3)] = (short) (h >>> 16);
    }

    private void xorLane(short lane, int h, int l) {
        set(lane, hi(lane) ^ h, lo(lane) ^ l);
    }

    /** Stores lane = rotl64((h,l), n). */
    private void setRot(short lane, int h, int l, short n) {
        if (n >= 32) {
            int t = h;
            h = l;
            l = t;
            n -= 32;
        }
        if (n != 0) {
            int nh = (h << n) | (l >>> (32 - n));
            int nl = (l << n) | (h >>> (32 - n));
            h = nh;
            l = nl;
        }
        set(lane, h, l);
    }

    // ------------------------------------------------------------- permute

    void permute() {
        for (short round = 0; round < (short) 24; round++) {
            // theta
            int c0h = hi((short) 0) ^ hi((short) 5) ^ hi((short) 10) ^ hi((short) 15) ^ hi((short) 20);
            int c0l = lo((short) 0) ^ lo((short) 5) ^ lo((short) 10) ^ lo((short) 15) ^ lo((short) 20);
            int c1h = hi((short) 1) ^ hi((short) 6) ^ hi((short) 11) ^ hi((short) 16) ^ hi((short) 21);
            int c1l = lo((short) 1) ^ lo((short) 6) ^ lo((short) 11) ^ lo((short) 16) ^ lo((short) 21);
            int c2h = hi((short) 2) ^ hi((short) 7) ^ hi((short) 12) ^ hi((short) 17) ^ hi((short) 22);
            int c2l = lo((short) 2) ^ lo((short) 7) ^ lo((short) 12) ^ lo((short) 17) ^ lo((short) 22);
            int c3h = hi((short) 3) ^ hi((short) 8) ^ hi((short) 13) ^ hi((short) 18) ^ hi((short) 23);
            int c3l = lo((short) 3) ^ lo((short) 8) ^ lo((short) 13) ^ lo((short) 18) ^ lo((short) 23);
            int c4h = hi((short) 4) ^ hi((short) 9) ^ hi((short) 14) ^ hi((short) 19) ^ hi((short) 24);
            int c4l = lo((short) 4) ^ lo((short) 9) ^ lo((short) 14) ^ lo((short) 19) ^ lo((short) 24);
            // D[x] = C[x-1] ^ rotl(C[x+1], 1)
            thetaColumn((short) 0, c4h ^ ((c1h << 1) | (c1l >>> 31)), c4l ^ ((c1l << 1) | (c1h >>> 31)));
            thetaColumn((short) 1, c0h ^ ((c2h << 1) | (c2l >>> 31)), c0l ^ ((c2l << 1) | (c2h >>> 31)));
            thetaColumn((short) 2, c1h ^ ((c3h << 1) | (c3l >>> 31)), c1l ^ ((c3l << 1) | (c3h >>> 31)));
            thetaColumn((short) 3, c2h ^ ((c4h << 1) | (c4l >>> 31)), c2l ^ ((c4l << 1) | (c4h >>> 31)));
            thetaColumn((short) 4, c3h ^ ((c0h << 1) | (c0l >>> 31)), c3l ^ ((c0l << 1) | (c0h >>> 31)));

            // rho and pi, in place along the pi cycle
            int th = hi((short) 1);
            int tl = lo((short) 1);
            for (short i = 0; i < (short) 24; i++) {
                short j = PILN[i];
                int bh = hi(j);
                int bl = lo(j);
                setRot(j, th, tl, ROTC[i]);
                th = bh;
                tl = bl;
            }

            // chi, row by row
            for (short y = 0; y < (short) 25; y += 5) {
                int a0h = hi(y), a0l = lo(y);
                int a1h = hi((short) (y + 1)), a1l = lo((short) (y + 1));
                int a2h = hi((short) (y + 2)), a2l = lo((short) (y + 2));
                int a3h = hi((short) (y + 3)), a3l = lo((short) (y + 3));
                int a4h = hi((short) (y + 4)), a4l = lo((short) (y + 4));
                set(y, a0h ^ (~a1h & a2h), a0l ^ (~a1l & a2l));
                set((short) (y + 1), a1h ^ (~a2h & a3h), a1l ^ (~a2l & a3l));
                set((short) (y + 2), a2h ^ (~a3h & a4h), a2l ^ (~a3l & a4l));
                set((short) (y + 3), a3h ^ (~a4h & a0h), a3l ^ (~a4l & a0l));
                set((short) (y + 4), a4h ^ (~a0h & a1h), a4l ^ (~a0l & a1l));
            }

            // iota
            xorLane((short) 0, RC_HI[round], RC_LO[round]);
        }
    }

    private void thetaColumn(short x, int dh, int dl) {
        for (short y = 0; y < (short) 25; y += 5) {
            xorLane((short) (x + y), dh, dl);
        }
    }
}
