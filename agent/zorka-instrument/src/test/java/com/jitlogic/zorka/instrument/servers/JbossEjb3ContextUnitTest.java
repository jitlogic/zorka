package com.jitlogic.zorka.instrument.servers;

import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.NestedCalls;
import com.jitlogic.zorka.instrument.test.support.SpanContexts;
import org.junit.After;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/** The trace context of the {@code JBOSS_EJB3} Span: it stays in the Trace of the Span around it and reads none. */
public class JbossEjb3ContextUnitTest {

    private static final String HANDLER =
        "org.jboss.ejb3.proxy.impl.handler.session.SessionProxyInvocationHandlerBase";

    private InstrumentFixture f;
    private NestedCalls calls;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private void start(boolean dtrace) {
        f = InstrumentFixture.builder().tracer(true).dtrace(dtrace).modules("jvm", "servers/jbossejb").start();
        calls = new NestedCalls(f);
    }

    /** {@code invoke(proxy, method, args)} of the session bean proxy. */
    private void ejbCall(Object... args) throws Throwable {
        calls.call("JBOSS_EJB3", HANDLER, "invoke",
            new Object[]{null, new Object(), String.class.getMethod("length"), args}, null);
    }

    private void assertComponentChildOfRequest() {
        NestedCalls.Span ejb = calls.span("JBOSS_EJB3");
        SpanContexts.assertChild(calls.span("REQUEST").context, ejb.context);
        assertEquals("COMPONENT", ejb.attrs.get("span.kind"));
        assertEquals(Tracer.DFK_COMPONENT, ejb.context.getFlags() & TracerLib.DFK_MASK);
    }

    @Test
    public void theEjbSpanIsAComponentChildOfTheSpanAroundIt() throws Throwable {
        start(true);

        calls.request(() -> {
            ejbCall("arg0");
            return null;
        });

        assertComponentChildOfRequest();
    }

    @Test
    public void traceHeadersAmongTheArgumentsOfTheCallAreNotRead() throws Throwable {
        start(true);
        String header = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";

        calls.request(() -> {
            ejbCall(Collections.singletonMap("traceparent", header), header);
            return null;
        });

        assertComponentChildOfRequest();
    }

    @Test
    public void theEjbSpanOutsideAnySpanIsARoot() throws Throwable {
        start(true);

        ejbCall("arg0");

        assertNotNull(calls.span("JBOSS_EJB3").context);
        assertEquals(0, calls.span("JBOSS_EJB3").context.getParentId());
        assertEquals("COMPONENT", calls.span("JBOSS_EJB3").attrs.get("span.kind"));
    }

    @Test
    public void withoutDistributedTracingTheEjbSpanHasNoContextAndNoKind() throws Throwable {
        start(false);

        calls.request(() -> {
            ejbCall("arg0");
            return null;
        });

        assertNull(calls.span("JBOSS_EJB3").context);
        assertNull(calls.span("JBOSS_EJB3").attrs.get("span.kind"));
        assertEquals("ejb", calls.span("JBOSS_EJB3").attrs.get("rpc.system"));
    }
}
