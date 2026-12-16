package org.pqc.mlkem;

/**
 * Polynomial arithmetic modulo q = 3329 on {@code short} coefficients.
 *
 * <p>Products are widened to int and brought back with Montgomery reduction
 * (R = 2^16) at once, so every stored value fits a short. No division or
 * remainder ever touches a secret value. The NTT follows the FIPS 203 / Kyber
 * reference layout: 7 layers of 128 butterflies.
 *
 * <p>Every butterfly loop runs through an index permutation
 * {@code b = (start + i * stride) & 127}. V1 calls it with start 0 and stride 1,
 * the natural order. V2 passes a random start and a random odd stride per layer
 * (SC-08 shuffling). Butterflies inside one layer are independent, so the result
 * is the same in both cases.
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
     *
     * @param perm random bytes for the butterfly order (2 per layer), or null for natural order
     * @return number of butterflies executed (896), checked by the V2 control-flow counter
     */
    public static short ntt(short[] a, short off, byte[] perm, short permOff) {
        short count = 0;
        short layer = 0;
        for (short len = 128; len >= 2; len = (short) (len >> 1)) {
            short start = 0;
            short stride = 1;
            if (Config.HARDENED && perm != null) {
                start = (short) (perm[(short) (permOff + 2 * layer)] & 0x7F);
                stride = (short) ((perm[(short) (permOff + 2 * layer + 1)] & 0x7F) | 1);
            }
            short groupsLog = log2((short) (128 / len));
            short lenLog = (short) (7 - groupsLog);
            for (short i = 0; i < (short) 128; i++) {
                short b = (short) ((start + i * stride) & 0x7F);
                short g = (short) (b >> lenLog);
                short j = (short) (off + (short) (g << (short) (lenLog + 1)) + (short) (b & (short) (len - 1)));
                short zeta = ZETAS[(short) ((short) (128 / len) + g)];
                short t = fqmul(zeta, a[(short) (j + len)]);
                a[(short) (j + len)] = (short) (a[j] - t);
                a[j] = (short) (a[j] + t);
                count++;
            }
            layer++;
        }
        for (short i = 0; i < N; i++) {
            short k = (short) (off + i);
            a[k] = toPositive(barrett(a[k]));
        }
        return count;
    }

    /**
     * Inverse NTT in place, result multiplied by the Montgomery factor
     * (as {@code invntt_tomont} in the reference code). Output is centred.
     */
    public static short invNtt(short[] a, short off, byte[] perm, short permOff) {
        short count = 0;
        short layer = 0;
        for (short len = 2; len <= 128; len = (short) (len << 1)) {
            short start = 0;
            short stride = 1;
            if (Config.HARDENED && perm != null) {
                start = (short) (perm[(short) (permOff + 2 * layer)] & 0x7F);
                stride = (short) ((perm[(short) (permOff + 2 * layer + 1)] & 0x7F) | 1);
            }
            short lenLog = log2(len);
            short zbase = (short) ((short) (256 / len) - 1);
            for (short i = 0; i < (short) 128; i++) {
                short b = (short) ((start + i * stride) & 0x7F);
                short g = (short) (b >> lenLog);
                short j = (short) (off + (short) (g << (short) (lenLog + 1)) + (short) (b & (short) (len - 1)));
                short zeta = ZETAS[(short) (zbase - g)];
                short t = a[j];
                a[j] = barrett((short) (t + a[(short) (j + len)]));
                a[(short) (j + len)] = fqmul(zeta, (short) (a[(short) (j + len)] - t));
                count++;
            }
            layer++;
        }
        for (short i = 0; i < N; i++) {
            short k = (short) (off + i);
            a[k] = fqmul(a[k], F_INV);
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
