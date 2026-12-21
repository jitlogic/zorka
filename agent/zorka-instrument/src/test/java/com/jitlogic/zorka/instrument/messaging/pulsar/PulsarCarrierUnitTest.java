package com.jitlogic.zorka.instrument.messaging.pulsar;

import com.jitlogic.zorka.core.dyn.DynImpl;
import org.apache.pulsar.client.impl.MessageIdImpl;
import org.apache.pulsar.client.impl.MessageImpl;
import org.apache.pulsar.common.api.proto.MessageMetadata;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/** {@link PulsarCarrier}: message properties as trace headers, producer side through the metadata list. */
public class PulsarCarrierUnitTest {

    private final List<String> warnings = new ArrayList<String>();
    private final DynImpl dyn = new DynImpl(warnings::add);
    private final PulsarCarrier producer = PulsarCarrier.producer(dyn);
    private final PulsarCarrier consumer = PulsarCarrier.consumer(dyn);

    @After
    public void clearFaults() {
        MessageMetadata.failAddProperty = null;
    }

    private static MessageImpl<String> message(String... kv) {
        MessageImpl<String> m = new MessageImpl<String>("persistent://public/default/orders", "hello");
        for (int i = 0; i < kv.length; i += 2) {
            m.getMessageBuilder().addProperty().setKey(kv[i]).setValue(kv[i + 1]);
        }
        return m;
    }

    @Test
    public void theProducerSideReadsAndWritesTheMetadataListAndNeverTheCachedMap() {
        MessageImpl<String> m = message("traceparent", "00-abc-def-01", "app", "x");

        assertEquals("00-abc-def-01", producer.get(m, "traceparent"));
        assertNull(producer.get(m, "tracestate"));
        producer.set(m, "tracestate", "k=v");

        assertEquals("k=v", producer.get(m, "tracestate"));
        assertEquals(0, m.propertiesCalls);
        assertEquals("k=v", m.getProperty("tracestate"));
        assertEquals(warnings.toString(), 0, warnings.size());
    }

    @Test
    public void theConsumerSideReadsMessagePropertiesAndCannotWrite() {
        MessageImpl<String> m = message("traceparent", "00-abc-def-01")
            .received("persistent://public/default/orders", new MessageIdImpl(1, 2), 0);

        assertEquals("00-abc-def-01", consumer.get(m, "traceparent"));
        assertNull(consumer.get(m, "b3"));
        try {
            consumer.set(m, "traceparent", "v");
            fail("a received message is read only");
        } catch (RuntimeException e) {
            // expected
        }
    }

    @Test
    public void aThrowingAddPropertyReachesTheCaller() {
        MessageImpl<String> m = message();
        IllegalStateException boom = new IllegalStateException("boom");
        MessageMetadata.failAddProperty = boom;
        try {
            producer.set(m, "traceparent", "v");
            fail("set must throw so that the tracer skips the carrier");
        } catch (RuntimeException e) {
            assertSame(boom, e);
        }
        assertEquals(0, m.getMessageBuilder().getPropertiesCount());
    }

    @Test
    public void nullsAndForeignObjectsGiveNoValue() {
        assertNull(producer.get(null, "traceparent"));
        assertNull(consumer.get(null, "traceparent"));
        assertNull(producer.get("not a message", "traceparent"));
        assertNull(consumer.get("not a message", "traceparent"));
    }
}
