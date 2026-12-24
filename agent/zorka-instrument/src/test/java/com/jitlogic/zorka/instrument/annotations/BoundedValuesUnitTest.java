package com.jitlogic.zorka.instrument.annotations;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.Assert.assertEquals;

public class BoundedValuesUnitTest {

    @Test
    public void firstValuesAreKeptAndLaterOnesBecomeOther() {
        BoundedValues v = new BoundedValues(2);
        assertEquals("a", v.limit("a"));
        assertEquals("a", v.limit("a"));
        assertEquals("b", v.limit("b"));
        assertEquals("_OTHER", v.limit("c"));
        assertEquals("a", v.limit("a"));
        assertEquals("_OTHER", v.limit("c"));
    }

    @Test
    public void otherItselfTakesNoPlace() {
        BoundedValues v = new BoundedValues(1);
        assertEquals("_OTHER", v.limit("_OTHER"));
        assertEquals("a", v.limit("a"));
    }

    @Test
    public void noValueIsKeptWithALimitOfZero() {
        assertEquals("_OTHER", new BoundedValues(0).limit("a"));
    }

    /** A thread that waited while another one took the last place with the same value. */
    @Test(timeout = 60000)
    public void valueKeptByAFasterThreadIsKnown() throws Exception {
        final BoundedValues v = new BoundedValues(1);
        final String[] slower = new String[1];
        Thread t = new Thread(() -> slower[0] = v.limit("a"));
        synchronized (v) {
            t.start();
            while (t.getState() != Thread.State.BLOCKED) {
                Thread.sleep(1);
            }
            assertEquals("a", v.limit("a"));
        }
        t.join();
        assertEquals("a", slower[0]);
    }

    @Test(timeout = 60000)
    public void threadsKeepExactlyTheLimit() throws Exception {
        final int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (int round = 0; round < 200; round++) {
                final BoundedValues v = new BoundedValues(10);
                final Set<String> kept = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
                final CyclicBarrier barrier = new CyclicBarrier(threads);
                List<Future<Object>> all = new ArrayList<Future<Object>>();
                for (int t = 0; t < threads; t++) {
                    final int offset = t * 5;
                    all.add(pool.submit(new Callable<Object>() {
                        @Override
                        public Object call() throws Exception {
                            barrier.await();
                            for (int i = 0; i < 20; i++) {
                                kept.add(v.limit("v" + (offset + i)));
                            }
                            return null;
                        }
                    }));
                }
                for (Future<Object> f : all) {
                    f.get();
                }
                kept.remove("_OTHER");
                assertEquals(10, kept.size());
                for (String k : kept) {
                    assertEquals(k, v.limit(k));
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
