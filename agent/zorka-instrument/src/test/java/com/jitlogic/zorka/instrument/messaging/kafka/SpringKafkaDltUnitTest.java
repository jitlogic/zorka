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

public class SpringKafkaDltUnitTest extends SpringKafkaTestBase {

    private static final String TP = "00-" + T + "-" + S + "-01";

    private static TraceRecord pick(List<TraceRecord> spans, String topic, SpringKafkaDltUnitTest t) {
        for (TraceRecord r : spans) {
            if (topic.equals(t.attr(r, "messaging.destination.name"))) {
                return r;
            }
        }
        throw new AssertionError("no Span of " + topic + " in " + t.describe(spans));
    }

    @Test
    public void aPoisonRecordIsThreeFailedAttemptsAndTheThirdPublishesTheDeadLetterAsItsChild() {
        Map<String, Object> r = spring("deliver", "failures", -1, "dlt", "ok", "traceparent", TP);

        assertEquals(3, r.get("deliveries"));
        assertEquals(1, r.get("dltSent"));
        List<TraceRecord> roots = spans("process");
        assertEquals(describe(roots), 3, roots.size());
        for (int i = 0; i < 3; i++) {
            TraceRecord root = roots.get(i);
            assertEquals(i + 1, attr(root, "messaging.kafka.delivery_attempt"));
            assertTrue(isError(root));
            assertEquals(BOOM, attr(root, "error.type"));
            assertEquals(T, ctx(root).getTraceIdHex());
        }
        assertNull(attr(roots.get(0), "messaging.kafka.dead_letter"));
        assertNull(attr(roots.get(1), "messaging.kafka.dead_letter"));
        assertEquals(Boolean.TRUE, attr(roots.get(2), "messaging.kafka.dead_letter"));

        List<TraceRecord> sends = spans("send");
        assertEquals(describe(sends), 1, sends.size());
        TraceRecord dlt = sends.get(0);
        assertEquals("orders.DLT", attr(dlt, "messaging.destination.name"));
        assertEquals(ctx(roots.get(2)).getSpanId(), ctx(dlt).getParentId());
        assertEquals(T, ctx(dlt).getTraceIdHex());

        assertEquals(Collections.singletonMap("[orders, billing, " + BOOM + "]", 3L), series(FAILED));
        assertEquals(Collections.singletonMap("[orders, billing, null]", 1L), series(DLT));
    }

    @Test
    public void thePublishedDeadLetterDropsTheAttemptSoALaterDeliveryStartsAtOne() {
        spring("deliver", "failures", -1, "dlt", "ok");

        spring("deliver");

        List<TraceRecord> roots = spans("process");
        assertEquals(4, roots.size());
        assertEquals(1, attr(roots.get(3), "messaging.kafka.delivery_attempt"));
    }

    @Test
    public void aFailingDeadLetterPublishCountsWithItsErrorTypeAndTheAttemptStaysFailed() {
        spring("deliver", "failures", -1, "dlt", "fail", "maxAttempts", 1, "limit", 1);
        spring("deliver", "failures", -1, "dlt", "fail", "maxAttempts", 1, "limit", 1);

        List<TraceRecord> roots = spans("process");
        assertEquals(2, roots.size());
        assertEquals(1, attr(roots.get(0), "messaging.kafka.delivery_attempt"));
        assertEquals(2, attr(roots.get(1), "messaging.kafka.delivery_attempt"));
        assertNull(attr(roots.get(1), "messaging.kafka.dead_letter"));
        assertEquals(Collections.singletonMap("[orders, billing, " + BOOM + "]", 2L), series(DLT));
        assertEquals(Collections.singletonMap("[orders, billing, " + BOOM + "]", 2L), series(FAILED));
    }

    @Test
    public void aRequestRegistersItsReplyTopic() {
        assertFalse(replies().isReply("replies"));

        Map<String, Object> r = spring("request");

        assertEquals(Collections.singletonList("replies"), r.get("replyTopic"));
        assertTrue(replies().isReply("replies"));
        assertFalse(replies().isReply("request"));
    }

    @Test
    public void aRecordWithAReplyTopicHeaderRegistersItAndItsPublishIsTemporary() {
        spring("deliver", "topic", "request", "replyTopic", "replies");

        assertTrue(replies().isReply("replies"));
        TraceRecord root = onlySpan("process");
        assertNull("the request topic itself is no reply topic", attr(root, "messaging.destination.temporary"));
        Map<String, Long> process = new TreeMap<String, Long>();
        process.put("[kafka, process, request, billing]", 1L);
        assertEquals(process, series(PROCESS));
    }

    @Test
    public void aRecordConsumedFromARegisteredReplyTopicIsTemporary() {
        replies().register("replies");

        spring("deliver", "topic", "replies");

        TraceRecord root = onlySpan("process");
        assertEquals("replies", attr(root, "messaging.destination.name"));
        assertEquals(Boolean.TRUE, attr(root, "messaging.destination.temporary"));
        assertEquals(Collections.singletonMap("[kafka, process, (temporary), billing]", 1L), series(PROCESS));
    }
}
