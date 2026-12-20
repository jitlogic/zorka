package com.jitlogic.zorka.instrument.http;

import com.example.http.mvc.DispatcherType;
import com.example.http.mvc.MvcChain;
import com.example.http.mvc.MvcHandlerMethod;
import com.example.http.mvc.MvcModelAndView;
import com.example.http.mvc.MvcRequest;
import com.example.http.mvc.MvcResponse;
import com.example.http.mvc.Scenario;
import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * A forced Probe failure ({@code InjectedFault} from every getter, a {@code toString} that throws) in each Probe of
 * {@code http/spring-mvc}: the stub dispatcher's results and the exception it throws are unchanged, and no request
 * stays open.
 */
public class SpringMvcModuleFaultUnitTest extends SpringMvcTestBase {

    /** Every getter the Probes read throws. */
    static class HostileRequest extends MvcRequest {
        HostileRequest() {
            super("GET", "/hostile");
        }

        @Override
        public DispatcherType getDispatcherType() {
            throw new InjectedFault("HostileRequest.getDispatcherType");
        }

        @Override
        public Object getAttribute(String name) {
            throw new InjectedFault("HostileRequest.getAttribute");
        }
    }

    /** A request of the REQUEST dispatch whose pattern attribute cannot be turned into a string. */
    static class HostilePatternRequest extends MvcRequest {
        HostilePatternRequest() {
            super("GET", "/hostile");
        }

        @Override
        public Object getAttribute(String name) {
            return new Object() {
                @Override
                public String toString() {
                    throw new InjectedFault("pattern.toString");
                }
            };
        }
    }

    static class HostileResponse extends MvcResponse {
        @Override
        public int getStatus() {
            throw new InjectedFault("HostileResponse.getStatus");
        }
    }

    static class HostileChain extends MvcChain {
        HostileChain() {
            super(null);
        }

        @Override
        public Object getHandler() {
            throw new InjectedFault("HostileChain.getHandler");
        }
    }

    static class HostileHandlerMethod extends MvcHandlerMethod {
        HostileHandlerMethod() {
            super(null, null);
        }

        @Override
        public Class<?> getBeanType() {
            throw new InjectedFault("HostileHandlerMethod.getBeanType");
        }

        @Override
        public Method getMethod() {
            throw new InjectedFault("HostileHandlerMethod.getMethod");
        }
    }

    static class HostileModelAndView extends MvcModelAndView {
        HostileModelAndView() {
            super(null, null);
        }

        @Override
        public String getViewName() {
            throw new InjectedFault("HostileModelAndView.getViewName");
        }

        @Override
        public Object getView() {
            throw new InjectedFault("HostileModelAndView.getView");
        }
    }

    private static MvcRequest request() {
        return MvcRequest.of(DispatcherType.REQUEST, "GET", "/hostile", "/f/{id}");
    }

    private void assertSpanAndNoOpenRequest(Map<String, Object> attrs) {
        assertEquals("the servlet's own Span", "/hostile", attrs.get("url.path"));
        HttpModule http = f.fixture().module(HttpModule.class);
        assertEquals(0L, http.activeRequests());
        assertFalse(http.serverActive());
    }

    @Test
    public void handlerProbeWithAHostileRequest() {
        Scenario s = new Scenario();
        s.chain = new MvcChain(MvcHandlerMethod.show());
        Map<String, Object> attrs = serve(s, false, new HostileRequest());

        assertSame(s.chain, s.seenChain);
        assertNull(thrown.get(0));
        assertFalse(attrs.containsKey("http.route"));
        assertSpanAndNoOpenRequest(attrs);
    }

    @Test
    public void handlerProbeWithAHostilePattern() {
        Scenario s = new Scenario();
        s.chain = new MvcChain(MvcHandlerMethod.show());
        Map<String, Object> attrs = serve(s, false, new HostilePatternRequest());

        assertSame(s.chain, s.seenChain);
        assertNull(thrown.get(0));
        assertFalse(attrs.containsKey("http.route"));
        assertSpanAndNoOpenRequest(attrs);
    }

    @Test
    public void handlerProbeWithAHostileChain() {
        Scenario s = new Scenario();
        s.chain = new HostileChain();
        Map<String, Object> attrs = serve(s, false, request());

        assertSame(s.chain, s.seenChain);
        assertNull(thrown.get(0));
        assertEquals("/f/{id}", attrs.get("http.route"));
        assertFalse(attrs.containsKey("code.function.name"));
        assertSpanAndNoOpenRequest(attrs);
    }

    @Test
    public void handlerProbeWithAHostileHandlerMethod() {
        Scenario s = new Scenario();
        s.chain = new MvcChain(new HostileHandlerMethod());
        Map<String, Object> attrs = serve(s, true, request());

        assertSame(s.chain, s.seenChain);
        assertNull(thrown.get(0));
        assertEquals("/f/{id}", attrs.get("http.route"));
        assertFalse(attrs.containsKey("code.function.name"));
        assertSpanAndNoOpenRequest(attrs);
    }

    @Test
    public void exceptionProbeWithAHostileResponse() {
        Scenario s = new Scenario();
        s.chain = new MvcChain(MvcHandlerMethod.show());
        s.failure = new IllegalStateException("boom");
        s.resolvedStatus = 503;
        s.view = new MvcModelAndView("resolved", null);
        Map<String, Object> attrs = serve(s, false, new HostileResponse(), request());

        assertSame("the resolver's result", s.view, s.seenView);
        assertNull(thrown.get(0));
        assertFalse(attrs.toString(), attrs.containsKey("error.type"));
        assertEquals("/f/{id}", attrs.get("http.route"));
    }

    @Test
    public void exceptionProbeWithAHostileRequestOnAnUnresolvedException() {
        Scenario s = new Scenario();
        s.chain = new MvcChain(MvcHandlerMethod.show());
        s.failure = new IllegalStateException("boom");
        s.unresolved = true;
        Map<String, Object> attrs = serve(s, false, new HostileRequest());

        assertSame("the same exception", s.failure, thrown.get(0));
        assertFalse(attrs.containsKey("error.type"));
        assertSpanAndNoOpenRequest(attrs);
    }

    @Test
    public void renderProbeWithAHostileModelAndView() {
        Scenario s = new Scenario();
        s.chain = new MvcChain(MvcHandlerMethod.show());
        s.view = new HostileModelAndView();
        Map<String, Object> attrs = serve(s, false, request());

        assertSame(s.view, s.seenView);
        assertNull(thrown.get(0));
        assertFalse(attrs.containsKey("spring.mvc.view.name"));
        assertSpanAndNoOpenRequest(attrs);
    }

    @Test
    public void renderProbeWithAHostileModelAndViewKeepsTheRenderException() {
        Scenario s = new Scenario();
        s.chain = new MvcChain(MvcHandlerMethod.show());
        s.view = new HostileModelAndView();
        s.renderFailure = new IllegalArgumentException("no such view");
        serve(s, true, request());

        assertSame(s.renderFailure, thrown.get(0));
    }
}
