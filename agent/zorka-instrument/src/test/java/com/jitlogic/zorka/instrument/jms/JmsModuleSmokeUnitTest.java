package com.jitlogic.zorka.instrument.jms;

import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.slf4j.impl.ZorkaLogLevel;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.fail;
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
        assertEquals(attrs.toString(), "48656c6c6f", attrs.get("messaging.jms.message.map.body"));
        assertEquals("abc", attrs.get("messaging.jms.message.map.s"));
        assertEquals("42", attrs.get("messaging.jms.message.map.n"));
    }

    // Names, Trace Type and metrics

    private static final long MS = 1000000L;

    private void startAll(String... props) {
        fixture.close();
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).modules("jms")
            .prop("jms.fetch.all", "yes");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
    }

    private static Map<String, Object> rec(FakeMessage msg, long nanos) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("MSG", msg);
        rec.put("T", nanos);
        return rec;
    }

    @Test
    public void listenerSpanIsOfTraceTypeMessagingWithOTelNames() {
        startAll();
        FakeMessage msg = new FakeMessage().text("hello").property("tenant", "t1");

        fixture.run("JAVAX_JMS_LISTENER", rec(msg, 5 * MS), SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals(TraceTypes.MESSAGING, fixture.traceType());
        assertEquals(a.toString(), "jms", a.get("messaging.system"));
        assertEquals("process", a.get("messaging.operation.type"));
        assertEquals("process", a.get("messaging.operation.name"));
        assertEquals("ID:42", a.get("messaging.message.id"));
        assertEquals("corr-1", a.get("messaging.message.conversation_id"));
        assertEquals("7", String.valueOf(a.get("messaging.jms.message.priority")));
        assertEquals("order", a.get("messaging.jms.message.type"));
        assertEquals("hello", a.get("messaging.message.body"));
        assertEquals("t1", a.get("messaging.jms.message.property.tenant"));
        assertTrue(a.toString(), a.containsKey("messaging.jms.message.timestamp"));
        assertTrue(a.toString(), a.containsKey("messaging.jms.message.delivery_mode"));
        assertTrue(a.toString(), a.containsKey("messaging.jms.message.redelivered"));
        assertTrue(a.toString(), a.containsKey("messaging.jms.message.expiration"));
        assertTrue(a.toString(), a.containsKey("process.pid"));
        assertTrue(a.toString(), a.containsKey("host.name"));
        for (String k : a.keySet()) {
            assertFalse(k, k.startsWith("message.") || k.startsWith("local.") || k.equals("TEXT"));
        }
    }

    @Test
    public void listenerCountsOneCallInMessagingProcessDuration() {
        startAll();

        fixture.run("JAVAX_JMS_LISTENER", rec(new FakeMessage(), 5 * MS),
            SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        assertEquals(1L, fixture.zabbix("messaging.process.calls[jms,process]"));
        assertEquals(0L, fixture.zabbix("messaging.process.errors[jms,process]"));
        assertEquals(0L, fixture.zabbix("messaging.client.calls[jms,send]"));
    }

    @Test
    public void failedListenerCountsAnError() {
        startAll();
        Map<String, Object> rec = rec(new FakeMessage(), 5 * MS);
        rec.put("ERR", new IllegalStateException("boom"));

        fixture.run("JAVAX_JMS_LISTENER", rec, SpyLib.ON_ENTER, SpyLib.ON_ERROR, SpyLib.ON_SUBMIT);

        assertEquals(1L, fixture.zabbix("messaging.process.calls[jms,process]"));
        assertEquals(1L, fixture.zabbix("messaging.process.errors[jms,process]"));
    }

    @Test
    public void producersAndConsumerCountInMessagingClientOperationDuration() {
        startAll("jms.trace.comms", "yes");

        fixture.run("JAVAX_JMS_PRODUCER1", rec(new FakeMessage(), 5 * MS), SpyLib.ON_ENTER, SpyLib.ON_SUBMIT);
        assertEquals(TraceTypes.MESSAGING, fixture.traceType());
        assertEquals("send", fixture.traceAttrs().get("messaging.operation.type"));
        assertEquals("jms", fixture.traceAttrs().get("messaging.system"));
        fixture.run("JAVAX_JMS_PRODUCER2", rec(new FakeMessage(), 5 * MS), SpyLib.ON_ENTER, SpyLib.ON_SUBMIT);
        Map<String, Object> consumed = rec(null, 5 * MS);
        consumed.put("RET", new FakeMessage());
        fixture.run("JAVAX_JMX_CONSUMER", consumed, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        assertEquals("receive", fixture.traceAttrs().get("messaging.operation.type"));

        assertEquals(2L, fixture.zabbix("messaging.client.calls[jms,send]"));
        assertEquals(1L, fixture.zabbix("messaging.client.calls[jms,receive]"));
        assertEquals(0L, fixture.zabbix("messaging.process.calls[jms,process]"));
    }

    @Test
    public void statsOffDeclaresNoMetrics() {
        startAll("jms.stats", "no");

        fixture.run("JAVAX_JMS_LISTENER", rec(new FakeMessage(), 5 * MS),
            SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        try {
            fixture.zabbix("messaging.process.calls[jms,process]");
            fail("family declared with jms.stats=no");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("unknown key"));
        }
    }

    @Test
    public void obsoleteStatsMBeanKeyWarnsOnce() {
        try (LogCapture log = LogCapture.start()) {
            startAll("jms.stats.mbean", "zorka:type=ZorkaStats,name=Mine");

            List<String> w = new ArrayList<String>();
            for (String l : log.lines(ZorkaLogLevel.WARN)) {
                if (l.contains("jms.stats.mbean")) {
                    w.add(l);
                }
            }
            assertEquals(w.toString(), 1, w.size());
            assertTrue(w.get(0), w.get(0).contains("is obsolete and ignored"));
        }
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
