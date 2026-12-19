package org.pqc.mlkem;

import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import com.licel.jcardsim.base.Simulator;

import javacard.framework.AID;

/** The applet in jCardSim, driven with APDUs as a host would. */
final class CardSim {

    static final byte[] AID_BYTES = TestSupport.hex("f0504f53544d4c4b454d01");
    static final byte[] ISSUER_KEY = TestSupport.hex(
            "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f");

    record Resp(byte[] data, int sw) { }

    final Simulator sim = new Simulator();
    final AID aid = new AID(AID_BYTES, (short) 0, (byte) AID_BYTES.length);

    CardSim() {
        this(TestSupport.hardened() ? ISSUER_KEY : new byte[0]);
    }

    /** Installs with the given application data, as INSTALL [for install] passes it. */
    CardSim(byte[] appData) {
        this(MLKEMApplet.class, appData);
    }

    /** Installs this applet class (NvmWriteTest: the instrumented copy) with the build's install data. */
    CardSim(Class<? extends javacard.framework.Applet> applet) {
        this(applet, TestSupport.hardened() ? ISSUER_KEY : new byte[0]);
    }

    private CardSim(Class<? extends javacard.framework.Applet> applet, byte[] appData) {
        // GlobalPlatform install data: instance AID, privileges, application data
        byte[] p = new byte[1 + AID_BYTES.length + 1 + 1 + 1 + appData.length];
        int o = 0;
        p[o++] = (byte) AID_BYTES.length;
        System.arraycopy(AID_BYTES, 0, p, o, AID_BYTES.length);
        o += AID_BYTES.length;
        p[o++] = 1;
        p[o++] = 0;
        p[o++] = (byte) appData.length;
        System.arraycopy(appData, 0, p, o, appData.length);
        sim.installApplet(aid, applet, p, (short) 0, (byte) p.length);
        sim.selectApplet(aid);
    }

    Resp send(int ins, int p1, int p2, byte[] data, int le) {
        byte[] cmd;
        int dl = data == null ? 0 : data.length;
        cmd = new byte[4 + (dl > 0 ? 1 + dl : 0) + (le >= 0 ? 1 : 0)];
        cmd[0] = (byte) 0x80;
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
        return raw(cmd);
    }

    Resp raw(byte[] cmd) {
        byte[] r = sim.transmitCommand(cmd);
        int sw = ((r[r.length - 2] & 0xFF) << 8) | (r[r.length - 1] & 0xFF);
        return new Resp(Arrays.copyOf(r, r.length - 2), sw);
    }

    int loadEk(byte[] ek) {
        int sw = 0;
        for (int off = 0; off < ek.length; off += 200) {
            byte[] chunk = Arrays.copyOfRange(ek, off, Math.min(ek.length, off + 200));
            sw = send(MLKEMApplet.INS_LOAD_EK, off >> 8, off & 0xFF, chunk, -1).sw();
            if (sw != 0x9000) {
                return sw;
            }
        }
        return sw;
    }

    /** Loads and commits ek; V2 sends the issuer HMAC over ek. */
    int register(byte[] ek) {
        int sw = loadEk(ek);
        if (sw != 0x9000) {
            return sw;
        }
        byte[] mac = TestSupport.hardened() ? hmac(ISSUER_KEY, ek) : null;
        return send(MLKEMApplet.INS_COMMIT_EK, 0, 0, mac, -1).sw();
    }

    byte[] getCt() {
        byte[] ct = new byte[MLKEM768.CT_LEN];
        int off = 0;
        while (off < ct.length) {
            Resp r = send(MLKEMApplet.INS_GET_CT, off >> 8, off & 0xFF, null, 0);
            if (r.sw() != 0x9000 || r.data().length == 0) {
                throw new AssertionError("GET_CT SW " + Integer.toHexString(r.sw()));
            }
            System.arraycopy(r.data(), 0, ct, off, r.data().length);
            off += r.data().length;
        }
        return ct;
    }

    /** GET_INFO: {version, state, attack counter}. */
    int[] info() {
        Resp r = send(MLKEMApplet.INS_GET_INFO, 0, 0, null, 5);
        byte[] d = r.data();
        return new int[] { d[0], ((d[1] & 0xFF) << 8) | (d[2] & 0xFF), ((d[3] & 0xFF) << 8) | (d[4] & 0xFF) };
    }

    /** The installed applet object, for fault-injection tests that corrupt its NVM. */
    MLKEMApplet applet() {
        try {
            Class<?> sys = Class.forName("com.licel.jcardsim.base.SimulatorSystem");
            Method gr = sys.getDeclaredMethod("getRuntime");
            gr.setAccessible(true);
            Object rt = gr.invoke(null);
            Method ga = rt.getClass().getDeclaredMethod("getApplet", AID.class);
            ga.setAccessible(true);
            return (MLKEMApplet) ga.invoke(rt, aid);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] hmac(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Host side of the session: AES-128 key = SHA-256(K || 01)[0..15], CBC, zero IV. */
    static byte[] hostDecrypt(byte[] k, byte[] ct) {
        try {
            byte[] kk = Arrays.copyOf(k, 33);
            kk[32] = 1;
            byte[] key = Arrays.copyOf(MessageDigest.getInstance("SHA-256").digest(kk), 16);
            Cipher c = Cipher.getInstance("AES/CBC/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(new byte[16]));
            return c.doFinal(ct);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
