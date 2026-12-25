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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.test.support.ReflectionFixtures;
import com.jitlogic.zorka.common.test.support.TestInspectorClass;
import com.jitlogic.zorka.common.test.support.TestInspectorClass2;
import com.jitlogic.zorka.common.test.support.TestStats;
import com.jitlogic.zorka.common.util.AttrPath;
import com.jitlogic.zorka.common.util.ObjectInspector;
import com.jitlogic.zorka.common.util.ReflectionCache;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.Assert.*;

/**
 * {@link AttrPath} against {@link ObjectInspector#get(ReflectionCache, Object, Object...)}, its oracle: the same
 * values and the same warnings.
 */
public class AttrPathUnitTest {

    /** More reads than a step ever moves its cached class for. */
    private static final int MANY = 100;

    private final List<String> warnings = Collections.synchronizedList(new ArrayList<String>());
    private final List<String> expectedWarnings = new ArrayList<String>();
    private final ReflectionCache cache = new ReflectionCache(warnings::add);
    private final ReflectionCache oracle = new ReflectionCache(expectedWarnings::add);

    public static class Request {
        public static final String KIND = "request";
        private static int count = 3;

        private final String method;
        private final Object next;
        private final String secret = "s3cret";
        public final String open = "open";
        /** Shadowed by the getter. */
        private final String uri = "field";

        public Request(String method, Object next) {
            this.method = method;
            this.next = next;
        }

        public String getMethod() {
            return method;
        }

        public boolean isAsync() {
            return true;
        }

        public Object next() {
            return next;
        }

        public String getUri() {
            return "getter";
        }

        public static int getCount() {
            return count;
        }

        public String getBroken() {
            throw new IllegalStateException("broken");
        }
    }

    public static class Response {
        private final int status = 200;
        public final String method = "a field here";
    }

    /** The outcome, or the class of what was thrown. */
    private static Object outcome(java.util.concurrent.Callable<Object> read) {
        try {
            return read.call();
        } catch (Exception e) {
            return e.getClass();
        }
    }

    private void same(Object obj, Object... keys) {
        AttrPath path = AttrPath.of(cache, keys);
        for (int i = 0; i < 3; i++) {
            String what = Arrays.toString(keys) + " of " + (obj != null ? obj.getClass() : null) + ", read " + i;
            assertEquals(what, outcome(() -> ObjectInspector.get(oracle, obj, keys)), outcome(() -> path.read(obj)));
            assertEquals(what, expectedWarnings, warnings);
        }
    }

    private void same(String expected, Object obj, Object... keys) {
        assertEquals(expected, String.valueOf(AttrPath.of(cache, keys).read(obj)));
        same(obj, keys);
    }

    @Test
    public void testMembersOfAnObject() {
        Request r = new Request("GET", new Response());

        same("GET", r, "method");
        same("true", r, "async");
        same("getter", r, "uri");
        same("field", r, ".uri");
        same("getter", r, "getUri()");
        same("s3cret", r, "secret");
        same("s3cret", r, ".secret");
        same("open", r, "open");
        same("3", r, "count");
        same("3", r, "getCount()");
        same("3", r, ".count");
        same("request", r, "KIND");
        same("200", r, "next", "status");
        assertTrue(warnings.toString(), warnings.isEmpty());
    }

    @Test
    public void testMissesAreNullAndSilent() {
        Request r = new Request(null, null);

        for (String key : new String[]{"absent", "absent()", ".absent", "", "()", ".", "..uri", "getMethod", "method()"}) {
            same(r, key);
        }
        same("null", r, "method", "length()");
        same("null", r, "next", "status");
        same("null", r, "absent", "status");
        same("null", null, "method");
        assertTrue(warnings.toString(), warnings.isEmpty());
    }

    @Test
    public void testThrowingGetterGivesNull() {
        same("null", new Request("GET", null), "broken");
        same("null", new Request("GET", null), "getBroken()", "length()");
        assertTrue(warnings.toString(), warnings.isEmpty());
    }

    @Test
    public void testNonPublicClass() {
        same("hidden", ReflectionFixtures.hidden(), "name");
        same("7", ReflectionFixtures.hidden(), "total()");
    }

    @Test
    public void testInaccessibleMembersWarnAsOften() {
        // private fields of JDK classes: inaccessible on JDK 16 and later
        same(new ByteArrayInputStream(new byte[]{1}), ".buf");
        same(new ByteArrayInputStream(new byte[]{1}), "count");
        same((Object) "text", "hash");
        same(Thread.currentThread(), "holder");
    }

    @Test
    public void testContainersAndSpecialReceivers() throws Exception {
        same("v", ZorkaUtil.map("k", "v"), "k");
        same("1", ZorkaUtil.map("k", "v"), "size()");
        same("null", ZorkaUtil.map("k", "v"), "size");
        same("b", Arrays.asList("a", "b"), 1);
        same("b", Arrays.asList("a", "b"), "1");
        same("null", Arrays.asList("a", "b"), 7);
        same(Arrays.asList("a", "b"), "size");
        same("b", new String[]{"a", "b"}, 1);
        same("2", new int[]{1, 2}, "length");
        same("null", new int[]{1, 2}, 2);
        same(new TestStats(), "aaa");
        same(new TestStats(), "statisticNames()", "length");

        Throwable e = new IllegalStateException("boom");
        same("boom", e, "message");
        same(e, "printStackTrace");
        same(new Request("x", null), "printStackTrace");

        for (String key : new String[]{"count", "count()", ".count", ".priv", "name", "getName()", "simpleName", "absent"}) {
            same(TestInspectorClass.class, key);
        }
        same("java.lang.IllegalStateException", e, "class", "name");
    }

    @Test
    public void testKeysThatAreNoStrings() {
        same(new Request("GET", null), 1);
        same(new Request("GET", null), (Object) null);
        same(ZorkaUtil.map("k", "v"), (Object) null);
    }

    @Test
    public void testEmptyPathGivesTheObject() {
        Object obj = new Object();
        assertSame(obj, AttrPath.of(cache).read(obj));
        assertNull(AttrPath.of(cache).read(null));
    }

    @Test
    public void testReceiversOfSeveralClassesInTurn() {
        AttrPath path = AttrPath.of("next", "method");
        for (int i = 0; i < MANY; i++) {
            assertEquals("m" + i, path.read(new Request("", new Request("m" + i, null))));
            assertEquals("a field here", path.read(new Request("", new Response())));
            assertEquals("map", path.read(new Request("", ZorkaUtil.map("method", "map"))));
            assertNull(path.read(new Request("", new TestInspectorClass2(null))));
            assertNull(path.read(new Request("", null)));
        }
    }

    @Test
    public void testThreadsWithDifferentClassesShareAPath() throws Exception {
        final AttrPath path = AttrPath.of(cache, "method");
        int threads = 8;
        final CountDownLatch start = new CountDownLatch(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> done = new ArrayList<Future<?>>();
            for (int t = 0; t < threads; t++) {
                final int id = t;
                done.add(pool.submit(() -> {
                    start.countDown();
                    start.await();
                    for (int i = 0; i < 20000; i++) {
                        if ((i + id) % 2 == 0) {
                            assertEquals("t" + id, path.read(new Request("t" + id, null)));
                        } else {
                            assertEquals("a field here", path.read(new Response()));
                        }
                    }
                    return null;
                }));
            }
            for (Future<?> f : done) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }
        assertTrue(warnings.toString(), warnings.isEmpty());
    }
}
