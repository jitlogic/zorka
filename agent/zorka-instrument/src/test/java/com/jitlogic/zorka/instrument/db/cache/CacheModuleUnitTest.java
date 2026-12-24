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
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Gets and writes of the caches: hits, misses and operations, one per logical call, and the Span attributes. */
public class CacheModuleUnitTest extends CacheTestBase {

    @Test
    public void theDefaultPutIfAbsentCountsOnlyWhenItPuts() {
        start();
        Object cache = call("plainCache", "plain");

        assertNull(call("putIfAbsent", cache, "k", "v"));
        assertCounts("plain", 0, 0, 1, 0, 0);
        assertEquals("v", call("putIfAbsent", cache, "k", "w"));
        assertCounts("plain", 0, 0, 1, 0, 0);
        assertEquals("v", call("get", cache, "k"));
    }

    @Test
    public void theDefaultMethodsOfTheInterfaceCountOnce() {
        start();
        Object cache = call("plainCache", "plain");

        assertEquals(false, call("evictIfPresent", cache, "k"));
        assertEquals(false, call("invalidate", cache));
        assertCounts("plain", 0, 0, 0, 1, 1);
    }

    private void getsAreCounted(Object cache, String name) {
        assertNull(call("get", cache, "k"));
        call("put", cache, "k", "v");
        assertEquals("v", call("get", cache, "k"));
        assertEquals("v", call("getTyped", cache, "k"));
        assertNull(call("getTyped", cache, "other"));
        assertCounts(name, 2, 2, 1, 0, 0);
    }

    @Test
    public void getsOfAMapCacheAreHitsAndMisses() {
        start();
        getsAreCounted(call("mapCache", "map"), "map");
    }

    @Test
    public void getsOfARedisCacheAreHitsAndMisses() {
        start();
        getsAreCounted(call("redis30", "redis"), "redis");
    }

    @Test
    public void writesAreCountedByOperation() {
        start();
        Object map = call("mapCache", "map");

        call("put", map, "k", "v");
        assertEquals("v", call("putIfAbsent", map, "k", "w"));
        assertNull(call("putIfAbsent", map, "other", "w"));
        call("evict", map, "k");
        assertEquals(true, call("evictIfPresent", map, "other"));
        call("clear", map);
        assertEquals(false, call("invalidate", map));
        assertCounts("map", 0, 0, 2, 2, 2);
        assertEquals(2L, ((Number) f.zabbix("cache.operations.count[map,evict]")).longValue());
    }

    @Test
    public void redisClearByPatternIsNotCounted() {
        start();
        Object redis = call("redis30", "redis");

        call("clearPattern", redis);
        assertCounts("redis", 0, 0, 0, 0, 0);
        call("clear", redis);
        assertCounts("redis", 0, 0, 0, 0, 1);
    }

    @Test
    public void aDecoratedCacheCountsOnce() {
        start();
        Object cache = call("decorated", call("mapCache", "map"), null);

        call("put", cache, "k", "v");
        assertEquals("v", call("get", cache, "k"));
        assertEquals("v", call("getTyped", cache, "k"));
        assertNull(call("putIfAbsent", cache, "other", "w"));
        call("evict", cache, "k");
        call("evictIfPresent", cache, "k");
        call("clear", cache);
        call("invalidate", cache);
        assertCounts("map", 2, 0, 2, 2, 2);
    }

    @Test
    public void aWriteDeferredToAfterCommitCountsWhenItRuns() {
        start();
        List<Runnable> afterCommit = new ArrayList<Runnable>();
        Object cache = call("decorated", call("mapCache", "map"), afterCommit);

        call("put", cache, "k", "v");
        call("evict", cache, "k");
        call("clear", cache);
        assertCounts("map", 0, 0, 0, 0, 0);
        afterCommit.forEach(Runnable::run);
        assertCounts("map", 0, 0, 1, 1, 1);
    }

    @Test
    public void theNameAndResultAreAttributesOfTheCurrentSpan() {
        start();
        Object cache = call("mapCache", "map");

        traced(() -> {
            call("put", cache, "secretKey", "secretValue");
            return call("get", cache, "secretKey");
        });

        TraceRecord outer = outerSpan();
        assertEquals("map", attr(outer, "cache.name"));
        assertEquals("hit", attr(outer, "cache.result"));
        // the attributes are on the Span, not on the Method Calls of the cache
        for (int i = 0; i < outer.numChildren(); i++) {
            assertNull(attr(outer.getChild(i), "cache.name"));
        }
        assertTrue(outer.numChildren() > 0);
        assertNoSecret(outer);
    }

    @Test
    public void withoutTheTracerTheCallsAreCountedAndSetNoAttributes() {
        start("tracer", "no");
        Object cache = call("mapCache", "map");

        traced(() -> {
            getsAreCounted(cache, "map");
            call("evict", cache, "k");
            // no Span is emitted with the tracer off even when attributes are set: they show on the thread's record
            TraceRecord current = ((LTracer) f.agent().getTracer()).getLtHandler().realTop();
            assertNull(attr(current, "cache.name"));
            assertNull(attr(current, "cache.result"));
            return null;
        });

        assertCounts("map", 2, 2, 1, 1, 0);
        assertEquals(0, spanCount());
    }

    private void assertNoSecret(TraceRecord record) {
        if (record.getAttrs() != null) {
            for (Object value : record.getAttrs().values()) {
                assertTrue(String.valueOf(value), !String.valueOf(value).contains("secret"));
            }
        }
        for (int i = 0; i < record.numChildren(); i++) {
            assertNoSecret(record.getChild(i));
        }
        assertEquals(0, GaugeScrape.containing(collected(), "secret").size());
    }

    @Test
    public void theLastCallOfASpanWins() {
        start();
        Object first = call("mapCache", "first");
        Object second = call("mapCache", "second");

        traced(() -> {
            call("get", first, "k");
            call("put", second, "k", "v");
            return null;
        });

        assertEquals("second", attr(outerSpan(), "cache.name"));
        assertEquals("miss", attr(outerSpan(), "cache.result"));
    }

    @Test
    public void withTheGroupOffNothingIsRegisteredOrCounted() {
        start("cache.instrument", "no");
        Object cache = call("mapCache", "map");

        call("put", cache, "k", "v");
        assertEquals("v", call("get", cache, "k"));
        assertTrue(GaugeScrape.containing(collected(), "cache_").isEmpty());
        for (String sdef : f.sdefs().keySet()) {
            assertTrue(sdef, !sdef.startsWith("CACHE_"));
        }
    }
}
