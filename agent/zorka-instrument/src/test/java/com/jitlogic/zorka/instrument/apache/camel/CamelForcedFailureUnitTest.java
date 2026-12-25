package com.jitlogic.zorka.instrument.apache.camel;

import com.jitlogic.zorka.core.spy.SpyDefinition;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The Probes of {@code apache/camel} through the instrumented fakes with objects that throw, or give nulls and wrong
 * types, wherever only the agent reads them: exchanges are routed and fail as without the agent, no processor throws,
 * and every route Span still ends and is counted once.
 */
public class CamelForcedFailureUnitTest extends CamelTestBase {

    private static final String ROUTE_FAILURE = "com.example.camelapp.CamelScenarios$RouteFailure";
    private static final String SEND_FAILURE = "com.example.camelapp.CamelScenarios$SendFailure";

    @Before
    public void setUp() {
        start();
    }

    @After
    public void noProcessorThrew() {
        for (SpyDefinition sdef : f.sdefs().values()) {
            if (sdef.getFaults() != null) {
                assertEquals(sdef.getName(), 0L, sdef.getFaults().errors());
            }
        }
    }

    @Test
    public void hostileExchangesAreRouted() {
        for (String steps : new String[]{"work,http,seda", "thread:5,http", "join,http", "sub"}) {
            assertNull(steps, send(steps, "hostile"));
            assertNull(steps, send(steps, "hostile,caller,mdc"));
            assertNull(steps, send(steps, "hostile,template"));
        }
        assertEquals("Spans of the routes", 12, spans("integration", "span.kind").stream()
            .filter(r -> "CONSUMER".equalsIgnoreCase(String.valueOf(attr(r, "span.kind")))).count());
        assertEquals(12, metric("calls", ""));
        assertEquals("the route id could not be read", 0, routes().size());
        assertEquals("the context could not be read", 0, spans("integration", "camel.context.name").size());
    }

    @Test
    public void hostileExchangesFailAsWithoutTheAgent() {
        assertEquals(ROUTE_FAILURE, send("fail", "hostile"));
        assertEquals(SEND_FAILURE, send("http-fail", "hostile"));
        assertEquals(SEND_FAILURE, send("thread:5,seda-fail", "hostile"));
        assertEquals(3, metric("calls", ""));
    }

    @Test
    public void hostileEndpointsAreCalled() {
        assertNull(send("hostile,hostile-uri,no-endpoint", ""));

        assertEquals(3, sends().size());
        assertEquals("unknown", attr(sends().get(0), "integration.endpoint"));
        assertRecorded(1, 0);
    }

    @Test
    public void nullsAreLeftOut() {
        assertNull(send("work,thread:50,http", "nulls"));

        assertEquals(0, routes().size());
        assertEquals(1, sends().size());
        assertEquals(1, metric("calls", ""));
    }

    @Test
    public void headersOfWrongTypesAreIgnored() {
        Map<String, Object> h = new HashMap<String, Object>();
        h.put("CamelRedeliveryCounter", "two");
        h.put("traceparent", new Object());
        h.put("b3", new byte[]{(byte) 0xff, 0});
        assertNull(send("work", "", h));

        assertNull(attr(only(routes()), "integration.redelivery.count"));
        assertRecorded(1, 0);
    }

    @Test
    public void anExceptionOfTheFrameReachesTheCaller() {
        try {
            send("throw", "");
            fail();
        } catch (IllegalStateException e) {
            assertEquals("thrown by the route", e.getMessage());
        }
        assertNull(send("http", ""));
        assertTrue("later sends are Spans", sends().size() == 1);
    }
}
