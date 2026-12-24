package com.jitlogic.zorka.instrument.spring.integration;

import com.jitlogic.zorka.instrument.test.support.SpanContexts;

import org.junit.Test;
import org.springframework.integration.MessageTimeoutException;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHeaders;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** Message-driven adapters and inbound gateways: a Root Span outside a trace, and the reply timeout. */
public class SiInboundUnitTest extends SiTestBase {

    private static final String TRACE_ID = "0af7651916cd43dd8448eb211c80319c";
    private static final String PARENT_ID = "b7ad6b7169203331";
    private static final String TRACEPARENT = "00-" + TRACE_ID + "-" + PARENT_ID + "-01";
    private static final String TIMEOUTS = "integration.gateway.count[jms.in]";

    /** {@code message}, counting the reads of its headers. */
    private static Message<Object> counted(Message<Object> message, AtomicInteger reads) {
        return new Message<Object>() {
            @Override
            public Object getPayload() {
                return message.getPayload();
            }

            @Override
            public MessageHeaders getHeaders() {
                reads.incrementAndGet();
                return message.getHeaders();
            }
        };
    }

    private void assertContinues(String endpoint) {
        assertEquals(TRACE_ID, ctx(span(endpoint)).getTraceIdHex());
        assertEquals(PARENT_ID, ctx(span(endpoint)).getParentIdHex());
    }

    // ---- message-driven adapters ----

    @Test
    public void aProducedMessageIsTheRootOfItsHandlers() {
        start();
        produce("in", message(), () -> handle("record", NOTHING));

        assertEquals(2, spans().size());
        assertEquals("message-producer", attr(span("in"), TYPE));
        assertNull(ctx(span("in")).getParentIdHex());
        SpanContexts.assertChild(span("in"), span("record"));
    }

    @Test
    public void messagesWithoutAContextStartTheirOwnTraces() {
        start();
        produce("in1", message(), NOTHING);
        produce("in2", message(), NOTHING);

        assertNotEquals(ctx(span("in1")).getTraceIdHex(), ctx(span("in2")).getTraceIdHex());
    }

    @Test
    public void theContextOfTheMessageIsContinued() {
        start();
        produce("text", message("traceparent", TRACEPARENT), NOTHING);
        produce("bytes", message("traceparent", TRACEPARENT.getBytes(StandardCharsets.UTF_8)), NOTHING);
        produce("object", message("traceparent", new StringBuilder(TRACEPARENT)), NOTHING);

        assertContinues("text");
        assertContinues("bytes");
        assertContinues("object");
    }

    @Test
    public void insideATraceTheHandlersAreChildrenOfItsSpan() {
        start();
        outer(() -> produce("in", message("traceparent", TRACEPARENT), () -> handle("record", NOTHING)));
        outer(() -> exchange("sendAndReceive", "jms.in", message("traceparent", TRACEPARENT), () -> {
            handle("reply", NOTHING);
            return "ok";
        }));

        assertEquals(2, spans().size());
        SpanContexts.assertChild(spans("http").get(0), span("record"));
        SpanContexts.assertChild(spans("http").get(1), span("reply"));
    }

    @Test
    public void aFailedFlowIsAnErrorOfTheInboundSpan() {
        start();
        RuntimeException e = new IllegalStateException(new ArithmeticException());
        assertThrows(e, () -> produce("in", message(), () -> {
            throw e;
        }));

        assertTrue(isError(span("in")));
        assertEquals("java.lang.ArithmeticException", attr(span("in"), "error.type"));
    }

    // ---- inbound gateways ----

    @Test
    public void everyMethodOfAnInboundGatewayIsOneRootSpan() {
        start();
        Object reply = message();
        exchange("send", "g1", message("traceparent", TRACEPARENT), () -> null);
        assertSame(reply, exchange("sendAndReceive", "g2", message("traceparent", TRACEPARENT), () -> reply));
        assertSame(reply, exchange("sendAndReceiveMessage", "g3", message("traceparent", TRACEPARENT), () -> reply));

        assertEquals(3, spans().size());
        for (String g : new String[]{"g1", "g2", "g3"}) {
            assertContinues(g);
            assertEquals("jms:inbound-gateway", attr(span(g), TYPE));
            assertFalse(g, isError(span(g)));
            assertEquals(g, 0, metric("integration.gateway.count[" + g + "]"));
        }
    }

    @Test
    public void aRequestThatIsNoMessageHasNoContext() {
        start();
        exchange("sendAndReceive", "jms.in", "payload", () -> "ok");

        assertNotNull(ctx(span("jms.in")).getTraceIdHex());
        assertNull(ctx(span("jms.in")).getParentIdHex());
    }

    @Test
    public void noReplyIsATimeout() {
        start();
        assertNull(exchange("sendAndReceive", "jms.in", "payload", () -> null));

        assertTrue(isError(span("jms.in")));
        assertEquals("reply_timeout", attr(span("jms.in"), "error.type"));
        assertEquals(1, metric(TIMEOUTS));
    }

    @Test
    public void aWrappedTimeoutExceptionIsATimeout() {
        start();
        RuntimeException e = new IllegalStateException(new MessageTimeoutException("late"));
        assertThrows(e, () -> exchange("sendAndReceiveMessage", "jms.in", "payload", failing(e)));

        assertEquals("reply_timeout", attr(span("jms.in"), "error.type"));
        assertEquals(1, metric(TIMEOUTS));
    }

    @Test
    public void anotherErrorIsNoTimeout() {
        start();
        RuntimeException e = new IllegalStateException();
        assertThrows(e, () -> exchange("sendAndReceive", "jms.in", "payload", failing(e)));

        assertTrue(isError(span("jms.in")));
        assertEquals("java.lang.IllegalStateException", attr(span("jms.in"), "error.type"));
        assertEquals(0, metric(TIMEOUTS));
    }

    @Test
    public void aTimeoutInsideATraceMarksTheEnclosingSpan() {
        start();
        outer(() -> handle("listener", () -> exchange("sendAndReceive", "jms.in", "payload", () -> null)));

        assertEquals(1, spans().size());
        assertTrue(isError(span("listener")));
        assertEquals("reply_timeout", attr(span("listener"), "error.type"));
        assertEquals(1, metric(TIMEOUTS));
    }

    @Test
    public void anotherErrorInsideATraceIsLeftToTheEnclosingSpan() {
        start();
        handle("listener", () -> {
            RuntimeException e = new IllegalStateException();
            assertThrows(e, () -> exchange("sendAndReceive", "jms.in", "payload", failing(e)));
        });

        assertFalse(isError(span("listener")));
        assertNull(attr(span("listener"), "error.type"));
    }

    // ---- without distributed tracing, the default ----

    @Test
    public void withoutDistributedTracingNoHeaderIsRead() {
        start("tracer.distributed", "no");
        AtomicInteger reads = new AtomicInteger();
        Message<Object> m = counted(message("traceparent", TRACEPARENT), reads);
        produce("in", m, () -> handle("record", NOTHING));
        exchange("sendAndReceive", "jms.in", m, () -> "ok");

        assertEquals(3, spans().size());
        for (String s : new String[]{"in", "record", "jms.in"}) {
            assertNull(s, ctx(span(s)));
        }
        assertEquals(0, reads.get());
    }

    @Test
    public void withTheTracerOffTimeoutsAreCounted() {
        start("tracer", "no");
        assertNull(exchange("sendAndReceive", "jms.in", "payload", () -> null));
        produce("in", message(), NOTHING);

        assertEquals(0, spans().size());
        assertEquals(1, metric(TIMEOUTS));
        assertFalse(f.sdefs().containsKey("SI_INBOUND"));
    }
}
