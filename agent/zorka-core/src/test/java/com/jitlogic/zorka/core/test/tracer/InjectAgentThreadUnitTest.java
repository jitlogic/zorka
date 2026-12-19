package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.util.AgentThread;
import com.jitlogic.zorka.core.test.spy.support.MapCarrierAccess;
import com.jitlogic.zorka.core.test.spy.support.TraceHeadersFixture;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.jitlogic.zorka.core.spy.TracerLib.*;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.instantiate;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/**
 * Calls made on an {@code AgentThread} are dropped at {@code MainSubmitter}: no Span, no Probe submission, no
 * header written. The same Probe on a plain thread traces and writes the carrier.
 */
public class InjectAgentThreadUnitTest extends ZorkaFixture {

    private static final String FIX = TraceHeadersFixture.class.getName();

    private final List<TraceRecord> out = new ArrayList<TraceRecord>();
    private final AtomicInteger probeRuns = new AtomicInteger();
    private Object fx;
    private long savedMinTraceTime;

    public InjectAgentThreadUnitTest() {
        configProperties.setProperty("tracer", "yes");
        configProperties.setProperty("tracer.distributed", "no");
    }

    @Before
    public void setUpFixtureClass() throws Exception {
        savedMinTraceTime = TraceMarker.getMinTraceTime();
        TraceMarker.setMinTraceTime(0);
        tracer.output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                synchronized (out) {
                    out.add((TraceRecord) obj);
                    out.notifyAll();
                }
                return true;
            }
        });
        tracer.include(spy.byMethod(FIX, "*"));
        final DTraceContext parent = new DTraceContext(0x0af7651916cd43ddL, 0x8448eb211c80319cL, 0,
                0x2222222222222222L, 1L, DFM_W3C | F_SAMPLE);
        spy.add(spy.instance("call").onEnter(spy.fetchArg("C", 1), tracer.begin("http", 0),
                (SpyProcessor) rec -> {
                    probeRuns.incrementAndGet();
                    return rec;
                },
                (SpyProcessor) rec -> {
                    rec.put("DTRACE", parent);
                    return rec;
                },
                tracer.injectContext(DFK_CLIENT, "C", new MapCarrierAccess()))
                .include(spy.byMethod(FIX, "call")));
        fx = instantiate(agentInstance.getClassTransformer(), FIX);
    }

    @After
    public void restore() {
        TraceMarker.setMinTraceTime(savedMinTraceTime);
    }

    private List<TraceRecord> records() {
        synchronized (out) {
            return new ArrayList<TraceRecord>(out);
        }
    }

    private void callOnAgentThread(final Map<String, String> carrier) throws Exception {
        final AtomicReference<Throwable> failure = new AtomicReference<Throwable>();
        Thread t = new AgentThread(new Runnable() {
            public void run() {
                try {
                    invoke(fx, "call", carrier);
                } catch (Throwable e) {
                    failure.set(e);
                }
            }
        }, "agent-thread-call");
        t.start();
        t.join(10000);
        assertNull(String.valueOf(failure.get()), failure.get());
    }

    @Test(timeout = 20000)
    public void callOnAnAgentThreadMakesNoSpanNoSubmissionAndLeavesTheCarrier() throws Exception {
        Map<String, String> carrier = new HashMap<String, String>();

        callOnAgentThread(carrier);

        assertEquals(0, probeRuns.get());
        assertTrue(carrier.toString(), carrier.isEmpty());
        assertTrue(records().isEmpty());
    }

    @Test(timeout = 20000)
    public void callOnAPlainThreadMakesASpanAndWritesTheCarrier() throws Exception {
        Map<String, String> carrier = new HashMap<String, String>();

        callOnAgentThread(new HashMap<String, String>()); // first: dropped
        invoke(fx, "call", carrier);                      // then: traced

        List<TraceRecord> recs = records();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (recs.size() < 1 && System.nanoTime() < deadline) {
            Thread.sleep(20);
            recs = records();
        }
        assertEquals("exactly one Span overall", 1, recs.size());
        assertEquals(1, probeRuns.get());
        assertNotNull(carrier.toString(), carrier.get("traceparent"));
        assertTrue(carrier.get("traceparent").startsWith("00-0af7651916cd43dd8448eb211c80319c-"));
    }
}
