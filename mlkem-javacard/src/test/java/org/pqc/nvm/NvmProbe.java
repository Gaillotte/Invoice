package org.pqc.nvm;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import javacard.framework.APDU;
import javacard.framework.JCSystem;
import javacard.framework.Util;
import javacard.security.AESKey;
import javacard.security.Key;
import javacard.security.KeyBuilder;
import javacard.security.MessageDigest;
import javacard.security.RandomData;
import javacardx.crypto.Cipher;

/**
 * Receives the stores and API calls of the card classes that {@link NvmLoader} rewrote, does
 * them, and while armed records every one that writes persistent memory (NVM):
 * <ul>
 * <li>an array store, Util copy or fill, or crypto output into an array that is not
 *     transient and not the APDU buffer;</li>
 * <li>any field store (Java Card object fields are persistent) and any object allocation;</li>
 * <li>a transaction;</li>
 * <li>setKey or clearKey on a key that is not of a transient type;</li>
 * <li>any call on a persistent crypto object (MessageDigest, Cipher, RandomData that is not a
 *     one-shot object), whose internal state the platform may keep in NVM.</li>
 * </ul>
 * Each record names the card method and line that made it.
 */
public final class NvmProbe {

    private static volatile boolean armed;
    private static final Set<String> records = new LinkedHashSet<>();
    /** array -> persistent?, filled on first sight (whether an array is transient never changes). */
    private static final Map<Object, Boolean> kind = new WeakHashMap<>();

    private NvmProbe() { }

    // ------------------------------------------------------------ control

    public static synchronized void arm() {
        records.clear();
        armed = true;
    }

    /** Stops recording; returns what was recorded since {@link #arm()}. */
    public static synchronized List<String> disarm() {
        armed = false;
        return new ArrayList<>(records);
    }

    private static synchronized void record(String what) {
        records.add(what + " at " + where());
    }

    /** The innermost card frame: Class.method:line. */
    private static String where() {
        return StackWalker.getInstance().walk(s -> s
                .filter(f -> f.getClassName().startsWith("org.pqc.mlkem."))
                .findFirst()
                .map(f -> f.getClassName().substring("org.pqc.mlkem.".length()) + "." + f.getMethodName()
                        + ":" + f.getLineNumber())
                .orElse("?"));
    }

    private static boolean persistent(Object a) {
        synchronized (kind) {
            Boolean p = kind.get(a);
            if (p == null) {
                p = JCSystem.isTransient(a) == JCSystem.NOT_A_TRANSIENT_OBJECT && !isApduBuffer(a);
                kind.put(a, p);
            }
            return p;
        }
    }

    private static boolean isApduBuffer(Object a) {
        try {
            return a == APDU.getCurrentAPDUBuffer();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static void dest(Object a, String what) {
        if (armed && a != null && persistent(a)) {
            record(what + " into a persistent " + a.getClass().getSimpleName() + "[" + java.lang.reflect.Array.getLength(a) + "]");
        }
    }

    // ------------------------------------------------------------ bytecodes

    public static void bastore(Object a, int i, int v) {
        dest(a, "array store");
        if (a instanceof boolean[]) {
            ((boolean[]) a)[i] = v != 0;
        } else {
            ((byte[]) a)[i] = (byte) v;
        }
    }

    public static void sastore(short[] a, int i, short v) {
        dest(a, "array store");
        a[i] = v;
    }

    public static void iastore(int[] a, int i, int v) {
        dest(a, "array store");
        a[i] = v;
    }

    public static void aastore(Object[] a, int i, Object v) {
        dest(a, "array store");
        a[i] = v;
    }

    /** Before PUTFIELD and PUTSTATIC. */
    public static void field(String name) {
        if (armed) {
            record("field store " + name);
        }
    }

    /** Before NEW, NEWARRAY, ANEWARRAY and MULTIANEWARRAY. */
    public static void alloc(String what) {
        if (armed) {
            record("allocation " + what);
        }
    }

    // ------------------------------------------------------------ javacard.framework

    public static short arrayCopy(byte[] src, short so, byte[] dst, short d, short len) {
        dest(dst, "Util.arrayCopy");
        return Util.arrayCopy(src, so, dst, d, len);
    }

    public static short arrayCopyNonAtomic(byte[] src, short so, byte[] dst, short d, short len) {
        dest(dst, "Util.arrayCopyNonAtomic");
        return Util.arrayCopyNonAtomic(src, so, dst, d, len);
    }

    public static short arrayFillNonAtomic(byte[] dst, short d, short len, byte v) {
        dest(dst, "Util.arrayFillNonAtomic");
        return Util.arrayFillNonAtomic(dst, d, len, v);
    }

    public static short setShort(byte[] dst, short d, short v) {
        dest(dst, "Util.setShort");
        return Util.setShort(dst, d, v);
    }

    public static void beginTransaction() {
        if (armed) {
            record("transaction");
        }
        JCSystem.beginTransaction();
    }

    // ------------------------------------------------------------ javacard.security, javacardx.crypto

    private static boolean oneShot(Object o) {
        return o.getClass().getName().endsWith("$OneShot");
    }

    private static void object(Object o, String call) {
        if (armed && !oneShot(o)) {
            record("call on a persistent " + o.getClass().getSimpleName() + ": " + call);
        }
    }

    public static short mdDoFinal(MessageDigest md, byte[] in, short io, short il, byte[] out, short oo) {
        object(md, "doFinal");
        dest(out, "MessageDigest.doFinal");
        return md.doFinal(in, io, il, out, oo);
    }

    public static short cipherDoFinal(Cipher c, byte[] in, short io, short il, byte[] out, short oo) {
        object(c, "doFinal");
        dest(out, "Cipher.doFinal");
        return c.doFinal(in, io, il, out, oo);
    }

    public static short cipherUpdate(Cipher c, byte[] in, short io, short il, byte[] out, short oo) {
        object(c, "update");
        dest(out, "Cipher.update");
        return c.update(in, io, il, out, oo);
    }

    public static void randomGenerate(RandomData r, byte[] out, short o, short len) {
        object(r, "generateData");
        dest(out, "RandomData.generateData");
        r.generateData(out, o, len);
    }

    /** RandomData.nextBytes exists only on the 3.0.5 one-shot class here (jCardSim 2.2.2 API). */
    public static short randomNext(RandomData r, byte[] out, short o, short len) {
        object(r, "nextBytes");
        dest(out, "RandomData.nextBytes");
        try {
            return (short) r.getClass().getMethod("nextBytes", byte[].class, short.class, short.class)
                    .invoke(r, out, o, len);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw sneaky(e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Any other call on a crypto object (init, update, reset, open, close, ...). */
    public static void crypto(String ownerAndName, boolean oneShotOwner) {
        if (armed && !oneShotOwner) {
            record("call on a persistent crypto object: " + ownerAndName);
        }
    }

    private static boolean transientKey(Key k) {
        byte t = k.getType();
        return t == KeyBuilder.TYPE_AES_TRANSIENT_DESELECT || t == KeyBuilder.TYPE_AES_TRANSIENT_RESET
                || t == KeyBuilder.TYPE_DES_TRANSIENT_DESELECT || t == KeyBuilder.TYPE_DES_TRANSIENT_RESET;
    }

    public static void aesSetKey(AESKey k, byte[] in, short o) {
        if (armed && !transientKey(k)) {
            record("setKey on a persistent key");
        }
        k.setKey(in, o);
    }

    public static byte aesGetKey(AESKey k, byte[] out, short o) {
        dest(out, "AESKey.getKey");
        return k.getKey(out, o);
    }

    public static void keyClear(Key k) {
        if (armed && !transientKey(k)) {
            record("clearKey on a persistent key");
        }
        k.clearKey();
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> RuntimeException sneaky(Throwable t) throws T {
        throw (T) t;
    }
}
