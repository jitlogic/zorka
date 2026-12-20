package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import javax.xml.namespace.QName;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

/** {@code AXIS2_SERVER_INVOKE} on a fake {@code MessageContext}: an {@code http} Span and {@code soap.server}. */
public class Axis2ModuleSmokeUnitTest {

    /** {@code AxisOperation}. */
    public static class Operation {
        public QName getName() {
            return new QName("urn:x", "sayHello");
        }
    }

    /** {@code MessageContext}. */
    public static class FakeContext {
        public Operation getAxisOperation() {
            return new Operation();
        }

        public String getAxisService() {
            return "HelloService";
        }

        public String getEnvelope() {
            return "<soap:Envelope/>";
        }

        public String getSoapAction() {
            return "urn:sayHello";
        }
    }

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private void run(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).modules("apache/axis2");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("CTX", new FakeContext());
        rec.put("T", 2000000L);
        fixture.run("AXIS2_SERVER_INVOKE", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
    }

    @Test
    public void callIsAnHttpServerSpanWithRpcNamesAndOneCallOfTheSoapMetric() {
        run();
        Map<String, Object> attrs = fixture.traceAttrs();

        assertEquals("http", fixture.traceType());
        assertEquals("SERVER", attrs.get("span.kind"));
        assertEquals("HelloService", attrs.get("rpc.service"));
        assertEquals("sayHello", attrs.get("rpc.method"));
        assertEquals("<soap:Envelope/>", attrs.get("soap.request.envelope"));
        assertEquals("urn:sayHello", attrs.get("soap.action"));
        for (String k : new String[]{"soap.url", "soap.method", "soap.xml.in"}) {
            assertFalse(k, attrs.containsKey(k));
        }
        assertEquals(1L, fixture.zabbix("soap.server.calls[HelloService,sayHello]"));
        assertEquals(1L, fixture.zabbix("soap.server.calls[]"));
    }

    @Test
    public void metricCountsWithTracingOffAndEnvelopeCanBeLeftOut() {
        run("soap.trace", "no");
        assertNull(fixture.traceAttrs().get("rpc.method"));
        assertEquals(1L, fixture.zabbix("soap.server.calls[HelloService,sayHello]"));
        fixture.close();

        run("soap.fetch.xml.in", "no");
        assertNull(fixture.traceAttrs().get("soap.request.envelope"));
    }
}
