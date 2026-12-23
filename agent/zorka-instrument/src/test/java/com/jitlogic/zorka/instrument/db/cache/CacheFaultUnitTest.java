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

import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Faults in the Probes of {@code db/cache}: processors that throw or return null, a cache name that cannot be asked
 * and a future that throws. Every call keeps its result or its exception and leaves no per-thread state.
 * {@code FaultInjectionUnitTest} runs the chains on values of unexpected types.
 */
public class CacheFaultUnitTest extends CacheTestBase {

    private final AtomicInteger faults = new AtomicInteger();

    private final SpyProcessor throwing = rec -> {
        faults.incrementAndGet();
        throw new IllegalStateException("injected fault");
    };
    private final SpyProcessor returningNull = rec -> {
        faults.incrementAndGet();
        return null;
    };

    /** Registers every Probe of the Module again, with each of its processors replaced by what {@code wrap} makes. */
    private void startWithProcessors(Function<SpyProcessor, SpyProcessor> wrap) {
        startWithProcessors(wrap, wrap);
    }

    private void startWithProcessors(Function<SpyProcessor, SpyProcessor> entry,
                                     Function<SpyProcessor, SpyProcessor> exit) {
        start();
        SpyLib spy = f.agent().getSpyLib();
        List<SpyDefinition> sdefs = new ArrayList<SpyDefinition>();
        for (SpyDefinition sdef : f.sdefs().values()) {
            if (sdef.getName().startsWith("CACHE_")) {
                sdefs.add(sdef);
            }
        }
        assertEquals(7, sdefs.size());
        for (SpyDefinition sdef : sdefs) {
            spy.add(spy.instance(sdef.getName())
                .onEnter(wrapped(sdef, SpyLib.ON_ENTER, entry))
                .onReturn(wrapped(sdef, SpyLib.ON_RETURN, exit))
                .onError(wrapped(sdef, SpyLib.ON_ERROR, exit))
                .include(sdef.getMatcherSet().getMatchers().toArray(new SpyMatcher[0])));
        }
    }

    private static SpyDefArg[] wrapped(SpyDefinition sdef, int stage, Function<SpyProcessor, SpyProcessor> wrap) {
        List<SpyDefArg> args = new ArrayList<SpyDefArg>(sdef.getProbes(stage));
        for (SpyProcessor p : sdef.getProcessors(stage)) {
            args.add(wrap.apply(p));
        }
        return args.toArray(new SpyDefArg[0]);
    }

    /** One call of each Probe, with a result and with an exception. */
    private void assertCallsUnchanged() throws Exception {
        Object cache = call("mapCache", "map");
        call("put", cache, "k", "v");
        assertEquals("v", call("get", cache, "k"));
        assertEquals("v", call("load", cache, "k", (java.util.concurrent.Callable<?>) () -> "w"));
        assertEquals("v", ((CompletableFuture<?>) call("retrieve", cache, "k")).get(10, TimeUnit.SECONDS));
        assertEquals("v", call("cacheable", "sync", cache, "k", (java.util.concurrent.Callable<?>) () -> "w"));
        assertEquals("x", call("cacheable", "sync", cache, "other", (java.util.concurrent.Callable<?>) () -> "x"));
        call("evict", cache, "k");
        call("clear", cache);
        assertNull(call("get", cache, "k"));

        IllegalStateException failure = new IllegalStateException("app");
        try {
            call("cacheable", "sync", cache, "k", (java.util.concurrent.Callable<?>) () -> {
                throw failure;
            });
            fail("no exception");
        } catch (IllegalStateException e) {
            assertSame(failure, e);
        }
        try {
            call("retrieveLoading", call("plainCache", "plain"), "k", (Supplier<Object>) () -> null);
            fail("no exception");
        } catch (UnsupportedOperationException e) {
            // the default method of the interface
        }

        IllegalStateException down = new IllegalStateException("cache down");
        Object failing = call("failingCache", "failing", down);
        assertThrowsSame(down, "put", failing, "k", "v");
        assertThrowsSame(down, "get", failing, "k");
        assertThrowsSame(down, "evict", failing, "k");
        assertThrowsSame(down, "clear", failing);
        assertCounts("failing", 0, 0, 0, 0, 0);
    }

    private void assertThrowsSame(RuntimeException expected, String method, Object... args) {
        try {
            call(method, args);
            fail(method + ": no exception");
        } catch (RuntimeException e) {
            assertSame(expected, e);
        }
    }

    private CacheCalls calls() {
        return f.module(CacheModule.class).probes.calls;
    }

    @Test
    public void processorsThatThrowLeaveTheCallsUnchanged() throws Exception {
        startWithProcessors(p -> throwing);
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
    }

    @Test
    public void processorsThatReturnNullLeaveTheCallsUnchanged() throws Exception {
        startWithProcessors(p -> returningNull);
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
    }

    @Test
    public void processorsThatFailAfterTheirWorkLeaveNoState() throws Exception {
        startWithProcessors(p -> rec -> throwing.process(p.process(rec)));
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertTrue(calls().idle());
    }

    @Test
    public void exitProcessorsThatDropTheRecordAfterTheirWorkLeaveNoState() throws Exception {
        // at entry a dropped record has no exit: the Module's entry processors never return null
        startWithProcessors(p -> p, p -> rec -> returningNull.process(p.process(rec)));
        assertCallsUnchanged();
        assertTrue(faults.get() > 0);
        assertTrue(calls().idle());
    }

    @Test
    public void theModulesOwnProcessorsLeaveNoState() throws Exception {
        start();
        assertCallsUnchanged();
        assertTrue(calls().idle());
    }

    @Test
    public void aCacheWhoseNameThrowsIsCountedWithoutAName() {
        start();
        Object cache = call("hostileCache", (Object) null);

        traced(() -> {
            call("put", cache, "k", "v");
            return call("get", cache, "k");
        });

        assertNull(attr(outerSpan(), "cache.name"));
        assertEquals("hit", attr(outerSpan(), "cache.result"));
        assertEquals(1.0, GaugeScrape.sample(collected(), "cache_requests_total", "cache_result=\"hit\""), 0);
        assertTrue(calls().idle());
    }

    @Test
    public void aFutureThatThrowsIsNotCounted() {
        start();
        Object cache = call("hostileCache", "hostile");

        Object future = call("retrieveRaw", cache, "k");

        assertTrue(future instanceof CompletableFuture);
        assertCounts("hostile", 0, 0, 0, 0, 0);
        assertTrue(calls().idle());
    }
}
