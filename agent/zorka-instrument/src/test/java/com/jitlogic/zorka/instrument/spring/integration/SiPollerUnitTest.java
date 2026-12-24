package com.jitlogic.zorka.instrument.spring.integration;

import com.jitlogic.zorka.instrument.test.support.SpanContexts;

import org.junit.Test;
import org.springframework.messaging.Message;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** Polls: a trace per poll that found a message or failed, and a count of all that did not fail. */
public class SiPollerUnitTest extends SiTestBase {

    private static final String EMPTY = "integration.poll.count[files,empty]";
    private static final String MESSAGES = "integration.poll.count[files,messages]";

    @Test
    public void aPollWithAMessageIsATrace() {
        start();
        Message<?> m = message();
        assertSame(m, poll("files", () -> m, () -> handle("upper", NOTHING)));

        assertEquals(2, spans().size());
        assertEquals("inbound-channel-adapter", attr(span("files"), TYPE));
        assertNull(ctx(span("files")).getParentIdHex());
        SpanContexts.assertChild(span("files"), span("upper"));
        assertEquals(1, metric(MESSAGES));
        assertEquals(0, metric(EMPTY));
    }

    @Test
    public void anEmptyPollIsOnlyCounted() {
        start();
        assertNull(poll("files", () -> null, NOTHING));
        assertNull(poll("files", () -> null, NOTHING));

        assertEquals(0, spans().size());
        assertEquals(2, metric(EMPTY));
        assertEquals(0, metric(MESSAGES));
    }

    @Test
    public void aFailedPollIsATraceAndNotCounted() {
        start();
        RuntimeException e = new IllegalStateException(new ArithmeticException());
        assertThrows(e, () -> poll("files", failing(e), NOTHING));

        assertTrue(isError(span("files")));
        assertEquals("java.lang.ArithmeticException", attr(span("files"), "error.type"));
        assertEquals(0, metric("integration.poll.count[]"));
    }

    @Test
    public void theMinimumTraceTimeAppliesToPollsWithMessages() {
        start("tracer.min.trace.time", "60000");
        poll("files", () -> message(), NOTHING);

        assertEquals(0, spans().size());
        assertEquals(1, metric(MESSAGES));
    }

    @Test
    public void withTheTracerOffPollsAreCounted() {
        start("tracer", "no");
        poll("files", () -> null, NOTHING);
        poll("files", () -> message(), NOTHING);

        assertEquals(1, metric(EMPTY));
        assertEquals(1, metric(MESSAGES));
    }
}
