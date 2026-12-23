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
package com.jitlogic.zorka.instrument.spring.async;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/**
 * Faults in each Probe of {@code spring/async}: processors that throw or return null, and values of unexpected types
 * on a key that does begin a Span. {@code FaultInjectionUnitTest} covers the same types without a Span.
 */
public class AsyncModuleFaultUnitTest extends AsyncTestBase {

    private static final SpyProcessor THROWS = rec -> {
        throw new IllegalStateException("injected fault");
    };
    private static final SpyProcessor RETURNS_NULL = rec -> null;

    /** The processor does its work, then fails: the exit has cleared the flag. */
    private static SpyProcessor thenFaulty(SpyProcessor real, SpyProcessor fault) {
        return rec -> fault.process(real.process(rec));
    }

    /**
     * Registers the three Probes in place of the Module's, with these processors.
     */
    private AsyncProbes probes(SpyProcessor submit, java.util.function.Function<AsyncProbes, SpyProcessor[]> run) {
        startWith(new String[] {"zabbix"});
        AsyncProbes probes = new AsyncProbes(f.slots().get(0).context());
        SpyProcessor[] ps = run.apply(probes);
        SpyLib spy = f.agent().getSpyLib();
        spy.add(
            spy.instance("SUBMIT").onEnter(spy.fetchArg(AsyncProbes.INVOCATION, 1),
                submit != null ? submit : f.agent().getTracerLib().handOff(AsyncProbes.INVOCATION))
                .include(spy.byMethod(AsyncProbes.INTERCEPTOR, "invoke")),
            spy.instance("RUN")
                .onEnter(spy.fetchArg(AsyncProbes.THIS, 0), spy.fetchArg(AsyncProbes.INVOCATION, 1),
                    spy.fetchArg(AsyncProbes.METHOD, 2), ps[0])
                .onReturn(ps[1]).onError(ps[1])
                .include(spy.byMethod(0, AsyncProbes.INTERCEPTOR, "lambda$invoke$*", null,
                    AsyncProbes.INVOCATION_TYPE, AsyncProbes.METHOD_TYPE, Spy.SM_NOARGS)),
            spy.instance("ERROR").onEnter(ps[2]).include(spy.byMethod(0, AsyncProbes.SUPPORT, "handleError", null)));
        return probes;
    }

    private void assertCallsUnchanged(AsyncProbes probes) throws Exception {
        Object interceptor = interceptor(pool, "work-", "workPool");
        RuntimeException e = new IllegalStateException("app");
        Future<?>[] results = new Future<?>[2];
        traced(() -> {
            results[0] = async(interceptor, "work", () -> "result");
            results[1] = async(interceptor, "work", () -> {
                throw e;
            });
            return async(interceptor, "fire", () -> {
                throw e;
            });
        });

        assertEquals("result", results[0].get(10, TimeUnit.SECONDS));
        try {
            results[1].get(10, TimeUnit.SECONDS);
            fail("no exception");
        } catch (ExecutionException x) {
            assertSame(e, x.getCause());
        }
        awaitWorker();
        assertEquals(Collections.<Throwable>singletonList(e), uncaught(interceptor));
        assertNull(onWorker(probes.resumed::get));
    }

    private void assertFaultsHarmless(SpyProcessor fault) throws Exception {
        assertCallsUnchanged(probes(fault, p -> new SpyProcessor[] {p.enter(), p.exit(), p.error()}));
        stopAgent();
        assertCallsUnchanged(probes(null, p -> new SpyProcessor[] {fault, p.exit(), p.error()}));
        stopAgent();
        assertCallsUnchanged(probes(null, p -> new SpyProcessor[] {p.enter(), thenFaulty(p.exit(), fault), p.error()}));
        stopAgent();
        assertCallsUnchanged(probes(null, p -> new SpyProcessor[] {p.enter(), p.exit(), fault}));
    }

    @Test
    public void processorsThatThrowLeaveTheCallsUnchanged() throws Exception {
        assertFaultsHarmless(THROWS);
    }

    @Test
    public void processorsThatReturnNullLeaveTheCallsUnchanged() throws Exception {
        assertFaultsHarmless(RETURNS_NULL);
    }

    /** An interceptor whose {@code executors} is not a Map. */
    @SuppressWarnings("unused")
    private static final class OddInterceptor {
        private final Object executors = "not a map";
    }

    /** Runs the enter and exit processors on these values, with a key handed off by an outer Span. */
    private TraceRecord resumeWith(Object interceptor, Object method) throws Exception {
        final AsyncProbes probes = f.module(AsyncModule.class).probes;
        final Object key = new Object();
        traced(() -> {
            f.agent().getTracerLib().handOffContext(key);
            return null;
        });
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(AsyncProbes.THIS, interceptor);
        rec.put(AsyncProbes.INVOCATION, key);
        rec.put(AsyncProbes.METHOD, method);
        int before = spans("async").size();
        onWorker(() -> f.run("ASYNC_RUN", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN));
        assertNull(onWorker(probes.resumed::get));
        List<TraceRecord> spans = spans("async");
        assertEquals(before + 1, spans.size());
        return spans.get(before);
    }

    @Test
    public void unexpectedTypesGiveASpanWithTheAttributesThatAreLeft() throws Exception {
        start();
        Object method = String.class.getMethod("length");

        TraceRecord noMethod = resumeWith(new OddInterceptor(), "not a method");
        assertNull(attr(noMethod, "code.function.name"));
        assertEquals("adhoc", attr(noMethod, "executor.name"));

        TraceRecord noMap = resumeWith(new OddInterceptor(), method);
        assertEquals("String.length", attr(noMap, "code.function.name"));
        assertEquals("adhoc", attr(noMap, "executor.name"));

        TraceRecord noInterceptor = resumeWith(null, method);
        assertEquals("adhoc", attr(noInterceptor, "executor.name"));
        assertNotNull(attr(noInterceptor, "async.queue.wait"));
    }

    @Test
    public void aNullInvocationBeginsNoSpan() throws Exception {
        start();
        AsyncProbes probes = f.module(AsyncModule.class).probes;

        onWorker(() -> f.run("ASYNC_SUBMIT", new HashMap<String, Object>(), SpyLib.ON_ENTER));
        onWorker(() -> f.run("ASYNC_RUN", new HashMap<String, Object>(), SpyLib.ON_ENTER, SpyLib.ON_ERROR));

        assertEquals(0, spans("async").size());
        assertNull(onWorker(probes.resumed::get));
    }
}
