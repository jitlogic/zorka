package com.jitlogic.zorka.instrument.http;

import com.example.http.TestRequest;
import com.example.http.TestResponse;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import org.junit.After;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Privacy at defaults through the real dispatch: a request with a secret in the query, a cookie, the
 * {@code Authorization} header and a handler argument ({@code SPRING_WEB_INVOCABLE_HANDLER}) leaves no secret in any
 * Span; with header capture on, only the listed, allowed header is recorded.
 */
public class HttpPrivacyDispatchUnitTest {

    private HttpDispatchFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private List<TraceRecord> request(String... props) throws Exception {
        f = HttpDispatchFixture.start(new String[]{"http", "apache/catalina", "libs/spring5"}, props);
        final Object handler = f.instantiate("org.springframework.web.method.support.InvocableHandlerMethod");
        Object servlet = f.instantiate("com.example.http.TestServlet", (Runnable) () -> {
            try {
                handler.getClass().getMethod("doInvoke", Object[].class)
                    .invoke(handler, (Object) new Object[]{"{\"token\":\"SECRET4\"}"});
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        Object valve = f.instantiate("org.apache.catalina.core.StandardEngineValve", servlet);
        TestRequest req = new TestRequest("POST", "/p")
            .query("t=SECRET1")
            .param("t", "SECRET1")
            .header("Cookie", "s=SECRET2")
            .header("Authorization", "Bearer SECRET3")
            .header("X-Test", "v");
        valve.getClass().getMethod("invoke", Object.class, Object.class).invoke(valve, req, new TestResponse(200));
        List<TraceRecord> spans = f.spans();
        assertEquals(spans.toString(), 2, spans.size());
        return spans;
    }

    private void assertNoSecret(List<TraceRecord> spans) {
        for (TraceRecord s : spans) {
            for (Map.Entry<String, Object> e : f.attrs(s).entrySet()) {
                assertFalse(e.toString(), String.valueOf(e.getValue()).contains("SECRET"));
            }
        }
    }

    private Map<String, Object> server(List<TraceRecord> spans) {
        for (TraceRecord s : spans) {
            if ("http".equals(f.type(s))) {
                return f.attrs(s);
            }
        }
        throw new AssertionError("no http span in " + spans);
    }

    @Test
    public void noSecretInAnySpanAtDefaults() throws Exception {
        List<TraceRecord> spans = request();

        assertNoSecret(spans);
        assertNull(server(spans).get("http.request.header.x-test"));
    }

    @Test
    public void onlyTheListedAllowedHeaderIsRecorded() throws Exception {
        List<TraceRecord> spans = request("http.headers", "yes", "http.headers.include", "x-test,authorization,cookie");

        assertNoSecret(spans);
        Map<String, Object> attrs = server(spans);
        assertEquals("v", attrs.get("http.request.header.x-test"));
        for (String k : attrs.keySet()) {
            assertTrue(k, !k.startsWith("http.request.header.") || k.equals("http.request.header.x-test"));
        }
    }
}
