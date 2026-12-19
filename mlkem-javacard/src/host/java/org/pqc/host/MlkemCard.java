package org.pqc.host;

import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Host side of the ML-KEM-768 Encaps applet: personalisation, Encaps, the AES channel. */
public final class MlkemCard {

    public static final byte[] APPLET_AID = hex("F0504F53544D4C4B454D01");
    public static final int EK_LEN = 1184;
    public static final int CT_LEN = 1088;

    public static final int ST_INSTALLED = 0x1E87;
    public static final int ST_PERSONALISED = 0x2D96;
    public static final int ST_LOCKED = 0x4BB4;
    public static final int ST_TERMINATED = 0x7887;

    private static final int CLA = 0x80;
    private static final int INS_LOAD_EK = 0x10;
    private static final int INS_COMMIT_EK = 0x12;
    private static final int INS_LOCK = 0x14;
    private static final int INS_ENCAPS = 0x20;
    private static final int INS_GET_CT = 0x22;
    private static final int INS_ENCRYPT = 0x30;
    private static final int INS_GET_INFO = 0x40;
    private static final int INS_SET_SUPI = 0x16;
    private static final int INS_GET_IDENTITY = 0x78;
    private static final int INS_PREPARE_SUCI = 0x7A;
    private static final int INS_GET_RESPONSE = 0xC0;
    private static final int ID_SUCI = 0x01;
    private static final int CHUNK = 200;

    /** Status word and response data of one command. */
    public static final class Response {
        public final byte[] data;
        public final int sw;

        Response(byte[] raw) {
            data = Arrays.copyOf(raw, raw.length - 2);
            sw = ((raw[raw.length - 2] & 0xFF) << 8) | (raw[raw.length - 1] & 0xFF);
        }
    }

    /** GET_INFO result. */
    public static final class Info {
        public final int version;
        public final int state;
        public final int attacks;

        Info(byte[] d) {
            version = d[0];
            state = ((d[1] & 0xFF) << 8) | (d[2] & 0xFF);
            attacks = ((d[3] & 0xFF) << 8) | (d[4] & 0xFF);
        }

        public String stateName() {
            switch (state) {
                case ST_INSTALLED: return "INSTALLED";
                case ST_PERSONALISED: return "PERSONALISED";
                case ST_LOCKED: return "LOCKED";
                case ST_TERMINATED: return "TERMINATED";
                default: return String.format("unknown (%04X)", state);
            }
        }

        @Override
        public String toString() {
            return "version V" + version + ", state " + stateName() + ", attack events " + attacks;
        }
    }

    private final Transport io;

    public MlkemCard(Transport io) {
        this.io = io;
    }

    public void select() throws Exception {
        byte[] cmd = new byte[5 + APPLET_AID.length];
        cmd[1] = (byte) 0xA4;
        cmd[2] = 0x04;
        cmd[4] = (byte) APPLET_AID.length;
        System.arraycopy(APPLET_AID, 0, cmd, 5, APPLET_AID.length);
        expect(new Response(io.transmit(cmd)), "SELECT");
    }

    public Response send(int ins, int p1, int p2, byte[] data, int le) throws Exception {
        int dl = data == null ? 0 : data.length;
        byte[] cmd = new byte[4 + (dl > 0 ? 1 + dl : 0) + (le >= 0 ? 1 : 0)];
        cmd[0] = (byte) CLA;
        cmd[1] = (byte) ins;
        cmd[2] = (byte) p1;
        cmd[3] = (byte) p2;
        int o = 4;
        if (dl > 0) {
            cmd[o++] = (byte) dl;
            System.arraycopy(data, 0, cmd, o, dl);
            o += dl;
        }
        if (le >= 0) {
            cmd[o] = (byte) le;
        }
        return new Response(io.transmit(cmd));
    }

    public Info info() throws Exception {
        return new Info(expect(send(INS_GET_INFO, 0, 0, null, 5), "GET_INFO").data);
    }

    /**
     * Registers the peer key: LOAD_EK in chunks, then COMMIT_EK. On V2 the commit carries
     * HMAC-SHA-256(issuerKey, ek); pass null for V1. With lock, V2 then locks the key for good.
     */
    public void personalise(byte[] ek, byte[] issuerKey, boolean lock) throws Exception {
        personalise(ek, issuerKey, null, lock);
    }

    /** As above, and stores the SUPI record (if not null) before the optional LOCK. */
    public void personalise(byte[] ek, byte[] issuerKey, byte[] supi, boolean lock) throws Exception {
        if (ek.length != EK_LEN) {
            throw new IllegalArgumentException("ek must be " + EK_LEN + " bytes, not " + ek.length);
        }
        for (int off = 0; off < ek.length; off += CHUNK) {
            byte[] chunk = Arrays.copyOfRange(ek, off, Math.min(ek.length, off + CHUNK));
            expect(send(INS_LOAD_EK, off >> 8, off & 0xFF, chunk, -1), "LOAD_EK at " + off);
        }
        byte[] mac = issuerKey == null ? null : hmac(issuerKey, ek);
        expect(send(INS_COMMIT_EK, 0, 0, mac, -1), "COMMIT_EK");
        if (supi != null) {
            setSupi(supi, issuerKey);
        }
        if (lock) {
            expect(send(INS_LOCK, 0, 0, null, -1), "LOCK");
        }
    }

    /** ENCAPS then GET_CT: returns the ciphertext c. */
    public byte[] encaps() throws Exception {
        expect(send(INS_ENCAPS, 0, 0, null, -1), "ENCAPS");
        ByteArrayOutputStream ct = new ByteArrayOutputStream();
        while (ct.size() < CT_LEN) {
            int off = ct.size();
            Response r = expect(send(INS_GET_CT, off >> 8, off & 0xFF, null, 0), "GET_CT at " + off);
            if (r.data.length == 0) {
                throw new IllegalStateException("GET_CT returned no data at offset " + off);
            }
            ct.write(r.data, 0, r.data.length);
        }
        return ct.toByteArray();
    }

    /**
     * SET_SUPI: the 12-byte record of {@link Suci#encodeSupi}. On V2 it carries
     * HMAC-SHA-256(issuerKey, record) and must come before LOCK; pass null for V1.
     */
    public void setSupi(byte[] supi, byte[] issuerKey) throws Exception {
        if (supi.length != Suci.SUPI_LEN) {
            throw new IllegalArgumentException("SUPI record must be 12 bytes");
        }
        byte[] data = supi;
        if (issuerKey != null) {
            data = Arrays.copyOf(supi, supi.length + 32);
            System.arraycopy(hmac(issuerKey, supi), 0, data, supi.length, 32);
        }
        expect(send(INS_SET_SUPI, 0, 0, data, -1), "SET_SUPI");
    }

    /** PREPARE_SUCI: the card computes the next SUCI now, ahead of GET IDENTITY. */
    public void prepareSuci() throws Exception {
        expect(send(INS_PREPARE_SUCI, 0, 0, null, -1), "PREPARE_SUCI");
    }

    /**
     * GET IDENTITY (SUCI) with Le = 00, then GET RESPONSE (CLA 00) while the card answers 61xx.
     * Returns the 1,109-byte SUCI.
     */
    public byte[] getIdentity() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Response r = send(INS_GET_IDENTITY, 0, ID_SUCI, null, 0);
        int n = 0;
        while ((r.sw & 0xFF00) == 0x6100) {
            out.write(r.data, 0, r.data.length);
            if (++n > 16) {
                throw new IllegalStateException("GET RESPONSE does not end");
            }
            int le = r.sw & 0xFF;
            r = new Response(io.transmit(new byte[] { 0, (byte) INS_GET_RESPONSE, 0, 0, (byte) le }));
        }
        expect(r, n == 0 ? "GET IDENTITY" : "GET RESPONSE");
        out.write(r.data, 0, r.data.length);
        return out.toByteArray();
    }

    /** ENCRYPT: AES-128-CBC under the session key the card derived from K. */
    public byte[] encrypt(byte[] plain) throws Exception {
        return expect(send(INS_ENCRYPT, 0, 0, plain, 0), "ENCRYPT").data;
    }

    /** The peer's side of the channel: key = SHA-256(K || 01)[0..15], CBC, zero IV. */
    public static byte[] peerDecrypt(byte[] k, byte[] ct) throws Exception {
        byte[] kk = Arrays.copyOf(k, 33);
        kk[32] = 1;
        byte[] key = Arrays.copyOf(MessageDigest.getInstance("SHA-256").digest(kk), 16);
        Cipher c = Cipher.getInstance("AES/CBC/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(new byte[16]));
        return c.doFinal(ct);
    }

    public static byte[] hmac(byte[] key, byte[] data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    static Response expect(Response r, String what) {
        if (r.sw != 0x9000) {
            throw new CardError(what, r.sw);
        }
        return r;
    }

    /** A command answered with a status word other than 9000. */
    public static final class CardError extends RuntimeException {
        public final int sw;

        CardError(String what, int sw) {
            super(String.format("%s failed: SW %04X%s", what, sw, explain(sw)));
            this.sw = sw;
        }

        private static String explain(int sw) {
            switch (sw) {
                case 0x6982: return " (issuer MAC refused)";
                case 0x6985: return " (wrong life-cycle state, or no SUPI / SUCI)";
                case 0x6A80: return " (ek rejected)";
                case 0x6A82: return " (applet not found)";
                case 0x6D00: return " (command not in this build)";
                case 0x6FA0: return " (attack detected)";
                default: return "";
            }
        }
    }

    public static byte[] hex(String s) {
        s = s.replaceAll("\\s", "");
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return b;
    }

    public static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            sb.append(String.format("%02x", x));
        }
        return sb.toString();
    }
}
