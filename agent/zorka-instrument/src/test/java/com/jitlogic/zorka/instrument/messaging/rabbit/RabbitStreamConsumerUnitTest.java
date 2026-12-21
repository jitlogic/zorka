package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * {@code RABBIT_STREAM_DELIVER} over the coordinator fake (acceptance item 5): a consumer root per dispatched
 * message for each of the five dispatch methods of the client versions, parented to the context in the message's
 * application properties, with the tracker's stream as destination.
 */
public class RabbitStreamConsumerUnitTest extends RabbitStreamTestBase {

    private static final String PRESET = "00-" + T + "-" + S + "-01";
    private static final List<String> VERSIONS = Arrays.asList("0.8", "0.14", "0.15", "0.23", "1.12");
    private static final List<String> METHODS = Arrays.asList("lambda$new$3", "lambda$new$3", "lambda$new$2",
        "lambda$new$2", "lambda$messageListener$2");

    @Test
    public void everyDispatchMethodIsARootParentedToTheMessageContextWithTheTrackersStream() {
        for (int v = 0; v < VERSIONS.size(); v++) {
            String version = VERSIONS.get(v);
            out.clear();
            Map<String, Object> r = consume(opts("version", version, "id", 1, "traceparent", PRESET, "messageId", "m"));

            assertEquals(version, 1, r.get("delivered"));
            assertEquals(version, Collections.singletonList("s1"), r.get("streams"));
            TraceRecord root = onlySpan("process");
            assertEquals(version, METHODS.get(v), name(root.getMethodId()));
            assertEquals(version, "process", attr(root, "messaging.operation.name"));
            assertEquals(version, "rabbitmq-stream", attr(root, "network.protocol.name"));
            assertNull(version, attr(root, "network.protocol.version"));
            assertEquals(version, "s1", attr(root, "messaging.destination.name"));
            assertEquals(version, "m-0", attr(root, "messaging.message.id"));
            assertEquals(version, T, ctx(root).getTraceIdHex());
            assertEquals(version, S, Long.toHexString(ctx(root).getParentId()));
            assertFalse(version, isError(root));
        }
        Map<String, Long> consumed = series(CONSUMED);
        assertEquals(Collections.singletonMap("[rabbitmq, process, s1, null]", 5L), consumed);
        assertEquals(Collections.singletonMap("[rabbitmq, process, s1, null]", 5L), series(PROCESS));
    }

    @Test
    public void theSubscriptionIdIsReadAsAnUnsignedByte() {
        java.util.List<String> streams = new java.util.ArrayList<String>();
        for (int i = 0; i < 201; i++) {
            streams.add(i == 200 ? "high" : "s" + i);
        }
        Map<String, Object> r = consume(opts("streams", streams, "id", 200));

        assertEquals(Collections.singletonList("high"), r.get("streams"));
        assertEquals("high", attr(onlySpan("process"), "messaging.destination.name"));
    }

    @Test
    public void anUnresolvableTrackerStillGivesARootWithoutDestination() {
        for (Map<String, Object> o : Arrays.asList(
            opts("id", 17),
            opts("streams", Arrays.asList("s0", null), "id", 1),
            opts("streams", null))) {
            out.clear();
            Map<String, Object> r = consume(o);

            assertEquals(o.toString(), Collections.emptyList(), r.get("thrown"));
            assertEquals(o.toString(), 0, r.get("delivered"));
            TraceRecord root = onlySpan("process");
            assertNull(o.toString(), attr(root, "messaging.destination.name"));
            assertFalse(o.toString(), isError(root));
        }
        assertEquals(Collections.singletonMap("[rabbitmq, process, null, null]", 3L), series(CONSUMED));
    }

    @Test
    public void aMessageWithoutApplicationPropertiesIsARootWithoutParent() {
        consume(opts("noProps", true));

        TraceRecord root = onlySpan("process");
        assertEquals("s1", attr(root, "messaging.destination.name"));
        assertNull(attr(root, "messaging.message.id"));
        assertTrue(ctx(root).getParentId() == 0 || !T.equals(ctx(root).getTraceIdHex()));
    }

    @Test
    public void aHandlerThatThrowsMakesAnErrorRoot() {
        Map<String, Object> r = consume(opts("fails", true));

        assertEquals("the handler's exception reaches the caller", Collections.singletonList(
            "java.lang.IllegalStateException"), r.get("thrown"));
        TraceRecord root = onlySpan("process");
        assertTrue(isError(root));
        assertEquals("java.lang.IllegalStateException", attr(root, "error.type"));
        assertEquals(Collections.singletonMap("[rabbitmq, process, s1, null] java.lang.IllegalStateException", 1L),
            series(PROCESS));
    }
}
