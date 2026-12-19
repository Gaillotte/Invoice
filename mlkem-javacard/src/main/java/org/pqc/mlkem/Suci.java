package org.pqc.mlkem;

import javacard.framework.APDU;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.JCSystem;
import javacard.framework.Util;
import javacard.security.AESKey;
import javacardx.crypto.Cipher;

/**
 * PQ-SUCI, profile PQ-A (protection scheme id 0x0C, proprietary range of TS 33.501 Annex C):
 * the ECIES of profiles A/B with X25519/P-256 replaced by ML-KEM-768 Encaps.
 *
 * <pre>
 * (K, c)            = ML-KEM-768.Encaps(ek_HN)
 * KDF (ANSI X9.63)  = SHA-256(K || 00000001 || c) || SHA-256(K || 00000002 || c)
 *                   = AES key (16) || ICB (16) || MAC key (32)
 * encMSIN           = MSIN XOR AES-128(AES key, ICB)[0..4]      (AES-128-CTR, one block)
 * tag               = HMAC-SHA-256(MAC key, encMSIN)[0..7]
 * SUCI (1,109 B)    = 01 || MCC/MNC (3) || routing indicator (2) || scheme id || HN key id
 *                     || c (1,088) || encMSIN (5) || tag (8)
 * </pre>
 *
 * <p>Every SHA-256 and AES operation runs on a one-shot object (Java Card 3.0.5
 * {@code OneShot}), opened and closed around it: building and sending a SUCI writes no NVM.
 * The KDF and HMAC inputs are laid out contiguously in the library's free workspace.
 *
 * <p>The SUCI is built once, kept in RAM (c in the library's ciphertext buffer, the
 * 21 other bytes in {@code io}) and released once, by GET IDENTITY then GET RESPONSE.
 */
public final class Suci {

    public static final short HEAD_LEN = (short) 8;
    public static final short MSIN_LEN = (short) 5;
    public static final short TAG_LEN = (short) 8;
    public static final short TAIL_LEN = (short) (MSIN_LEN + TAG_LEN);
    public static final short IO_LEN = (short) (HEAD_LEN + TAIL_LEN);
    public static final short LEN = (short) (HEAD_LEN + MLKEM768.CT_LEN + TAIL_LEN);   // 1,109

    /** SET_SUPI record, 12 bytes. */
    public static final short SUPI_LEN = (short) 12;
    static final short S_PLMN = 0;     // MCC/MNC, 3 B, TS 24.008 BCD
    static final short S_RI = 3;       // routing indicator, 2 B BCD
    static final short S_MSIN = 5;     // MSIN, 5 B BCD, F filler
    static final short S_KEYID = 10;   // home network public key id
    static final short S_SCHEME = 11;  // protection scheme id
    public static final byte SCHEME_PQ_A = (byte) 0x0C;
    /** First header byte: SUPI format IMSI (000), type of identity SUCI (001), TS 24.501. */
    static final byte HEAD_SUCI_IMSI = (byte) 0x01;

    /**
     * Hardened flag values, equal to Sec.TRUE_H and Sec.FALSE_H [FI-01]. Defined here because
     * javac records the class of every inlined constant: naming Sec outside a V2 block would
     * put a reference to it into the V1 class (task checkV1Clean).
     */
    static final short YES = (short) 0x5AA5;
    static final short NO = (short) 0xA55A;

    /** V2: control-flow steps after the library's Encaps [FI-03]. */
    static final short CF_SUCI = (short) 5;

    // KDF output layout in kdf[]
    private static final short K_AES = 0;
    private static final short K_ICB = 16;
    private static final short K_MAC = 32;
    private static final short K_KS = 64;   // AES(ICB), the keystream block
    private static final short AES_BLOCK = (short) 16;
    /** X9.63 counter: 4 bytes, big-endian. */
    private static final short CTR_LEN = (short) 4;
    static final short KDF_LEN = 80;
    /** Length of the st array: ready flag, bytes sent. */
    static final short ST_LEN = (short) 2;
    /** Largest response segment on a short APDU. */
    static final short CHUNK_MAX = (short) 255;
    /** scratch layout: [64..95] tag, [96..127] second tag (V2). */
    static final short SCRATCH_LEN = (short) 128;
    private static final short X_TAG = (short) 64;
    private static final short X_TAG2 = (short) 96;
    /** Length of the SUCI header that comes from the SUPI record: MCC/MNC and routing indicator. */
    private static final short PLMN_RI_LEN = (short) 5;
    /** KDF input in the library workspace: K (32) || counter (4) || c (1,088). */
    private static final short W_CTR = MLKEM768.K_LEN;
    private static final short W_CT = (short) (W_CTR + CTR_LEN);
    static final short KDF_IN_LEN = (short) (W_CT + MLKEM768.CT_LEN);   // 1,124

    private final MLKEM768 kem;
    private final AESKey key;
    private final byte[] scratch;

    private final byte[] supi;          // persistent SET_SUPI record
    private final short[] supiChk;      // V2: checksum of supi [FI-06]
    private final byte[] io;            // RAM, clear on reset: header [0..7], encMSIN || tag [8..20]
    private final byte[] kdf;           // RAM, clear on deselect
    /** RAM, clear on reset: [0] ready (TRUE_H when a SUCI is waiting), [1] bytes already sent. */
    private final short[] st;
    private short supiSet;              // persistent: TRUE_H once a SUPI is stored

    Suci(MLKEM768 kem, AESKey key, byte[] scratch) {
        this.kem = kem;
        this.key = key;
        this.scratch = scratch;
        supi = new byte[SUPI_LEN];
        supiChk = Config.HARDENED ? new short[ST_LEN] : null;
        io = JCSystem.makeTransientByteArray(IO_LEN, JCSystem.CLEAR_ON_RESET);
        kdf = JCSystem.makeTransientByteArray(KDF_LEN, JCSystem.CLEAR_ON_DESELECT);
        st = JCSystem.makeTransientShortArray(ST_LEN, JCSystem.CLEAR_ON_RESET);
        supiSet = NO;
    }

    // ------------------------------------------------------------ SUPI

    /** Parses and stores a 12-byte SET_SUPI record. Wrong content: 6A80. */
    void setSupi(byte[] b, short off) {
        if (b[(short) (off + S_SCHEME)] != SCHEME_PQ_A) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        // BCD digits 0..9, or the F filler
        for (short i = 0; i < S_KEYID; i++) {
            byte v = b[(short) (off + i)];
            if (!digit((byte) (v & 0x0F)) || !digit((byte) ((v >> 4) & 0x0F))) {
                ISOException.throwIt(ISO7816.SW_WRONG_DATA);
            }
        }
        drop();
        JCSystem.beginTransaction();
        Util.arrayCopy(b, off, supi, (short) 0, SUPI_LEN);
        if (Config.HARDENED) {
            Sec.checksumBytes(supi, SUPI_LEN, supiChk);
        }
        supiSet = YES;
        JCSystem.commitTransaction();
    }

    private static boolean digit(byte n) {
        return n <= 9 || n == 0x0F;
    }

    boolean hasSupi() {
        return supiSet == YES;
    }

    // ------------------------------------------------------------ build

    /**
     * Builds a new SUCI from m in mk[0..31]; mk[32..63] receives K. mk, kdf and scratch
     * are wiped on return. The caller has checked the life cycle and {@link #hasSupi()}.
     */
    void build(byte[] mk) {
        drop();
        if (Config.HARDENED) {
            // the SUPI must be the one SET_SUPI wrote [FI-06]
            Sec.checksumBytes(supi, SUPI_LEN, st);
            Sec.checkEq(st[0], supiChk[0]);
            Sec.checkEq(st[1], supiChk[1]);
            st[0] = NO;
            st[1] = 0;
        }

        kem.encaps(mk, (short) 0, mk, MLKEM768.M_LEN);
        if (Config.HARDENED) {
            Sec.checkTrue(kem.state[Sec.GATE]);
        }
        byte[] ct = kem.ciphertext();

        // KDF, ANSI X9.63 with SHA-256, SharedInfo = c: K || counter || c in the workspace,
        // one contiguous input per one-shot hash
        byte[] w = kem.workspace();
        Util.arrayCopyNonAtomic(mk, MLKEM768.M_LEN, w, (short) 0, MLKEM768.K_LEN);
        Util.arrayFillNonAtomic(w, W_CTR, CTR_LEN, (byte) 0);
        Util.arrayCopyNonAtomic(ct, (short) 0, w, W_CT, MLKEM768.CT_LEN);
        w[(short) (W_CT - 1)] = 1;
        Hmac.sha256(w, (short) 0, KDF_IN_LEN, kdf, K_AES);
        w[(short) (W_CT - 1)] = 2;
        Hmac.sha256(w, (short) 0, KDF_IN_LEN, kdf, K_MAC);
        Util.arrayFillNonAtomic(w, (short) 0, KDF_IN_LEN, (byte) 0);
        if (Config.HARDENED) {
            Sec.step(kem.state, (short) 1);
        }

        encryptMsin();
        macTag();

        // header
        io[0] = HEAD_SUCI_IMSI;
        Util.arrayCopyNonAtomic(supi, S_PLMN, io, (short) 1, PLMN_RI_LEN);   // MCC/MNC, routing indicator
        io[6] = (byte) (supi[S_SCHEME] & 0x0F);
        io[7] = supi[S_KEYID];

        Util.arrayFillNonAtomic(kdf, (short) 0, KDF_LEN, (byte) 0);
        Util.arrayFillNonAtomic(scratch, (short) 0, SCRATCH_LEN, (byte) 0);
        Util.arrayFillNonAtomic(mk, (short) 0, (short) (MLKEM768.M_LEN + MLKEM768.K_LEN), (byte) 0);
        if (Config.HARDENED) {
            Sec.step(kem.state, (short) 1);
            Sec.checkEq(kem.state[Sec.CF], (short) (MLKEM768.CF_EXPECTED + CF_SUCI));
        }
        st[1] = 0;
        st[0] = YES;      // released only after every step and check [FI-10]
    }

    /** encMSIN = MSIN XOR AES-128(AES key, ICB): AES-128-CTR on 5 bytes, one keystream block. */
    private void encryptMsin() {
        key.setKey(kdf, K_AES);
        Cipher.OneShot aes = Cipher.OneShot.open(Cipher.CIPHER_AES_CBC, Cipher.PAD_NOPAD);
        try {
            aes.init(key, Cipher.MODE_ENCRYPT);       // zero IV: one CBC block = AES(ICB)
            aes.doFinal(kdf, K_ICB, AES_BLOCK, kdf, K_KS);
        } finally {
            aes.close();
        }
        key.clearKey();
        for (short i = 0; i < MSIN_LEN; i++) {
            io[(short) (HEAD_LEN + i)] = (byte) (supi[(short) (S_MSIN + i)] ^ kdf[(short) (K_KS + i)]);
        }
        if (Config.HARDENED) {
            Sec.step(kem.state, (short) 1);
            // the MSIN must not leave in clear [FI-05]: a skipped XOR or a zero keystream
            short same = 0;
            for (short i = 0; i < MSIN_LEN; i++) {
                same |= (short) (io[(short) (HEAD_LEN + i)] ^ supi[(short) (S_MSIN + i)]);
            }
            if (same == 0) {
                Sec.attack();
            }
        }
    }

    /**
     * tag = HMAC-SHA-256(MAC key, encMSIN), truncated to 8 bytes; V2 computes it twice [FI-04].
     * The HMAC working space is the library workspace, wiped by Hmac.compute.
     */
    private void macTag() {
        byte[] w = kem.workspace();
        Hmac.compute(kdf, K_MAC, io, HEAD_LEN, MSIN_LEN, w, (short) 0, scratch, X_TAG);
        Util.arrayCopyNonAtomic(scratch, X_TAG, io, (short) (HEAD_LEN + MSIN_LEN), TAG_LEN);
        if (Config.HARDENED) {
            Sec.step(kem.state, (short) 1);
            Hmac.compute(kdf, K_MAC, io, HEAD_LEN, MSIN_LEN, w, (short) 0, scratch, X_TAG2);
            short diff = 0;
            for (short i = 0; i < Hmac.OUT_LEN; i++) {
                diff |= (short) (scratch[(short) (X_TAG + i)] ^ scratch[(short) (X_TAG2 + i)]);
            }
            Sec.checkEq(diff, (short) 0);
            Sec.step(kem.state, (short) 1);
        }
    }

    // ------------------------------------------------------------ output

    /** A SUCI is built and none of it has been sent. */
    boolean fresh() {
        return st[0] == YES && st[1] == 0;
    }

    /** Part of a SUCI has been sent and the rest is waiting for GET RESPONSE. */
    boolean pending() {
        return st[0] == YES && st[1] > 0;
    }

    boolean ready() {
        return st[0] == YES;
    }

    /**
     * Sends the next min(Le, 255, remaining) bytes. If bytes remain, ends with 61xx (xx = remaining,
     * 00 for 256 or more) for GET RESPONSE. The last segment drops the SUCI: it is never sent twice.
     */
    void send(APDU apdu) {
        if (Config.HARDENED) {
            Sec.checkTrue(st[0]);
        }
        short pos = st[1];
        short rem = (short) (LEN - pos);
        short n = apdu.setOutgoing();
        // at most 255 bytes per response, as GET_CT: Le = 00 (256) is answered with 255, which
        // ISO 7816-4 allows (fewer bytes, then 61xx) and every reader and simulator accepts
        if (n == 0 || n > CHUNK_MAX) {
            n = CHUNK_MAX;
        }
        if (n > rem) {
            n = rem;
        }
        apdu.setOutgoingLength(n);
        short end = (short) (pos + n);
        // header [0, 8), c [8, 1096), tail [1096, 1109)
        short a = pos;
        if (a < HEAD_LEN) {
            short b = end < HEAD_LEN ? end : HEAD_LEN;
            apdu.sendBytesLong(io, a, (short) (b - a));
            a = b;
        }
        short ctEnd = (short) (HEAD_LEN + MLKEM768.CT_LEN);
        if (a < end && a < ctEnd) {
            short b = end < ctEnd ? end : ctEnd;
            apdu.sendBytesLong(kem.ciphertext(), (short) (a - HEAD_LEN), (short) (b - a));
            a = b;
        }
        if (a < end) {
            apdu.sendBytesLong(io, (short) (a - MLKEM768.CT_LEN), (short) (end - a));
        }
        if (end == LEN) {
            drop();
            return;
        }
        st[1] = end;
        rem = (short) (LEN - end);
        ISOException.throwIt((short) (ISO7816.SW_BYTES_REMAINING_00 | (rem > CHUNK_MAX ? 0 : rem)));
    }

    /**
     * Forgets the SUCI: flag and position, and if one was held, its tail and ciphertext.
     * Costs nothing when no SUCI is held (the ENCAPS path).
     */
    void drop() {
        if (st[0] != NO || st[1] != 0) {
            Util.arrayFillNonAtomic(io, (short) 0, IO_LEN, (byte) 0);
            kem.wipe();
        }
        st[0] = NO;
        st[1] = 0;
    }
}
