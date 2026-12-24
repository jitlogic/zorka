package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/** Objects whose methods throw: the application gets what it would get without the agent, and other outputs work. */
public class HostileObjectsUnitTest extends AnnotationsTestBase {

    /** Throws from everything the agent may call. */
    public static class Throwing {
        public Object getValue() {
            throw new IllegalStateException("getValue");
        }

        @Override
        public String toString() {
            throw new AssertionError("toString");
        }

        @Override
        public boolean equals(Object o) {
            throw new IllegalStateException("equals");
        }

        @Override
        public int hashCode() {
            throw new IllegalStateException("hashCode");
        }
    }

    public static class Recursing {
        public Object getValue() {
            return getValue();
        }

        @Override
        public String toString() {
            return toString() + "x";
        }
    }

    public static class NullText {
        public Object getValue() {
            return this;
        }

        @Override
        public String toString() {
            return null;
        }
    }

    public static class ThrowingNumber extends Number {
        @Override
        public int intValue() {
            throw new IllegalStateException("intValue");
        }

        @Override
        public long longValue() {
            throw new IllegalStateException("longValue");
        }

        @Override
        public float floatValue() {
            throw new IllegalStateException("floatValue");
        }

        @Override
        public double doubleValue() {
            throw new IllegalStateException("doubleValue");
        }

        @Override
        public String toString() {
            throw new IllegalStateException("toString");
        }
    }

    public static class ThrowingText implements CharSequence {
        @Override
        public int length() {
            throw new IllegalStateException("length");
        }

        @Override
        public char charAt(int index) {
            throw new IllegalStateException("charAt");
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            throw new IllegalStateException("subSequence");
        }

        @Override
        public String toString() {
            throw new IllegalStateException("toString");
        }
    }

    public static class ThrowingException extends RuntimeException {
        public Object getValue() {
            throw new IllegalStateException("getValue");
        }

        @Override
        public String getMessage() {
            throw new IllegalStateException("getMessage");
        }

        @Override
        public String toString() {
            throw new IllegalStateException("toString");
        }

        @Override
        public synchronized Throwable getCause() {
            throw new IllegalStateException("getCause");
        }
    }

    private static Map<String, Object> hostiles() {
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("throwing", new Throwing());
        ret.put("recursing", new Recursing());
        ret.put("null text", new NullText());
        ret.put("number", new ThrowingNumber());
        ret.put("text", new ThrowingText());
        ret.put("exception", new ThrowingException());
        ret.put("null", null);
        ret.put("empty array", new Object[0]);
        return ret;
    }

    @Test
    public void applicationSeesItsOwnResultOrException() {
        start();
        for (Map.Entry<String, Object> e : hostiles().entrySet()) {
            for (String method : new String[] {"call", "condition"}) {
                Object o = e.getValue();
                try {
                    assertSame(e.getKey(), o, call("Hostiles", method, o, 7));
                    if (method.equals("call") && o instanceof RuntimeException) {
                        fail(e.getKey() + ": not thrown");
                    }
                } catch (ThrowingException thrown) {
                    assertSame(o, thrown);
                }
            }
        }
    }

    @Test
    public void otherOutputsWork() {
        start();
        int calls = 0;
        for (Map.Entry<String, Object> e : hostiles().entrySet()) {
            Object o = e.getValue();
            try {
                assertSame(e.getKey(), o, traced("Hostiles", "call", o, 7));
            } catch (ThrowingException thrown) {
                assertSame(o, thrown);
            }
            calls++;
            assertEquals(e.getKey(), calls, count("hostile_ok_total"));
            assertEquals(e.getKey(), calls, count("hostile_label_seconds_count"));
            List<TraceRecord> spans = spans("app");
            assertEquals(e.getKey(), calls, spans.size());
            assertEquals(e.getKey(), "7", attrs(spans.get(calls - 1)).get("ok"));

            traced("Hostiles", "condition", o, 8);
            assertEquals("a condition that fails is false", calls, spans("app").size());
            TraceRecord outer = spans("outer").get(2 * calls - 1);
            assertEquals(map("ok", "8"), attrs(method(outer, "condition")));
        }
    }

    /** The sum of all samples of a metric. */
    private long count(String metric) {
        Collection<String> lines = new ArrayList<String>(GaugeScrape.containing(scrape.collected(), metric));
        long sum = 0;
        for (String l : lines) {
            if (!l.startsWith("#")) {
                sum += (long) Double.parseDouble(l.substring(l.lastIndexOf(' ') + 1));
            }
        }
        return sum;
    }
}
