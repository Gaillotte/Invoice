package org.pqc.nvm;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.util.Set;
import java.util.TreeSet;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Loads the card classes (the build's org.pqc.mlkem classes) a second time, rewritten so that
 * every array store, field store, allocation, Util copy or fill, transaction and crypto or
 * key call goes through {@link NvmProbe}. Every other class comes from the parent loader, so
 * the instrumented applet runs in the same jCardSim as the plain one.
 */
public final class NvmLoader extends ClassLoader {

    private static final String PROBE = "org/pqc/nvm/NvmProbe";
    private final Set<String> card;

    private NvmLoader(ClassLoader parent, Set<String> card) {
        super(parent);
        this.card = card;
    }

    /** The instrumented copy of the given card class, with all its card classes instrumented. */
    public static Class<?> instrumented(Class<?> cardClass) throws ReflectiveOperationException {
        NvmLoader l = new NvmLoader(cardClass.getClassLoader(), cardClasses(cardClass));
        return l.loadClass(cardClass.getName());
    }

    /** The classes in the card class's package and directory: the build under test, not the tests. */
    private static Set<String> cardClasses(Class<?> anchor) {
        try {
            File root = new File(anchor.getProtectionDomain().getCodeSource().getLocation().toURI());
            String pkg = anchor.getPackageName();
            File dir = new File(root, pkg.replace('.', '/'));
            Set<String> names = new TreeSet<>();
            for (String f : dir.list()) {
                if (f.endsWith(".class")) {
                    names.add(pkg + "." + f.substring(0, f.length() - ".class".length()));
                }
            }
            return names;
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (!card.contains(name)) {
            return super.loadClass(name, resolve);
        }
        synchronized (getClassLoadingLock(name)) {
            Class<?> c = findLoadedClass(name);
            if (c == null) {
                byte[] b;
                try (InputStream in = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                    b = transform(in.readAllBytes());
                } catch (IOException e) {
                    throw new ClassNotFoundException(name, e);
                }
                c = defineClass(name, b, 0, b.length);
            }
            if (resolve) {
                resolveClass(c);
            }
            return c;
        }
    }

    static byte[] transform(byte[] classFile) {
        ClassReader cr = new ClassReader(classFile);
        // the inserted code is stack neutral between branch targets: the existing frames stay valid
        ClassWriter cw = new ClassWriter(cr, ClassWriter.COMPUTE_MAXS);
        cr.accept(new ClassVisitor(Opcodes.ASM9, cw) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                // static initialisers: the JVM runs them at first use, a card at package load
                // (the CAP's static field image), never in a command
                return name.equals("<clinit>") ? mv : new Probe(mv);
            }
        }, 0);
        return cw.toByteArray();
    }

    private static final class Probe extends MethodVisitor {

        Probe(MethodVisitor mv) {
            super(Opcodes.ASM9, mv);
        }

        private void probe(String name, String desc) {
            super.visitMethodInsn(Opcodes.INVOKESTATIC, PROBE, name, desc, false);
        }

        @Override
        public void visitInsn(int op) {
            switch (op) {
                case Opcodes.BASTORE -> probe("bastore", "(Ljava/lang/Object;II)V");
                case Opcodes.SASTORE -> probe("sastore", "([SIS)V");
                case Opcodes.IASTORE -> probe("iastore", "([III)V");
                case Opcodes.AASTORE -> probe("aastore", "([Ljava/lang/Object;ILjava/lang/Object;)V");
                default -> super.visitInsn(op);
            }
        }

        @Override
        public void visitFieldInsn(int op, String owner, String name, String desc) {
            if (op == Opcodes.PUTFIELD || op == Opcodes.PUTSTATIC) {
                super.visitLdcInsn(owner.substring(owner.lastIndexOf('/') + 1) + "." + name);
                probe("field", "(Ljava/lang/String;)V");
            }
            super.visitFieldInsn(op, owner, name, desc);
        }

        @Override
        public void visitTypeInsn(int op, String type) {
            if (op == Opcodes.NEW || op == Opcodes.ANEWARRAY) {
                super.visitLdcInsn(type);
                probe("alloc", "(Ljava/lang/String;)V");
            }
            super.visitTypeInsn(op, type);
        }

        @Override
        public void visitIntInsn(int op, int operand) {
            if (op == Opcodes.NEWARRAY) {
                super.visitLdcInsn("newarray");
                probe("alloc", "(Ljava/lang/String;)V");
            }
            super.visitIntInsn(op, operand);
        }

        @Override
        public void visitMultiANewArrayInsn(String desc, int dims) {
            super.visitLdcInsn(desc);
            probe("alloc", "(Ljava/lang/String;)V");
            super.visitMultiANewArrayInsn(desc, dims);
        }

        @Override
        public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
            String cls = owner.substring(owner.lastIndexOf('/') + 1);
            boolean oneShot = cls.endsWith("$OneShot");
            String base = oneShot ? cls.substring(0, cls.length() - "$OneShot".length()) : cls;
            switch (owner.startsWith("javacard") ? base : "") {
                case "Util" -> {
                    if (name.equals("arrayCopy") || name.equals("arrayCopyNonAtomic")
                            || name.equals("arrayFillNonAtomic") || name.equals("setShort")) {
                        probe(name, desc);
                        return;
                    }
                }
                case "JCSystem" -> {
                    if (name.equals("beginTransaction")) {
                        probe(name, desc);
                        return;
                    }
                }
                case "MessageDigest", "InitializedMessageDigest" -> {
                    if (name.equals("doFinal")) {
                        probe("mdDoFinal", "(Ljavacard/security/MessageDigest;[BSS[BS)S");
                        return;
                    }
                    crypto(owner, cls, name, oneShot);
                }
                case "Cipher" -> {
                    if (name.equals("doFinal") || name.equals("update")) {
                        probe(name.equals("doFinal") ? "cipherDoFinal" : "cipherUpdate",
                                "(Ljavacardx/crypto/Cipher;[BSS[BS)S");
                        return;
                    }
                    crypto(owner, cls, name, oneShot);
                }
                case "RandomData" -> {
                    if (name.equals("generateData")) {
                        probe("randomGenerate", "(Ljavacard/security/RandomData;[BSS)V");
                        return;
                    }
                    if (name.equals("nextBytes")) {
                        probe("randomNext", "(Ljavacard/security/RandomData;[BSS)S");
                        return;
                    }
                    crypto(owner, cls, name, oneShot);
                }
                case "Signature" -> crypto(owner, cls, name, oneShot);
                case "AESKey", "Key", "SecretKey" -> {
                    if (name.equals("setKey") && base.equals("AESKey")) {
                        probe("aesSetKey", "(Ljavacard/security/AESKey;[BS)V");
                        return;
                    }
                    if (name.equals("getKey") && base.equals("AESKey")) {
                        probe("aesGetKey", "(Ljavacard/security/AESKey;[BS)B");
                        return;
                    }
                    if (name.equals("clearKey")) {
                        probe("keyClear", "(Ljavacard/security/Key;)V");
                        return;
                    }
                }
                default -> { }
            }
            super.visitMethodInsn(op, owner, name, desc, itf);
        }

        private void crypto(String owner, String cls, String name, boolean oneShot) {
            super.visitLdcInsn(cls + "." + name);
            super.visitInsn(oneShot ? Opcodes.ICONST_1 : Opcodes.ICONST_0);
            probe("crypto", "(Ljava/lang/String;Z)V");
        }
    }
}
