package org.pqc.mlkem;

/**
 * Byte encodings and compression of FIPS 203, without division on secrets.
 *
 * <p>Compress_d uses a multiply-shift estimate of floor(n / q) followed by two
 * masked corrections, so its timing does not depend on the value
 * (KyberSlash-safe, SC-02). Only int arithmetic is used: no {@code long}.
 */
public final class Codec {

    private Codec() { }

    /** ByteDecode_12 of coefficient idx from 12-bit packed bytes at off. */
    public static short get12(byte[] src, short off, short idx) {
        short p = (short) (off + (short) ((short) (idx >> 1) * 3));
        short b0 = (short) (src[p] & 0xFF);
        short b1 = (short) (src[(short) (p + 1)] & 0xFF);
        short b2 = (short) (src[(short) (p + 2)] & 0xFF);
        if ((idx & 1) == 0) {
            return (short) (b0 | ((b1 & 0x0F) << 8));
        }
        return (short) ((b1 >> 4) | (b2 << 4));
    }

    /** ByteEncode_12 of two coefficients in [0, q) into 3 bytes. */
    public static void put12(byte[] dst, short off, short idxPair, short a0, short a1) {
        short p = (short) (off + (short) (idxPair * 3));
        dst[p] = (byte) a0;
        dst[(short) (p + 1)] = (byte) ((a0 >> 8) | (a1 << 4));
        dst[(short) (p + 2)] = (byte) (a1 >> 4);
    }

    /**
     * Compress_d(x) = round(2^d * x / q) mod 2^d for x in [0, q), d <= 10.
     * Branch-free: estimate, then two masked corrections.
     */
    public static short compress(short x, short d) {
        int n = ((int) x << d) + 1664;               // exact rounding: floor((x*2^d + 1664) / q)
        int est = ((int) x * 315 << d) >> 20;        // 315 / 2^20 ~ 1/q, never off by more than 1
        int r = n - est * Poly.Q;
        int neg = r >> 31;                           // -1 if the estimate was one too high
        r += Poly.Q & neg;
        est += neg;
        int over = ((Poly.Q - 1) - r) >> 31;         // -1 if r >= q
        est -= over;
        return (short) (est & ((1 << d) - 1));
    }

    /**
     * Compress_d of any |x| < 2^15: Barrett reduction to the centred value, then to
     * [0, q), then {@link #compress}. One call where three were made before.
     */
    public static short compressQ(short x, short d) {
        x = (short) (x - (short) ((20159 * x + (1 << 25)) >> 26) * Poly.Q);
        x = (short) (x + ((x >> 15) & Poly.Q));
        int n = ((int) x << d) + 1664;
        int est = ((int) x * 315 << d) >> 20;
        int r = n - est * Poly.Q;
        int neg = r >> 31;
        r += Poly.Q & neg;
        est += neg;
        int over = ((Poly.Q - 1) - r) >> 31;
        est -= over;
        return (short) (est & ((1 << d) - 1));
    }

    /** Checks that a 384-byte packed polynomial holds only values below q (FIPS 203 7.2). */
    public static boolean modulusOk(byte[] src, short off) {
        short bad = 0;
        for (short i = 0; i < Poly.N; i++) {
            short v = get12(src, off, i);
            bad |= (short) (((short) (Poly.Q - 1) - v) >> 15);  // -1 if v >= q
        }
        return bad == 0;
    }
}
