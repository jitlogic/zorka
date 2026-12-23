package com.jitlogic.zorka.instrument.jms;

import com.jitlogic.zorka.core.dyn.DynImpl;
import com.jitlogic.zorka.instrument.jms.fake.JakartaDestinations;
import com.jitlogic.zorka.instrument.jms.fake.JavaxDestinations;
import com.jitlogic.zorka.instrument.messaging.MessagingDestinations;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** {@link JmsDestinations}: kind and temporariness from supertype names in both namespaces, name, metric label. */
public class JmsDestinationsUnitTest {

    private final List<String> warnings = new ArrayList<String>();
    private final DynImpl dyn = new DynImpl(warnings::add);

    @Test
    public void kindsFromSupertypeNamesInBothNamespaces() {
        check(JavaxDestinations.queue("q"), JavaxDestinations.topic("t"), JavaxDestinations.temporaryQueue("tq"),
            JavaxDestinations.temporaryTopic("tt"), JavaxDestinations.plain());
        check(JakartaDestinations.queue("q"), JakartaDestinations.topic("t"),
            JakartaDestinations.temporaryQueue("tq"), JakartaDestinations.temporaryTopic("tt"),
            JakartaDestinations.plain());
    }

    private void check(Object queue, Object topic, Object tempQueue, Object tempTopic, Object plain) {
        assertEquals(JmsDestinations.QUEUE, JmsDestinations.kind(queue));
        assertEquals(JmsDestinations.TOPIC, JmsDestinations.kind(topic));
        assertEquals(JmsDestinations.QUEUE | JmsDestinations.TEMPORARY, JmsDestinations.kind(tempQueue));
        assertEquals(JmsDestinations.TOPIC | JmsDestinations.TEMPORARY, JmsDestinations.kind(tempTopic));
        assertEquals(0, JmsDestinations.kind(plain));
        assertEquals(0, JmsDestinations.kind(null));
        assertEquals(0, JmsDestinations.kind("queue"));

        assertEquals("q", JmsDestinations.name(dyn, queue));
        assertEquals("t", JmsDestinations.name(dyn, topic));
        assertEquals("tq", JmsDestinations.name(dyn, tempQueue));
        assertEquals("tt", JmsDestinations.name(dyn, tempTopic));
        assertNull(JmsDestinations.name(dyn, plain));
    }

    @Test
    public void intoPutsNameTemporaryAndLabel() {
        Map<String, Object> q = into(JakartaDestinations.queue("orders"));
        assertEquals("orders", q.get(JmsDestinations.DEST_NAME));
        assertEquals(Boolean.FALSE, q.get(JmsDestinations.DEST_TEMP));
        assertEquals("orders", q.get(MessagingMetrics.DESTINATION));

        Map<String, Object> t = into(JavaxDestinations.temporaryQueue("ID:abc-1"));
        assertEquals("ID:abc-1", t.get(JmsDestinations.DEST_NAME));
        assertEquals(Boolean.TRUE, t.get(JmsDestinations.DEST_TEMP));
        assertEquals(MessagingDestinations.TEMPORARY, t.get(MessagingMetrics.DESTINATION));
    }

    @Test
    public void intoWithoutDestinationLeavesTheRecord() {
        Map<String, Object> rec = new HashMap<String, Object>();
        assertSame(rec, JmsDestinations.into(dyn, "DEST").process(rec));
        assertFalse(rec.containsKey(JmsDestinations.DEST_NAME));
        assertFalse(rec.containsKey(MessagingMetrics.DESTINATION));
    }

    @Test
    public void intoNeverThrows() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("DEST", new javax.jms.Queue() {
            @Override
            public String getQueueName() {
                throw new IllegalStateException("closed");
            }
        });
        assertSame(rec, JmsDestinations.into(dyn, "DEST").process(rec));
        assertTrue(rec.toString(), rec.get(JmsDestinations.DEST_NAME) == null);
    }

    private Map<String, Object> into(Object dest) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("DEST", dest);
        return JmsDestinations.into(dyn, "DEST").process(rec);
    }

    /** A queue and a topic at once: named by the queue. */
    public static class QueueAndTopic implements javax.jms.Queue, javax.jms.Topic {
        @Override
        public String getQueueName() {
            return "q";
        }

        @Override
        public String getTopicName() {
            return "t";
        }
    }

    /** A topic whose name cannot be read. */
    public static class HostileTopic implements jakarta.jms.Topic {
        @Override
        public String getTopicName() {
            throw new IllegalStateException("closed");
        }
    }

    @Test
    public void namesAreReadWithoutWarnings() {
        assertEquals("q", JmsDestinations.name(dyn, new QueueAndTopic()));
        assertEquals("q", JmsDestinations.name(dyn, JakartaDestinations.queue("q")));
        assertEquals("t", JmsDestinations.name(dyn, JavaxDestinations.topic("t")));
        assertNull(JmsDestinations.name(dyn, JavaxDestinations.queue(null)));
        assertEquals(warnings.toString(), 0, warnings.size());
    }

    @Test
    public void aNameThatCannotBeReadIsNullWithOneWarning() {
        for (int i = 0; i < 3; i++) {
            Map<String, Object> rec = into(new HostileTopic());
            assertNull(rec.get(JmsDestinations.DEST_NAME));
            assertEquals(Boolean.FALSE, rec.get(JmsDestinations.DEST_TEMP));
        }
        assertEquals(warnings.toString(), 1, warnings.size());
    }
}
