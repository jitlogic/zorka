package com.jitlogic.zorka.instrument.http;

import com.example.http.mvc.DispatcherType;
import com.example.http.mvc.MvcChain;
import com.example.http.mvc.MvcHandlerMethod;
import com.example.http.mvc.MvcModelAndView;
import com.example.http.mvc.MvcRequest;
import com.example.http.mvc.MvcResponse;
import com.example.http.mvc.Scenario;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import org.junit.After;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Privacy at defaults through the real dispatch: a request with a secret in the query, a cookie, the
 * {@code Authorization} header and a redirect view whose URL carries a secret ({@code SPRING_MVC_RENDER}) leaves no
 * secret in any Span; with header capture on, only the listed, allowed header is recorded.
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
        f = HttpDispatchFixture.start(new String[]{"http", "apache/catalina", "http/spring-mvc"}, props);
        Scenario scenario = new Scenario();
        scenario.chain = new MvcChain(MvcHandlerMethod.show());
        scenario.view = new MvcModelAndView("redirect:/next?token=SECRET4", null);
        final Object dispatcher = f.instantiate("org.springframework.web.servlet.DispatcherServlet", scenario);
        final MvcRequest req = MvcRequest.of(DispatcherType.REQUEST, "POST", "/p", "/p");
        req.query("t=SECRET1");
        req.param("t", "SECRET1");
        req.header("Cookie", "s=SECRET2");
        req.header("Authorization", "Bearer SECRET3");
        req.header("X-Test", "v");
        final MvcResponse res = new MvcResponse();
        Object servlet = f.instantiate("com.example.http.TestServlet", (Runnable) () -> {
            try {
                dispatcher.getClass().getMethod("dispatch", javax.servlet.http.HttpServletRequest.class,
                    javax.servlet.http.HttpServletResponse.class).invoke(dispatcher, req, res);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        Object valve = f.instantiate("org.apache.catalina.core.StandardEngineValve", servlet);
        valve.getClass().getMethod("invoke", Object.class, Object.class).invoke(valve, req, res);
        List<TraceRecord> spans = f.spans();
        assertEquals(spans.toString(), 1, spans.size());
        assertEquals("redirect", f.attrs(spans.get(0)).get("spring.mvc.view.name"));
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
