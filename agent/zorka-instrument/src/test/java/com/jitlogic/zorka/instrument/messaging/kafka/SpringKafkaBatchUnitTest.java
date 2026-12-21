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
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SpringKafkaBatchUnitTest extends SpringKafkaTestBase {

    private static final String KEY = "[kafka, process, orders, billing]";

    @Test
    public void aBatchOfFiftyIsOneRootWithSixteenLinksAndThirtyFourDropped() {
        Map<String, Object> r = spring("deliverBatch", "withContext", true);

        assertEquals(50, r.get("seen"));
        TraceRecord root = onlySpan("process");
        assertEquals("messaging", name(root.getMarker().getTraceId()));
        assertEquals(50, attr(root, "messaging.batch.message_count"));
        assertEquals("orders", attr(root, "messaging.destination.name"));
        assertEquals("billing", attr(root, "messaging.consumer.group.name"));
        assertEquals("CONSUMER", attr(root, "span.kind"));
        assertEquals(0L, ctx(root).getParentId());
        assertNull(attr(root, "messaging.destination.partition.id"));
        assertNull(attr(root, "messaging.kafka.offset"));
        assertNull(attr(root, "messaging.kafka.delivery_attempt"));
        String links = (String) attr(root, "zorka.links");
        assertEquals(links, 16, links.split(" ").length);
        assertTrue(links, links.startsWith(T + "-0000000000000001 " + T + "-0000000000000002 "));
        assertEquals(34L, ((Number) attr(root, "zorka.links.dropped")).longValue());
        assertFalse(isError(root));
        assertEquals(Collections.singletonMap(KEY, 1L), series(PROCESS));
    }

    @Test
    public void aBatchWithoutTraceHeadersIsARootWithoutLinks() {
        spring("deliverBatch", "count", 3);

        TraceRecord root = onlySpan("process");
        assertEquals(3, attr(root, "messaging.batch.message_count"));
        assertNull(attr(root, "zorka.links"));
        assertEquals(0L, ctx(root).getParentId());
    }

    @Test
    public void aBatchOfSeveralTopicsHasNoDestination() {
        spring("deliverBatch", "count", 4, "topics", new String[]{"orders", "payments"});

        TraceRecord root = onlySpan("process");
        assertNull(attr(root, "messaging.destination.name"));
        assertEquals(4, attr(root, "messaging.batch.message_count"));
        assertEquals(Collections.singletonMap("[kafka, process, null, billing]", 1L), series(PROCESS));
    }

    @Test
    public void aListenerOfConsumerRecordsIsReadFromTheRecords() {
        Map<String, Object> r = spring("deliverBatch", "count", 7, "viaRecords", true);

        assertEquals(-1, r.get("seen"));
        assertEquals(7, attr(onlySpan("process"), "messaging.batch.message_count"));
    }

    @Test
    public void aFailedBatchIsMarkedAndCountsOneFailedAttempt() {
        spring("deliverBatch", "count", 5, "fail", true);

        TraceRecord root = onlySpan("process");
        assertTrue(isError(root));
        assertEquals(BOOM, attr(root, "error.type"));
        assertEquals(Collections.singletonMap("[orders, billing, " + BOOM + "]", 1L), series(FAILED));
        assertEquals(Collections.singletonMap(KEY + " " + BOOM, 1L), series(PROCESS));
    }

    @Test
    public void aBatchOfARegisteredReplyTopicIsTemporaryInMetricsAndFlaggedOnItsSpan() {
        replies().register("orders");

        spring("deliverBatch", "count", 2);

        TraceRecord root = onlySpan("process");
        assertEquals("orders", attr(root, "messaging.destination.name"));
        assertEquals(Boolean.TRUE, attr(root, "messaging.destination.temporary"));
        assertEquals(Collections.singletonMap("[kafka, process, (temporary), billing]", 1L), series(PROCESS));
    }

    @Test
    public void aBatchRegistersTheReplyTopicsOfItsRecords() {
        spring("deliverBatch", "count", 2, "replyTopic", "replies");

        assertTrue(replies().isReply("replies"));
    }
}
