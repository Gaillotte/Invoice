package org.pqc.host;

import java.security.MessageDigest;
import java.util.Arrays;
import java.util.function.Function;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Host side of PQ-SUCI profile PQ-A: SUPI encoding for SET_SUPI, SUCI parsing and the
 * home network's de-concealment (the SIDF). Plain JDK crypto; ML-KEM Decaps is passed
 * in as a function, so the same code runs with BouncyCastle (mlkem-host) or the
 * test oracle.
 *
 * <pre>
 * SUCI = 01 || MCC/MNC (3) || RI (2) || scheme id || HN key id || c (1,088) || encMSIN (5) || tag (8)
 * </pre>
 */
public final class Suci {

    public static final int HEAD_LEN = 8;
    public static final int CT_LEN = 1088;
    public static final int MSIN_LEN = 5;
    public static final int TAG_LEN = 8;
    public static final int LEN = HEAD_LEN + CT_LEN + MSIN_LEN + TAG_LEN;   // 1,109
    public static final int SUPI_LEN = 12;
    public static final int SCHEME_PQ_A = 0x0C;

    private Suci() { }

    /** A parsed SUCI. */
    public static final class Parsed {
        public final String mcc;
        public final String mnc;
        public final String routingIndicator;
        public final int scheme;
        public final int keyId;
        public final byte[] c;
        public final byte[] encMsin;
        public final byte[] tag;

        Parsed(byte[] s) {
            if (s.length != LEN) {
                throw new IllegalArgumentException("a PQ-A SUCI is " + LEN + " bytes, not " + s.length);
            }
            if (s[0] != 0x01) {
                throw new IllegalArgumentException(String.format("first byte %02x: not an IMSI-based SUCI", s[0]));
            }
            String[] plmn = decodePlmn(Arrays.copyOfRange(s, 1, 4));
            mcc = plmn[0];
            mnc = plmn[1];
            routingIndicator = bcd(Arrays.copyOfRange(s, 4, 6));
            scheme = s[6] & 0x0F;
            keyId = s[7] & 0xFF;
            c = Arrays.copyOfRange(s, HEAD_LEN, HEAD_LEN + CT_LEN);
            encMsin = Arrays.copyOfRange(s, HEAD_LEN + CT_LEN, HEAD_LEN + CT_LEN + MSIN_LEN);
            tag = Arrays.copyOfRange(s, LEN - TAG_LEN, LEN);
        }

        @Override
        public String toString() {
            return String.format("MCC %s MNC %s RI %s scheme 0x%X key id %d", mcc, mnc, routingIndicator, scheme, keyId);
        }
    }

    public static Parsed parse(byte[] suci) {
        return new Parsed(suci);
    }

    // ------------------------------------------------------------ SUPI encoding

    /**
     * The 12-byte SET_SUPI record for IMSI = MCC || MNC || MSIN.
     * mnc has 2 or 3 digits, msin 9 or 10, routing indicator 1 to 4 digits.
     */
    public static byte[] encodeSupi(String mcc, String mnc, String msin, String routingIndicator, int keyId) {
        if (!mcc.matches("\\d{3}") || !mnc.matches("\\d{2,3}") || !msin.matches("\\d{9,10}")
                || !routingIndicator.matches("\\d{1,4}") || keyId < 0 || keyId > 255) {
            throw new IllegalArgumentException("MCC 3 digits, MNC 2-3, MSIN 9-10, RI 1-4, key id 0-255");
        }
        byte[] r = new byte[SUPI_LEN];
        // TS 24.008 PLMN: MCC2 MCC1 | MNC3 MCC3 | MNC2 MNC1, MNC3 = F for a 2-digit MNC
        int mnc3 = mnc.length() == 3 ? mnc.charAt(2) - '0' : 0xF;
        r[0] = (byte) (((mcc.charAt(1) - '0') << 4) | (mcc.charAt(0) - '0'));
        r[1] = (byte) ((mnc3 << 4) | (mcc.charAt(2) - '0'));
        r[2] = (byte) (((mnc.charAt(1) - '0') << 4) | (mnc.charAt(0) - '0'));
        System.arraycopy(toBcd(routingIndicator, 2), 0, r, 3, 2);
        System.arraycopy(toBcd(msin, MSIN_LEN), 0, r, 5, MSIN_LEN);
        r[10] = (byte) keyId;
        r[11] = (byte) SCHEME_PQ_A;
        return r;
    }

    /** Digits, low nibble first (TS 24.501 BCD), padded with F. */
    static byte[] toBcd(String digits, int len) {
        byte[] b = new byte[len];
        Arrays.fill(b, (byte) 0xFF);
        for (int i = 0; i < digits.length(); i++) {
            int d = digits.charAt(i) - '0';
            int k = i / 2;
            b[k] = (byte) ((i % 2 == 0) ? (b[k] & 0xF0) | d : (b[k] & 0x0F) | (d << 4));
        }
        return b;
    }

    /** BCD to digits, stopping at the F filler. */
    public static String bcd(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            for (int n : new int[] { x & 0x0F, (x >> 4) & 0x0F }) {
                if (n == 0xF) {
                    return sb.toString();
                }
                sb.append((char) ('0' + n));
            }
        }
        return sb.toString();
    }

    static String[] decodePlmn(byte[] p) {
        String mcc = "" + (p[0] & 0x0F) + ((p[0] >> 4) & 0x0F) + (p[1] & 0x0F);
        int mnc3 = (p[1] >> 4) & 0x0F;
        String mnc = "" + (p[2] & 0x0F) + ((p[2] >> 4) & 0x0F) + (mnc3 == 0xF ? "" : String.valueOf(mnc3));
        return new String[] { mcc, mnc };
    }

    // ------------------------------------------------------------ scheme

    /** ANSI X9.63 KDF with SHA-256: SHA-256(z || counter || sharedInfo) for counter = 1, 2, ... */
    public static byte[] x963(byte[] z, byte[] sharedInfo, int len) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] out = new byte[len];
        for (int ctr = 1, o = 0; o < len; ctr++, o += 32) {
            md.update(z);
            md.update(new byte[] { (byte) (ctr >>> 24), (byte) (ctr >>> 16), (byte) (ctr >>> 8), (byte) ctr });
            md.update(sharedInfo);
            byte[] h = md.digest();
            System.arraycopy(h, 0, out, o, Math.min(32, len - o));
        }
        return out;
    }

    /** {encMSIN, tag} for a shared secret K, ciphertext c and BCD MSIN. */
    public static byte[][] protect(byte[] k, byte[] c, byte[] msin) throws Exception {
        byte[] kdf = x963(k, c, 64);
        Cipher aes = Cipher.getInstance("AES/ECB/NoPadding");
        aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(kdf, 0, 16, "AES"));
        byte[] ks = aes.doFinal(Arrays.copyOfRange(kdf, 16, 32));     // CTR, first block = AES(ICB)
        byte[] enc = new byte[MSIN_LEN];
        for (int i = 0; i < MSIN_LEN; i++) {
            enc[i] = (byte) (msin[i] ^ ks[i]);
        }
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(kdf, 32, 32, "HmacSHA256"));
        byte[] tag = Arrays.copyOf(mac.doFinal(enc), TAG_LEN);
        return new byte[][] { enc, tag };
    }

    /** The SUCI a card with this SET_SUPI record must return for (K, c). */
    public static byte[] expected(byte[] supi, byte[] k, byte[] c) throws Exception {
        byte[] msin = Arrays.copyOfRange(supi, 5, 10);
        byte[][] p = protect(k, c, msin);
        byte[] s = new byte[LEN];
        s[0] = 0x01;
        System.arraycopy(supi, 0, s, 1, 5);
        s[6] = (byte) (supi[11] & 0x0F);
        s[7] = supi[10];
        System.arraycopy(c, 0, s, HEAD_LEN, CT_LEN);
        System.arraycopy(p[0], 0, s, HEAD_LEN + CT_LEN, MSIN_LEN);
        System.arraycopy(p[1], 0, s, LEN - TAG_LEN, TAG_LEN);
        return s;
    }

    /** De-concealed identity: the IMSI digits and the parsed header. */
    public static final class Supi {
        public final Parsed header;
        public final String msin;

        Supi(Parsed header, String msin) {
            this.header = header;
            this.msin = msin;
        }

        public String imsi() {
            return header.mcc + header.mnc + msin;
        }

        @Override
        public String toString() {
            return "imsi-" + imsi() + " (" + header + ")";
        }
    }

    /**
     * SIDF: Decaps c with the home network key, check the tag, decrypt the MSIN.
     * decaps maps c to K. Throws SecurityException when the tag does not match.
     */
    public static Supi deconceal(byte[] suci, Function<byte[], byte[]> decaps) throws Exception {
        Parsed p = parse(suci);
        if (p.scheme != SCHEME_PQ_A) {
            throw new IllegalArgumentException(String.format("scheme 0x%X is not PQ-A (0xC)", p.scheme));
        }
        byte[] k = decaps.apply(p.c);
        byte[] kdf = x963(k, p.c, 64);
        Arrays.fill(k, (byte) 0);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(kdf, 32, 32, "HmacSHA256"));
        byte[] tag = Arrays.copyOf(mac.doFinal(p.encMsin), TAG_LEN);
        if (!MessageDigest.isEqual(tag, p.tag)) {
            throw new SecurityException("SUCI MAC tag does not match: wrong key or modified SUCI");
        }
        Cipher aes = Cipher.getInstance("AES/ECB/NoPadding");
        aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(kdf, 0, 16, "AES"));
        byte[] ks = aes.doFinal(Arrays.copyOfRange(kdf, 16, 32));
        byte[] msin = new byte[MSIN_LEN];
        for (int i = 0; i < MSIN_LEN; i++) {
            msin[i] = (byte) (p.encMsin[i] ^ ks[i]);
        }
        Arrays.fill(kdf, (byte) 0);
        return new Supi(p, bcd(msin));
    }
}
