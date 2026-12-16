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

    /** One counted instruction: method (class.name+descriptor), source line, JVM opcode. */
    public record Site(String method, int line, int opcode) { }

    public static volatile boolean on;
    public static final long[] count = new long[1 << 16];
    public static final long[] api = new long[256];
    private static final List<Site> sites = new ArrayList<>();
    private static final List<String> apis = new ArrayList<>();

    private Prof() { }

    public static void t(int id) {
        if (on) {
            count[id]++;
        }
    }

    public static void a(int id) {
        if (on) {
            api[id]++;
        }
    }

    static synchronized int site(String method, int line, int opcode) {
        if (sites.size() == count.length) {
            throw new IllegalStateException("too many instructions");
        }
        sites.add(new Site(method, line, opcode));
        return sites.size() - 1;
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
        return new long[][] { count.clone(), api.clone() };
    }

    /**
     * Writes one column per snapshot: a row per instruction (method, line, opcode),
     * then a row per API call (prefixed "api").
     */
    public static synchronized void write(String path, List<String> names, List<long[][]> cols)
            throws java.io.IOException {
        StringBuilder b = new StringBuilder("method\tline\topcode");
        for (String n : names) {
            b.append('\t').append(n);
        }
        b.append('\n');
        for (int i = 0; i < sites.size(); i++) {
            Site s = sites.get(i);
            b.append(s.method()).append('\t').append(s.line()).append('\t').append(s.opcode());
            for (long[][] c : cols) {
                b.append('\t').append(c[0][i]);
            }
            b.append('\n');
        }
        for (int i = 0; i < apis.size(); i++) {
            b.append("api\t0\t").append(apis.get(i));
            for (long[][] c : cols) {
                b.append('\t').append(c[1][i]);
            }
            b.append('\n');
        }
        java.nio.file.Path p = java.nio.file.Path.of(path);
        java.nio.file.Files.createDirectories(p.getParent());
        java.nio.file.Files.writeString(p, b);
    }

    public static void reset() {
        Arrays.fill(count, 0);
        Arrays.fill(api, 0);
    }
}
