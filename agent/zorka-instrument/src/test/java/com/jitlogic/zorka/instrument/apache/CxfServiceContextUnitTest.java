package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.instrument.apache.fake.FakeCxfMessage;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.NestedCalls;
import com.jitlogic.zorka.instrument.test.support.SpanContexts;
import org.apache.cxf.binding.soap.SoapMessage;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/**
 * The trace contexts of the server Spans of {@code apache/cxf}: each stays in the Trace of the Span around it, the
 * {@code http} Span of the request on a servlet container.
 */
public class CxfServiceContextUnitTest {

    private static final String[] PROBES = {"CXF_SOAP_SERVICE", "CXF_REST_SERVICE"};

    private InstrumentFixture f;
    private NestedCalls calls;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private void start(boolean dtrace, String... props) {
        if (f != null) {
            f.close();
        }
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).dtrace(dtrace).modules("apache/cxf");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        SpyLib spy = f.agent().getSpyLib();
        TracerLib tracer = f.agent().getTracerLib();
        spy.add(spy.instrument("REQUEST")
            .onEnter(tracer.begin("http", 0), tracer.injectContext(Tracer.DFK_SERVER, null, null))
            .include(spy.byMethod("com.example.fake.Servlet", "service")));
        calls = new NestedCalls(f);
    }

    /** A server message the given Probe begins its Span for. */
    private static FakeCxfMessage message(String probe) {
        Map<String, Object> in = new HashMap<String, Object>();
        in.put("org.apache.cxf.request.method", "POST");
        if ("CXF_SOAP_SERVICE".equals(probe)) {
            return new SoapMessage().in(in);
        }
        FakeCxfMessage msg = new FakeCxfMessage().in(in);
        msg.put("org.apache.cxf.request.method", "POST");
        return msg;
    }

    private void service(String probe) throws Throwable {
        service(probe, null);
    }

    private void service(String probe, NestedCalls.Body body) throws Throwable {
        calls.call(probe, "org.apache.cxf.transport.ChainInitiationObserver", "onMessage",
            new Object[]{null, message(probe)}, body);
    }

    private void request(NestedCalls.Body body) throws Throwable {
        calls.call("REQUEST", "com.example.fake.Servlet", "service", new Object[]{null}, body);
    }

    private NestedCalls.Span span(String sdef) {
        for (NestedCalls.Span s : calls.spans()) {
            if (s.sdef.equals(sdef)) {
                return s;
            }
        }
        throw new AssertionError("no Span of " + sdef + " in " + calls.spans());
    }

    private LTraceHandler handler() {
        return ((LTracer) f.agent().getTracer()).getLtHandler();
    }

    private static void assertServerKind(NestedCalls.Span s) {
        assertEquals(s.toString(), "SERVER", s.attrs.get("span.kind"));
        assertEquals(s.toString(), Tracer.DFK_SERVER, s.context.getFlags() & TracerLib.DFK_MASK);
    }

    @Test
    public void aServiceSpanIsAServerChildOfTheRequestSpan() throws Throwable {
        for (String probe : PROBES) {
            start(true);

            request(() -> {
                service(probe);
                return null;
            });

            SpanContexts.assertChild(span("REQUEST").context, span(probe).context);
            assertServerKind(span(probe));
        }
    }

    @Test
    public void aServiceSpanOutsideAnySpanIsARoot() throws Throwable {
        for (String probe : PROBES) {
            start(true);

            service(probe);

            assertNotNull(probe, span(probe).context);
            assertEquals(probe, 0, span(probe).context.getParentId());
            assertServerKind(span(probe));
        }
    }

    @Test
    public void withoutDistributedTracingAServiceSpanHasNoContext() throws Throwable {
        for (String probe : PROBES) {
            start(false);

            request(() -> {
                service(probe);
                return null;
            });

            assertNull(probe, span(probe).context);
            assertEquals(probe, "SERVER", span(probe).attrs.get("span.kind"));
        }
    }

    /** {@code soap.trace} switches the Spans of both Probes. */
    @Test
    public void withSoapTraceOffTheContextOfTheRequestSpanIsLeftAlone() throws Throwable {
        for (String probe : PROBES) {
            start(true, "soap.trace", "no");

            request(() -> {
                DTraceContext before = handler().getDTraceState();
                long spanId = before.getSpanId();
                int flags = before.getFlags();
                service(probe, () -> {
                    // a context made without a Span of its own would leave a span.kind on the call
                    assertNull(probe, handler().realTop().getAttrs());
                    return null;
                });
                assertSame(probe, before, handler().getDTraceState());
                assertEquals(probe, spanId, before.getSpanId());
                assertEquals(probe, flags, before.getFlags());
                return null;
            });

            assertEquals(calls.spans().toString(), 1, calls.spans().size());
        }
    }
}
