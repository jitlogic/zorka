package com.jitlogic.zorka.instrument.db;

import com.jitlogic.zorka.api.ModuleConfig;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** {@link DbParams}: the switch, attribute names, value format and the bounded holder. */
public class DbParamsUnitTest {

    /** A configuration that answers {@code bool} only, as the agent's does ({@code yes}/{@code true}). */
    private static ModuleConfig config(String... kv) {
        Properties p = new Properties();
        for (int i = 0; i < kv.length; i += 2) {
            p.setProperty(kv[i], kv[i + 1]);
        }
        return (ModuleConfig) Proxy.newProxyInstance(ModuleConfig.class.getClassLoader(),
                new Class<?>[] { ModuleConfig.class }, (proxy, method, args) -> {
                    if (!method.getName().equals("bool")) {
                        throw new UnsupportedOperationException(method.getName());
                    }
                    String v = p.getProperty((String) args[0]);
                    return v == null ? args[1] : v.equalsIgnoreCase("yes") || v.equalsIgnoreCase("true");
                });
    }

    @Test
    public void enabled() {
        assertFalse(DbParams.enabled(config()));
        assertFalse(DbParams.enabled(config("sql.params", "no")));
        assertTrue(DbParams.enabled(config("sql.params", "yes")));
        assertTrue(DbParams.enabled(config("sql.params", "true")));
    }

    @Test
    public void keys() {
        assertEquals("db.query.parameter.0", DbParams.key(0));
        assertEquals("db.query.parameter.31", DbParams.key(31));
        assertSame(DbParams.key(31), DbParams.key(31));
        assertNull(DbParams.key(-1));
        assertNull(DbParams.key(32));
        assertNull(DbParams.key(null));
        assertNull(DbParams.key(" "));
        assertEquals("db.query.parameter.id", DbParams.key("id"));
    }

    private static final String MARKER = "SECRET-MARKER";

    public static class Marked {
        @Override
        public String toString() {
            return MARKER;
        }
    }

    public static class Throwing {
        @Override
        public String toString() {
            throw new IllegalStateException(MARKER);
        }
    }

    @Test
    public void format() {
        assertEquals("a", DbParams.format("a"));
        assertEquals("7", DbParams.format(7));
        assertEquals("7.5", DbParams.format(7.5d));
        assertEquals("true", DbParams.format(true));
        assertEquals("c", DbParams.format('c'));
        assertEquals("ab", DbParams.format(new StringBuilder("ab")));
        assertEquals("null", DbParams.format(null));
        assertEquals("2024-02-29", DbParams.format(LocalDate.of(2024, 2, 29)));
        assertEquals("[" + Marked.class.getName() + "]", DbParams.format(new Marked()));
        assertEquals("[" + Throwing.class.getName() + "]", DbParams.format(new Throwing()));
        assertEquals("[[B]", DbParams.format(new byte[] { 1, 2 }));
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 10000; i++) {
            big.append('x');
        }
        assertEquals(DbParams.MAX_CHARS, DbParams.format(big.toString()).length());
        assertEquals(256, DbParams.MAX_CHARS);
    }

    @Test
    public void valuesAreBounded() {
        DbParams.Values v = new DbParams.Values();
        for (int i = 0; i < 40; i++) {
            v.set(i, i);
        }
        assertEquals(32, v.size());
        assertEquals(32, DbParams.MAX_VALUES);
        List<String> names = new ArrayList<String>();
        v.forEach((n, x) -> names.add(n));
        assertEquals("db.query.parameter.0", names.get(0));
        assertEquals("db.query.parameter.31", names.get(31));
        v.set("id", 1);
        assertEquals(32, v.size());
    }

    @Test
    public void valuesKeepOrderReplaceAndClear() {
        DbParams.Values v = new DbParams.Values();
        v.set(1, "b");
        v.set("name", new Marked());
        v.set(0, "a");
        v.set(1, "B");
        List<String> out = new ArrayList<String>();
        v.forEach((n, x) -> out.add(n + "=" + x));
        assertEquals(Arrays.asList("db.query.parameter.1=B", "db.query.parameter.name=[" + Marked.class.getName()
                + "]", "db.query.parameter.0=a"), out);
        assertEquals(3, v.size());
        v.set(-1, "x");
        v.set(" ", "x");
        assertEquals(3, v.size());
        v.clear();
        assertEquals(0, v.size());
        v.forEach((n, x) -> out.add("after clear"));
        assertEquals(3, out.size());
    }
}
