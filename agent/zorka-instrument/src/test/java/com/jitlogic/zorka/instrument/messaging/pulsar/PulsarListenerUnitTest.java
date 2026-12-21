package com.jitlogic.zorka.instrument.messaging.pulsar;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** {@code PULSAR_LISTENER} and the Spring Pulsar listener Probes of both namespaces through the fakes (AC 5). */
public class PulsarListenerUnitTest extends PulsarTestBase {

    private static final String KEY = "[pulsar,process," + TOPIC + ",billing]";

    @Before
    public void startAgent() {
        start();
    }

    private Map<String, Object> listen(String listener, Object... more) {
        Map<String, Object> o = opts(more);
        o.put("listener", listener);
        o.put("properties", props("traceparent", "00-" + T + "-" + S + "-01"));
        return run("listen", o);
    }

    private void assertProcessRoot(TraceRecord root) {
        assertEquals("messaging", name(root.getMarker().getTraceId()));
        assertEquals("process", attr(root, "messaging.operation.type"));
        assertEquals(TOPIC, attr(root, "messaging.destination.name"));
        assertEquals("1", attr(root, "messaging.destination.partition.id"));
        assertEquals("billing", attr(root, "messaging.consumer.group.name"));
        assertEquals("CONSUMER", attr(root, "span.kind"));
        assertEquals(T, ctx(root).getTraceIdHex());
        assertEquals(Long.parseUnsignedLong(S, 16), ctx(root).getParentId());
    }

    @Test
    public void aThreeArgumentCallNestedInATwoArgumentOneIsOneTraceParentedFromTheMessage() {
        Map<String, Object> r = listen("spring");

        assertEquals(Collections.singletonList("m0"), r.get("received"));
        TraceRecord root = only("process");
        assertProcessRoot(root);
        assertEquals("7:0:-1", attr(root, "messaging.message.id"));
        assertFalse(isError(root));
        assertEquals(1L, zabbix("messaging.consumed.count" + KEY));
        assertEquals(1L, zabbix("messaging.process.calls" + KEY));
        assertNoSpyErrors();
    }

    @Test
    public void aClientListenerCallIsAProcessRoot() {
        listen("client");

        assertProcessRoot(only("process"));
        assertEquals(1L, zabbix("messaging.consumed.count" + KEY));
    }

    @Test
    public void theApacheSuccessorListenerIsAProcessRoot() {
        listen("apache");

        assertProcessRoot(only("process"));
        assertEquals(1L, zabbix("messaging.process.calls" + KEY));
    }

    @Test
    public void aBatchOfTwentyIsOneTraceWithSixteenLinksAndFourDropped() {
        for (String listener : new String[]{"batch", "batchApache"}) {
            out.clear();
            Map<String, Object> o = opts("listener", listener, "count", 20, "traceIdPerMessage", T);
            Map<String, Object> r = run("listen", o);

            assertEquals(20, ((java.util.List<?>) r.get("received")).size());
            TraceRecord root = only("process");
            assertEquals(20, attr(root, "messaging.batch.message_count"));
            assertEquals(0L, ctx(root).getParentId());
            assertEquals(TOPIC, attr(root, "messaging.destination.name"));
            String links = (String) attr(root, "zorka.links");
            assertEquals(links, 16, links.split(" ").length);
            assertTrue(links, links.startsWith(T + "-0000000000000001"));
            assertEquals(4L, ((Number) attr(root, "zorka.links.dropped")).longValue());
        }
        assertEquals(40L, zabbix("messaging.consumed.count" + KEY));
        assertEquals(2L, zabbix("messaging.process.calls" + KEY));
    }

    @Test
    public void aFailingListenerMarksTheRootWithTheExceptionClass() {
        Map<String, Object> r = listen("spring", "fail", true);

        assertEquals(IllegalArgumentException.class.getName(), r.get("thrown"));
        TraceRecord root = only("process");
        assertTrue(isError(root));
        assertEquals(IllegalArgumentException.class.getName(), attr(root, "error.type"));
        assertEquals(1L, zabbix("messaging.process.errors" + KEY));
        assertEquals(Arrays.asList("m0"), r.get("received"));
    }
}
