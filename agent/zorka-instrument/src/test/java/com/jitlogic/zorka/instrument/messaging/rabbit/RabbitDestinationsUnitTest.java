package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Destination names, flags and metric labels of the {@code messaging/rabbit} Spans (acceptance item 5). */
public class RabbitDestinationsUnitTest {

    @Test
    public void publishNamesFollowSemconv() {
        assertEquals("q", RabbitDestinations.publish("", "q").name());
        assertEquals("ex", RabbitDestinations.publish("ex", "").name());
        assertEquals("amq.default", RabbitDestinations.publish("", "").name());
        assertEquals("ex:rk", RabbitDestinations.publish("ex", "rk").name());
        assertEquals("amq.default", RabbitDestinations.publish(null, null).name());
    }

    @Test
    public void consumeNamesOmitEmptyParts() {
        assertEquals("q:q", RabbitDestinations.consume("", "q", "q", true).name());
        assertEquals("ex:rk:q", RabbitDestinations.consume("ex", "rk", "q", true).name());
        assertEquals("ex:rk", RabbitDestinations.consume("ex", "rk", null, false).name());
        assertEquals("q", RabbitDestinations.consume("", "q", null, false).name());
        assertEquals("q", RabbitDestinations.consume(null, null, "q", true).name());
    }

    @Test
    public void flagsComeFromTheRoutingKeyOrTheQueue() {
        assertTrue(RabbitDestinations.temporary("amq.rabbitmq.reply-to.abc"));
        assertFalse(RabbitDestinations.temporary("amq.gen-x"));
        assertTrue(RabbitDestinations.anonymous("amq.gen-x"));
        assertTrue(RabbitDestinations.anonymous("spring.gen-x"));
        assertFalse(RabbitDestinations.anonymous("orders"));
        assertFalse(RabbitDestinations.anonymous(null));

        RabbitDestinations.Destination reply = RabbitDestinations.publish("", "amq.rabbitmq.reply-to.abc");
        assertTrue(reply.temporary());
        assertFalse(reply.anonymous());
        assertEquals("amq.rabbitmq.reply-to.abc", reply.name());
        assertEquals("(temporary)", reply.label());

        RabbitDestinations.Destination tmp = RabbitDestinations.consume("", "x", "amq.gen-x", true);
        assertTrue(tmp.anonymous());
        assertEquals("(temporary)", tmp.label());
    }

    @Test
    public void allThreeKindsAreLabelledTemporary() {
        assertEquals("(temporary)", RabbitDestinations.publish("", "amq.rabbitmq.reply-to.abc").label());
        assertEquals("(temporary)", RabbitDestinations.publish("", "amq.gen-x").label());
        assertEquals("(temporary)", RabbitDestinations.publish("", "spring.gen-x").label());
    }

    @Test
    public void labelsAreTheExchangeOrTheQueueNeverTheRoutingKeyOfANamedExchange() {
        assertEquals("topic.ex", RabbitDestinations.publish("topic.ex", "orders.42").label());
        assertEquals("q", RabbitDestinations.publish("", "q").label());
        assertEquals("topic.ex", RabbitDestinations.consume("topic.ex", "orders.42", null, false).label());
        assertEquals("q", RabbitDestinations.consume("topic.ex", "orders.42", "q", true).label());
        assertEquals("the queue is unknown: exchange rule", "ex",
            RabbitDestinations.consume("ex", "rk", null, true).label());
    }

    @Test
    public void theProcessorPutsNameFlagsAndLabel() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(RabbitFacts.EXCH, "");
        rec.put(RabbitFacts.RKEY, "amq.rabbitmq.reply-to.abc");
        RabbitDestinations.into(RabbitDestinations.Kind.PUBLISH).process(rec);
        assertEquals("amq.rabbitmq.reply-to.abc", rec.get(RabbitFacts.DEST_NAME));
        assertEquals(Boolean.TRUE, rec.get(RabbitFacts.DEST_TEMP));
        assertNull(rec.get(RabbitFacts.DEST_ANON));
        assertEquals("(temporary)", rec.get(MessagingMetrics.DESTINATION));

        rec.clear();
        rec.put(RabbitFacts.EXCH, "ex");
        rec.put(RabbitFacts.RKEY, "rk");
        rec.put(RabbitFacts.QUEUE, "q");
        RabbitDestinations.into(RabbitDestinations.Kind.LISTENER).process(rec);
        assertEquals("ex:rk:q", rec.get(RabbitFacts.DEST_NAME));
        assertEquals("q", rec.get(MessagingMetrics.DESTINATION));
        assertNull(rec.get(RabbitFacts.DEST_TEMP));
    }

    @Test
    public void theProcessorToleratesUnexpectedValues() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(RabbitFacts.EXCH, 42);
        rec.put(RabbitFacts.RKEY, new Object() {
            @Override
            public String toString() {
                throw new IllegalStateException("hostile");
            }
        });
        RabbitDestinations.into(RabbitDestinations.Kind.CONSUMER).process(rec);
        assertEquals("42", rec.get(RabbitFacts.DEST_NAME));
        RabbitDestinations.into(RabbitDestinations.Kind.PUBLISH).process(new HashMap<String, Object>());
    }
}
