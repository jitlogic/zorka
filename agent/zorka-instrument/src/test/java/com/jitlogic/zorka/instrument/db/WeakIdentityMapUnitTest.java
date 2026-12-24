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
package com.jitlogic.zorka.instrument.db;

import org.junit.Test;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class WeakIdentityMapUnitTest {

    @Test
    public void keysAreComparedByIdentity() {
        WeakIdentityMap<String> map = new WeakIdentityMap<String>(10);
        String a = new String("k");
        String b = new String("k");
        map.put(a, "A");
        assertEquals("A", map.get(a));
        assertNull(map.get(b));
        map.put(b, "B");
        assertEquals("A", map.get(a));
        assertEquals("B", map.get(b));
        assertEquals(2, map.size());
    }

    @Test
    public void putReplacesTheValueOfAKeyAndIgnoresNulls() {
        WeakIdentityMap<String> map = new WeakIdentityMap<String>(1);
        Object k = new Object();
        map.put(k, "A");
        map.put(k, "B");
        map.put(null, "C");
        map.put(new Object(), null);
        assertEquals("B", map.get(k));
        assertNull(map.get(null));
        assertEquals(1, map.size());
    }

    @Test
    public void unreachableKeysAreDroppedAtTheNextPut() throws Exception {
        WeakIdentityMap<String> map = new WeakIdentityMap<String>(1000);
        List<WeakReference<Object>> refs = new ArrayList<WeakReference<Object>>();
        for (int i = 0; i < 100; i++) {
            Object k = new Object();
            refs.add(new WeakReference<Object>(k));
            map.put(k, "v" + i);
        }
        Object live = new Object();
        long deadline = System.nanoTime() + 5000000000L;
        while (System.nanoTime() < deadline && map.size() != 1) {
            System.gc();
            Thread.sleep(10);
            map.put(live, "live");
        }
        for (WeakReference<Object> r : refs) {
            assertNull(r.get());
        }
        assertEquals(1, map.size());
        assertEquals("live", map.get(live));
    }

    @Test
    public void aFullMapSkipsNewKeysAndStillUpdatesHeldOnes() {
        WeakIdentityMap<Integer> map = new WeakIdentityMap<Integer>(3);
        Object[] keys = new Object[5];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = new Object();
            assertEquals("key " + i, i < 3, map.put(keys[i], i));
        }
        assertEquals(3, map.size());
        assertNull(map.get(keys[3]));
        assertNull(map.get(keys[4]));
        assertTrue(map.put(keys[0], 7));
        assertEquals(Integer.valueOf(7), map.get(keys[0]));
    }

    @Test
    public void takeRemovesAndReturnsTheValueOnce() {
        WeakIdentityMap<String> map = new WeakIdentityMap<String>(1);
        String a = new String("k");
        map.put(a, "A");
        assertNull(map.take(new String("k")));
        assertNull(map.take(null));
        assertEquals("A", map.take(a));
        assertNull(map.take(a));
        assertNull(map.get(a));
        assertEquals(0, map.size());
        map.put(new Object(), "B");
        assertEquals("the place is free again", 1, map.size());
    }

    @Test
    public void aTakenKeyCollectedLaterIsNotCountedTwice() throws Exception {
        WeakIdentityMap<String> map = new WeakIdentityMap<String>(1000);
        List<WeakReference<Object>> refs = new ArrayList<WeakReference<Object>>();
        for (int i = 0; i < 100; i++) {
            Object k = new Object();
            refs.add(new WeakReference<Object>(k));
            map.put(k, "v");
            assertEquals("v", map.take(k));
        }
        Object live = new Object();
        long deadline = System.nanoTime() + 5000000000L;
        boolean collected = false;
        while (System.nanoTime() < deadline && !collected) {
            System.gc();
            Thread.sleep(10);
            map.put(live, "live");
            collected = true;
            for (WeakReference<Object> r : refs) {
                collected &= r.get() == null;
            }
        }
        assertTrue(collected);
        map.put(live, "live");
        assertEquals(1, map.size());
    }

    @Test
    public void concurrentPutsAndGets() throws Exception {
        final WeakIdentityMap<Object> map = new WeakIdentityMap<Object>(4000);
        final Object[] keys = new Object[5000];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = new Object();
        }
        final AtomicInteger wrong = new AtomicInteger();
        final CyclicBarrier start = new CyclicBarrier(4);
        Thread[] threads = new Thread[4];
        for (int t = 0; t < threads.length; t++) {
            threads[t] = new Thread(() -> {
                try {
                    start.await();
                    for (Object k : keys) {
                        map.put(k, k);
                        Object v = map.get(k);
                        if (v != null && v != k) {
                            wrong.incrementAndGet();
                        }
                    }
                } catch (Exception e) {
                    wrong.incrementAndGet();
                }
            });
            threads[t].start();
        }
        for (Thread t : threads) {
            t.join();
        }
        assertEquals(0, wrong.get());
        int held = 0;
        for (Object k : keys) {
            if (map.get(k) != null) {
                held++;
            }
        }
        assertEquals(held, map.size());
        assertTrue("held " + held, held > 3990 && held <= 4000);
    }

    @Test
    public void removeGivesTheValueOnce() {
        WeakIdentityMap<String> map = new WeakIdentityMap<String>(1);
        Object key = new Object(), other = new Object();
        map.put(key, "a");
        assertNull(map.remove(other));
        assertNull(map.remove(null));
        assertEquals("a", map.remove(key));
        assertNull(map.remove(key));
        assertNull(map.get(key));
        assertEquals(0, map.size());
        map.put(other, "b");
        assertEquals("the room is free again", "b", map.get(other));
    }
}
