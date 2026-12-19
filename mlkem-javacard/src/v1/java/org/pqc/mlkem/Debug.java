package org.pqc.mlkem;

import javacard.framework.APDU;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.Util;

/**
 * V1 debug code: the derandomised Encaps input and the K export (ENCAPS_DET, SUCI_DET,
 * GET_K). Only the V1 tree implements this class. Every call to it sits inside an
 * {@code if (!Config.HARDENED)} block, which javac removes from V2; V2 compiles against
 * an empty stand-in that the build leaves out of the V2 CAP and that no V2 class may
 * name (task checkV2Clean) [LG-12, SE-03]. V1 must only ever hold test keys.
 */
final class Debug {

    private Debug() { }

    /** ENCAPS_DET, SUCI_DET: m = the 32-byte command data, into mk[0..31]. */
    static void takeM(byte[] buf, short len, byte[] mk) {
        if (len != MLKEM768.M_LEN) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        Util.arrayCopyNonAtomic(buf, ISO7816.OFFSET_CDATA, mk, (short) 0, MLKEM768.M_LEN);
    }

    /** GET_K: returns K = mk[32..63] of the last ENCAPS; valid is that session's flag. */
    static void getK(APDU apdu, byte valid, byte[] mk) {
        if (valid != 1) {
            ISOException.throwIt(ISO7816.SW_CONDITIONS_NOT_SATISFIED);
        }
        byte[] buf = apdu.getBuffer();
        Util.arrayCopyNonAtomic(mk, MLKEM768.M_LEN, buf, (short) 0, MLKEM768.K_LEN);
        apdu.setOutgoingAndSend((short) 0, MLKEM768.K_LEN);
    }
}
