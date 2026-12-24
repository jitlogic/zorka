package com.jitlogic.zorka.instrument.spring.integration;

import com.jitlogic.zorka.instrument.test.support.SpanContexts;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Message handlers: a Span and a call of {@code integration.handler.duration} each. */
public class SiHandlerUnitTest extends SiTestBase {

    @Test
    public void aHandlerIsASpanWithItsNameAndType() {
        start();
        handle("orders", NOTHING);

        assertEquals(1, spans().size());
        assertEquals("service-activator", attr(span("orders"), TYPE));
        assertNull(attr(span("orders"), "error.type"));
        assertFalse(isError(span("orders")));
        assertEquals(1, metric("integration.handler.calls[orders]"));
        assertEquals(0, metric("integration.handler.errors[orders]"));
    }

    @Test
    public void nestedHandlersAreNestedSpans() {
        start();
        handle("a", () -> {
            handle("b", NOTHING);
            handle("c", NOTHING);
        });

        assertEquals(3, spans().size());
        SpanContexts.assertChild(span("a"), span("b"));
        SpanContexts.assertChild(span("a"), span("c"));
    }

    @Test
    public void theErrorTypeIsTheRootCause() {
        start();
        RuntimeException e = new IllegalStateException("wrapped", new RuntimeException(new ArithmeticException()));
        assertThrows(e, () -> handle("orders", () -> {
            throw e;
        }));

        assertTrue(isError(span("orders")));
        assertEquals("java.lang.ArithmeticException", attr(span("orders"), "error.type"));
        assertEquals(1, metric("integration.handler.calls[orders]"));
        assertEquals(1, metric("integration.handler.errors[orders]"));
    }
}
