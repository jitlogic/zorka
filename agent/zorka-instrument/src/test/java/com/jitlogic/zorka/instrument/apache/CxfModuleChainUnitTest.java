package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.apache.fake.FakeCxfMessage;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.apache.cxf.binding.soap.SoapMessage;
import org.junit.After;
import org.junit.Test;

import javax.xml.namespace.QName;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

/** {@code CXF_SERVICE} and {@code CXF_WS_CLIENT} run on fake CXF messages: names, Trace Type and metrics. */
public class CxfModuleChainUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private InstrumentFixture start(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).modules("apache/cxf");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        return fixture;
    }

    private static Map<String, Object> rec(FakeCxfMessage msg) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("MSG", msg);
        rec.put("T", 2000000L);
        return rec;
    }

    private static Map<String, Object> inMessage(String url, String httpMethod) {
        Map<String, Object> in = new HashMap<String, Object>();
        in.put("org.apache.cxf.request.url", url);
        in.put("org.apache.cxf.request.method", httpMethod);
        return in;
    }

    private void service(FakeCxfMessage msg, int... extraStages) {
        fixture.run("CXF_SERVICE", rec(msg), SpyLib.ON_ENTER, SpyLib.ON_SUBMIT);
    }

    @Test
    public void soapMessageIsAnHttpSpanWithTheOperationAndCountsInTheSoapMetric() {
        start();
        Map<String, Object> in = inMessage("http://host/ws/hello", "POST");
        in.put("javax.xml.ws.wsdl.operation", new QName("urn:x", "sayHello"));

        service(new SoapMessage().in(in));
        Map<String, Object> attrs = fixture.traceAttrs();

        assertEquals("http", fixture.traceType());
        assertEquals("SERVER", attrs.get("span.kind"));
        assertEquals("http://host/ws/hello", attrs.get("url.full"));
        assertEquals("sayHello", attrs.get("rpc.method"));
        assertEquals("POST", attrs.get("http.request.method"));
        for (String k : new String[]{"SERVICE", "METHOD", "HTTP_METHOD", "soap.method"}) {
            assertFalse(k, attrs.containsKey(k));
        }
        assertEquals(1L, fixture.zabbix("soap.server.calls[,sayHello]"));
        assertEquals(1L, fixture.zabbix("soap.server.calls[]"));
        assertEquals(0L, fixture.zabbix("jaxrs.server.calls[]"));
    }

    @Test
    public void restMessageIsAnHttpSpanWithTheQueryAndCountsInTheJaxrsMetric() {
        start();
        Map<String, Object> in = inMessage("http://host/api/items", "GET");
        in.put("org.apache.cxf.message.Message.QUERY_STRING", "a=1&b=2");
        FakeCxfMessage msg = new FakeCxfMessage().in(in);
        msg.put("org.apache.cxf.request.method", "GET");

        service(msg);
        Map<String, Object> attrs = fixture.traceAttrs();

        assertEquals("http", fixture.traceType());
        assertEquals("http://host/api/items", attrs.get("url.full"));
        assertEquals("a=1&b=2", attrs.get("url.query"));
        assertEquals("GET", attrs.get("http.request.method"));
        assertNull(attrs.get("rpc.method"));
        assertEquals(1L, fixture.zabbix("jaxrs.server.calls[GET]"));
        assertEquals(0L, fixture.zabbix("soap.server.calls[]"));
    }

    @Test
    public void metricsKeepCountingWithTracingOff() {
        start("soap.trace", "no");
        Map<String, Object> in = inMessage("http://host/ws/hello", "POST");
        in.put("javax.xml.ws.wsdl.operation", new QName("urn:x", "sayHello"));

        service(new SoapMessage().in(in));

        assertNull(fixture.traceAttrs().get("url.full"));
        assertEquals(1L, fixture.zabbix("soap.server.calls[,sayHello]"));
    }

    @Test
    public void otherMessagesCountNowhere() {
        start();
        service(new FakeCxfMessage().in(inMessage("http://host/x", "POST")));

        assertEquals(0L, fixture.zabbix("soap.server.calls[]"));
        assertEquals(0L, fixture.zabbix("jaxrs.server.calls[]"));
    }

    @Test
    public void statsOffDeclaresNoMetric() {
        start("cxf.stats", "no");
        assertNull(fixture.agent().getMetricStore().find("soap.server.request.duration"));
        assertNull(fixture.agent().getMetricStore().find("jaxrs.server.request.duration"));
    }

    /** {@code JaxWsClientProxy.invoke(proxy, method, args)}: the {@code Method} is argument 2. */
    @Test
    public void wsClientIsAnHttpClientSpanWithTheRpcNames() throws Exception {
        start();
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("MDESC", Runnable.class.getMethod("run"));

        fixture.run("CXF_WS_CLIENT", rec, SpyLib.ON_ENTER);
        Map<String, Object> attrs = fixture.traceAttrs();

        assertEquals("http", fixture.traceType());
        assertEquals("CLIENT", attrs.get("span.kind"));
        assertEquals("run", attrs.get("rpc.method"));
        assertEquals("java.lang.Runnable", attrs.get("rpc.service"));
        assertFalse(attrs.containsKey("soap.method"));
    }
}
