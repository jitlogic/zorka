package com.jitlogic.zorka.instrument.messaging.kafka;

import com.jitlogic.zorka.core.dyn.DynImpl;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

public class KafkaHeadersCarrierUnitTest {

    private final List<String> warnings = new ArrayList<String>();
    private final KafkaHeadersCarrier carrier = new KafkaHeadersCarrier(new DynImpl(warnings::add));

    @Test
    public void setAddsAUtf8HeaderThatGetReadsBack() {
        RecordHeaders h = new RecordHeaders();

        carrier.set(h, "traceparent", "00-abc-def-01");

        assertEquals(Collections.singletonList("00-abc-def-01"), h.all("traceparent"));
        assertEquals("00-abc-def-01", carrier.get(h, "traceparent"));
    }

    @Test
    public void getReadsTheLastValueAndNullForAnAbsentHeaderOrValue() {
        RecordHeaders h = new RecordHeaders();
        h.add("b3", "first".getBytes(StandardCharsets.UTF_8));
        h.add("b3", "zażółć".getBytes(StandardCharsets.UTF_8));
        h.add("tracestate", null);

        assertEquals("zażółć", carrier.get(h, "b3"));
        assertNull(carrier.get(h, "traceparent"));
        assertNull(carrier.get(h, "tracestate"));
        assertNull(carrier.get(h, "B3"));
    }

    @Test
    public void setAppendsToAHeaderTheApplicationHolds() {
        RecordHeaders h = new RecordHeaders();
        h.add("tracestate", "app=1".getBytes(StandardCharsets.UTF_8));

        carrier.set(h, "tracestate", "zorka=2");

        assertEquals(Arrays.asList("app=1", "zorka=2"), h.all("tracestate"));
    }

    @Test
    public void theExceptionOfReadOnlyHeadersReachesTheCallerWithoutAWarning() {
        RecordHeaders h = new RecordHeaders();
        h.setReadOnly();
        try {
            carrier.set(h, "traceparent", "x");
            fail("set on read-only headers");
        } catch (IllegalStateException e) {
            assertEquals("RecordHeaders has been closed.", e.getMessage());
        }
        assertEquals(1, h.writes);
        assertEquals(Collections.emptyList(), warnings);
        assertNull(carrier.get(h, "traceparent"));
    }

    @Test
    public void aCarrierThatIsNotHeadersGivesNothing() {
        assertNull(carrier.get(new Object(), "traceparent"));
        assertNull(carrier.get(null, "traceparent"));
    }
}
