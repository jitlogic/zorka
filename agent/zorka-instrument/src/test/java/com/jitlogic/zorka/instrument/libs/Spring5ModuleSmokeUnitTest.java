package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.instrument.libs.fake.FakeClientConnection;
import com.jitlogic.zorka.instrument.libs.fake.FakeClientRequest;
import com.jitlogic.zorka.instrument.libs.fake.FakeClientResponse;
import com.jitlogic.zorka.instrument.libs.fake.FakeHandlerMethod;
import com.jitlogic.zorka.instrument.libs.fake.FakeHttpHeaders;
import com.jitlogic.zorka.instrument.libs.fake.FakeRabbit;
import com.jitlogic.zorka.instrument.test.support.ContextHeaders;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.ReadOnlyCarriers;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Chains of {@code libs/spring5} on fake Spring and RabbitMQ objects, tracer and distributed tracing on. */
public class Spring5ModuleSmokeUnitTest {

    private static final String MBEAN = "zorka:type=ZorkaStats,name=Spring";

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

    private List<String> statKeys(String attr) {
        MethodCallStatistics stats = fixture.agent().getMBeanServerRegistry()
            .getOrRegister("java", MBEAN, attr, new MethodCallStatistics());
        return new ArrayList<String>(java.util.Arrays.asList(stats.getStatisticNames()));
    }

    // MVC handler

    @Test
    public void invocableHandlerRecordsSpringTraceAndStatsByBeanType() {
        start(false);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new FakeHandlerMethod());
        rec.put("ARGS", new Object[]{"alice", 3});
        rec.put("T", 2000000L);

        Map<String, Object> out = fixture.run("SPRING_WEB_INVOCABLE_HANDLER", rec,
            SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        Map<String, Object> attrs = fixture.traceAttrs();

        assertNotNull(out);
        assertEquals(attrs.toString(), FakeHandlerMethod.ShopController.class.getName(), attrs.get("CLASS"));
        assertEquals("cart", attrs.get("METHOD"));
        assertEquals("alice", attrs.get("ARG[0]"));
        assertEquals("3", attrs.get("ARG[1]"));
        assertEquals("spring", attrs.get("component"));

        List<String> keys = statKeys("mvcRenders");
        assertTrue(keys.toString(), keys.contains("ALL"));
        assertTrue(keys.toString(), keys.contains(FakeHandlerMethod.ShopController.class.getName()));
        assertFalse(keys.toString(), keys.contains("null"));
    }

    @Test
    public void invocableHandlerCanBeSwitchedOff() {
        start(false, "spring.instrument.invocable.handler", "no");
        assertFalse(fixture.sdefs().containsKey("SPRING_WEB_INVOCABLE_HANDLER"));
        assertTrue(fixture.sdefs().containsKey("SPRING_WEB_HTTP_CLIENT"));
    }

    @Test
    public void instrumentAllOffSwitchesTheHandlerOffByDefault() {
        start(false, "spring.instrument.all", "no");
        assertFalse(fixture.sdefs().containsKey("SPRING_WEB_INVOCABLE_HANDLER"));
    }

    // RestTemplate client

    private Map<String, Object> clientRec(FakeHttpHeaders out, FakeHttpHeaders in) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", new FakeClientRequest(new FakeClientConnection("http://shop/api", 201), out, "POST"));
        rec.put("RESP", new FakeClientResponse(in));
        rec.put("T", 2000000L);
        return rec;
    }

    @Test
    public void httpClientRecordsHeadersAndRequestAttributes() {
        start(false);
        FakeHttpHeaders out = new FakeHttpHeaders().with("Accept", "text/html").with("X-Multi", "a", "b");
        FakeHttpHeaders in = new FakeHttpHeaders().with("Content-Type", "application/json");

        Map<String, Object> rec = fixture.run("SPRING_WEB_HTTP_CLIENT", clientRec(out, in),
            SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
        Map<String, Object> attrs = fixture.traceAttrs();

        assertNotNull(rec);
        assertEquals(attrs.toString(), "http://shop/api", attrs.get("http.url"));
        assertEquals("POST", attrs.get("http.method"));
        assertEquals("201", attrs.get("http.status_code"));
        assertEquals("text/html", attrs.get("http.header.out.Accept"));
        assertEquals("[a, b]", attrs.get("http.header.out.X-Multi"));
        assertEquals("application/json", attrs.get("http.header.in.Content-Type"));
        assertEquals("http", attrs.get("component"));
        assertTrue(statKeys("webClient").contains("ALL"));
    }

    @Test
    public void httpClientWritesContextToEmptyHeaders() {
        start(true);
        FakeHttpHeaders out = new FakeHttpHeaders().with("Accept", "text/html");
        Map<String, Object> rec = clientRec(out, new FakeHttpHeaders());
        rec.put("DTRACE", dtraceContext());

        fixture.run("SPRING_WEB_HTTP_CLIENT", rec, SpyLib.ON_ENTER);

        Map<String, String> expected = ContextHeaders.expected(rec);
        assertTrue(expected.toString(), expected.containsKey("x-b3-traceid"));
        for (Map.Entry<String, String> e : expected.entrySet()) {
            assertEquals(e.getKey(), Collections.singletonList(e.getValue()), out.get(e.getKey()));
        }
        assertEquals("text/html", out.get("Accept").get(0));
        assertEquals(expected.size() + 1, out.size());
        assertEquals("CLIENT", fixture.traceAttrs().get("span.kind"));
    }

    @Test
    public void httpClientKeepsAnExistingTraceparentAndLinksIt() {
        start(true);
        FakeHttpHeaders out = new FakeHttpHeaders().with("Traceparent", TRACEPARENT);
        Map<String, Object> rec = clientRec(out, new FakeHttpHeaders());
        rec.put("DTRACE", dtraceContext());

        fixture.run("SPRING_WEB_HTTP_CLIENT", rec, SpyLib.ON_ENTER);

        assertEquals(1, out.size());
        assertEquals(Collections.singletonList(TRACEPARENT), out.get("Traceparent"));
        assertEquals(LINK, fixture.traceAttrs().get("zorka.links"));
    }

    @Test
    public void httpClientSkipsReadOnlyHeadersWithOneDebugLineAndNoAgentError() {
        start(true, ReadOnlyCarriers.DEBUG_LOG, "DEBUG");
        final FakeHttpHeaders out = new FakeHttpHeaders().readOnly();

        ReadOnlyCarriers.assertSkipped(fixture, "SPRING_WEB_HTTP_CLIENT", () -> {
            Map<String, Object> rec = clientRec(out, new FakeHttpHeaders());
            rec.put("DTRACE", dtraceContext());
            return rec;
        }, out::writes);

        assertTrue(out.isEmpty());
    }

    @Test
    public void httpClientAddsNoHeadersWithoutDtraceContext() {
        start(false);
        FakeHttpHeaders out = new FakeHttpHeaders();
        Map<String, Object> rec = clientRec(out, new FakeHttpHeaders());
        rec.put("x-b3-traceid", "stray");

        fixture.run("SPRING_WEB_HTTP_CLIENT", rec, SpyLib.ON_ENTER);

        assertTrue(out.toString(), out.isEmpty());
    }

    @Test
    public void httpClientCanBeSwitchedOff() {
        start(false, "spring.http.client", "no");
        assertFalse(fixture.sdefs().containsKey("SPRING_WEB_HTTP_CLIENT"));
    }

    @Test
    public void httpClientTraceFollowsItsOwnKey() {
        start(false, "spring.http.client.trace", "no");
        Map<String, Object> rec = clientRec(new FakeHttpHeaders().with("A", "1"), new FakeHttpHeaders());

        fixture.run("SPRING_WEB_HTTP_CLIENT", rec, SpyLib.ON_ENTER);

        assertNull(fixture.traceAttrs().get("http.header.out.A"));
        assertNull(fixture.traceAttrs().get("http.url"));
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

        assertEquals(attrs.toString(), "orders", attrs.get("message.exchange"));
        assertEquals("new", attrs.get("message.routing_key"));
        assertEquals("amqp", attrs.get("component"));
        assertEquals("amqp-1", attrs.get("message_bus.destination"));
        assertEquals("shop", attrs.get("message.header.out.app"));
        assertEquals("PRODUCER", attrs.get("span.kind"));
        Map<String, String> expected = ContextHeaders.expected(rec);
        assertTrue(expected.toString(), expected.containsKey("x-b3-traceid"));
        for (Map.Entry<String, String> e : expected.entrySet()) {
            assertEquals(e.getKey(), e.getValue(), headers.get(e.getKey()));
        }
        assertEquals("shop", headers.get("app"));
        assertTrue(statKeys("rabbit").contains("SEND"));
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
        assertEquals(attrs.toString(), "orders", attrs.get("message.exchange"));
        assertEquals("new", attrs.get("message.routing_key"));
        assertEquals("amqp-1", attrs.get("message_bus.source"));
        assertEquals("shop", attrs.get("message.header.in.app"));
        assertTrue(statKeys("rabbit").contains("RECV"));
    }

    @Test
    public void rabbitIsGatedBySpringTraceAndStatsAndItsOwnSwitch() {
        start(false, "spring.trace", "no", "spring.stats", "no");
        Map<String, Object> rec = sendRec(new LinkedHashMap<String, Object>());

        fixture.run("SPRING_AMQP_RABBIT_SEND", rec, SpyLib.ON_ENTER, SpyLib.ON_SUBMIT);

        assertNull(fixture.traceAttrs().get("message.exchange"));
        assertFalse(statKeys("rabbit").contains("SEND"));
        fixture.close();

        start(false, "spring.amqp.rabbit", "no");
        assertFalse(fixture.sdefs().containsKey("SPRING_AMQP_RABBIT_SEND"));
        assertFalse(fixture.sdefs().containsKey("SPRING_AMQP_RABBIT_RECV"));
    }
}
