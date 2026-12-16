package org.pqc.mlkem;

/**
 * Polynomial arithmetic modulo q = 3329 on {@code short} coefficients.
 *
 * <p>Products are widened to int and brought back with Montgomery reduction
 * (R = 2^16) at once, so every stored value fits a short. No division or
 * remainder ever touches a secret value. The NTT follows the FIPS 203 / Kyber
 * reference layout: 7 layers of 128 butterflies.
 *
 * <p>V1 runs the butterflies in the natural order: group by group, with the zeta
 * read once per group. V2 also runs group by group, but visits the groups in a
 * random affine order and the butterflies of each group in a second random affine
 * order, both drawn per layer (SC-08 shuffling). Butterflies inside one layer are
 * independent, so the result is the same in both cases.
 */
public final class Poly {

    public static final short N = (short) 256;
    public static final short Q = (short) 3329;
    /** q^-1 mod 2^16, as a signed short. */
    private static final int QINV = -3327;
    /** mont^2 / 128 mod q, used by the inverse NTT. */
    private static final short F_INV = (short) 1441;
    /** Barrett constant round(2^26 / q). */
    private static final int BARRETT_V = 20159;
    /** round(q / 2), the value of a 1 bit after Decompress_1. */
    public static final short HALF_Q = (short) 1665;

    /** zetas[i] = 2^16 * 17^bitrev7(i) mod q, centred. */
    static final short[] ZETAS = {
        -1044, -758, -359, -1517, 1493, 1422, 287, 202, -171, 622, 1577, 182, 962, -1202, -1474, 1468,
        573, -1325, 264, 383, -829, 1458, -1602, -130, -681, 1017, 732, 608, -1542, 411, -205, -1571,
        1223, 652, -552, 1015, -1293, 1491, -282, -1544, 516, -8, -320, -666, -1618, -1162, 126, 1469,
        -853, -90, -271, 830, 107, -1421, -247, -951, -398, 961, -1508, -725, 448, -1065, 677, -1275,
        -1103, 430, 555, 843, -1251, 871, 1550, 105, 422, 587, 177, -235, -291, -460, 1574, 1653,
        -246, 778, 1159, -147, -777, 1483, -602, 1119, -1590, 644, -872, 349, 418, 329, -156, -75,
        817, 1097, 603, 610, 1322, -1285, -1465, 384, -1215, -136, 1218, -1335, -874, 220, -1187, -1659,
        -1185, -1530, -1278, 794, -1510, -854, -870, 478, -108, -308, 996, 991, 958, -1460, 1522, 1628 };

    private Poly() { }

    /** Returns a * 2^-16 mod q, |result| < q, for |a| < q * 2^15. */
    static short montRed(int a) {
        short t = (short) (a * QINV);
        return (short) ((a - t * Q) >> 16);
    }

    static short fqmul(short a, short b) {
        return montRed(a * b);
    }

    /** Centred representative of a mod q. */
    static short barrett(short a) {
        int t = (BARRETT_V * a + (1 << 25)) >> 26;
        return (short) (a - t * Q);
    }

    /** Maps a centred value to [0, q) without a branch. */
    static short toPositive(short a) {
        return (short) (a + ((a >> 15) & Q));
    }

    /**
     * Forward NTT in place on a[off .. off+255]. Output is reduced to [0, q).
     * The Montgomery and Barrett reductions are written out in the loops: a call per
     * butterfly would cost more than the butterfly itself on a card.
     *
     * @param perm random bytes for the butterfly order (2 per layer), or null for natural order
     * @return number of butterflies executed (896), checked by the V2 control-flow counter
     */
    public static short ntt(short[] a, short off, byte[] perm, short permOff) {
        short count = 0;
        if (Config.HARDENED && perm != null) {
            // SC-08: per layer, the groups run in a random affine order (random start,
            // random odd step) and the butterflies of each group in a second random affine
            // order. Each butterfly's slot in time is uniform over the 128 slots of the
            // layer. The zeta is read once per group, and the address is base + c.
            short layer = 0;
            for (short len = 128; len >= 2; len = (short) (len >> 1)) {
                short r0 = (short) (perm[(short) (permOff + 2 * layer)] & 0x7F);
                short r1 = (short) (perm[(short) (permOff + 2 * layer + 1)] & 0x7F);
                short lenLog = log2(len);
                short groups = (short) (128 >> lenLog);
                short gmask = (short) (groups - 1);
                short cmask = (short) (len - 1);
                short g = (short) (r0 >> lenLog);
                short gstep = (short) ((r1 >> lenLog) | 1);
                short c0 = (short) (r0 & cmask);
                short cstep = (short) ((r1 & cmask) | 1);
                short shift = (short) (lenLog + 1);
                for (short n = 0; n < groups; n++) {
                    short zeta = ZETAS[(short) (groups + g)];
                    short base = (short) (off + (short) (g << shift));
                    short c = c0;
                    for (short i = 0; i < len; i++) {
                        short j = (short) (base + c);
                        short jl = (short) (j + len);
                        int p = zeta * a[jl];
                        short t = (short) ((p - (short) (p * QINV) * Q) >> 16);
                        short x = a[j];
                        a[jl] = (short) (x - t);
                        a[j] = (short) (x + t);
                        c = (short) ((short) (c + cstep) & cmask);
                        count++;
                    }
                    g = (short) ((short) (g + gstep) & gmask);
                }
                layer++;
            }
        } else {
            short k = 1;
            short end = (short) (off + N);
            for (short len = 128; len >= 2; len = (short) (len >> 1)) {
                for (short start = off; start < end; start = (short) (start + (short) (len << 1))) {
                    short zeta = ZETAS[k];
                    k++;
                    short stop = (short) (start + len);
                    for (short j = start; j < stop; j++) {
                        short jl = (short) (j + len);
                        int p = zeta * a[jl];
                        short t = (short) ((p - (short) (p * QINV) * Q) >> 16);
                        short x = a[j];
                        a[jl] = (short) (x - t);
                        a[j] = (short) (x + t);
                    }
                }
            }
            count = 896;
        }
        // Barrett reduction, then [0, q)
        for (short i = off; i < (short) (off + N); i++) {
            short x = a[i];
            x = (short) (x - (short) ((BARRETT_V * x + (1 << 25)) >> 26) * Q);
            a[i] = (short) (x + ((x >> 15) & Q));
        }
        return count;
    }

    /**
     * Inverse NTT in place, result multiplied by the Montgomery factor
     * (as {@code invntt_tomont} in the reference code). Output is centred.
     */
    public static short invNtt(short[] a, short off, byte[] perm, short permOff) {
        short count = 0;
        if (Config.HARDENED && perm != null) {
            // Same walk as the forward NTT, and the same lazy reduction as the natural
            // order below: the bounds hold layer by layer, whatever the order inside a layer.
            short layer = 0;
            for (short len = 2; len <= 128; len = (short) (len << 1)) {
                short r0 = (short) (perm[(short) (permOff + 2 * layer)] & 0x7F);
                short r1 = (short) (perm[(short) (permOff + 2 * layer + 1)] & 0x7F);
                short lenLog = log2(len);
                short groups = (short) (128 >> lenLog);
                short gmask = (short) (groups - 1);
                short cmask = (short) (len - 1);
                short g = (short) (r0 >> lenLog);
                short gstep = (short) ((r1 >> lenLog) | 1);
                short c0 = (short) (r0 & cmask);
                short cstep = (short) ((r1 & cmask) | 1);
                short shift = (short) (lenLog + 1);
                short zbase = (short) ((short) (groups << 1) - 1);
                boolean reduce = len == 8 || len == 64;
                for (short n = 0; n < groups; n++) {
                    short zeta = ZETAS[(short) (zbase - g)];
                    short base = (short) (off + (short) (g << shift));
                    short c = c0;
                    if (reduce) {
                        for (short i = 0; i < len; i++) {
                            short j = (short) (base + c);
                            short jl = (short) (j + len);
                            short t = a[j];
                            short u = a[jl];
                            short x = (short) (t + u);
                            a[j] = (short) (x - (short) ((BARRETT_V * x + (1 << 25)) >> 26) * Q);
                            int p = zeta * (short) (u - t);
                            a[jl] = (short) ((p - (short) (p * QINV) * Q) >> 16);
                            c = (short) ((short) (c + cstep) & cmask);
                            count++;
                        }
                    } else {
                        for (short i = 0; i < len; i++) {
                            short j = (short) (base + c);
                            short jl = (short) (j + len);
                            short t = a[j];
                            short u = a[jl];
                            a[j] = (short) (t + u);
                            int p = zeta * (short) (u - t);
                            a[jl] = (short) ((p - (short) (p * QINV) * Q) >> 16);
                            c = (short) ((short) (c + cstep) & cmask);
                            count++;
                        }
                    }
                    g = (short) ((short) (g + gstep) & gmask);
                }
                layer++;
            }
        } else {
            // Lazy reduction: with inputs below q in absolute value, the sums at most
            // double per layer, so a Barrett reduction is needed only in layers 3 and 6
            // (len 8 and 64): sums stay below 8q = 26,632 < 2^15, and every Montgomery
            // input below 2^15 * 1,664 < q 2^15.
            short k = 127;
            short end = (short) (off + N);
            for (short len = 2; len <= 128; len = (short) (len << 1)) {
                boolean reduce = len == 8 || len == 64;
                for (short start = off; start < end; start = (short) (start + (short) (len << 1))) {
                    short zeta = ZETAS[k];
                    k--;
                    short stop = (short) (start + len);
                    if (reduce) {
                        for (short j = start; j < stop; j++) {
                            short jl = (short) (j + len);
                            short t = a[j];
                            short u = a[jl];
                            short x = (short) (t + u);
                            a[j] = (short) (x - (short) ((BARRETT_V * x + (1 << 25)) >> 26) * Q);
                            int p = zeta * (short) (u - t);
                            a[jl] = (short) ((p - (short) (p * QINV) * Q) >> 16);
                        }
                    } else {
                        for (short j = start; j < stop; j++) {
                            short jl = (short) (j + len);
                            short t = a[j];
                            short u = a[jl];
                            a[j] = (short) (t + u);
                            int p = zeta * (short) (u - t);
                            a[jl] = (short) ((p - (short) (p * QINV) * Q) >> 16);
                        }
                    }
                }
            }
            count = 896;
        }
        for (short i = off; i < (short) (off + N); i++) {
            int p = a[i] * F_INV;
            a[i] = (short) ((p - (short) (p * QINV) * Q) >> 16);
        }
        return count;
    }

    private static short log2(short v) {
        short r = 0;
        while (v > 1) {
            v = (short) (v >> 1);
            r++;
        }
        return r;
    }
}
