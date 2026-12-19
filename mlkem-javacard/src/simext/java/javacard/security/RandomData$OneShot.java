package javacard.security;

import org.pqc.sim.OneShots;

/**
 * Java Card 3.0.5 {@code RandomData.OneShot} for jCardSim 2.2.2, on a jCardSim generator,
 * or on {@link OneShots#random} when a test sets it. Rules: see {@link OneShots}.
 */
public final class RandomData$OneShot extends RandomData {

    private static final String KIND = "RandomData";
    private static final java.util.Map<Byte, RandomData> POOL = new java.util.HashMap<>();
    private final RandomData r;
    private final byte algorithm;
    private boolean closed;
    private boolean used;

    private RandomData$OneShot(RandomData r, byte algorithm) {
        this.r = r;
        this.algorithm = algorithm;
    }

    public static final RandomData$OneShot open(byte algorithm) throws CryptoException {
        // one jCardSim generator per algorithm for the whole run: a new jCardSim generator
        // starts from the same state, so a fresh one per open would repeat its output.
        // jCardSim 2.2.2 knows the 2.2.2 algorithms (pseudo and secure random).
        RandomData r;
        synchronized (POOL) {
            r = POOL.get(algorithm);
            if (r == null) {
                r = RandomData.getInstance(algorithm);
                POOL.put(algorithm, r);
            }
        }
        OneShots.opening(KIND);
        return new RandomData$OneShot(r, algorithm);
    }

    public void close() {
        if (!closed) {
            closed = true;
            OneShots.closing(KIND);
        }
    }

    public byte getAlgorithm() {
        OneShots.require(!closed);
        return algorithm;
    }

    /** Fills buf[off..+len]; returns off + len. */
    public short nextBytes(byte[] buf, short off, short len) throws CryptoException {
        OneShots.require(!closed && !used);
        used = true;
        OneShots.Fill f = OneShots.random;
        if (f != null) {
            f.fill(buf, off, len);
        } else {
            r.generateData(buf, off, len);
        }
        return (short) (off + len);
    }

    public void generateData(byte[] buf, short off, short len) throws CryptoException {
        nextBytes(buf, off, len);
    }

    public void setSeed(byte[] buf, short off, short len) {
        OneShots.require(!closed);
    }
}
