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

package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.test.support.Named;
import com.jitlogic.zorka.common.test.support.ReflectionFixtures;
import com.jitlogic.zorka.common.test.support.TestInspectorClass;
import com.jitlogic.zorka.common.util.ReflectionCache;
import com.jitlogic.zorka.common.util.ReflectionCache.Entry;
import com.jitlogic.zorka.common.util.ReflectionCache.Reason;
import org.junit.Assume;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CyclicBarrier;

import static org.junit.Assert.*;

public class ReflectionCacheUnitTest {

    private final List<String> warnings = new ArrayList<String>();
    private final ReflectionCache cache = new ReflectionCache(warnings::add);

    @Test
    public void testSameMethodAndFieldOnRepeatedLookups() {
        Entry m1 = cache.getter(TestInspectorClass.class, "getCount");
        Entry m2 = cache.getter(TestInspectorClass.class, "getCount");
        assertTrue(m1.usable());
        assertSame(m1, m2);
        assertSame(m1.method(), m2.method());

        Entry f1 = cache.field(TestInspectorClass.class, "props");
        Entry f2 = cache.field(TestInspectorClass.class, "props");
        assertSame(f1.field(), f2.field());
        assertEquals("props", f1.field().getName());
        assertTrue(warnings.isEmpty());
    }

    @Test
    public void testMissesAreCachedAndSilent() {
        Entry g = cache.getter(TestInspectorClass.class, "noSuchGetter");
        assertNull(g.method());
        assertEquals(Reason.MISSING, g.reason());
        assertSame(g, cache.getter(TestInspectorClass.class, "noSuchGetter"));

        Entry f = cache.field(TestInspectorClass.class, "noSuchField");
        assertNull(f.field());
        assertSame(f, cache.field(TestInspectorClass.class, "noSuchField"));

        Entry m = cache.methods(TestInspectorClass.class, "noSuch", 2);
        assertEquals(0, m.methods().length);
        assertSame(m, cache.methods(TestInspectorClass.class, "noSuch", 2));

        assertSame(cache.instanceField(TestInspectorClass.class, "x"), cache.instanceField(TestInspectorClass.class, "x"));
        assertTrue("misses do not warn on their own", warnings.isEmpty());
    }

    @Test
    public void testSetAccessibleOnlyOncePerMember() {
        Field f = cache.field(TestInspectorClass.class, "priv").field();
        assertTrue(f.isAccessible());

        f.setAccessible(false);
        for (int i = 0; i < 3; i++) {
            assertSame(f, cache.field(TestInspectorClass.class, "priv").field());
        }
        assertFalse("cache did not touch the member again", f.isAccessible());
    }

    @Test
    public void testPublicMemberOfPublicClassIsNotMadeAccessible() {
        Method m = cache.getter(TestInspectorClass.class, "getCount").method();
        assertFalse(m.isAccessible());
    }

    @Test
    public void testGetterOfNonPublicClassComesFromPublicInterface() throws Exception {
        Object hidden = ReflectionFixtures.hidden();

        Entry e = cache.getter(hidden.getClass(), "getName");

        assertTrue(e.usable());
        assertEquals(Named.class, e.method().getDeclaringClass());
        assertFalse("no setAccessible needed", e.method().isAccessible());
        assertEquals("hidden", e.method().invoke(hidden));
    }

    @Test
    public void testStaticGetterOfNonPublicClassIsMadeAccessible() throws Exception {
        Entry e = cache.getter(ReflectionFixtures.hiddenClass(), "total");

        assertTrue(e.usable());
        assertTrue(e.method().isAccessible());
        assertEquals(7, e.method().invoke(null));
    }

    @Test
    public void testInstanceMethodsPreferPublicSupertype() throws Exception {
        Object hidden = ReflectionFixtures.hidden();

        Entry e = cache.methods(hidden.getClass(), "getName", 0);

        assertEquals(1, e.methods().length);
        assertEquals(Named.class, e.methods()[0].getDeclaringClass());
        assertEquals("hidden", e.methods()[0].invoke(hidden));
        assertEquals("static methods are not instance methods", 0, cache.methods(hidden.getClass(), "total", 0).methods().length);
    }

    @Test
    public void testInstanceFieldSkipsStaticAndFindsPrivate() throws Exception {
        Entry e = cache.instanceField(TestInspectorClass.class, "props");
        assertTrue(e.usable());
        assertNull(cache.instanceField(TestInspectorClass.class, "count").field());
        assertNotNull(cache.field(TestInspectorClass.class, "count").field());
    }

    @Test
    public void testInaccessibleJdkFieldIsCachedWithOneWarning() {
        // zorka-common tests run without --add-opens: private members of java.* are closed since JDK 16
        Assume.assumeTrue(Double.parseDouble(System.getProperty("java.specification.version")) >= 16);

        Entry first = cache.field(ByteArrayInputStream.class, "buf");
        for (int i = 0; i < 3; i++) {
            assertSame(first, cache.field(ByteArrayInputStream.class, "buf"));
            cache.instanceField(ByteArrayInputStream.class, "buf");
        }

        assertEquals(Reason.INACCESSIBLE, first.reason());
        assertFalse(first.usable());
        assertNotNull(first.field());
        // one per key: "f:buf" and "F:buf" are separate entries
        assertEquals(2, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).contains("ByteArrayInputStream"));
    }

    @Test
    public void testWarnOnceCoversAllCauses() {
        Assume.assumeTrue(Double.parseDouble(System.getProperty("java.specification.version")) >= 16);

        Entry e = cache.field(ByteArrayInputStream.class, "buf");
        assertEquals(1, warnings.size());
        assertFalse(cache.warnOnce(e, "again"));
        assertEquals(1, warnings.size());

        Entry miss = cache.getter(TestInspectorClass.class, "nothing");
        assertTrue(cache.warnOnce(miss, "not found"));
        assertFalse(cache.warnOnce(miss, "not found"));
        assertEquals(2, warnings.size());
    }

    public static class SameName {
        private int value = 1;

        public int value() {
            return value;
        }

        public int value(int a) {
            return a;
        }

        public int value(int a, int b) {
            return a + b;
        }
    }

    @Test
    public void testOneNameGivesOneEntryPerKindOfLookup() {
        Entry g = cache.getter(SameName.class, "value");
        Entry f = cache.field(SameName.class, "value");
        Entry i = cache.instanceField(SameName.class, "value");
        Entry m = cache.methods(SameName.class, "value", 0);

        assertNotSame(g, f);
        assertNotSame(g, i);
        assertNotSame(g, m);
        assertNotSame(f, i);
        assertNotSame(f, m);
        assertNotSame(i, m);
        assertNotNull(g.method());
        assertNotNull(f.field());
        assertNotNull(i.field());
        assertEquals(1, m.methods().length);
        assertSame(g, cache.getter(SameName.class, "value"));
        assertSame(f, cache.field(SameName.class, "value"));
        assertSame(i, cache.instanceField(SameName.class, "value"));
        assertSame(m, cache.methods(SameName.class, "value", 0));
    }

    @Test
    public void testEachArityOfOneNameHasItsOwnEntry() {
        Entry two = cache.methods(SameName.class, "value", 2);
        Entry missing = cache.methods(SameName.class, "value", 3);
        Entry none = cache.methods(SameName.class, "value", 0);
        Entry one = cache.methods(SameName.class, "value", 1);

        assertEquals(Reason.MISSING, missing.reason());
        Entry[] all = {none, one, two};
        for (int arity = 0; arity < all.length; arity++) {
            assertTrue(all[arity].usable());
            assertEquals(arity, all[arity].method().getParameterTypes().length);
            assertSame(all[arity], cache.methods(SameName.class, "value", arity));
        }
        assertSame(missing, cache.methods(SameName.class, "value", 3));
    }

    @Test
    public void testEqualButNotIdenticalNameHits() {
        assertSame(cache.getter(SameName.class, "value"), cache.getter(SameName.class, new String("value")));
        assertSame(cache.field(SameName.class, "value"), cache.field(SameName.class, new String("value")));
        assertSame(cache.instanceField(SameName.class, "value"),
                cache.instanceField(SameName.class, new String("value")));
        assertSame(cache.methods(SameName.class, "value", 1), cache.methods(SameName.class, new String("value"), 1));
    }

    @Test
    public void testRacingLookupsGetOneEntryAndOneWarning() throws Exception {
        // a JDK class with a private field: closed since JDK 16, so a fresh cache warns about it
        Assume.assumeTrue(Double.parseDouble(System.getProperty("java.specification.version")) >= 16);

        for (int round = 0; round < 200; round++) {
            final List<String> seen = Collections.synchronizedList(new ArrayList<String>());
            final ReflectionCache c = new ReflectionCache(seen::add);
            final Entry[] fields = new Entry[2], two = new Entry[2], other = new Entry[2];
            final CyclicBarrier barrier = new CyclicBarrier(2);
            Thread[] threads = new Thread[2];
            for (int t = 0; t < threads.length; t++) {
                final int n = t;
                threads[t] = new Thread(() -> {
                    try {
                        barrier.await();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                    fields[n] = c.field(ByteArrayInputStream.class, "buf");
                    // two arities of one name raced in opposite order
                    if (n == 0) two[n] = c.methods(SameName.class, "value", 2);
                    other[n] = c.methods(SameName.class, "value", 1);
                    if (n != 0) two[n] = c.methods(SameName.class, "value", 2);
                });
                threads[t].start();
            }
            for (Thread t : threads) t.join();

            assertNotNull(fields[0]);
            assertSame(fields[0], fields[1]);
            assertSame(two[0], two[1]);
            assertSame(other[0], other[1]);
            assertSame(two[0], c.methods(SameName.class, "value", 2));
            assertSame(other[0], c.methods(SameName.class, "value", 1));
            assertEquals(1, seen.size());
        }
    }

    public static class AllThree {
        public String getValue() { return "get"; }
        public String isValue() { return "is"; }
        public String value() { return "plain"; }
    }

    public static class IsAndPlain {
        public String isValue() { return "is"; }
        public String value() { return "plain"; }
    }

    @Test
    public void testPropertyIsTheFirstOfGetIsAndPlainName() {
        Entry get = cache.property(AllThree.class, "value");
        assertEquals("getValue", get.method().getName());
        assertSame(get, cache.getter(AllThree.class, "getValue"));
        assertSame(get, cache.property(AllThree.class, "value"));
        assertEquals("isValue", cache.property(IsAndPlain.class, "value").method().getName());
        assertEquals("value", cache.property(SameName.class, "value").method().getName());
        assertTrue(warnings.isEmpty());
    }

    @Test
    public void testMissingPropertyIsCachedAndSilent() {
        Entry e = cache.property(TestInspectorClass.class, "noSuchProperty");

        assertFalse(e.usable());
        assertNull(e.method());
        assertEquals(Reason.MISSING, e.reason());
        assertSame(e, cache.property(TestInspectorClass.class, "noSuchProperty"));
        assertTrue(warnings.isEmpty());
    }

    @Test
    public void testInaccessiblePropertyGetterIsSkippedWithOneWarning() throws Exception {
        Assume.assumeTrue(Double.parseDouble(System.getProperty("java.specification.version")) >= 16);
        // a JDK enum of a package that is not exported: getName() cannot be called, name() of Enum can
        Class<?> c = Class.forName("sun.security.util.TlsChannelBinding$TlsChannelBindingType");

        for (int i = 0; i < 3; i++) {
            Entry e = cache.property(c, "name");
            assertTrue(e.usable());
            assertEquals("name", e.method().getName());
        }

        assertEquals(warnings.toString(), 1, warnings.size());
    }

    @Test
    public void testCacheHitsAllocateNothing() {
        java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        Assume.assumeTrue(bean instanceof com.sun.management.ThreadMXBean);
        com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) bean;
        Assume.assumeTrue(threads.isThreadAllocatedMemorySupported() && threads.isThreadAllocatedMemoryEnabled());
        long id = Thread.currentThread().getId();
        // names that are not constants, so that nothing about them can be folded away
        String name = new String("value");

        final int hits = 10000;
        Entry sink = null;
        for (int i = 0; i < 2 * hits; i++) sink = hit(name, i % 5);
        for (int kind = 0; kind < 5; kind++) {
            long before = threads.getThreadAllocatedBytes(id);
            for (int i = 0; i < hits; i++) sink = hit(name, kind);
            long allocated = threads.getThreadAllocatedBytes(id) - before;
            assertTrue("kind " + kind + ": " + allocated + " bytes for " + hits + " hits", allocated < 8L * hits);
        }
        assertNotNull(sink);
    }

    private Entry hit(String name, int kind) {
        switch (kind) {
            case 0:
                return cache.getter(SameName.class, name);
            case 1:
                return cache.field(SameName.class, name);
            case 2:
                return cache.instanceField(SameName.class, name);
            case 3:
                return cache.property(SameName.class, name);
            default:
                return cache.methods(SameName.class, name, 2);
        }
    }
}
