package org.pqc.mlkem;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import javacard.security.RandomData;

/** Shared helpers: hex, the build under test, the BouncyCastle oracle, ACVP vectors. */
final class TestSupport {

    static final HexFormat HEX = HexFormat.of();

    private static Class<?> oracle;

    private TestSupport() { }

    static byte[] hex(String s) {
        return HEX.parseHex(s);
    }

    static String hex(byte[] b) {
        return HEX.formatHex(b);
    }

    /** Version of the build on the class path: read at run time, never inlined by javac. */
    static int version() {
        try {
            return Class.forName("org.pqc.mlkem.Config").getField("VERSION").getByte(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean hardened() {
        return version() == 2;
    }

    /** RandomData backed by the JDK SecureRandom, for library tests outside the simulator. */
    static RandomData jdkRandom() {
        SecureRandom sr = new SecureRandom();
        return new RandomData() {
            @Override
            public void generateData(byte[] buf, short off, short len) {
                byte[] t = new byte[len];
                sr.nextBytes(t);
                System.arraycopy(t, 0, buf, off, len);
            }

            @Override
            public void setSeed(byte[] buf, short off, short len) {
            }
        };
    }

    /** A library instance on plain arrays, as an applet would allocate them. */
    static final class Lib {
        final byte[] ek = new byte[MLKEM768.EK_LEN];
        final byte[] hek = new byte[MLKEM768.K_LEN];
        final byte[] ahat = new byte[MLKEM768.AHAT_LEN];
        final short[] chk = new short[MLKEM768.CHK_LEN];
        final short[] state = new short[Sec.STATE_LEN];
        final MLKEM768 kem;

        Lib() {
            kem = new MLKEM768(ek, hek, ahat, chk,
                    new byte[MLKEM768.CT_LEN], new byte[MLKEM768.RHAT_LEN], new byte[MLKEM768.BLK_LEN],
                    new byte[MLKEM768.G_LEN], new byte[MLKEM768.RND_LEN],
                    new short[Poly.N], new short[Poly.N], new short[Keccak.STATE_LEN], state, jdkRandom());
        }

        boolean register(byte[] key) {
            System.arraycopy(key, 0, ek, 0, MLKEM768.EK_LEN);
            return kem.registerPeer();
        }

        /** Returns {c, K}. */
        byte[][] encaps(byte[] m) {
            byte[] k = new byte[32];
            kem.encaps(m, (short) 0, k, (short) 0);
            return new byte[][] { kem.ciphertext().clone(), k };
        }
    }

    // ------------------------------------------------------------ oracle

    static synchronized Object oracle(String method, Object... args) {
        try {
            if (oracle == null) {
                String cp = System.getProperty("oracle.classpath");
                List<URL> urls = new ArrayList<>();
                for (String p : cp.split(File.pathSeparator)) {
                    urls.add(new File(p).toURI().toURL());
                }
                // parent = platform loader: the oracle never sees jCardSim's bundled BouncyCastle
                ClassLoader cl = new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader());
                oracle = Class.forName("org.pqc.oracle.MlKemOracle", true, cl);
            }
            for (Method m : oracle.getMethods()) {
                if (m.getName().equals(method) && m.getParameterCount() == args.length) {
                    return m.invoke(null, args);
                }
            }
            throw new IllegalArgumentException(method);
        } catch (ReflectiveOperationException | java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** {ek, dk} hex. */
    static String[] oracleKeyPair() {
        return (String[]) oracle("keyPair");
    }

    /** {c, K} hex. */
    static String[] oracleEncaps(String ek, String m) {
        return (String[]) oracle("encaps", ek, m);
    }

    static String oracleDecaps(String dk, String c) {
        return (String) oracle("decaps", dk, c);
    }

    // ------------------------------------------------------------ vectors

    record Encap(int tcId, String ek, String m, String c, String k) { }

    record KeyCheck(int tcId, boolean passed, String ek) { }

    static List<String[]> vectorLines(String tag) {
        List<String[]> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                TestSupport.class.getResourceAsStream("/acvp-mlkem768-encap.txt"), StandardCharsets.US_ASCII))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith(tag + " ")) {  // NIST hex is upper case
                    out.add(line.toLowerCase(java.util.Locale.ROOT).split(" "));
                }
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        return out;
    }

    static List<Encap> encapVectors() {
        List<Encap> out = new ArrayList<>();
        for (String[] f : vectorLines("E")) {
            out.add(new Encap(Integer.parseInt(f[1]), f[2], f[3], f[4], f[5]));
        }
        return out;
    }

    static List<KeyCheck> keyCheckVectors() {
        List<KeyCheck> out = new ArrayList<>();
        for (String[] f : vectorLines("K")) {
            out.add(new KeyCheck(Integer.parseInt(f[1]), Boolean.parseBoolean(f[2]), f[3]));
        }
        return out;
    }
}
