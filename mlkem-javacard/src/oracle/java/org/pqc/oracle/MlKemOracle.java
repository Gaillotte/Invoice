package org.pqc.oracle;

import java.security.SecureRandom;
import java.util.HexFormat;

import org.bouncycastle.crypto.AsymmetricCipherKeyPair;
import org.bouncycastle.crypto.SecretWithEncapsulation;
import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.crypto.digests.SHAKEDigest;
import org.bouncycastle.crypto.generators.KDF2BytesGenerator;
import org.bouncycastle.crypto.generators.MLKEMKeyPairGenerator;
import org.bouncycastle.crypto.kems.MLKEMExtractor;
import org.bouncycastle.crypto.kems.MLKEMGenerator;
import org.bouncycastle.crypto.params.KDFParameters;
import org.bouncycastle.crypto.params.MLKEMKeyGenerationParameters;
import org.bouncycastle.crypto.params.MLKEMParameters;
import org.bouncycastle.crypto.params.MLKEMPrivateKeyParameters;
import org.bouncycastle.crypto.params.MLKEMPublicKeyParameters;

/**
 * BouncyCastle reference for the tests: the decapsulating peer.
 * Only Strings cross the class-loader boundary.
 */
public final class MlKemOracle {

    private static final HexFormat HEX = HexFormat.of();
    private static final MLKEMParameters P = MLKEMParameters.ml_kem_768;

    private MlKemOracle() { }

    /** Returns {ek, dk} in hex for a fresh ML-KEM-768 key pair. */
    public static String[] keyPair() {
        MLKEMKeyPairGenerator gen = new MLKEMKeyPairGenerator();
        gen.init(new MLKEMKeyGenerationParameters(new SecureRandom(), P));
        AsymmetricCipherKeyPair kp = gen.generateKeyPair();
        MLKEMPublicKeyParameters pub = (MLKEMPublicKeyParameters) kp.getPublic();
        MLKEMPrivateKeyParameters priv = (MLKEMPrivateKeyParameters) kp.getPrivate();
        return new String[] { HEX.formatHex(pub.getEncoded()), HEX.formatHex(priv.getEncoded()) };
    }

    /** Deterministic Encaps with message m: returns {c, K} in hex. */
    public static String[] encaps(String ekHex, String mHex) {
        MLKEMPublicKeyParameters pub = new MLKEMPublicKeyParameters(P, HEX.parseHex(ekHex));
        SecretWithEncapsulation s = MLKEMGenerator.internalGenerateEncapsulated(pub, HEX.parseHex(mHex));
        return new String[] { HEX.formatHex(s.getEncapsulation()), HEX.formatHex(s.getSecret()) };
    }

    /** Decaps of c with the private key dk: returns K in hex. */
    public static String decaps(String dkHex, String cHex) {
        MLKEMPrivateKeyParameters priv = new MLKEMPrivateKeyParameters(P, HEX.parseHex(dkHex));
        return HEX.formatHex(new MLKEMExtractor(priv).extractSecret(HEX.parseHex(cHex)));
    }

    /** SHAKE128 or SHAKE256 of in, outLen bytes. */
    public static String shake(int bits, String inHex, int outLen) {
        SHAKEDigest d = new SHAKEDigest(bits);
        byte[] in = HEX.parseHex(inHex);
        d.update(in, 0, in.length);
        byte[] out = new byte[outLen];
        d.doFinal(out, 0, outLen);
        return HEX.formatHex(out);
    }

    /**
     * ANSI X9.63 KDF with SHA-256 (BouncyCastle KDF2BytesGenerator: counter from 1),
     * the reference for the PQ-SUCI key derivation.
     */
    public static String x963(String zHex, String sharedInfoHex, int len) {
        KDF2BytesGenerator g = new KDF2BytesGenerator(new SHA256Digest());
        g.init(new KDFParameters(HEX.parseHex(zHex), HEX.parseHex(sharedInfoHex)));
        byte[] out = new byte[len];
        g.generateBytes(out, 0, len);
        return HEX.formatHex(out);
    }
}
