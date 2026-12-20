package com.jitlogic.zorka.instrument.http;

import com.example.http.TestRequest;
import com.example.http.TestResponse;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import org.junit.After;
import org.junit.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.SimpleClientHttpResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * {@code SPRING_WEB_HTTP_CLIENT} on instrumented fixture classes named as Spring's, through the real dispatch: the
 * wrapper and the factory's request are one client Span.
 */
public class SpringClientModuleNestingUnitTest {

    private static final String SERVLET = "com.example.http.TestServlet";
    private static final String SIMPLE = "org.springframework.http.client.SimpleClientHttpRequest";
    private static final String INTERCEPTING = "org.springframework.http.client.InterceptingClientHttpRequest";

    private HttpDispatchFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private List<TraceRecord> clientSpans() {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        for (TraceRecord s : f.spans()) {
            if ("CLIENT".equals(f.attrs(s).get("span.kind"))) {
                ret.add(s);
            }
        }
        return ret;
    }

    private void inServer(Runnable body) {
        javax.servlet.Servlet servlet = (javax.servlet.Servlet) f.instantiate(SERVLET, body);
        servlet.service(new TestRequest("GET", "/front"), new TestResponse(200));
    }

    @Test
    public void anInterceptingWrapperAroundASimpleRequestIsOneClientSpan() {
        f = HttpDispatchFixture.start(new String[]{"http", "http/spring-client"});
        SimpleClientHttpResponse.ASKED.set(0);
        final HttpHeaders headers = new HttpHeaders();
        final ClientHttpRequest simple = (ClientHttpRequest) f.instantiate(SIMPLE, headers, "http://svc:8080/x?q=1",
            "GET", null);
        final ClientHttpRequest req = (ClientHttpRequest) f.instantiate(INTERCEPTING, simple, "http://svc:8080/x?q=1",
            "GET");
        final Object[] resp = new Object[1];

        inServer(() -> {
            try {
                resp[0] = req.execute();
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        });

        assertTrue(resp[0] instanceof SimpleClientHttpResponse);
        List<TraceRecord> spans = clientSpans();
        assertEquals(f.spans().toString(), 1, spans.size());
        Map<String, Object> attrs = f.attrs(spans.get(0));
        assertEquals("http://svc:8080/x", attrs.get("url.full"));
        assertEquals("GET", attrs.get("http.request.method"));
        assertEquals(1, headers.values("traceparent").size());
        assertEquals(spans.get(0).getMarker().getDstate().getSpanIdHex(),
            headers.getFirst("traceparent").split("-")[2]);
        assertEquals("the Simple response was never asked", 0, SimpleClientHttpResponse.ASKED.get());
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }
}
