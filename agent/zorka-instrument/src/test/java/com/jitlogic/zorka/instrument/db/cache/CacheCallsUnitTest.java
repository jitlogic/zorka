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

import org.junit.Test;

import java.util.concurrent.atomic.AtomicReference;

import static com.jitlogic.zorka.instrument.db.cache.CacheCalls.Kind.BODY;
import static com.jitlogic.zorka.instrument.db.cache.CacheCalls.Kind.CALL;
import static com.jitlogic.zorka.instrument.db.cache.CacheCalls.Kind.EXECUTE;
import static com.jitlogic.zorka.instrument.db.cache.CacheCalls.Kind.LOADER;
import static com.jitlogic.zorka.instrument.db.cache.CacheCalls.Kind.SILENT;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** The per-thread frames that make one logical cache call count once. */
public class CacheCallsUnitTest {

    private final CacheCalls calls = new CacheCalls();

    @Test
    public void aCallWithoutStateIsCountedAndItsNestedCallsAreNot() {
        CacheCalls.Frame call = calls.call();
        assertEquals(CALL, call.kind);
        assertNull(calls.call());
        assertNull(calls.loader());
        calls.exit(call);
        assertTrue(calls.idle());
    }

    @Test
    public void callsDirectlyUnderExecuteAreCounted() {
        CacheCalls.Frame execute = calls.execute();
        assertEquals(EXECUTE, execute.kind);
        CacheCalls.Frame call = calls.call();
        assertEquals(CALL, call.kind);
        assertNull(calls.call());
        calls.exit(call);
        calls.exit(calls.call());
        calls.exit(execute);
        assertTrue(calls.idle());
    }

    @Test
    public void aLoaderCallUnderExecuteIsLoadedWhenTheMethodRuns() {
        CacheCalls.Frame execute = calls.execute();
        CacheCalls.Frame loader = calls.loader();
        assertEquals(LOADER, loader.kind);
        assertFalse(loader.loaded());
        assertNull("nested", calls.call());
        assertNull("nested", calls.loader());

        CacheCalls.Frame body = calls.invokeOperation();
        assertEquals(BODY, body.kind);
        assertTrue(loader.loaded());
        calls.exit(body);

        assertTrue("loaded survives the body", loader.loaded());
        assertNull("still nested", calls.call());
        calls.exit(loader);
        calls.exit(execute);
        assertTrue(calls.idle());
    }

    @Test
    public void aCacheCallInsideTheCachedMethodIsCounted() {
        CacheCalls.Frame execute = calls.execute();
        CacheCalls.Frame loader = calls.loader();
        CacheCalls.Frame body = calls.invokeOperation();

        CacheCalls.Frame inner = calls.call();
        assertEquals(CALL, inner.kind);
        calls.exit(inner);
        CacheCalls.Frame own = calls.loader();
        assertEquals("the application's own loader in the cached method", SILENT, own.kind);
        calls.exit(own);

        CacheCalls.Frame nestedExecute = calls.execute();
        CacheCalls.Frame nested = calls.loader();
        assertEquals(LOADER, nested.kind);
        calls.exit(calls.invokeOperation());
        assertTrue(nested.loaded());
        calls.exit(nested);
        calls.exit(nestedExecute);

        calls.exit(body);
        calls.exit(loader);
        calls.exit(execute);
        assertTrue(calls.idle());
    }

    @Test
    public void aLoaderCallOutsideExecuteIsSilentAndHidesItsNestedCalls() {
        CacheCalls.Frame silent = calls.loader();
        assertEquals(SILENT, silent.kind);
        assertNull(calls.call());
        assertNull(calls.loader());
        calls.exit(silent);
        assertTrue(calls.idle());
    }

    @Test
    public void invokeOperationWithoutStateStartsAndLeavesNone() throws InterruptedException {
        CacheCalls.Frame execute = calls.execute();
        final CacheCalls.Frame loader = calls.loader();
        final AtomicReference<Throwable> failure = new AtomicReference<Throwable>();

        // a supplier that runs on another thread, as ConcurrentMapCache.retrieve does
        Thread other = new Thread(() -> {
            try {
                assertTrue(calls.idle());
                CacheCalls.Frame body = calls.invokeOperation();
                CacheCalls.Frame inner = calls.call();
                assertEquals(CALL, inner.kind);
                calls.exit(inner);
                calls.exit(body);
                assertTrue(calls.idle());
            } catch (Throwable e) {
                failure.set(e);
            }
        });
        other.start();
        other.join(10000);

        assertNull(failure.get());
        assertFalse("the other thread's method does not load this frame", loader.loaded());
        calls.exit(loader);
        calls.exit(execute);
        assertTrue(calls.idle());
    }

    @Test
    public void anExitDiscardsTheFramesLeakedAboveIt() {
        CacheCalls.Frame execute = calls.execute();
        calls.loader();
        calls.invokeOperation();
        calls.exit(execute);
        assertTrue(calls.idle());

        CacheCalls.Frame outer = calls.execute();
        calls.call();
        calls.exit(outer);
        assertTrue(calls.idle());
    }

    @Test
    public void theExitOfANestedCallDoesNothing() {
        CacheCalls.Frame call = calls.call();
        calls.exit(null);
        assertNull(calls.call());
        calls.exit(call);
        assertTrue(calls.idle());
    }
}
