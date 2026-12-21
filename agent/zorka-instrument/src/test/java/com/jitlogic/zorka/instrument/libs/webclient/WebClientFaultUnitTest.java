package com.jitlogic.zorka.instrument.libs.webclient;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import org.junit.Test;

import java.io.IOException;
import java.net.ConnectException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.*;

/**
 * Failures inside the {@code libs/webclient} Probes never reach the application: a request whose headers refuse writes
 * and whose native request throws leaves {@code writeTo} unchanged, and what the application sees (results, errors,
 * the headers sent apart from the trace context) is the same with and without the Module. The fault-injection kit
 * ({@code FaultInjectionUnitTest}) covers every processor with nulls, wrong types and hostile objects.
 */
public class WebClientFaultUnitTest extends WebClientTestBase {

    @Test
    public void aHostileRequestLeavesWriteToUnchangedAndTheSpanEndsOnce() {
        start();
        long spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
        Map<String, Object> flow = webClient("GET", "http://svc/a", null);

        Object ret = call("hostileWrite", flow);
        attempt(flow);
        respond(flow, 200);

        assertNotNull("writeTo returned its commit", ret);
        assertEquals("200", attrs(onlyClientSpan()).get("http.response.status_code"));
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
        assertEquals(1L, clientCalls(""));
    }

    @Test
    public void theApplicationSeesTheSameWithAndWithoutTheModule() throws Exception {
        start();
        List<Object> with = run();
        f.close();
        f = null;
        startWith(new String[]{"http"});
        List<Object> without = run();

        assertEquals(without, with);
        assertFalse(with.isEmpty());
    }

    /** What the application sees of a few requests: errors, sent headers (without the trace context), statuses. */
    private List<Object> run() {
        List<Object> seen = new ArrayList<Object>();
        Map<String, Object> ok = webClient("POST", "http://svc/a", Collections.singletonMap("x-app", "1"));
        seen.add(visible(attempt(ok)));
        respond(ok, 200);
        seen.add(String.valueOf(ok.get("error")));
        seen.add(String.valueOf(call("ops", ok).getClass().getName()));

        Map<String, Object> refused = webClient("GET", "http://svc:1/a", null);
        fail(refused, new ConnectException("Connection refused"));
        Throwable e = (Throwable) refused.get("error");
        seen.add(e.getClass().getName() + ":" + e.getMessage() + ":" + e.getCause().getMessage());

        Map<String, Object> direct = direct("GET", "http://svc/b", APP_TP);
        seen.add(visible(attempt(direct)));
        fail(direct, new IOException("Connection reset"));
        seen.add(visible(attempt(direct)));
        fail(direct, new IOException("broken"));
        seen.add(((Throwable) direct.get("error")).getMessage());
        return seen;
    }

    private static Map<String, String> visible(Map<String, String> sent) {
        Map<String, String> m = new TreeMap<String, String>(sent);
        if (!"00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01".equals(m.get("traceparent"))) {
            m.remove("traceparent");
        }
        m.remove("tracestate");
        return m;
    }
}
