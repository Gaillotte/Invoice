package org.pqc.prof;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.Set;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Java agent that counts the bytecodes the card classes execute. Before every
 * instruction of a card method it inserts {@code Prof.t(id)}, where id names that
 * instruction (method, source line, opcode), and before every call into
 * javacard.* or javacardx.* a {@code Prof.a(id)}.
 * The inserted code leaves the operand stack and the locals as they were.
 */
public final class Agent {

    /** The classes that go on the card; the test classes share their package. */
    static final Set<String> CARD = Set.of("MLKEMApplet", "MLKEM768", "Keccak", "Poly",
            "Sampler", "Codec", "Config", "Sec", "Suci", "Hmac", "Debug");
    static final String PKG = "org/pqc/mlkem/";
    /** Phase methods: their lines name the context that the instructions below them run in. */
    static final Set<String> PHASE = Set.of("MLKEM768.encaps", "MLKEMApplet.encaps");

    private Agent() { }

    /**
     * Coverage mode (system property prof.coverage = output file): counting runs from the
     * start, each conditional jump also counts its fall-through, and the counts of every
     * instruction are written at JVM exit (gradle coverage).
     */
    static final String COVERAGE = System.getProperty("prof.coverage");

    public static void premain(String args, Instrumentation inst) {
        if (COVERAGE != null) {
            Prof.on = true;
            Runtime.getRuntime().addShutdownHook(new Thread(() -> Prof.writeCoverage(COVERAGE)));
        }
        inst.addTransformer(new ClassFileTransformer() {
            @Override
            public byte[] transform(ClassLoader l, String name, Class<?> c, ProtectionDomain d, byte[] b) {
                if (name == null || !name.startsWith(PKG) || !CARD.contains(name.substring(PKG.length()))) {
                    return null;
                }
                try {
                    return instrument(b);
                } catch (RuntimeException e) {
                    e.printStackTrace();
                    synchronized (Prof.class) {
                        Prof.failed.add(name + ": " + e);
                    }
                    throw e;
                }
            }
        });
    }

    static byte[] instrument(byte[] b) {
        ClassReader r = new ClassReader(b);
        ClassWriter w = new ClassWriter(r, ClassWriter.COMPUTE_MAXS);
        String cls = r.getClassName().substring(PKG.length());
        r.accept(new ClassVisitor(Opcodes.ASM9, w) {
            @Override
            public MethodVisitor visitMethod(int acc, String name, String desc, String sig, String[] ex) {
                MethodVisitor mv = super.visitMethod(acc, name, desc, sig, ex);
                if (name.equals("<clinit>")) {
                    return mv;  // static data in the CAP, never executed on the card
                }
                return new Counting(mv, cls + "." + name + desc, PHASE.contains(cls + "." + name));
            }
        }, 0);
        return w.toByteArray();
    }

    static final class Counting extends MethodVisitor {
        private final String method;
        private final boolean phase;
        private int line;
        private String target = "";

        Counting(MethodVisitor mv, String method, boolean phase) {
            super(Opcodes.ASM9, mv);
            this.method = method;
            this.phase = phase;
        }

        @Override
        public void visitLineNumber(int l, Label start) {
            line = l;
            super.visitLineNumber(l, start);
        }

        private int lastSite;

        private void tick(int opcode) {
            lastSite = Prof.site(method, line, opcode, target);
            super.visitLdcInsn(lastSite);
            target = "";
            if (phase) {
                super.visitLdcInsn(Prof.ctx(method.substring(0, method.indexOf('(')), line));
                super.visitMethodInsn(Opcodes.INVOKESTATIC, "org/pqc/prof/Prof", "tc", "(II)V", false);
            } else {
                super.visitMethodInsn(Opcodes.INVOKESTATIC, "org/pqc/prof/Prof", "t", "(I)V", false);
            }
        }

        @Override public void visitInsn(int op) { tick(op); super.visitInsn(op); }
        @Override public void visitIntInsn(int op, int v) { tick(op); super.visitIntInsn(op, v); }
        @Override public void visitVarInsn(int op, int v) { tick(op); super.visitVarInsn(op, v); }
        @Override public void visitTypeInsn(int op, String t) { tick(op); super.visitTypeInsn(op, t); }
        @Override public void visitFieldInsn(int op, String o, String n, String d) { tick(op); super.visitFieldInsn(op, o, n, d); }
        @Override
        public void visitJumpInsn(int op, Label l) {
            tick(op);
            int site = lastSite;
            super.visitJumpInsn(op, l);
            if (COVERAGE != null && op != Opcodes.GOTO && op != Opcodes.JSR) {
                // runs only when the condition falls through: taken = count - fall-through
                super.visitLdcInsn(site);
                super.visitMethodInsn(Opcodes.INVOKESTATIC, "org/pqc/prof/Prof", "f", "(I)V", false);
            }
        }
        @Override public void visitLdcInsn(Object v) { tick(Opcodes.LDC); super.visitLdcInsn(v); }
        @Override public void visitIincInsn(int v, int inc) { tick(Opcodes.IINC); super.visitIincInsn(v, inc); }
        @Override public void visitTableSwitchInsn(int lo, int hi, Label d, Label... ls) { tick(Opcodes.TABLESWITCH); super.visitTableSwitchInsn(lo, hi, d, ls); }
        @Override public void visitLookupSwitchInsn(Label d, int[] k, Label[] ls) { tick(Opcodes.LOOKUPSWITCH); super.visitLookupSwitchInsn(d, k, ls); }
        @Override public void visitMultiANewArrayInsn(String d, int n) { tick(Opcodes.MULTIANEWARRAY); super.visitMultiANewArrayInsn(d, n); }
        @Override public void visitInvokeDynamicInsn(String n, String d, Handle h, Object... a) { tick(Opcodes.INVOKEDYNAMIC); super.visitInvokeDynamicInsn(n, d, h, a); }

        @Override
        public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
            target = owner.substring(owner.lastIndexOf('/') + 1) + "." + name;
            tick(op);
            if (owner.startsWith("javacard/") || owner.startsWith("javacardx/")) {
                super.visitLdcInsn(Prof.apiCall(owner.substring(owner.lastIndexOf('/') + 1) + "." + name));
                super.visitMethodInsn(Opcodes.INVOKESTATIC, "org/pqc/prof/Prof", "a", "(I)V", false);
            }
            super.visitMethodInsn(op, owner, name, desc, itf);
        }
    }
}
