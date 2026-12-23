/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.test.dyn;

import com.jitlogic.zorka.api.AttrCopy;
import com.jitlogic.zorka.core.dyn.DynImpl;
import com.jitlogic.zorka.core.spy.plugins.AttrCopyProcessor;
import com.jitlogic.zorka.core.test.metrics.MetricLogCapture;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * AttrCopy and AttrCopyProcessor: declarative copy of name/value entries into attributes, on fake objects.
 */
public class AttrCopyUnitTest {

    private final List<String> warnings = new ArrayList<String>();

    /** Attributes as the processor sent them, in order: "name=value". */
    private final List<String> attrs = new ArrayList<String>();

    private final Map<String, Object> rec = new HashMap<String, Object>();

    private Map<String, Object> run(AttrCopy spec, Object src) {
        rec.put("SRC", src);
        AttrCopyProcessor p = new AttrCopyProcessor(spec, new DynImpl(warnings::add),
                (name, value) -> attrs.add(name + "=" + value));
        Map<String, Object> out = p.process(rec);
        assertSame(rec, out);
        return out;
    }

    private static Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private static List<String> list(String... s) {
        return Arrays.asList(s);
    }

    // ---- fixtures ---------------------------------------------------------------------------------------------

    public static class Cookie {
        private final String name;
        private final String value;

        public Cookie(String name, String value) {
            this.name = name;
            this.value = value;
        }

        public String getName() {
            return name;
        }

        public String getValue() {
            return value;
        }
    }

    /** Servlet-like: getHeaderNames() and getHeaders(String) as Enumerations. */
    public static class Req {
        private final Map<String, List<String>> headers = new LinkedHashMap<String, List<String>>();

        public Req add(String name, String... values) {
            headers.put(name, Arrays.asList(values));
            return this;
        }

        public Enumeration<String> getHeaderNames() {
            return Collections.enumeration(headers.keySet());
        }

        public Enumeration<String> getHeaders(String name) {
            return Collections.enumeration(headers.get(name));
        }
    }

    /** JMS-like: names as a Collection, one value per name. */
    public static class Msg {
        private final Map<String, Object> props = new LinkedHashMap<String, Object>();

        public Msg add(String name, Object value) {
            props.put(name, value);
            return this;
        }

        public Collection<String> getPropertyNames() {
            return props.keySet();
        }

        public Object getProperty(Object name) {
            return props.get(name);
        }
    }

    public static final class HttpString {
        private final String s;

        public HttpString(String s) {
            this.s = s;
        }

        @Override
        public String toString() {
            return s;
        }
    }

    /** Undertow-like: names are HttpStrings, iterable, and the values method takes an HttpString. */
    public static class Hdrs {
        private final Map<String, StrList> values = new LinkedHashMap<String, StrList>();

        public Hdrs add(String name, String... v) {
            values.put(name, new StrList(v));
            return this;
        }

        public Iterable<HttpString> getHeaderNames() {
            List<HttpString> l = new ArrayList<HttpString>();
            for (String n : values.keySet()) {
                l.add(new HttpString(n));
            }
            return l;
        }

        public Collection<String> get(HttpString name) {
            return values.get(name.toString());
        }
    }

    public static class StrList extends ArrayList<String> {
        StrList(String... v) {
            super(Arrays.asList(v));
        }
    }

    // ---- AttrCopy ---------------------------------------------------------------------------------------------

    @Test
    public void testWithersReturnNewInstances() {
        AttrCopy a = AttrCopy.map("PARAMS", "x", "y");
        assertEquals(AttrCopy.Shape.MAP, a.getShape());
        assertEquals("PARAMS", a.getSrc());
        assertArrayEquals(new String[]{"x", "y"}, a.getPath());
        assertEquals("", a.getPrefix());
        assertTrue(a.getIncludes().isEmpty());
        assertTrue(a.getExcludes().isEmpty());
        assertEquals(0, a.getMaxLen());
        assertEquals(AttrCopy.Mode.FIRST, a.getMode());
        assertFalse(a.isCtxHeaders());
        assertNull(a.getQueryKey());
        assertFalse(a.isIgnoreCase());
        assertFalse(a.isLowerCase());

        AttrCopy b = a.prefix("P_").include(Arrays.asList("a")).exclude(Arrays.asList("~b.*")).maxLen(5)
                .all().ctxHeaders().query("Q").ignoreCase();
        assertNotSame(a, b);
        assertTrue(b.isIgnoreCase());
        assertFalse(a.isIgnoreCase());
        assertTrue(b.prefix("X").maxLen(1).first().isIgnoreCase());
        assertTrue(a.ignoreCase().prefix("X").isIgnoreCase());
        assertEquals("P_", b.getPrefix());
        assertEquals(Arrays.asList("a"), b.getIncludes());
        assertEquals(Arrays.asList("~b.*"), b.getExcludes());
        assertEquals(5, b.getMaxLen());
        assertEquals(AttrCopy.Mode.ALL, b.getMode());
        assertTrue(b.isCtxHeaders());
        assertEquals("Q", b.getQueryKey());
        assertEquals("", a.getPrefix());
        assertEquals(AttrCopy.Mode.FIRST, a.getMode());
        assertFalse(a.isCtxHeaders());

        assertEquals(AttrCopy.Mode.FIRST_INDEXED, a.firstIndexed().getMode());
        assertEquals(AttrCopy.Mode.FIRST, b.first().getMode());

        AttrCopy n = AttrCopy.named("headerNames", "getHeaders", "REQ");
        assertEquals(AttrCopy.Shape.NAMED, n.getShape());
        assertEquals("headerNames", n.getNamesAttr());
        assertEquals("getHeaders", n.getValuesMethod());
        assertEquals(AttrCopy.Shape.PAIRS, AttrCopy.pairs("C").getShape());
        assertTrue(n.include(null).getIncludes().equals(Collections.<String>emptyList()));
        a.getPath()[0] = "changed";
        assertArrayEquals(new String[]{"x", "y"}, a.getPath());
    }

    @Test(expected = IllegalArgumentException.class)
    public void testNegativeMaxLenIsRejected() {
        AttrCopy.map("X").maxLen(-1);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testNullSrcIsRejected() {
        AttrCopy.map(null);
    }

    // ---- map --------------------------------------------------------------------------------------------------

    @Test
    public void testMapCopiesFirstValueOfArraysAndDeques() {
        run(AttrCopy.map("SRC"), mapOf("a", new String[]{"1", "2"}, "b", new ArrayDeque<String>(list("x", "y")),
                "c", "plain"));

        assertEquals(list("a=1", "b=x", "c=plain"), attrs);
        assertEquals(new ArrayList<String>(), warnings);
    }

    @Test
    public void testFirstOfEmptyMultiValueIsEmptyString() {
        run(AttrCopy.map("SRC"), mapOf("a", new String[0], "b", new ArrayList<String>()));

        assertEquals(list("a=", "b="), attrs);
    }

    @Test
    public void testNullValuesAreSkipped() {
        run(AttrCopy.map("SRC"), mapOf("a", null, "b", new String[]{null, "2"}, "c", "3"));

        assertEquals(list("b=2", "c=3"), attrs);
    }

    @Test
    public void testNullSourceIsNoOp() {
        run(AttrCopy.map("SRC").query("Q").ctxHeaders(), null);
        run(AttrCopy.map("MISSING", "x"), mapOf("a", "1"));
        run(AttrCopy.named("headerNames", "getHeaders", "SRC").query("Q"), null);

        assertEquals(new ArrayList<String>(), attrs);
        assertFalse(rec.containsKey("Q"));
    }

    @Test
    public void testMapSourceThroughPath() {
        rec.put("OUT", Collections.singletonMap("inner", mapOf("a", "1")));
        AttrCopyProcessor p = new AttrCopyProcessor(AttrCopy.map("OUT", "inner"), new DynImpl(warnings::add),
                (n, v) -> attrs.add(n + "=" + v));
        p.process(rec);

        assertEquals(list("a=1"), attrs);
    }

    @Test
    public void testNonMapSourceOfMapShapeCopiesNothing() {
        run(AttrCopy.map("SRC").query("Q"), "not a map");

        assertEquals(new ArrayList<String>(), attrs);
        assertEquals("", rec.get("Q"));
    }

    @Test
    public void testPrefixIncludeExcludeAndMaxLen() {
        Map<String, Object> m = mapOf("a", "12345678", "b", "2", "c", "3", "cx", "4");

        run(AttrCopy.map("SRC").prefix("P.").include(list("a", "b", "~c.*")).exclude(list("c", "b")).maxLen(4), m);

        assertEquals(list("P.a=1234", "P.cx=4"), attrs);
    }

    @Test
    public void testMaxLenZeroIsUnlimited() {
        run(AttrCopy.map("SRC"), mapOf("a", "12345678"));

        assertEquals(list("a=12345678"), attrs);
    }

    // ---- pairs ------------------------------------------------------------------------------------------------

    @Test
    public void testPairsOverArrayIterableAndMapOfCookies() {
        Cookie[] arr = {new Cookie("a", "1"), new Cookie("b", "2")};
        run(AttrCopy.pairs("SRC"), arr);
        run(AttrCopy.pairs("SRC"), Arrays.asList(new Cookie("c", "3")));
        run(AttrCopy.pairs("SRC"), mapOf("k", new Cookie("d", "4")));

        assertEquals(list("a=1", "b=2", "c=3", "d=4"), attrs);
    }

    @Test
    public void testPairsRepeatedNamesCollectInOrder() {
        Object src = Arrays.asList(new Cookie("a", "1"), new Cookie("b", "2"), new Cookie("a", "3"));

        run(AttrCopy.pairs("SRC"), src);
        assertEquals(list("a=1", "b=2"), attrs);

        attrs.clear();
        run(AttrCopy.pairs("SRC").all(), src);
        assertEquals(list("a.0=1", "a.1=3", "b.0=2"), attrs);
    }

    // ---- named ------------------------------------------------------------------------------------------------

    @Test
    public void testNamedWithEnumerationNames() {
        Req req = new Req().add("Host", "h").add("Accept", "a", "b");

        run(AttrCopy.named("headerNames", "getHeaders", "SRC").prefix("H."), req);

        assertEquals(list("H.Host=h", "H.Accept=a"), attrs);
        assertEquals(new ArrayList<String>(), warnings);
    }

    @Test
    public void testNamedWithCollectionNamesAndSingleValue() {
        Msg msg = new Msg().add("p1", "v1").add("p2", 42).add("p3", null);

        run(AttrCopy.named("propertyNames", "getProperty", "SRC"), msg);

        assertEquals(list("p1=v1", "p2=42"), attrs);
    }

    @Test
    public void testNamedWithIterableNamesPassesNameObjectAsIs() {
        Hdrs h = new Hdrs().add("Host", "h").add("X-A", "1", "2");

        run(AttrCopy.named("headerNames", "get", "SRC").all(), h);

        assertEquals(list("Host.0=h", "X-A.0=1", "X-A.1=2"), attrs);
        assertEquals(new ArrayList<String>(), warnings);
    }

    // ---- modes ------------------------------------------------------------------------------------------------

    @Test
    public void testFirstIndexedAndAll() {
        Map<String, Object> m = mapOf("a", new String[]{"1", "2"}, "e", new String[0]);

        run(AttrCopy.map("SRC").firstIndexed(), m);
        assertEquals(list("a.0=1"), attrs);

        attrs.clear();
        run(AttrCopy.map("SRC").prefix("P.").all().maxLen(1), mapOf("a", new String[]{"12", "34"}));
        assertEquals(list("P.a.0=1", "P.a.1=3"), attrs);
    }

    // ---- byte[] values ----------------------------------------------------------------------------------------

    private static byte[] bytes(int n) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) {
            b[i] = (byte) (i + 0xa0);
        }
        return b;
    }

    @Test
    public void testByteArrayIsOneHexValue() {
        Map<String, Object> m = mapOf("b", new byte[]{72, 101, 108, 108, 111});

        run(AttrCopy.map("SRC").prefix("P."), m);
        assertEquals(list("P.b=48656c6c6f"), attrs);

        attrs.clear();
        run(AttrCopy.map("SRC").prefix("P.").all(), m);
        assertEquals(list("P.b.0=48656c6c6f"), attrs);
    }

    @Test
    public void testByteArrayIsCappedAt64Bytes() {
        StringBuilder expected = new StringBuilder();
        for (byte b : bytes(64)) {
            expected.append(String.format("%02x", b & 0xff));
        }

        run(AttrCopy.map("SRC"), mapOf("exact", bytes(64), "long", bytes(100)));

        assertEquals(list("exact=" + expected, "long=" + expected + "..."), attrs);
        assertEquals(128, expected.length());
    }

    @Test
    public void testEmptyByteArrayIsEmptyString() {
        run(AttrCopy.map("SRC"), mapOf("e", new byte[0]));
        assertEquals(list("e="), attrs);
    }

    @Test
    public void testByteArrayInsideMultiValueIsHex() {
        run(AttrCopy.map("SRC").all(), mapOf("l", Arrays.asList(new byte[]{1, 2}, new byte[]{(byte) 0xff})));
        assertEquals(list("l.0=0102", "l.1=ff"), attrs);
    }

    @Test
    public void testMaxLenTruncatesHex() {
        run(AttrCopy.map("SRC").maxLen(6), mapOf("b", new byte[]{1, 2, 3, 4, 5}));
        assertEquals(list("b=010203"), attrs);
    }

    // ---- ctxHeaders -------------------------------------------------------------------------------------------

    @Test
    public void testCtxHeadersGoToRecordEvenWhenExcludedAndAreNotTruncated() {
        Req req = new Req().add("Traceparent", "00-0123456789-abcdef-01", "second").add("UberCtx-Foo", "bar")
                .add("Host", "h").add("X-B3-Sampled", "1");

        run(AttrCopy.named("headerNames", "getHeaders", "SRC").ctxHeaders().maxLen(3)
                .exclude(list("Traceparent", "~(?i)uberctx-.*")).firstIndexed(), req);

        assertEquals("00-0123456789-abcdef-01", rec.get("traceparent"));
        assertEquals("bar", rec.get("uberctx-foo"));
        assertEquals("1", rec.get("x-b3-sampled"));
        assertFalse(rec.containsKey("host"));
        assertEquals(list("Host.0=h", "X-B3-Sampled.0=1"), attrs);
    }

    @Test
    public void testCtxHeadersOffByDefault() {
        run(AttrCopy.named("headerNames", "getHeaders", "SRC"), new Req().add("traceparent", "x"));

        assertFalse(rec.containsKey("traceparent"));
    }

    @Test
    public void testCtxHeadersLowerCasedIndependentOfDefaultLocale() {
        Locale saved = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr", "TR"));

            run(AttrCopy.named("headerNames", "getHeaders", "SRC").ctxHeaders(),
                    new Req().add("X-B3-TraceId", "abc"));

            assertEquals("abc", rec.get("x-b3-traceid"));
        } finally {
            Locale.setDefault(saved);
        }
    }

    @Test
    public void testIgnoreCaseExcludeDropsAllSpellings() {
        run(AttrCopy.named("headerNames", "getHeaders", "SRC").exclude(list("Authorization")).ignoreCase(),
                new Req().add("authorization", "a").add("AUTHORIZATION", "b").add("Authorization", "c")
                        .add("Accept", "d"));

        assertEquals(list("Accept=d"), attrs);
    }

    @Test
    public void testLowerCaseLowersCopiedNamesButNotValues() {
        run(AttrCopy.named("headerNames", "getHeaders", "SRC").prefix("h.").lowerCase(),
                new Req().add("X-Foo", "Bar").add("Accept", "d"));

        assertEquals(list("h.x-foo=Bar", "h.accept=d"), attrs);
    }

    @Test
    public void testLowerCaseIsKeptByEveryWither() {
        AttrCopy a = AttrCopy.map("P").lowerCase();

        assertTrue(a.isLowerCase());
        assertTrue(a.prefix("p.").include(list("a")).exclude(list("b")).maxLen(3).first().firstIndexed().all()
                .ctxHeaders().query("Q").ignoreCase().isLowerCase());
        assertTrue(AttrCopy.map("P").ignoreCase().lowerCase().isIgnoreCase());
    }

    @Test
    public void testLowerCaseMatchesFiltersBeforeLowering() {
        run(AttrCopy.named("headerNames", "getHeaders", "SRC").include(list("x-FOO")).ignoreCase().lowerCase(),
                new Req().add("X-Foo", "1").add("X-FOO", "2").add("Accept", "d"));

        assertEquals(list("x-foo=1", "x-foo=2"), attrs);
    }

    @Test
    public void testIgnoreCaseIncludeKeepsAllSpellingsOnly() {
        run(AttrCopy.named("headerNames", "getHeaders", "SRC").include(list("Authorization")).ignoreCase(),
                new Req().add("authorization", "a").add("AUTHORIZATION", "b").add("Authorization", "c")
                        .add("Accept", "d"));

        assertEquals(list("authorization=a", "AUTHORIZATION=b", "Authorization=c"), attrs);
    }

    @Test
    public void testMatchingIsCaseSensitiveWithoutIgnoreCase() {
        run(AttrCopy.named("headerNames", "getHeaders", "SRC").exclude(list("Authorization")),
                new Req().add("authorization", "a").add("Authorization", "c"));

        assertEquals(list("authorization=a"), attrs);
    }

    @Test
    public void testIgnoreCaseIndependentOfDefaultLocale() {
        Locale saved = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr", "TR"));

            run(AttrCopy.named("headerNames", "getHeaders", "SRC").exclude(list("If-Match", "~x-id-.*")).ignoreCase(),
                    new Req().add("IF-MATCH", "a").add("if-match", "b").add("X-ID-1", "c").add("Accept", "d"));

            assertEquals(list("Accept=d"), attrs);
        } finally {
            Locale.setDefault(saved);
        }
    }

    // ---- query ------------------------------------------------------------------------------------------------

    @Test
    public void testQueryOfCopiedFirstValues() {
        run(AttrCopy.map("SRC").prefix("P.").query("PARAMS").exclude(list("skip")).maxLen(2),
                mapOf("a", new String[]{"123", "9"}, "skip", "x", "b", new String[0], "c", "4"));

        assertEquals("?a=12&b=&c=4", rec.get("PARAMS"));
        assertEquals(list("P.a=12", "P.b=", "P.c=4"), attrs);
    }

    @Test
    public void testQueryIsEmptyWhenNothingIsCopied() {
        run(AttrCopy.map("SRC").query("PARAMS"), new HashMap<String, Object>());
        assertEquals("", rec.get("PARAMS"));

        rec.clear();
        run(AttrCopy.map("SRC").query("PARAMS").exclude(list("a")), mapOf("a", "1"));
        assertEquals("", rec.get("PARAMS"));
        assertEquals(new ArrayList<String>(), attrs);
    }

    @Test
    public void testQueryUsesFirstValueInAllMode() {
        run(AttrCopy.map("SRC").all().query("Q"), mapOf("a", new String[]{"1", "2"}));

        assertEquals("?a=1", rec.get("Q"));
    }

    // ---- failures ---------------------------------------------------------------------------------------------

    @Test
    public void testNeverThrows() {
        Object bomb = new Object() {
            @Override
            public String toString() {
                throw new IllegalStateException("boom");
            }
        };

        run(AttrCopy.map("SRC"), mapOf("a", bomb));
        run(AttrCopy.map("SRC"), mapOf("a", "ok"));

        assertEquals(list("a=ok"), attrs);
    }

    /** {@code getMessage} throws, so {@code toString} does too: the exception cannot be printed. */
    private static class Hostile extends RuntimeException {
        @Override
        public String getMessage() {
            throw new IllegalStateException("hostile");
        }
    }

    @Test
    public void testNeverThrowsOnAnExceptionThatCannotBePrinted() {
        Object bomb = new Object() {
            @Override
            public String toString() {
                throw new Hostile();
            }
        };

        run(AttrCopy.map("SRC"), mapOf("a", bomb));
        run(AttrCopy.map("SRC"), mapOf("a", "ok"));

        assertEquals(list("a=ok"), attrs);
    }

    /** A {@code toString} that calls itself: printing it overflows the stack. */
    private static Object recursive() {
        return new Object() {
            @Override
            public String toString() {
                return String.valueOf(this);
            }
        };
    }

    @Test
    public void testRecursiveToStringIsSkippedWithOneWarning() {
        AttrCopyProcessor p = new AttrCopyProcessor(AttrCopy.map("SRC"), new DynImpl(warnings::add),
                (name, value) -> attrs.add(name + "=" + value));
        try (MetricLogCapture log = new MetricLogCapture()) {
            rec.put("SRC", mapOf("ok", "1", "a", recursive()));
            assertSame(rec, p.process(rec));
            rec.put("SRC", mapOf("ok", "1", "a", recursive()));
            assertSame(rec, p.process(rec));

            assertEquals(new ArrayList<String>(), attrs);
            assertEquals(1, log.lines(ZorkaLogLevel.WARN, "Cannot copy attributes of SRC").size());

            rec.put("SRC", mapOf("b", "2"));
            assertSame(rec, p.process(rec));
            assertEquals(list("b=2"), attrs);
        }
    }

    @Test
    public void testRecursiveToStringOfMapKeyIsSkipped() {
        try (MetricLogCapture log = new MetricLogCapture()) {
            run(AttrCopy.map("SRC"), Collections.singletonMap(recursive(), "1"));
            assertEquals(1, log.lines(ZorkaLogLevel.WARN, "Cannot copy attributes of SRC").size());
        }
        assertEquals(new ArrayList<String>(), attrs);

        run(AttrCopy.map("SRC"), mapOf("c", "3"));
        assertEquals(list("c=3"), attrs);
    }

    @Test
    public void testOutOfMemoryErrorPropagates() {
        OutOfMemoryError oom = new OutOfMemoryError("prepared");
        Object bomb = new Object() {
            @Override
            public String toString() {
                throw oom;
            }
        };
        try {
            run(AttrCopy.map("SRC"), mapOf("a", bomb));
            fail("OutOfMemoryError was swallowed");
        } catch (OutOfMemoryError e) {
            assertSame(oom, e);
        }
    }

    @Test
    public void testMissingMethodIsADynMiss() {
        run(AttrCopy.named("headerNames", "noSuchMethod", "SRC"), new Req().add("a", "1"));

        assertEquals(new ArrayList<String>(), attrs);
        assertEquals(warnings.toString(), 1, warnings.size());
    }
}
