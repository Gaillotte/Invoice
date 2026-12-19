package javacard.security;

import org.pqc.sim.OneShots;

/**
 * Java Card 3.0.5 {@code MessageDigest.OneShot} for jCardSim 2.2.2, on a jCardSim digest.
 * Compiled as a top-level class with the nested class's binary name, which is the name the
 * card classes (compiled against the 3.0.5 API) refer to. Rules: see {@link OneShots}.
 */
public final class MessageDigest$OneShot extends MessageDigest {

    private static final String KIND = "MessageDigest";
    private final MessageDigest md;
    private boolean closed;
    private boolean used;

    private MessageDigest$OneShot(MessageDigest md) {
        this.md = md;
    }

    public static final MessageDigest$OneShot open(byte algorithm) throws CryptoException {
        MessageDigest md = MessageDigest.getInstance(algorithm, false);   // NO_SUCH_ALGORITHM
        OneShots.opening(KIND);
        return new MessageDigest$OneShot(md);
    }

    public void close() {
        if (!closed) {
            closed = true;
            OneShots.closing(KIND);
        }
    }

    public byte getAlgorithm() {
        OneShots.require(!closed);
        return md.getAlgorithm();
    }

    public byte getLength() {
        OneShots.require(!closed);
        return md.getLength();
    }

    public short doFinal(byte[] inBuff, short inOffset, short inLength, byte[] outBuff, short outOffset)
            throws CryptoException {
        OneShots.require(!closed && !used);
        used = true;
        return md.doFinal(inBuff, inOffset, inLength, outBuff, outOffset);
    }

    /** Refused: code must not rely on update on a one-shot digest. */
    public void update(byte[] inBuff, short inOffset, short inLength) throws CryptoException {
        OneShots.require(false);
    }

    public void reset() {
        OneShots.require(!closed);
    }
}
