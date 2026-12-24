/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.db.jdbc;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** The names of connection pools: the pool's own name, else {@code <type>-<n>}. */
public class PoolNamesUnitTest {

    private final PoolNames names = new PoolNames(PoolNames.MAX);

    private String name(String type, Object ownName) {
        Object key = new Object();
        names.add(type, key, ownName);
        return names.get(key);
    }

    @Test
    public void anOwnNameIsUsed() {
        assertEquals("e2e", name("hikari", "e2e"));
    }

    @Test
    public void poolsWithoutANameAreNumberedPerTypeInCaptureOrder() {
        assertEquals("dbcp2-1", name("dbcp2", null));
        assertEquals("vibur-1", name("vibur", "   "));
        assertEquals("named", name("dbcp2", "named"));
        assertEquals("dbcp2-2", name("dbcp2", ""));
        assertEquals("vibur-2", name("vibur", 7));
    }

    @Test
    public void aGeneratedNameWithAPerJvmHashCountsAsNone() {
        assertEquals("tomcat-jdbc-1", name("tomcat-jdbc", "Tomcat Connection Pool[1-1234]"));
        assertEquals("ucp-1", name("ucp", "UniversalConnectionPool(1234)-2020-host"));
    }

    @Test
    public void aKeyIsNamedOnce() {
        Object key = new Object();
        assertNull(names.get(key));
        assertTrue(names.add("dbcp2", key, null));
        assertFalse(names.add("dbcp2", key, "other"));

        assertEquals("dbcp2-1", names.get(key));
        assertEquals("dbcp2-2", name("dbcp2", null));
    }

    @Test
    public void aNamedKeyIsTrackedOnce() {
        Object key = new Object();
        assertFalse(names.track(key));
        names.add("vibur", key, null);

        assertTrue(names.track(key));
        assertFalse(names.track(key));
    }

    @Test
    public void keysAreToldApartByIdentity() {
        String first = new String("key");
        String second = new String("key");

        assertTrue(names.add("dbcp2", first, null));
        assertTrue(names.add("dbcp2", second, null));

        assertEquals("dbcp2-1", names.get(first));
        assertEquals("dbcp2-2", names.get(second));
    }

    @Test
    public void aNullKeyHasNoName() {
        assertFalse(names.add("dbcp2", null, "x"));
        assertNull(names.get(null));
    }

    @Test
    public void aFullMapGivesNoNameAndUsesNoNumber() {
        PoolNames two = new PoolNames(2);
        Object a = new Object();
        Object b = new Object();
        Object c = new Object();

        assertTrue(two.add("dbcp2", a, null));
        assertTrue(two.add("dbcp2", b, "own"));

        assertFalse(two.add("dbcp2", c, null));
        assertNull(two.get(c));
        assertEquals("dbcp2-1", two.get(a));
    }

    @Test
    public void threadsThatBorrowFirstAtOnceTakeOneNumber() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < 200; i++) {
                PoolNames fresh = new PoolNames(PoolNames.MAX);
                Object key = new Object();
                Object next = new Object();
                CyclicBarrier barrier = new CyclicBarrier(2);
                List<Future<Boolean>> added = new ArrayList<Future<Boolean>>();
                for (int t = 0; t < 2; t++) {
                    added.add(pool.submit(() -> {
                        barrier.await(10, TimeUnit.SECONDS);
                        return fresh.add("dbcp2", key, null);
                    }));
                }

                int fresh1 = 0;
                for (Future<Boolean> f : added) {
                    fresh1 += f.get(10, TimeUnit.SECONDS) ? 1 : 0;
                }
                fresh.add("dbcp2", next, null);

                assertEquals(1, fresh1);
                assertEquals("dbcp2-1", fresh.get(key));
                assertEquals("dbcp2-2", fresh.get(next));
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
