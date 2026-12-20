package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

/** {@code JERSEY2_SERVICE} on a fake {@code ContainerRequest}: an {@code http} Span and {@code jaxrs.server}. */
public class JerseyModuleSmokeUnitTest {

    /** {@code ContainerRequest}. */
    public static class FakeRequest {
        private final String method;

        FakeRequest(String method) {
            this.method = method;
        }

        public URI getRequestUri() {
            return URI.create("http://host:8080/api/items?x=1");
        }

        public URI getBaseUri() {
            return URI.create("http://host:8080/api/");
        }

        public String getMethod() {
            return method;
        }
    }

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private Map<String, Object> run(String method, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).modules("libs/jersey");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("REQ", new FakeRequest(method));
        rec.put("T", 2000000L);
        return fixture.run("JERSEY2_SERVICE", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
    }

    @Test
    public void requestIsAnHttpServerSpanAndOneCallOfTheJaxrsMetric() {
        run("GET");
        Map<String, Object> attrs = fixture.traceAttrs();

        assertEquals("http", fixture.traceType());
        assertEquals("SERVER", attrs.get("span.kind"));
        assertEquals("http://host:8080/api/items?x=1", attrs.get("url.full"));
        assertEquals("GET", attrs.get("http.request.method"));
        for (String k : new String[]{"rest.service", "http.url", "http.method", "SERVICE"}) {
            assertFalse(k, attrs.containsKey(k));
        }
        assertEquals(1L, fixture.zabbix("jaxrs.server.calls[GET]"));
        assertEquals(1L, fixture.zabbix("jaxrs.server.calls[]"));
    }

    @Test
    public void unknownMethodIsOtherInTheMetricAndKeptInTheSpan() {
        run("FOO");

        assertEquals("FOO", fixture.traceAttrs().get("http.request.method"));
        assertEquals(1L, fixture.zabbix("jaxrs.server.calls[_OTHER]"));
    }

    @Test
    public void metricCountsWithTracingOff() {
        run("GET", "rest.trace", "no");

        assertNull(fixture.traceAttrs().get("url.full"));
        assertEquals(1L, fixture.zabbix("jaxrs.server.calls[GET]"));
    }
}
