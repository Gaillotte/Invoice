package org.pqc.prof;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Execution counters filled in by code that {@link Agent} inserts into the card
 * classes. Each bytecode instruction of a card method has its own counter;
 * {@link #site} gives the method, source line and opcode of each. Calls into the
 * Java Card API (native code on a card) have counters of their own. Counting runs
 * only while {@link #on} is set.
 */
public final class Prof {

    /**
     * One counted instruction: method (class.name+descriptor), source line, JVM opcode,
     * and for a call the method it calls (else "").
     */
    public record Site(String method, int line, int opcode, String target) { }

    /** A call-site context: the line of a phase method (Encaps) that is running. */
    public record Ctx(String method, int line) { }

    /** Contexts: 0 = outside any phase method, then one per line of a phase method. */
    public static final int CTX = 128;
    public static volatile boolean on;
    public static final long[] count = new long[(1 << 14) * CTX];
    /** Card classes that could not be instrumented: their bytecodes would be missing. */
    public static final List<String> failed = new ArrayList<>();
    private static int ctx;
    private static final List<Ctx> ctxs = new ArrayList<>(List.of(new Ctx("", 0)));
    public static final long[] api = new long[256];
    private static final List<Site> sites = new ArrayList<>();
    private static final List<String> apis = new ArrayList<>();

    private Prof() { }

    public static void t(int id) {
        if (on) {
            count[id * CTX + ctx]++;
        }
    }

    /** An instruction of a phase method: it sets the context, then counts. */
    public static void tc(int id, int c) {
        if (on) {
            ctx = c;
            count[id * CTX + c]++;
        }
    }

    /** Fall-through counts of conditional jumps (coverage mode). */
    public static final long[] fall = new long[1 << 14];

    public static void f(int id) {
        if (on) {
            fall[id]++;
        }
    }

    /**
     * Coverage mode: one row per instruction of the card classes, executed or not, with its
     * total count over all contexts and, for a conditional jump, its fall-through count.
     */
    static synchronized void writeCoverage(String path) {
        StringBuilder b = new StringBuilder("method\tline\topcode\ttarget\tcount\tfall\n");
        for (int i = 0; i < sites.size(); i++) {
            Site s = sites.get(i);
            long n = 0;
            for (int x = 0; x < CTX; x++) {
                n += count[i * CTX + x];
            }
            boolean cond = (s.opcode() >= 153 && s.opcode() <= 166) || s.opcode() == 198 || s.opcode() == 199;
            b.append(s.method()).append('\t').append(s.line()).append('\t').append(s.opcode()).append('\t')
                    .append(s.target()).append('\t').append(n).append('\t').append(cond ? fall[i] : -1).append('\n');
        }
        try {
            java.nio.file.Path p = java.nio.file.Path.of(path);
            java.nio.file.Files.createDirectories(p.getParent());
            java.nio.file.Files.writeString(p, b);
        } catch (java.io.IOException e) {
            e.printStackTrace();
        }
    }

    public static void a(int id) {
        if (on) {
            api[id]++;
        }
    }

    static synchronized int site(String method, int line, int opcode, String target) {
        if (sites.size() == count.length / CTX) {
            throw new IllegalStateException("too many instructions");
        }
        sites.add(new Site(method, line, opcode, target));
        return sites.size() - 1;
    }

    static synchronized int ctx(String method, int line) {
        Ctx c = new Ctx(method, line);
        int i = ctxs.indexOf(c);
        if (i < 0) {
            if (ctxs.size() == CTX) {
                throw new IllegalStateException("too many contexts");
            }
            ctxs.add(c);
            i = ctxs.size() - 1;
        }
        return i;
    }

    static synchronized int apiCall(String name) {
        int i = apis.indexOf(name);
        if (i < 0) {
            apis.add(name);
            i = apis.size() - 1;
        }
        return i;
    }

    public static synchronized List<Site> sites() {
        return new ArrayList<>(sites);
    }

    public static synchronized List<String> apis() {
        return new ArrayList<>(apis);
    }

    /** The counters since the last reset: instruction counters, then API counters. */
    public static long[][] snapshot() {
        int n = 0;
        for (long v : count) {
            if (v != 0) {
                n++;
            }
        }
        long[] idx = new long[n];
        long[] val = new long[n];
        n = 0;
        for (int i = 0; i < count.length; i++) {
            if (count[i] != 0) {
                idx[n] = i;
                val[n++] = count[i];
            }
        }
        return new long[][] { idx, val, api.clone() };
    }

    private static long at(long[][] snap, int i) {
        int k = Arrays.binarySearch(snap[0], i);
        return k >= 0 ? snap[1][k] : 0;
    }

    /**
     * Writes one column per snapshot: a row per instruction (method, line, opcode),
     * then a row per API call (prefixed "api").
     */
    public static synchronized void write(String path, List<String> names, List<long[][]> cols)
            throws java.io.IOException {
        StringBuilder b = new StringBuilder("method\tline\topcode\ttarget\tctx");
        for (String n : names) {
            b.append('\t').append(n);
        }
        b.append('\n');
        for (int i = 0; i < sites.size(); i++) {
            Site s = sites.get(i);
            for (int x = 0; x < ctxs.size(); x++) {
                boolean any = x == 0;   // context 0 always, so every instruction is listed
                for (long[][] c : cols) {
                    any |= at(c, i * CTX + x) != 0;
                }
                if (!any) {
                    continue;
                }
                Ctx cx = ctxs.get(x);
                b.append(s.method()).append('\t').append(s.line()).append('\t').append(s.opcode())
                        .append('\t').append(s.target()).append('\t')
                        .append(x == 0 ? "-" : cx.method() + ":" + cx.line());
                for (long[][] c : cols) {
                    b.append('\t').append(at(c, i * CTX + x));
                }
                b.append('\n');
            }
        }
        for (int i = 0; i < apis.size(); i++) {
            b.append("api\t0\t").append(apis.get(i)).append("\t\t-");
            for (long[][] c : cols) {
                b.append('\t').append(c[2][i]);
            }
            b.append('\n');
        }
        java.nio.file.Path p = java.nio.file.Path.of(path);
        java.nio.file.Files.createDirectories(p.getParent());
        java.nio.file.Files.writeString(p, b);
    }

    public static void reset() {
        ctx = 0;
        Arrays.fill(count, 0);
        Arrays.fill(api, 0);
    }
}
