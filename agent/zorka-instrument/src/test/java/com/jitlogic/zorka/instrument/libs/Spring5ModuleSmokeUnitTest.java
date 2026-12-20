package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.instrument.libs.fake.FakeRabbit;
import com.jitlogic.zorka.instrument.test.support.ContextHeaders;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.ReadOnlyCarriers;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Chains of {@code libs/spring5} on fake Spring and RabbitMQ objects, tracer and distributed tracing on. */
public class Spring5ModuleSmokeUnitTest {

    private static final String TRACEPARENT = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";
    private static final String LINK = "0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331";

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private InstrumentFixture start(boolean dtrace, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).dtrace(dtrace).modules("libs/spring5");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        return fixture;
    }

    private static DTraceContext dtraceContext() {
        return new DTraceContext(42L, 24L, 44L, 64L, System.currentTimeMillis(), TracerLib.DFM_ZIPKIN);
    }

    private long calls(String key) {
        return ((Number) fixture.zabbix(key)).longValue();
    }

    @Test
    public void obsoleteStatsMbeanKeyWarnsOnce() {
        try (com.jitlogic.zorka.instrument.test.support.LogCapture log =
                 com.jitlogic.zorka.instrument.test.support.LogCapture.start()) {
            start(false, "spring.stats.mbean", "zorka:type=ZorkaStats,name=Spring");
            int n = 0;
            for (String l : log.lines(org.slf4j.impl.ZorkaLogLevel.WARN)) {
                if (l.contains("'spring.stats.mbean'") && l.contains("obsolete")) {
                    n++;
                }
            }
            assertEquals(1, n);
        }
    }

    @Test
    public void webProbesFollowTheirProbeGroups() {
        start(false, "http.server.instrument", "no");
        assertTrue(fixture.sdefs().containsKey("SPRING_AMQP_RABBIT_SEND"));
        assertFalse("the client Probe is Module http/spring-client", fixture.sdefs().containsKey("SPRING_WEB_HTTP_CLIENT"));
        fixture.close();

        start(false, "http.client.instrument", "no");
        assertTrue(fixture.sdefs().containsKey("SPRING_AMQP_RABBIT_SEND"));
    }

    // RabbitMQ

    private static Map<String, Object> sendRec(Map<String, Object> headers) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("CHANNEL", new FakeRabbit.Channel());
        rec.put("EXCH", "orders");
        rec.put("RKEY", "new");
        rec.put("MSG", new FakeRabbit.Message(headers));
        rec.put("T", 2000000L);
        return rec;
    }

    private static Map<String, Object> recvRec(Map<String, Object> headers) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("CHANNEL", new FakeRabbit.Channel());
        rec.put("MSG", new FakeRabbit.Message(headers));
        rec.put("T", 2000000L);
        return rec;
    }

    @Test
    public void rabbitSendRecordsMessageAndInjectsContextHeaders() {
        start(true);
        Map<String, Object> headers = new LinkedHashMap<String, Object>();
        headers.put("app", "shop");
        Map<String, Object> rec = sendRec(headers);
        rec.put("DTRACE", dtraceContext());

        fixture.run("SPRING_AMQP_RABBIT_SEND", rec, SpyLib.ON_ENTER, SpyLib.ON_SUBMIT);
        Map<String, Object> attrs = fixture.traceAttrs();

        assertEquals(attrs.toString(), "orders", attrs.get("messaging.destination.name"));
        assertEquals("new", attrs.get("messaging.rabbitmq.destination.routing_key"));
        assertEquals("messaging", fixture.traceType());
        assertEquals("rabbitmq", attrs.get("messaging.system"));
        assertEquals("send", attrs.get("messaging.operation.type"));
        assertEquals("send", attrs.get("messaging.operation.name"));
        assertEquals("amqp-1", attrs.get("messaging.client.id"));
        assertEquals("10.0.0.7", attrs.get("network.peer.address"));
        assertEquals("5672", attrs.get("network.peer.port"));
        assertEquals("2", attrs.get("messaging.rabbitmq.message.delivery_mode"));
        assertEquals("text/plain", attrs.get("messaging.rabbitmq.message.content_type"));
        assertEquals("3", attrs.get("messaging.rabbitmq.message.priority"));
        assertEquals("shop", attrs.get("messaging.rabbitmq.message.header.app"));
        assertEquals("PRODUCER", attrs.get("span.kind"));
        Map<String, String> expected = ContextHeaders.expected(rec);
        assertTrue(expected.toString(), expected.containsKey("x-b3-traceid"));
        for (Map.Entry<String, String> e : expected.entrySet()) {
            assertEquals(e.getKey(), e.getValue(), headers.get(e.getKey()));
        }
        assertEquals("shop", headers.get("app"));
        assertEquals(1L, calls("messaging.client.calls[rabbitmq,send]"));
    }

    @Test
    public void rabbitSendKeepsAnExistingTraceparentAndLinksIt() {
        start(true);
        Map<String, Object> headers = new LinkedHashMap<String, Object>();
        headers.put("traceparent", TRACEPARENT);
        Map<String, Object> rec = sendRec(headers);
        rec.put("DTRACE", dtraceContext());

        fixture.run("SPRING_AMQP_RABBIT_SEND", rec, SpyLib.ON_ENTER);

        assertEquals(1, headers.size());
        assertEquals(TRACEPARENT, headers.get("traceparent"));
        assertEquals(LINK, fixture.traceAttrs().get("zorka.links"));
    }

    @Test
    public void rabbitSendSkipsUnmodifiableHeadersWithOneDebugLineAndNoAgentError() {
        start(true, ReadOnlyCarriers.DEBUG_LOG, "DEBUG");
        final int[] writes = new int[1];
        final Map<String, Object> headers = new LinkedHashMap<String, Object>() {
            @Override
            public Object put(String key, Object value) {
                writes[0]++;
                throw new UnsupportedOperationException();
            }
        };

        ReadOnlyCarriers.assertSkipped(fixture, "SPRING_AMQP_RABBIT_SEND", () -> {
            Map<String, Object> rec = sendRec(headers);
            rec.put("DTRACE", dtraceContext());
            return rec;
        }, () -> writes[0]);

        assertTrue(headers.isEmpty());
    }

    @Test
    public void rabbitSendLeavesHeadersAloneWithoutDtrace() {
        start(false);
        Map<String, Object> headers = new LinkedHashMap<String, Object>();
        Map<String, Object> rec = sendRec(headers);
        rec.put("x-b3-traceid", "stray");

        fixture.run("SPRING_AMQP_RABBIT_SEND", rec, SpyLib.ON_ENTER);

        assertTrue(headers.toString(), headers.isEmpty());
    }

    @Test
    public void rabbitRecvTakesContextHeadersFromTheMessage() {
        start(true);
        Map<String, Object> headers = new LinkedHashMap<String, Object>();
        headers.put("x-b3-traceid", "463ac35c9f6413ad48485a3953bb6124");
        headers.put("x-b3-spanid", "a2fb4a1d1a96d312");
        headers.put("uberctx-user", "alice");
        headers.put("app", "shop");
        Map<String, Object> rec = recvRec(headers);

        fixture.run("SPRING_AMQP_RABBIT_RECV", rec, SpyLib.ON_ENTER, SpyLib.ON_SUBMIT);
        Map<String, Object> attrs = fixture.traceAttrs();

        assertEquals("463ac35c9f6413ad48485a3953bb6124", rec.get("x-b3-traceid"));
        assertEquals("a2fb4a1d1a96d312", rec.get("x-b3-spanid"));
        assertEquals("alice", rec.get("uberctx-user"));
        assertFalse(rec.containsKey("app"));
        assertNotNull(rec.get("DTRACE"));
        assertEquals(attrs.toString(), "orders", attrs.get("messaging.destination.name"));
        assertEquals("new", attrs.get("messaging.rabbitmq.destination.routing_key"));
        assertEquals("messaging", fixture.traceType());
        assertEquals("rabbitmq", attrs.get("messaging.system"));
        assertEquals("process", attrs.get("messaging.operation.type"));
        assertEquals("amqp-1", attrs.get("messaging.client.id"));
        assertEquals("shop", attrs.get("messaging.rabbitmq.message.header.app"));
        assertEquals(1L, calls("messaging.process.calls[rabbitmq,process]"));
    }

    @Test
    public void rabbitIsGatedBySpringTraceAndStatsAndItsOwnSwitch() {
        start(false, "spring.trace", "no", "spring.stats", "no");
        Map<String, Object> rec = sendRec(new LinkedHashMap<String, Object>());

        fixture.run("SPRING_AMQP_RABBIT_SEND", rec, SpyLib.ON_ENTER, SpyLib.ON_SUBMIT);

        assertNull(fixture.traceAttrs().get("messaging.destination.name"));
        assertNull(fixture.agent().getMetricStore().find("messaging.client.operation.duration"));
        fixture.close();

        start(false, "spring.amqp.rabbit", "no");
        assertFalse(fixture.sdefs().containsKey("SPRING_AMQP_RABBIT_SEND"));
        assertFalse(fixture.sdefs().containsKey("SPRING_AMQP_RABBIT_RECV"));
    }
}
