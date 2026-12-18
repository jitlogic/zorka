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
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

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
}
