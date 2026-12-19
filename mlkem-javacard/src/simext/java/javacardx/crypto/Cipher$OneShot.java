package javacardx.crypto;

import javacard.security.CryptoException;
import javacard.security.Key;

import org.pqc.sim.OneShots;

/**
 * Java Card 3.0.5 {@code Cipher.OneShot} for jCardSim 2.2.2, on a jCardSim cipher: AES-128
 * CBC and ECB without padding, the algorithms the applet uses. Rules: see {@link OneShots}.
 */
public final class Cipher$OneShot extends Cipher {

    private static final String KIND = "Cipher";
    // Java Card 3.0.5 Cipher constants
    private static final byte CIPHER_AES_CBC = 1;
    private static final byte CIPHER_AES_ECB = 2;
    private static final byte PAD_NOPAD = 1;

    private final Cipher c;
    private final byte cipherAlg;
    private final byte padAlg;
    private boolean closed;
    private boolean initialised;
    private boolean used;

    private Cipher$OneShot(Cipher c, byte cipherAlg, byte padAlg) {
        this.c = c;
        this.cipherAlg = cipherAlg;
        this.padAlg = padAlg;
    }

    public static final Cipher$OneShot open(byte cipherAlgorithm, byte paddingAlgorithm) throws CryptoException {
        byte alg = 0;
        if (paddingAlgorithm == PAD_NOPAD && cipherAlgorithm == CIPHER_AES_CBC) {
            alg = ALG_AES_BLOCK_128_CBC_NOPAD;
        } else if (paddingAlgorithm == PAD_NOPAD && cipherAlgorithm == CIPHER_AES_ECB) {
            alg = ALG_AES_BLOCK_128_ECB_NOPAD;
        } else {
            CryptoException.throwIt(CryptoException.NO_SUCH_ALGORITHM);
        }
        Cipher c = Cipher.getInstance(alg, false);
        OneShots.opening(KIND);
        return new Cipher$OneShot(c, cipherAlgorithm, paddingAlgorithm);
    }

    public void close() {
        if (!closed) {
            closed = true;
            OneShots.closing(KIND);
        }
    }

    public void init(Key theKey, byte theMode) throws CryptoException {
        OneShots.require(!closed && !used);
        c.init(theKey, theMode);
        initialised = true;
    }

    public void init(Key theKey, byte theMode, byte[] bArray, short bOff, short bLen) throws CryptoException {
        OneShots.require(!closed && !used);
        c.init(theKey, theMode, bArray, bOff, bLen);
        initialised = true;
    }

    public byte getAlgorithm() {
        OneShots.require(!closed);
        return c.getAlgorithm();
    }

    public byte getCipherAlgorithm() {
        OneShots.require(!closed);
        return cipherAlg;
    }

    public byte getPaddingAlgorithm() {
        OneShots.require(!closed);
        return padAlg;
    }

    public short doFinal(byte[] inBuff, short inOffset, short inLength, byte[] outBuff, short outOffset)
            throws CryptoException {
        OneShots.require(!closed && !used);
        if (!initialised) {
            CryptoException.throwIt(CryptoException.INVALID_INIT);
        }
        used = true;
        return c.doFinal(inBuff, inOffset, inLength, outBuff, outOffset);
    }

    /** Refused: code must not rely on update on a one-shot cipher. */
    public short update(byte[] inBuff, short inOffset, short inLength, byte[] outBuff, short outOffset)
            throws CryptoException {
        OneShots.require(false);
        return 0;
    }
}
