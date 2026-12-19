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

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.*;
import com.jitlogic.zorka.core.test.spy.support.AsyncSpanFixture;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.instantiate;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/**
 * Base of the Async Span tests that go through real Probes of {@link AsyncSpanFixture}: a capturing output, the
 * Probes, and helpers. Has no tests of its own.
 */
public abstract class AsyncSpanTestBase extends ZorkaFixture {

    protected static final long MS = 1000000L;
    protected static final String FIX = AsyncSpanFixture.class.getName();

    protected final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());
    protected Object fx;
    private long savedMinTraceTime;

    public AsyncSpanTestBase() {
        configProperties.setProperty("tracer", "yes");
    }

    protected ZorkaSubmitter<SymbolicRecord> capture() {
        return new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                return out.add((TraceRecord) obj);
            }
        };
    }

    @Before
    public void setUpAsyncFixture() throws Exception {
        savedMinTraceTime = TraceMarker.getMinTraceTime();
        TraceMarker.setMinTraceTime(50 * MS);

        tracer.output(capture());
        tracer.include(spy.byMethod(FIX, "inSpan*"));

        probe("inSpan", tracer.begin("P"));
        probe("inSpanKept", tracer.begin("P", 0));
        probe("inSpanLong", tracer.begin("P", 10000));
        spy.add(spy.instance("inSpanDirect")
                .onEnter(spy.fetchArg("KEY", 1), tracer.begin("P", 0),
                        (com.jitlogic.zorka.api.SpyProcessor) rec -> {
                            tracer.asyncSpanBegin("direct", rec.get("KEY"));
                            return rec;
                        })
                .include(spy.byMethod(FIX, "inSpanDirect")));
        spy.add(spy.instance("root").onEnter(spy.fetchArg("KEY", 1), tracer.asyncBegin("rootspan", "KEY"))
                .include(spy.byMethod(FIX, "root")));
        spy.add(spy.instance("attr").onEnter(spy.fetchArg("KEY", 1), spy.fetchArg("V", 2),
                tracer.asyncAttr("KEY", "myattr", "V")).include(spy.byMethod(FIX, "attr")));
        spy.add(spy.instance("end").onEnter(spy.fetchArg("KEY", 1), spy.fetchArg("ERR", 2),
                tracer.asyncEnd("KEY", "ERR")).include(spy.byMethod(FIX, "end")));

        fx = instantiate(agentInstance.getClassTransformer(), FIX);
    }

    private void probe(String method, com.jitlogic.zorka.api.SpyProcessor begin) {
        spy.add(spy.instance(method)
                .onEnter(spy.fetchArg("KEY", 1), begin, tracer.asyncBegin("async", "KEY"))
                .include(spy.byMethod(FIX, method)));
    }

    @After
    public void tearDownAsyncFixture() {
        TraceMarker.setMinTraceTime(savedMinTraceTime);
    }

    /** Runs the call on a thread of its own and waits for it. */
    protected void onThread(final String method, final Object... args) throws Exception {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Object r = invoke(fx, method, args);
                    if (r instanceof Throwable) {
                        throw new AssertionError("" + r, (Throwable) r);
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });
        t.start();
        t.join(10000);
        assertFalse(t.isAlive());
    }

    protected String name(int symbol) {
        return symbols.symbolName(symbol);
    }

    protected static long count(int counter) {
        return AgentDiagnostics.get(counter);
    }
}
