package com.jitlogic.zorka.instrument.jms;

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.instrument.jms.fake.FakeMapMessage;
import com.jitlogic.zorka.instrument.jms.fake.FakeMessage;
import com.jitlogic.zorka.instrument.test.support.ContextHeaders;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.ReadOnlyCarriers;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** {@code JAVAX_JMS_LISTENER} on a fake map message, tracer on. */
public class JmsModuleSmokeUnitTest {

    private InstrumentFixture fixture;

    @Before
    public void setUp() {
        fixture = InstrumentFixture.builder().tracer(true).modules("jms")
            .prop("jms.fetch.map", "yes")
            .prop("jms.fetch.attrs", "no")
            .start();
    }

    @After
    public void tearDown() {
        fixture.close();
    }

    @Test
    public void byteArrayMapValueIsHex() {
        FakeMapMessage msg = new FakeMapMessage()
            .put("body", "Hello".getBytes(StandardCharsets.US_ASCII))
            .put("s", "abc")
            .put("n", 42);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("MSG", msg);

        fixture.run("JAVAX_JMS_LISTENER", rec, SpyLib.ON_ENTER);

        Map<String, Object> attrs = fixture.traceAttrs();
        assertEquals(attrs.toString(), "48656c6c6f", attrs.get("message.map.body"));
        assertEquals("abc", attrs.get("message.map.s"));
        assertEquals("42", attrs.get("message.map.n"));
    }

    // Producers: context into the message's string properties (jms.trace.comms makes the Span the links go to)

    private static final String TRACEPARENT = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";

    private InstrumentFixture startProducer() {
        fixture.close();
        fixture = InstrumentFixture.builder().tracer(true).dtrace(true).modules("jms")
            .prop("jms.trace.comms", "yes").start();
        return fixture;
    }

    private static Map<String, Object> producerRec(FakeMessage msg) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("MSG", msg);
        rec.put("DTRACE", new DTraceContext(42L, 24L, 44L, 64L, System.currentTimeMillis(), TracerLib.DFM_ZIPKIN));
        return rec;
    }

    @Test
    public void producersWriteContextToAnEmptyMessage() {
        for (String probe : new String[]{"JAVAX_JMS_PRODUCER1", "JAVAX_JMS_PRODUCER2"}) {
            startProducer();
            FakeMessage msg = new FakeMessage();
            Map<String, Object> rec = producerRec(msg);

            fixture.run(probe, rec, SpyLib.ON_ENTER);

            Map<String, String> expected = ContextHeaders.expected(rec);
            assertTrue(expected.toString(), expected.containsKey("x-b3-traceid"));
            assertEquals(probe, expected, msg.properties());
            assertEquals(probe, "PRODUCER", fixture.traceAttrs().get("span.kind"));
        }
    }

    @Test
    public void producersKeepAnExistingTraceparentAndLinkIt() {
        for (String probe : new String[]{"JAVAX_JMS_PRODUCER1", "JAVAX_JMS_PRODUCER2"}) {
            startProducer();
            FakeMessage msg = new FakeMessage().property("traceparent", TRACEPARENT);
            Map<String, Object> rec = producerRec(msg);

            fixture.run(probe, rec, SpyLib.ON_ENTER);

            assertEquals(probe, 1, msg.properties().size());
            assertEquals(probe, TRACEPARENT, msg.properties().get("traceparent"));
            assertEquals(probe, "0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331",
                fixture.traceAttrs().get("zorka.links"));
        }
    }

    @Test
    public void producersSkipAReadOnlyMessageWithOneDebugLineAndNoAgentError() {
        for (String probe : new String[]{"JAVAX_JMS_PRODUCER1", "JAVAX_JMS_PRODUCER2"}) {
            fixture.close();
            fixture = InstrumentFixture.builder().tracer(true).dtrace(true).modules("jms")
                .prop("jms.trace.comms", "yes").prop(ReadOnlyCarriers.DEBUG_LOG, "DEBUG").start();
            final FakeMessage msg = new FakeMessage().readOnly();

            ReadOnlyCarriers.assertSkipped(fixture, probe, () -> producerRec(msg), msg::writes);

            assertTrue(probe, msg.properties().isEmpty());
        }
    }
}
