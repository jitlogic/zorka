/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.messaging.kafka;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SpringKafkaRecordUnitTest extends SpringKafkaTestBase {

    private static final String TP = "00-" + T + "-" + S + "-01";
    private static final String KEY = "[kafka, process, orders, billing]";

    @Test
    public void aRecordIsAMessagingRootParentedFromThePublishSpanWithItsAttributes() {
        Map<String, Object> r = spring("deliver", "traceparent", TP, "offset", 7, "partition", 2);

        assertEquals(1, r.get("deliveries"));
        TraceRecord root = onlySpan("process");
        assertEquals("messaging", name(root.getMarker().getTraceId()));
        assertEquals("kafka", attr(root, "messaging.system"));
        assertEquals("process", attr(root, "messaging.operation.name"));
        assertEquals("orders", attr(root, "messaging.destination.name"));
        assertEquals("2", attr(root, "messaging.destination.partition.id"));
        assertEquals(7L, attr(root, "messaging.kafka.offset"));
        assertEquals("billing", attr(root, "messaging.consumer.group.name"));
        assertEquals(1, attr(root, "messaging.kafka.delivery_attempt"));
        assertEquals("CONSUMER", attr(root, "span.kind"));
        assertNull(attr(root, "messaging.destination.temporary"));
        assertEquals(T, ctx(root).getTraceIdHex());
        assertEquals(Long.parseUnsignedLong(S, 16), ctx(root).getParentId());
        assertFalse(isError(root));
        assertEquals(Collections.singletonMap(KEY, 1L), series(PROCESS));
        assertEquals(Collections.emptyMap(), series(FAILED));
    }

    @Test
    public void aRecordWithoutTraceHeadersStartsANewTrace() {
        spring("deliver");

        TraceRecord root = onlySpan("process");
        assertEquals(0L, ctx(root).getParentId());
        assertEquals("CONSUMER", attr(root, "span.kind"));
        assertEquals(1, attr(root, "messaging.kafka.delivery_attempt"));
    }

    @Test
    public void aRecordWithEveryTraceContextHeaderContinuesTheB3SpanOfThem() {
        spring("deliverHeaders", "headers", new String[][]{
            {"x-b3-traceid", T}, {"x-b3-spanid", "0000000000000001"}, {"x-b3-parentspanid", "0000000000000002"},
            {"x-b3-flags", "0"}, {"x-b3-sampled", "1"}, {"b3", T + "-0000000000000003-1"},
            {"uber-trace-id", T + ":0000000000000004:0:1"}, {"traceparent", TP}, {"tracestate", "app=1"},
            {"kafka_replyTopic", "replies"}});

        TraceRecord root = onlySpan("process");
        assertEquals(T, ctx(root).getTraceIdHex());
        assertEquals("the X-B3 headers are read before the others", 1L, ctx(root).getParentId());
        assertTrue(replies().isReply("replies"));
    }

    @Test
    public void theLastOfARepeatedHeaderCounts() {
        spring("deliverHeaders", "headers", new String[][]{
            {"traceparent", "00-" + T + "-0000000000000001-01"}, {"kafka_replyTopic", "first"},
            {"traceparent", TP}, {"kafka_replyTopic", "last"}});

        assertEquals(Long.parseUnsignedLong(S, 16), ctx(onlySpan("process")).getParentId());
        assertTrue(replies().isReply("last"));
        assertFalse(replies().isReply("first"));
    }

    @Test
    public void aHeaderWithoutValueIsNoContext() {
        spring("deliverHeaders", "headers", new String[][]{
            {"traceparent", TP}, {"traceparent", null}, {"kafka_replyTopic", null}});

        assertEquals(0L, ctx(onlySpan("process")).getParentId());
    }

    @Test
    public void aRecordRedeliveredAfterFailuresCountsItsAttemptsAndSuccessForgetsThem() {
        spring("deliver", "failures", 2);

        List<TraceRecord> roots = spans("process");
        assertEquals(describe(roots), 3, roots.size());
        for (int i = 0; i < 3; i++) {
            assertEquals(i + 1, attr(roots.get(i), "messaging.kafka.delivery_attempt"));
        }
        assertTrue(isError(roots.get(0)));
        assertTrue(isError(roots.get(1)));
        assertFalse(isError(roots.get(2)));
        assertEquals(BOOM, attr(roots.get(0), "error.type"));
        assertNull(attr(roots.get(2), "error.type"));

        spring("deliver");
        List<TraceRecord> later = spans("process");
        assertEquals("a later delivery of the same record starts at 1 again", 1,
            attr(later.get(3), "messaging.kafka.delivery_attempt"));
    }

    @Test
    public void everyFailedAttemptCountsOnceWithTheRootCauseOfTheListenersException() {
        spring("deliver", "failures", 2);

        assertEquals(Collections.singletonMap("[orders, billing, " + BOOM + "]", 2L), series(FAILED));
        Map<String, Long> process = new TreeMap<String, Long>();
        process.put(KEY, 1L);
        process.put(KEY + " " + BOOM, 2L);
        assertEquals(process, series(PROCESS));
    }

    @Test
    public void attemptsOfAThousandAndTwentyFiveRecordsEvictTheOldest() {
        spring("deliver", "failures", -1, "count", 1025, "once", true);

        spring("deliver", "failures", -1, "offset", 8, "once", true);
        spring("deliver", "failures", -1, "offset", 7, "once", true);

        List<TraceRecord> roots = spans("process");
        assertEquals(1025 + 2, roots.size());
        assertEquals("offset 8 is remembered: attempt 2", 2, attr(roots.get(1025), "messaging.kafka.delivery_attempt"));
        assertEquals("offset 7 was evicted: attempt 1 again", 1, attr(roots.get(1026), "messaging.kafka.delivery_attempt"));
    }
}
