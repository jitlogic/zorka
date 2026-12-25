package com.jitlogic.zorka.instrument.spring.cloud;

import com.example.http.TestRequest;
import com.example.http.TestResponse;
import com.jitlogic.zorka.instrument.libs.webflux.WebFluxTestBase;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import com.jitlogic.zorka.instrument.test.support.ProcessorFaults;
import org.junit.Test;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.RouterFunction;

import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.*;

/**
 * Failures inside the gateway Probes, forced by accessors that throw or return something else on every path they read:
 * the gateway call returns the same object, the request ends once, and nothing reaches the processor guard. The one
 * exception is an Error from an {@code http.*} call: it is no failure of the route, so the Module counts it in its
 * faults and it reaches the processor guard. The fault-injection kit ({@code FaultInjectionUnitTest}) covers every
 * processor with nulls, wrong types and hostile objects.
 */
public class GatewayProbesFaultUnitTest extends WebFluxTestBase {

    /** A route whose id is no String. */
    public static final class NumberedRoute {
        public Object getId() {
            return 7;
        }
    }

    /** A route whose {@code getId} throws an Error that is no {@code LinkageError}. */
    public static final class FailingRoute {
        public Object getId() {
            throw new AssertionError("getId");
        }
    }

    private static final class HostileRoute extends Route {
        HostileRoute() {
            super(null);
        }

        @Override
        public String getId() {
            throw new IllegalStateException("getId");
        }
    }

    private void assertUnchanged(Object... kv) {
        out.clear();
        Object result = new Object();
        Object[] all = new Object[kv.length + 4];
        all[0] = "uri";
        all[1] = "/downstream/x";
        all[2] = "gateway";
        all[3] = result;
        System.arraycopy(kv, 0, all, 4, kv.length);

        Map<String, Object> r = serve(all);

        assertSame(result, r.get("body"));
        assertEquals(200, r.get("status"));
        assertNull(r.get("thrown"));
        assertFalse(attrs(onlyServerSpan()).containsKey("gateway.route.id"));
    }

    @Test
    public void webFluxRoutesThatCannotBeReadLeaveTheCallAlone() {
        startWith(new String[]{"http", "libs/webflux", "spring/cloud"});

        assertUnchanged("gatewayRoute", new Route("echo"), "gatewayHostile", true);
        assertUnchanged("gatewayRoute", new HostileRoute());
        assertUnchanged("gatewayRoute", new Route(null));
        assertUnchanged("gatewayRoute", new NumberedRoute());
        assertUnchanged("gatewayRoute", "no route");

        assertEquals(0L, ((Number) f.zabbix("gateway.route.calls[]")).longValue());
        assertEquals(5L, calls(""));
        ProcessorFaults.assertNone(f);
    }

    @Test
    public void webFluxRouteWhoseIdThrowsAnErrorLeavesTheCallAlone() {
        startWith(new String[]{"http", "libs/webflux", "spring/cloud"});

        assertUnchanged("gatewayRoute", new FailingRoute());

        assertEquals(0L, ((Number) f.zabbix("gateway.route.calls[]")).longValue());
        ProcessorFaults.assertNone(f);
    }

    @Test
    public void webFluxErrorFromAnHttpCallIsCountedAsAFault() {
        startWith(new String[]{"http", "libs/webflux", "spring/cloud"});

        assertUnchanged("gatewayRoute", new Route("echo"), "gatewayFailing", true);

        assertEquals(0L, ((Number) f.zabbix("gateway.route.calls[]")).longValue());
        assertEquals(1L, f.sdefs().get("GATEWAY_WEBFLUX_ROUTE").getFaults().errors());
    }

    @Test
    public void mvcRoutesThatCannotBeReadLeaveTheCallAlone() {
        try (HttpDispatchFixture mvc = HttpDispatchFixture.start(new String[]{"http", "spring/cloud"})) {
            HandlerFunction<Object> handler = r -> "proxied";
            Optional<HandlerFunction<Object>> found = Optional.of(handler);
            IllegalStateException boom = new IllegalStateException("predicate");
            Object[] seen = new Object[3];

            ((javax.servlet.Servlet) mvc.instantiate("com.example.http.TestServlet", (Runnable) () -> {
                seen[0] = route(mvc, r -> found, null).route(null);
                seen[1] = route(mvc, r -> null, "echo").route(null);
                try {
                    route(mvc, r -> {
                        throw boom;
                    }, "echo").route(null);
                } catch (IllegalStateException e) {
                    seen[2] = e;
                }
            })).service(new TestRequest("GET", "/downstream/x"), new TestResponse(200));

            assertSame(found, seen[0]);
            assertNull(seen[1]);
            assertSame(boom, seen[2]);
            assertEquals(1, mvc.spans().size());
            assertFalse(mvc.attrs(mvc.spans().get(0)).containsKey("gateway.route.id"));
            assertEquals(0L, ((Number) mvc.zabbix("gateway.route.calls[]")).longValue());
            ProcessorFaults.assertNone(mvc.fixture());
        }
    }

    @SuppressWarnings("unchecked")
    private static RouterFunction<Object> route(HttpDispatchFixture f, RouterFunction<Object> delegate, String id) {
        return (RouterFunction<Object>) f.instantiate(
            "org.springframework.cloud.gateway.server.mvc.handler.GatewayDelegatingRouterFunction", delegate, id);
    }
}
