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
package com.jitlogic.zorka.instrument.db.cache;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Loader calls, {@code retrieve} and {@code @Cacheable} through the aspect. */
public class CacheLoaderUnitTest extends CacheTestBase {

    private final AtomicInteger runs = new AtomicInteger();

    /** A cached method that returns the value. */
    private Callable<Object> method(Object value) {
        return () -> {
            runs.incrementAndGet();
            return value;
        };
    }

    private Object cacheable(String mode, Object cache, Object key, Object value) {
        return call("cacheable", mode, cache, key, method(value));
    }

    private void plainCacheableCountsMissThenHit(Object cache, String name) {
        assertEquals("v", cacheable("plain", cache, "k", "v"));
        assertCounts(name, 0, 1, 1, 0, 0);
        assertEquals("v", cacheable("plain", cache, "k", "v"));
        assertCounts(name, 1, 1, 1, 0, 0);
        assertEquals(1, runs.get());
    }

    @Test
    public void aPlainCacheableCountsItsGetAndPut() {
        start();
        plainCacheableCountsMissThenHit(call("mapCache", "map"), "map");
    }

    private void syncCountsMissThenHit(Object cache, String name) {
        assertEquals("v", cacheable("sync", cache, "k", "v"));
        assertCounts(name, 0, 1, 0, 0, 0);
        assertEquals("v", cacheable("sync", cache, "k", "v"));
        assertCounts(name, 1, 1, 0, 0, 0);
        assertEquals(1, runs.get());
    }

    @Test
    public void aSynchronizedCacheableIsAMissWhenTheMethodRuns() {
        start();
        syncCountsMissThenHit(call("mapCache", "map"), "map");
    }

    @Test
    public void theLoaderPutOfARedisCacheIsNotCounted() {
        start();
        syncCountsMissThenHit(call("redis30", "redis"), "redis");
    }

    @Test
    public void aSynchronizedCacheableOnARedisCacheWithACacheWriterLoader() {
        start();
        syncCountsMissThenHit(call("redis42", "redis", null), "redis");
    }

    @Test
    public void aCachedNullIsAHit() {
        start();
        Object cache = call("mapCache", "map");

        assertNull(cacheable("sync", cache, "k", null));
        assertNull(cacheable("sync", cache, "k", null));
        assertCounts("map", 1, 1, 0, 0, 0);
    }

    @Test
    public void aLoaderCallOfTheApplicationIsNotCounted() {
        start();
        Object cache = call("redis30", "redis");

        traced(() -> {
            assertEquals("v", call("load", cache, "k", method("v")));
            return call("load", cache, "k", method("v"));
        });

        assertCounts("redis", 0, 0, 0, 0, 0);
        assertNull(attr(outerSpan(), "cache.name"));
        assertNull(attr(outerSpan(), "cache.result"));
        // and it left no state behind
        assertEquals("v", call("get", cache, "k"));
        assertCounts("redis", 1, 0, 0, 0, 0);
    }

    @Test
    public void cacheCallsOfTheCachedMethodAreCounted() {
        start();
        Object outer = call("mapCache", "outer");
        Object inner = call("mapCache", "inner");

        call("cacheable", "sync", outer, "k", (Callable<Object>) () -> {
            call("get", inner, "direct");
            return call("cacheable", "sync", inner, "k", method("v"));
        });

        assertCounts("outer", 0, 1, 0, 0, 0);
        assertCounts("inner", 0, 2, 0, 0, 0);
    }

    @Test
    public void aSynchronizedCacheableOnADecoratedCacheCountsOnce() {
        start();
        Object cache = call("decorated", call("mapCache", "map"), null);

        cacheable("sync", cache, "k", "v");
        cacheable("sync", cache, "k", "v");

        assertCounts("map", 1, 1, 0, 0, 0);
    }

    @Test
    public void theAttributesOfASynchronizedCacheableAreOnTheSpan() {
        start();
        Object cache = call("mapCache", "map");

        traced(() -> cacheable("sync", cache, "secretKey", "secretValue"));

        TraceRecord outer = outerSpan();
        assertEquals("map", attr(outer, "cache.name"));
        assertEquals("miss", attr(outer, "cache.result"));
        assertEquals(0, collected().stream().filter(l -> l.contains("secret")).count());
    }

    @Test
    public void aLoaderThatFailsAfterTheMethodRanWasAMiss() {
        start();
        Object cache = call("mapCache", "map");
        RuntimeException failure = new IllegalStateException("boom");

        try {
            call("cacheable", "sync", cache, "k", (Callable<Object>) () -> {
                throw failure;
            });
            fail("no exception");
        } catch (IllegalStateException e) {
            assertSame(failure, e);
        }
        assertCounts("map", 0, 1, 0, 0, 0);
    }

    @Test
    public void aGetThatFailsIsNotCounted() {
        start();
        Object cache = call("mapCache", "map");
        call("put", cache, "k", 17);

        try {
            call("getTyped", cache, "k");
            fail("no exception");
        } catch (IllegalStateException e) {
            // the cached value is no String
        }
        assertCounts("map", 0, 0, 1, 0, 0);
        call("get", cache, "k");
        assertCounts("map", 1, 0, 1, 0, 0);
    }

    private static Object await(Object future) throws Exception {
        return ((CompletableFuture<?>) future).get(10, TimeUnit.SECONDS);
    }

    @Test
    public void retrieveIsAMissWithoutAMappingAndAHitWithOne() throws Exception {
        start();
        Object cache = call("mapCache", "map");

        assertNull(call("retrieve", cache, "k"));
        assertCounts("map", 0, 1, 0, 0, 0);
        call("put", cache, "k", "v");
        assertEquals("v", await(call("retrieve", cache, "k")));
        assertCounts("map", 1, 1, 1, 0, 0);
    }

    @Test
    public void aDoneFutureWithoutAValueIsAMiss() throws Exception {
        start();
        Object cache = call("redis42", "redis", null);

        assertNull(await(call("retrieveRaw", cache, "k")));
        assertCounts("redis", 0, 1, 0, 0, 0);
    }

    @Test
    public void aPendingFutureIsNotCounted() throws Exception {
        start();
        List<Runnable> pending = new ArrayList<Runnable>();
        Object cache = call("redis42", "redis", pending);

        Object future = call("retrieveRaw", cache, "k");
        assertCounts("redis", 0, 0, 0, 0, 0);
        pending.forEach(Runnable::run);
        assertNull(await(future));
        assertCounts("redis", 0, 0, 0, 0, 0);
    }

    @Test
    public void aCacheWithoutRetrieveThrowsAsBeforeAndLeavesNoState() {
        start();
        Object cache = call("plainCache", "plain");

        try {
            call("retrieveRaw", cache, "k");
            fail("no exception");
        } catch (UnsupportedOperationException e) {
            // the default method of the interface
        }
        try {
            call("retrieveLoading", cache, "k", (Supplier<Object>) () -> null);
            fail("no exception");
        } catch (UnsupportedOperationException e) {
            // the default method of the interface
        }
        assertCounts("plain", 0, 0, 0, 0, 0);
        call("get", cache, "k");
        assertCounts("plain", 0, 1, 0, 0, 0);
    }

    @Test
    public void aLoadingRetrieveOfTheApplicationIsNotCounted() throws Exception {
        start();
        Object cache = call("redis42", "redis", null);

        Supplier<Object> loader = () -> CompletableFuture.completedFuture("v");
        assertEquals("v", await(call("retrieveLoading", cache, "k", loader)));
        assertEquals("v", await(call("retrieveLoading", cache, "k", loader)));

        assertCounts("redis", 0, 0, 0, 0, 0);
    }

    @Test
    public void anAsyncCacheableCountsItsRetrieveAndPut() throws Exception {
        start();
        Object cache = call("mapCache", "map");

        assertEquals("v", await(cacheable("async", cache, "k", CompletableFuture.completedFuture("v"))));
        assertCounts("map", 0, 1, 1, 0, 0);
        assertEquals("v", await(cacheable("async", cache, "k", CompletableFuture.completedFuture("v"))));
        assertCounts("map", 1, 1, 1, 0, 0);
    }

    @Test
    public void aSynchronizedAsyncCacheableIsAMissWhenTheMethodRanAndElseAHit() throws Exception {
        start();
        Object cache = call("redis42", "redis", null);

        assertEquals("v", await(cacheable("asyncSync", cache, "k", CompletableFuture.completedFuture("v"))));
        assertCounts("redis", 0, 1, 0, 0, 0);
        assertEquals("v", await(cacheable("asyncSync", cache, "k", CompletableFuture.completedFuture("v"))));
        assertCounts("redis", 1, 1, 0, 0, 0);
    }

    @Test
    public void aSynchronizedAsyncCacheableThatRanTheMethodIsAMissAlsoWhilePending() {
        start();
        Object cache = call("redis42", "redis", null);

        CompletableFuture<Object> value = new CompletableFuture<Object>();
        Object future = cacheable("asyncSync", cache, "k", value);
        assertTrue(!((CompletableFuture<?>) future).isDone());
        assertCounts("redis", 0, 1, 0, 0, 0);
        value.complete("v");
        assertCounts("redis", 0, 1, 0, 0, 0);
    }

    @Test
    public void aSynchronizedAsyncCacheableStillPendingWithoutTheMethodIsNotCounted() throws Exception {
        start();
        List<Runnable> pending = new ArrayList<Runnable>();
        Object cache = call("redis42", "redis", pending);

        Object future = cacheable("asyncSync", cache, "k", CompletableFuture.completedFuture("v"));
        pending.forEach(Runnable::run);
        assertEquals("v", await(future));

        assertCounts("redis", 0, 0, 0, 0, 0);
    }

    @Test
    public void aLoadOnAnotherThreadLeavesNoStateThere() throws Exception {
        start();
        Object cache = call("mapCache", "map");
        Object other = call("mapCache", "other");

        assertEquals("v", await(cacheable("asyncSync", cache, "k", CompletableFuture.completedFuture("v"))));
        CompletableFuture.runAsync(() -> call("get", other, "k")).get(10, TimeUnit.SECONDS);

        assertEquals(1, (int) requests("other", "miss"));
    }
}
