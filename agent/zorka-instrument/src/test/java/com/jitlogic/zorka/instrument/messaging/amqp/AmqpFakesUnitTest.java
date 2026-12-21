package com.jitlogic.zorka.instrument.messaging.amqp;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Test;

import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.assertEquals;

/** The ProtonJ2 and Spring AMQP client fakes load child first through the agent's transformer and a round trip runs. */
public class AmqpFakesUnitTest {

    @Test
    public void transformedFakesLoadChildFirstAndARoundTripRuns() throws Exception {
        try (InstrumentFixture f = InstrumentFixture.builder().modules("messaging/amqp").tracer(true).start()) {
            TransformingLoader loader = new TransformingLoader(f.agent(), AmqpFixture.PREFIXES);
            Class<?> sender = loader.loadClass("org.apache.qpid.protonj2.client.impl.ClientSender");
            assertEquals(loader, sender.getClassLoader());

            @SuppressWarnings("unchecked")
            Map<String, Object> r = (Map<String, Object>) loader.call(AmqpFixture.APP, "roundTrip");

            assertEquals(Collections.singletonList("hello"), r.get("received"));
            assertEquals("ACCEPTED", r.get("state"));
        }
    }
}
