package com.jitlogic.zorka.instrument.spring.integration;

import com.jitlogic.zorka.instrument.test.support.SpanContexts;

import org.junit.Test;
import org.springframework.integration.MessageTimeoutException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Calls of a messaging gateway interface: one Span each, with the method, and the reply timeout. */
public class SiGatewayUnitTest extends SiTestBase {

    private static final String FUNCTION = "code.function.name";
    private static final String TIMEOUTS = "integration.gateway.count[orderGateway]";

    @Test
    public void aCallIsOneSpanWithItsMethod() {
        start();
        assertEquals("ok", invoke("process", () -> {
            handle("upper", NOTHING);
            return "ok";
        }));

        assertEquals("no Span of the nested gateway", 2, spans().size());
        assertEquals("gateway", attr(span("orderGateway"), TYPE));
        assertEquals("com.example.siapp.OrderGateway.process", attr(span("orderGateway"), FUNCTION));
        assertFalse(isError(span("orderGateway")));
        SpanContexts.assertChild(span("orderGateway"), span("upper"));
        assertEquals(0, metric(TIMEOUTS));
    }

    @Test
    public void anInheritedMethodIsNamedByTheGatewayInterface() {
        start();
        invoke("cancel", () -> "ok");

        assertEquals("com.example.siapp.OrderGateway.cancel", attr(span("orderGateway"), FUNCTION));
    }

    @Test
    public void methodsOfObjectAreNoCalls() {
        start();
        assertEquals("text", invoke("toString", () -> "text"));

        assertEquals(0, spans().size());
    }

    @Test
    public void aVoidMethodHasNoTimeout() {
        start();
        assertNull(invoke("submit", () -> null));

        assertFalse(isError(span("orderGateway")));
        assertEquals(0, metric(TIMEOUTS));
    }

    @Test
    public void noReplyIsATimeout() {
        start();
        assertNull(invoke("process", () -> null));

        assertTrue(isError(span("orderGateway")));
        assertEquals("reply_timeout", attr(span("orderGateway"), "error.type"));
        assertEquals(1, metric(TIMEOUTS));
    }

    @Test
    public void aWrappedTimeoutExceptionIsATimeout() {
        start();
        RuntimeException e = new IllegalStateException(new RuntimeException(new MessageTimeoutException("late")));
        assertThrows(e, () -> invoke("submit", failing(e)));

        assertTrue(isError(span("orderGateway")));
        assertEquals("reply_timeout", attr(span("orderGateway"), "error.type"));
        assertEquals(1, metric(TIMEOUTS));
    }

    @Test
    public void anotherErrorIsNoTimeout() {
        start();
        RuntimeException e = new IllegalStateException(new ArithmeticException());
        assertThrows(e, () -> invoke("process", failing(e)));

        assertTrue(isError(span("orderGateway")));
        assertEquals("java.lang.ArithmeticException", attr(span("orderGateway"), "error.type"));
        assertEquals(0, metric(TIMEOUTS));
    }

    @Test
    public void withTheTracerOffTimeoutsAreCountedOnce() {
        start("tracer", "no");
        assertNull(invoke("process", () -> null));

        assertEquals(1, metric(TIMEOUTS));
        assertEquals(1, metric("integration.gateway.count[]"));
    }
}
