package org.pqc.mlkem;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import javacard.framework.JCSystem;
import javacard.security.Key;

/**
 * Measures the memory the applet allocates in jCardSim: every transient (RAM)
 * array, every persistent (NVM) array, and the Key objects. jCardSim records each
 * transient array it hands out, so the transient total is read from the simulator,
 * not from the source. Writes build/reports/ram/ram-v1.txt or ram-v2.txt.
 *
 * <p>Not measured here: the Java Card stack (see scripts/cap-stack.py), the APDU
 * buffer, and the platform's own overhead per object and per Key.
 */
class RamUsageTest {

    /** One array or key found in the applet's object graph. */
    record Item(String path, String kind, int bytes, String memory) { }

    @Test
    void measureAndReport() throws Exception {
        Set<Object> before = transientArrays();
        CardSim card = new CardSim();
        Set<Object> installed = transientArrays();
        installed.removeAll(before);

        // walk the applet's fields to name every array and key it holds
        List<Item> items = new ArrayList<>();
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        walk(card.applet(), "applet", items, seen, installed);

        int transientTotal = 0;
        int named = 0;
        for (Object a : installed) {
            transientTotal += size(a);
        }
        for (Item it : items) {
            if (it.memory().startsWith("RAM") && it.kind().endsWith("]")) {
                named += it.bytes();
            }
        }
        // transient arrays that no applet field holds: allocated inside the simulator's
        // crypto objects (Cipher, MessageDigest, RandomData) during install
        int platform = transientTotal - named;
        assertTrue(platform >= 0 && platform < 64, "unattributed transient memory: " + platform);

        // a full session allocates no further transient memory [LG-13]
        assertEquals(0x9000, card.register(TestSupport.hex(TestSupport.oracleKeyPair()[0])));
        assertEquals(0x9000, SuciTest.setSupi(card, SuciTest.SUPI));
        if (TestSupport.hardened()) {
            assertEquals(0x9000, card.send(MLKEMApplet.INS_LOCK, 0, 0, null, -1).sw());
        }
        for (int i = 0; i < 3; i++) {
            assertEquals(0x9000, card.send(MLKEMApplet.INS_ENCAPS, 0, 0, null, -1).sw());
            card.getCt();
            assertEquals(0x9000, card.send(MLKEMApplet.INS_ENCRYPT, 0, 0, new byte[32], 0).sw());
        }
        for (int i = 0; i < 2; i++) {
            assertEquals(1109, SuciTest.getIdentity(card).length);     // PQ-SUCI, GET IDENTITY
        }
        // the applet holds exactly the same arrays and keys as after install: nothing was
        // allocated or replaced. (jCardSim itself allocates APDU buffers and key internals
        // per command, so its global list of transient arrays cannot be used here.)
        List<Item> afterItems = new ArrayList<>();
        Set<Object> seenAfter = Collections.newSetFromMap(new IdentityHashMap<>());
        walk(card.applet(), "applet", afterItems, seenAfter, installed);
        assertEquals(items, afterItems, "no allocation after install [LG-13]");
        assertEquals(seen, seenAfter, "the applet holds the same objects as after install");

        int nvm = 0;
        int ramKeys = 0;
        int nvmKeys = 0;
        for (Item it : items) {
            boolean key = !it.kind().endsWith("]");
            if (it.memory().startsWith("RAM")) {
                ramKeys += key ? it.bytes() : 0;
            } else {
                nvm += key ? 0 : it.bytes();
                nvmKeys += key ? it.bytes() : 0;
            }
        }

        StringBuilder r = new StringBuilder();
        int v = TestSupport.version();
        r.append("ML-KEM-768 applet V").append(v).append(": memory allocated at install, measured in jCardSim\n\n");
        r.append(String.format("%-28s %-10s %8s  %s%n", "Object", "Type", "Bytes", "Memory"));
        items.sort((a, b) -> a.memory().equals(b.memory()) ? Integer.compare(b.bytes(), a.bytes())
                : a.memory().compareTo(b.memory()));
        for (Item it : items) {
            r.append(String.format("%-28s %-10s %8d  %s%n", it.path(), it.kind(), it.bytes(), it.memory()));
        }
        r.append('\n');
        r.append(String.format("Transient RAM, applet arrays    %6d B%n", named));
        r.append(String.format("Transient RAM, key data         %6d B%n", ramKeys));
        r.append(String.format("Transient RAM, applet total     %6d B%n", named + ramKeys));
        r.append(String.format("Transient RAM, inside jCardSim crypto objects %d B (platform-specific)%n", platform));
        r.append(String.format("NVM data, arrays                %6d B%n", nvm));
        r.append(String.format("NVM data, key data              %6d B%n", nvmKeys));
        r.append("\nAfter 3 Encaps sessions and 2 GET IDENTITY: no further transient allocation.\n");
        r.append("Not included: Java Card stack, APDU buffer, per-object platform headers.\n");
        System.out.print(r);
        Path out = Path.of("build", "reports", "ram", "ram-v" + v + ".txt");
        Files.createDirectories(out.getParent());
        Files.writeString(out, r.toString());

        // targets: V1 <= 4 KB (G2), V2 <= 4.5 KB (design document, V2 KPIs)
        assertTrue(named + ramKeys <= (TestSupport.hardened() ? 4608 : 4096), "transient RAM within target");
    }

    private static void walk(Object o, String path, List<Item> items, Set<Object> seen, Set<Object> transients)
            throws IllegalAccessException {
        if (o == null || !seen.add(o)) {
            return;
        }
        if (o.getClass().isArray()) {
            byte t = JCSystem.isTransient(o);
            String mem = t == JCSystem.CLEAR_ON_DESELECT ? "RAM, clear on deselect"
                    : t == JCSystem.CLEAR_ON_RESET ? "RAM, clear on reset" : "NVM";
            String kind = o.getClass().getComponentType().getSimpleName() + "[" + java.lang.reflect.Array.getLength(o) + "]";
            items.add(new Item(path, kind, size(o), mem));
            return;
        }
        if (o instanceof Key k) {
            String name = o.getClass().getSimpleName().replace("Impl", "");
            boolean ram = k.getType() == javacard.security.KeyBuilder.TYPE_AES_TRANSIENT_DESELECT
                    || k.getType() == javacard.security.KeyBuilder.TYPE_AES_TRANSIENT_RESET;
            items.add(new Item(path, name, k.getSize() / 8, ram ? "RAM, key object" : "NVM, key object"));
            return;
        }
        if (!o.getClass().getName().startsWith("org.pqc.mlkem")) {
            return;
        }
        for (Class<?> c = o.getClass(); c != null && c.getName().startsWith("org.pqc.mlkem"); c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) {
                    continue;
                }
                f.setAccessible(true);
                walk(f.get(o), path + "." + f.getName(), items, seen, transients);
            }
        }
    }

    private static int size(Object a) {
        int n = java.lang.reflect.Array.getLength(a);
        Class<?> t = a.getClass().getComponentType();
        return t == short.class ? 2 * n : t == byte.class || t == boolean.class ? n : 2 * n;
    }

    /** Every transient array jCardSim has handed out so far. */
    @SuppressWarnings("unchecked")
    private static Set<Object> transientArrays() throws ReflectiveOperationException {
        Class<?> sys = Class.forName("com.licel.jcardsim.base.SimulatorSystem");
        Field fm = sys.getDeclaredField("transientMemory");
        fm.setAccessible(true);
        Object mem = fm.get(null);
        Set<Object> s = Collections.newSetFromMap(new IdentityHashMap<>());
        for (String list : new String[] { "clearOnDeselect", "clearOnReset" }) {
            Field f = mem.getClass().getDeclaredField(list);
            f.setAccessible(true);
            s.addAll((List<Object>) f.get(mem));
        }
        return s;
    }
}
