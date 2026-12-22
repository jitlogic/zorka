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

package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.spy.ltracer.AsyncTable;
import org.junit.Test;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static com.jitlogic.zorka.common.stats.AgentDiagnostics.*;
import static org.junit.Assert.*;

/** The Async Span table: weak identity keys, bounds, expiry, counters. Counters are global: asserted as deltas. */
public class AsyncTableUnitTest {

    private static final long MS = 1000000L;

    private final AtomicLong clock = new AtomicLong(1000 * MS);

    private static class E extends AsyncTable.Entry {
    }

    private AsyncTable table(int max, long timeoutMs) {
        return new AsyncTable(max, timeoutMs * MS, new java.util.function.LongSupplier() {
            @Override
            public long getAsLong() {
                return clock.get();
            }
        });
    }

    @Test
    public void secondPutOnTheSameKeyExistsAndKeepsTheFirstEntry() {
        AsyncTable t = table(10, 1000);
        Object key = new Object();
        E first = new E(), second = new E();

        assertEquals(AsyncTable.Put.ADDED, t.putIfAbsent(key, first));
        assertEquals(AsyncTable.Put.EXISTS, t.putIfAbsent(key, second));

        assertSame(first, t.get(key));
        assertEquals(1, t.size());
    }

    @Test
    public void keysAreComparedByIdentityNotByEquals() {
        AsyncTable t = table(10, 1000);
        String k1 = new String("same"), k2 = new String("same");

        assertEquals(AsyncTable.Put.ADDED, t.putIfAbsent(k1, new E()));
        assertEquals(AsyncTable.Put.ADDED, t.putIfAbsent(k2, new E()));
        assertEquals(2, t.size());
    }

    @Test
    public void removeReturnsTheEntryOnceAndFreesTheSlot() {
        AsyncTable t = table(1, 1000);
        Object key = new Object();
        E e = new E();
        t.putIfAbsent(key, e);

        assertSame(e, t.remove(key));
        assertNull(t.remove(key));
        assertNull(t.get(key));
        assertEquals(0, t.size());
        assertEquals(AsyncTable.Put.ADDED, t.putIfAbsent(new Object(), new E()));
    }

    @Test
    public void rekeyMovesTheEntryWithItsCreationTimeAndKeepsTheSize() {
        AsyncTable t = table(10, 1000);
        Object a = new Object(), b = new Object();
        E e = new E();
        t.putIfAbsent(a, e);
        long created = e.getCreated();
        clock.addAndGet(500 * MS);

        assertTrue(t.rekey(a, b));

        assertNull(t.get(a));
        assertSame(e, t.get(b));
        assertEquals(created, e.getCreated());
        assertEquals(1, t.size());
        clock.addAndGet(501 * MS);
        assertNull("expires by its first creation time", t.get(b));
        assertEquals(0, t.size());
    }

    @Test
    public void rekeyToAnOccupiedKeyOrFromAFreeOneChangesNothing() {
        AsyncTable t = table(10, 1000);
        Object a = new Object(), b = new Object(), free = new Object();
        E ea = new E(), eb = new E();
        t.putIfAbsent(a, ea);
        t.putIfAbsent(b, eb);

        assertFalse(t.rekey(a, b));
        assertFalse(t.rekey(free, new Object()));

        assertSame(ea, t.get(a));
        assertSame(eb, t.get(b));
        assertEquals(2, t.size());
    }

    @Test
    public void rekeyOfAnExpiredEntryMovesNothing() {
        AsyncTable t = table(10, 1000);
        Object a = new Object(), b = new Object();
        t.putIfAbsent(a, new E());
        clock.addAndGet(1001 * MS);

        assertFalse(t.rekey(a, b));
        assertNull(t.get(b));
        assertEquals(0, t.size());
    }

    @Test
    public void extendedEntryOutlivesTheTableTimeoutUntilItsOwnLimit() {
        AsyncTable t = table(10, 1000);
        Object got = new Object(), removed = new Object(), swept = new Object(), plain = new Object();
        E eg = new E(), er = new E(), es = new E();
        t.putIfAbsent(got, eg);
        t.putIfAbsent(removed, er);
        t.putIfAbsent(swept, es);
        t.putIfAbsent(plain, new E());
        t.extend(got, 5000 * MS);
        t.extend(removed, 5000 * MS);
        t.extend(swept, 5000 * MS);
        long before = AgentDiagnostics.get(ASYNC_EXPIRED);

        clock.addAndGet(1001 * MS);
        t.putIfAbsent(new Object(), new E()); // sweeps

        assertEquals("only the entry without a limit of its own", before + 1, AgentDiagnostics.get(ASYNC_EXPIRED));
        assertNull(t.get(plain));
        assertSame(eg, t.get(got));
        assertSame(er, t.remove(removed));

        clock.addAndGet(4000 * MS); // past the limit of the extended entries
        before = AgentDiagnostics.get(ASYNC_EXPIRED);
        assertNull(t.get(got));
        t.putIfAbsent(new Object(), new E()); // sweeps
        assertNull(t.get(swept));
        assertEquals("both extended ones and the put at 2001 ms", before + 3, AgentDiagnostics.get(ASYNC_EXPIRED));
        assertEquals(1, t.size());
    }

    @Test
    public void extendNeverShortensAndIgnoresAFreeKey() {
        AsyncTable t = table(10, 1000);
        Object key = new Object();
        E e = new E();
        t.putIfAbsent(key, e);

        t.extend(key, 10 * MS);
        t.extend(new Object(), 5000 * MS);
        clock.addAndGet(999 * MS);

        assertSame(e, t.get(key));
        assertEquals(1, t.size());
    }

    @Test
    public void extendedLimitMovesWithRekey() {
        AsyncTable t = table(10, 1000);
        Object a = new Object(), b = new Object();
        E e = new E();
        t.putIfAbsent(a, e);
        t.extend(a, 5000 * MS);

        assertTrue(t.rekey(a, b));
        clock.addAndGet(4999 * MS);

        assertSame(e, t.get(b));
    }

    @Test
    public void putBeyondMaxIsAnOverflowAndCounted() {
        AsyncTable t = table(100, 1000);
        List<Object> keys = new ArrayList<Object>();
        long before = AgentDiagnostics.get(ASYNC_OVERFLOW);

        for (int i = 0; i < 100; i++) {
            Object k = new Object();
            keys.add(k);
            assertEquals(AsyncTable.Put.ADDED, t.putIfAbsent(k, new E()));
        }
        assertEquals(AsyncTable.Put.OVERFLOW, t.putIfAbsent(new Object(), new E()));

        assertEquals(before + 1, AgentDiagnostics.get(ASYNC_OVERFLOW));
        assertEquals(100, t.size());
        assertEquals("existing key still reports EXISTS when the table is full",
                AsyncTable.Put.EXISTS, t.putIfAbsent(keys.get(0), new E()));
        assertEquals(before + 1, AgentDiagnostics.get(ASYNC_OVERFLOW));
    }

    @Test
    public void putSweepsExpiredEntriesWhenTheLastSweepIsOlderThanQuarterOfTimeout() {
        AsyncTable t = table(10, 1000);
        Object old = new Object();
        t.putIfAbsent(old, new E());
        long before = AgentDiagnostics.get(ASYNC_EXPIRED);

        clock.addAndGet(1001 * MS);
        t.putIfAbsent(new Object(), new E());

        assertEquals(before + 1, AgentDiagnostics.get(ASYNC_EXPIRED));
        assertEquals(1, t.size());
        assertNull(t.get(old));
    }

    @Test
    public void getAndRemoveDropAnExpiredEntryAndCountIt() {
        AsyncTable t = table(10, 1000);
        Object k1 = new Object(), k2 = new Object();
        t.putIfAbsent(k1, new E());
        t.putIfAbsent(k2, new E());
        long before = AgentDiagnostics.get(ASYNC_EXPIRED);

        clock.addAndGet(1001 * MS);

        assertNull(t.get(k1));
        assertNull(t.remove(k2));
        assertEquals(before + 2, AgentDiagnostics.get(ASYNC_EXPIRED));
        assertEquals(0, t.size());
    }

    @Test
    public void entryYoungerThanTimeoutStaysOpen() {
        AsyncTable t = table(10, 1000);
        Object key = new Object();
        E e = new E();
        t.putIfAbsent(key, e);

        clock.addAndGet(999 * MS);

        assertSame(e, t.get(key));
    }

    @Test
    public void expiredEntryOfAKeyIsReplacedByANewPut() {
        AsyncTable t = table(10, 1000);
        Object key = new Object();
        t.putIfAbsent(key, new E());
        clock.addAndGet(1001 * MS);
        E fresh = new E();

        assertEquals(AsyncTable.Put.ADDED, t.putIfAbsent(key, fresh));
        assertSame(fresh, t.get(key));
    }

    /** Creates a key, puts it, and forgets it, in a frame of its own so that no local keeps it alive. */
    private static WeakReference<Object> putAndForget(AsyncTable t) {
        Object key = new Object();
        t.putIfAbsent(key, new E());
        return new WeakReference<Object>(key);
    }

    @Test
    public void collectedKeyIsRemovedByTheNextOperation() throws Exception {
        AsyncTable t = table(10, 100000);
        WeakReference<Object> ref = putAndForget(t);
        assertEquals(1, t.size());
        long before = AgentDiagnostics.get(ASYNC_COLLECTED);

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (ref.get() != null && System.nanoTime() < deadline) {
            System.gc();
            Thread.sleep(20);
        }
        assertNull("GC did not clear the key within 10 s", ref.get());

        assertNull(t.get(new Object())); // any operation drains the queue

        assertEquals(0, t.size());
        assertEquals(before + 1, AgentDiagnostics.get(ASYNC_COLLECTED));
    }

    @Test(timeout = 60000)
    public void eightThreadsOnDistinctKeysFinishWithoutBlockingAndEveryPutIsCounted() throws Exception {
        final AsyncTable t = table(100, 100000);
        final int threads = 8, rounds = 10000;
        final AtomicLong added = new AtomicLong(), overflow = new AtomicLong();
        final CountDownLatch go = new CountDownLatch(1);
        List<Thread> ts = new ArrayList<Thread>();
        long ovBefore = AgentDiagnostics.get(ASYNC_OVERFLOW);

        for (int i = 0; i < threads; i++) {
            Thread th = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        go.await();
                    } catch (InterruptedException e) {
                        return;
                    }
                    for (int j = 0; j < rounds; j++) {
                        Object key = new Object();
                        switch (t.putIfAbsent(key, new E())) {
                            case ADDED:
                                added.incrementAndGet();
                                assertNotNull(t.remove(key));
                                break;
                            case OVERFLOW:
                                overflow.incrementAndGet();
                                break;
                            default:
                                throw new AssertionError("distinct keys cannot exist");
                        }
                    }
                }
            });
            th.start();
            ts.add(th);
        }

        long t0 = System.nanoTime();
        go.countDown();
        for (Thread th : ts) {
            th.join(10000);
            assertFalse("thread blocked", th.isAlive());
        }

        assertTrue("took " + (System.nanoTime() - t0) / MS + " ms", System.nanoTime() - t0 < 10000 * MS);
        assertEquals(threads * rounds, added.get() + overflow.get());
        assertEquals(ovBefore + overflow.get(), AgentDiagnostics.get(ASYNC_OVERFLOW));
        assertEquals(0, t.size());
    }

    @Test
    public void counterNames() {
        assertEquals("AsyncBegun", AgentDiagnostics.getName(ASYNC_BEGUN));
        assertEquals("AsyncEnded", AgentDiagnostics.getName(ASYNC_ENDED));
        assertEquals("AsyncExpired", AgentDiagnostics.getName(ASYNC_EXPIRED));
        assertEquals("AsyncCollected", AgentDiagnostics.getName(ASYNC_COLLECTED));
        assertEquals("AsyncOverflow", AgentDiagnostics.getName(ASYNC_OVERFLOW));
        assertEquals(49, AgentDiagnostics.numCounters());
    }
}
