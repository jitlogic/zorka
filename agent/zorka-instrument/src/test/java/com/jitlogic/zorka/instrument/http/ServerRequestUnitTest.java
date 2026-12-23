package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.core.test.support.ObjectWalk;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.Assert.*;

/** The state of an open server request: small, as every parked request holds one, and usable from any thread. */
public class ServerRequestUnitTest {

    private final ServerRequest r = new ServerRequest(1L, "GET", true);

    /** The buffered attributes in the order they are flushed. */
    private Map<String, Object> attrs() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        r.forEachAttr((name, value) -> assertNull(name, m.put(name, value)));
        return m;
    }

    @Test
    public void openRequestIsOneObjectAndItsAttributesOneArray() {
        r.dispatched();
        assertEquals("request, method", 2, ObjectWalk.from(r).size());

        r.attr("http.route", "/a/{id}");
        assertEquals("request, method, array, name, value", 5, ObjectWalk.from(r).size());
    }

    @Test
    public void attributesKeepTheLastValue() {
        assertTrue(attrs().isEmpty());
        assertNull(r.attr("a"));
        r.attr("a", 1);
        r.attr("b", 2);
        r.attr("a", 3);
        r.attr(null, 4);
        r.attr("c", null);

        assertEquals("{a=3, b=2}", attrs().toString());
        assertEquals(3, r.attr("a"));
        assertEquals(2, r.attr("b"));
        assertNull(r.attr("c"));
    }

    @Test
    public void attributesAfterTheFlushAreDropped() {
        r.attr("a", 1);
        assertTrue(r.startFlush());
        assertFalse(r.startFlush());
        r.attr("b", 2);
        assertEquals("{a=1}", attrs().toString());
    }

    @Test
    public void attributesOfManyThreadsAreAllKept() throws Exception {
        final int threads = 8, each = 50;
        final CyclicBarrier start = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Boolean>> claims = new ArrayList<Future<Boolean>>();
            for (int t = 0; t < threads; t++) {
                final int id = t;
                claims.add(pool.submit(new Callable<Boolean>() {
                    @Override
                    public Boolean call() throws Exception {
                        start.await();
                        for (int i = 0; i < each; i++) r.attr("a" + id + "." + i, i);
                        return r.claim();
                    }
                }));
            }
            int claimed = 0;
            for (Future<Boolean> c : claims) claimed += c.get() ? 1 : 0;
            assertEquals("one claim wins", 1, claimed);
            assertEquals(threads * each, attrs().size());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void keysAreRememberedUntilTaken() {
        assertTrue(r.keyHandles().isEmpty());
        r.removeKey("none");
        r.addKey("k1");
        r.addKey("k2");
        r.addKey("k3");
        r.removeKey("k2");
        assertEquals(Arrays.<Object>asList("k1", "k3"), r.keyHandles());
        assertEquals(Arrays.<Object>asList("k1", "k3"), r.takeKeys());
        assertTrue(r.takeKeys().isEmpty());
    }
}
