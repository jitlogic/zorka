package com.jitlogic.zorka.instrument.messaging.kafka;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.SpanContexts;
import org.junit.Test;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class KafkaClientConsumerUnitTest extends KafkaTestBase {

    private static final String[] TWO_TOPICS = {"orders", "payments"};

    @Override
    protected InstrumentFixture.Builder fixture() {
        return super.fixture().catalog(BuiltinModules.catalog(), KafkaTraceTestModule.catalog())
            .modules("messaging/kafka", KafkaTraceTestModule.ID);
    }

    private Map<String, Long> consumedBy(String group) {
        Map<String, Long> m = new TreeMap<String, Long>();
        m.put("[kafka, poll, orders, " + group + "]", 3L);
        m.put("[kafka, poll, payments, " + group + "]", 2L);
        return m;
    }

    /** The {@code http} Span of {@code KafkaTraceTestModule}. */
    private TraceRecord request() {
        synchronized (out) {
            for (TraceRecord r : out) {
                if (r.getMarker() != null && "http".equals(name(r.getMarker().getTraceId()))) {
                    return r;
                }
            }
        }
        throw new AssertionError("no http Span in " + describe(out));
    }

    private void assertPollCounted(String shape, boolean viaLong) {
        Map<String, Object> r = run("poll", shape, "billing", viaLong, TWO_TOPICS, new int[]{3, 2}, null);

        assertEquals(true, r.get("same"));
        assertEquals(5, r.get("count"));
        assertEquals(consumedBy("billing"), series(CONSUMED));
        assertEquals(Collections.singletonMap("[kafka, poll, null, billing]", 1L), series(OPERATION));
        assertEquals("no trace, no receive Span", 0, spans("receive").size());
    }

    @Test
    public void aPollOfTheLegacyConsumerCountsPerTopicWithTheGroup() {
        assertPollCounted("legacy", false);
    }

    @Test
    public void theDeprecatedPollLongCountsAsWell() {
        assertPollCounted("legacy", true);
    }

    @Test
    public void aPollOfTheClassicDelegateCountsPerTopicWithTheGroup() {
        assertPollCounted("classic", false);
    }

    @Test
    public void aPollOfTheAsyncDelegateCountsPerTopicWithTheGroup() {
        assertPollCounted("async", false);
    }

    @Test
    public void aPollOfAReplyTopicCountsItUnderTheTemporaryLabel() {
        replyTopics().register("payments");

        run("poll", "classic", "billing", false, TWO_TOPICS, new int[]{3, 2}, null);

        Map<String, Long> expected = new TreeMap<String, Long>();
        expected.put("[kafka, poll, orders, billing]", 3L);
        expected.put("[kafka, poll, (temporary), billing]", 2L);
        assertEquals(expected, series(CONSUMED));
    }

    @Test
    public void withoutAGroupTheLabelIsAbsent() {
        run("poll", "async", null, false, new String[]{"orders"}, new int[]{4}, null);

        assertEquals(Collections.singletonMap("[kafka, poll, orders, null]", 4L), series(CONSUMED));
    }

    @Test
    public void anEmptyPollCountsNothingButItsDuration() {
        Map<String, Object> r = run("poll", "classic", "billing", false, new String[0], new int[0], null);

        assertEquals(0, r.get("count"));
        assertEquals(Collections.emptyMap(), series(CONSUMED));
        assertEquals(Collections.singletonMap("[kafka, poll, null, billing]", 1L), series(OPERATION));
    }

    @Test
    public void aRecordsMapThatThrowsLeavesThePollResultIntact() {
        long errors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);

        Map<String, Object> r = run("pollHostile");

        assertEquals(true, r.get("same"));
        assertEquals(Collections.emptyMap(), series(CONSUMED));
        assertEquals(Collections.singletonMap("[kafka, poll, null, billing]", 1L), series(OPERATION));
        assertEquals(errors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }

    @Test
    public void insideATraceAPollIsAReceiveSpanWithLinksToTheRecords() {
        String tp1 = "00-" + T + "-" + S + "-01";
        String tp2 = "00-" + T + "-00f067aa0ba902b7-01";
        Map<String, Object> r = run("inTrace", "classic", "billing", TWO_TOPICS, new int[]{3, 2},
            new String[]{tp1, tp2});

        assertEquals(true, r.get("same"));
        TraceRecord span = onlySpan("receive");
        assertEquals("messaging", name(span.getMarker().getTraceId()));
        assertEquals("poll", attr(span, "messaging.operation.name"));
        assertEquals(5, attr(span, "messaging.batch.message_count"));
        assertEquals("billing", attr(span, "messaging.consumer.group.name"));
        assertEquals(T + "-" + S + " " + T + "-00f067aa0ba902b7", attr(span, "zorka.links"));
        assertEquals(consumedBy("billing"), series(CONSUMED));
    }

    @Test
    public void theReceiveSpanIsAClientChildOfTheSpanAroundThePoll() {
        run("inTrace", "classic", "billing", TWO_TOPICS, new int[]{1, 1}, new String[0]);

        TraceRecord span = onlySpan("receive");
        SpanContexts.assertChild(request(), span);
        assertEquals("CLIENT", attr(span, "span.kind"));
    }

    @Test
    public void withDistributedTracingOffTheReceiveSpanHasNoContextAndNoKind() {
        restartWith("tracer.distributed", "no");

        run("inTrace", "classic", "billing", TWO_TOPICS, new int[]{1, 1}, new String[0]);

        TraceRecord span = onlySpan("receive");
        assertNull(ctx(span));
        assertNull(attr(span, "span.kind"));
    }

    @Test
    public void commitCountsItsDurationOnceForNestedOverloads() {
        for (String overload : new String[]{"none", "duration", "map", "mapDuration"}) {
            run("commit", "legacy", "billing", overload, null);
        }

        assertEquals(Collections.singletonMap("[kafka, commit, null, billing]", 4L), series(OPERATION));
    }

    @Test
    public void aFailedCommitHasItsErrorType() {
        Map<String, Object> r = run("commit", "async", "billing", "none", "commit timed out");

        String timeout = "org.apache.kafka.common.errors.TimeoutException";
        assertEquals(timeout, r.get("thrown"));
        assertEquals(Collections.singletonMap("[kafka, commit, null, billing] " + timeout, 1L), series(OPERATION));
    }

    @Test
    public void consumerCallsAddNoTraceOutsideOne() {
        run("poll", "legacy", "billing", false, TWO_TOPICS, new int[]{1, 1}, null);
        run("commit", "legacy", "billing", "none", null);

        assertTrue(spans("receive").isEmpty());
        assertNull(probes().slotValue());
    }
}
