package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.core.dyn.DynImpl;
import com.rabbitmq.client.amqp.Message;
import com.rabbitmq.client.amqp.impl.AmqpConnection;
import org.junit.After;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * {@link Amqp1Carrier}: trace headers in the application properties of an AMQP 1.0 client message (a non-public
 * class, reached through the {@code Message} interface), and its faults: nulls, a throwing {@code property},
 * values of other types and objects that are not messages.
 */
public class Amqp1CarrierUnitTest {

    private static final String TP = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";

    private final List<String> warnings = new ArrayList<String>();
    private final Amqp1Carrier carrier = new Amqp1Carrier(new DynImpl(warnings::add));
    private final AmqpConnection conn = new AmqpConnection();

    @After
    public void close() {
        conn.close();
    }

    private Message message() {
        return conn.publisher("/queues/q").message("hi".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void getReadsStringAndByteArrayProperties() {
        Message m = message().property("traceparent", TP)
            .property("tracestate", "a=b".getBytes(StandardCharsets.UTF_8)).property("n", 42);
        assertEquals(TP, carrier.get(m, "traceparent"));
        assertEquals("a=b", carrier.get(m, "tracestate"));
        assertEquals("42", carrier.get(m, "n"));
        assertNull(carrier.get(m, "missing"));
        assertTrue(warnings.isEmpty());
    }

    @Test
    public void setWritesAStringProperty() {
        Message m = message();
        carrier.set(m, "traceparent", TP);
        assertEquals(TP, m.property("traceparent"));
    }

    @Test
    public void getNeverThrows() {
        assertNull(carrier.get(null, "traceparent"));
        assertNull(carrier.get("not a message", "traceparent"));
        assertNull(carrier.get(conn.hostileMessage(), "traceparent"));
        assertNull(carrier.get(message(), null));
    }

    @Test
    public void setOnSomethingElseThrowsForTheTracerToSkip() {
        for (Object c : new Object[]{null, "not a message", conn.hostileMessage()}) {
            try {
                carrier.set(c, "traceparent", TP);
                fail("expected an exception for " + c);
            } catch (RuntimeException e) {
                // the tracer skips the carrier
            }
        }
    }

    @Test
    public void headersIntoCopiesOnlyTheContextHeaders() {
        Message m = message().property("traceparent", TP).property("b3", "x".getBytes(StandardCharsets.UTF_8))
            .property("other", "y");
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("MSG", m);
        Amqp1Carrier.headersInto(carrier, "MSG").process(rec);
        assertEquals(TP, rec.get("traceparent"));
        assertEquals("x", rec.get("b3"));
        assertFalse(rec.containsKey("other"));
    }

    @Test
    public void headersIntoToleratesFaults() {
        for (Object v : new Object[]{null, "not a message", conn.hostileMessage(), 42}) {
            Map<String, Object> rec = new HashMap<String, Object>();
            rec.put("MSG", v);
            assertEquals(rec, Amqp1Carrier.headersInto(carrier, "MSG").process(rec));
            assertFalse(rec.containsKey("traceparent"));
        }
    }
}
