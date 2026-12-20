package com.jitlogic.zorka.instrument.http;

import com.example.http.mvc.DispatcherType;
import com.example.http.mvc.MvcChain;
import com.example.http.mvc.MvcHandlerMethod;
import com.example.http.mvc.MvcModelAndView;
import com.example.http.mvc.MvcRequest;
import com.example.http.mvc.Scenario;
import org.junit.Test;

import java.io.IOException;
import java.util.Map;

import static org.junit.Assert.*;

/** {@code SPRING_MVC_EXCEPTION} and {@code SPRING_MVC_RENDER} through the real dispatch of the stub dispatcher. */
public class SpringMvcModuleErrorUnitTest extends SpringMvcTestBase {

    private static Scenario failing(int resolvedStatus, boolean unresolved) {
        Scenario s = new Scenario();
        s.chain = new MvcChain(MvcHandlerMethod.show());
        s.failure = new IllegalStateException("boom");
        s.resolvedStatus = resolvedStatus;
        s.unresolved = unresolved;
        return s;
    }

    private static MvcRequest request(DispatcherType type) {
        return MvcRequest.of(type, "GET", "/fail", "/fail/{kind}");
    }

    private static Scenario viewing(Object view) {
        Scenario s = new Scenario();
        s.chain = new MvcChain(MvcHandlerMethod.show());
        s.view = view;
        return s;
    }

    @Test
    public void resolvedServerErrorSetsTheExceptionType() {
        Map<String, Object> attrs = serve(failing(503, false), false, request(DispatcherType.REQUEST));

        assertEquals("java.lang.IllegalStateException", attrs.get("error.type"));
        assertEquals("503", attrs.get("http.response.status_code"));
        assertEquals("boom", attrs.get("exception.message"));
        assertEquals("the dispatch ended normally", null, thrown.get(0));
    }

    @Test
    public void resolvedServerErrorUnderJakartaNames() {
        Map<String, Object> attrs = serve(failing(503, false), true, request(DispatcherType.REQUEST));

        assertEquals("java.lang.IllegalStateException", attrs.get("error.type"));
    }

    @Test
    public void resolvedClientErrorSetsNone() {
        Map<String, Object> attrs = serve(failing(409, false), false, request(DispatcherType.REQUEST));

        assertEquals("409", attrs.get("http.response.status_code"));
        assertFalse(attrs.toString(), attrs.containsKey("error.type"));
        assertEquals(1L, f.zabbix("http.server.calls[GET,/fail/{kind},409]"));
    }

    @Test
    public void unresolvedExceptionSetsTheTypeAndPassesThrough() {
        Scenario s = failing(500, true);
        Map<String, Object> attrs = serve(s, false, request(DispatcherType.REQUEST));

        assertEquals("java.lang.IllegalStateException", attrs.get("error.type"));
        assertSame("the dispatcher still throws the same exception", s.failure, thrown.get(0));
    }

    @Test
    public void unresolvedExceptionOfAnAsyncDispatchSetsTheType() {
        Scenario s = failing(500, true);
        s.failure = new IOException("io");
        Map<String, Object> attrs = serve(s, false, request(DispatcherType.ASYNC));

        assertEquals("java.io.IOException", attrs.get("error.type"));
        assertSame(s.failure, thrown.get(0));
    }

    @Test
    public void errorDispatchSetsNoErrorFromTheResolver() {
        Map<String, Object> attrs = serve(failing(503, false), false, request(DispatcherType.ERROR));

        assertNotEquals("java.lang.IllegalStateException", attrs.get("error.type"));
    }

    @Test
    public void plainViewNameIsRecordedWithARenderDuration() {
        Scenario s = viewing(new MvcModelAndView("mvc/greeting", null));
        s.renderMillis = 20;
        Map<String, Object> attrs = serve(s, false, request(DispatcherType.REQUEST));

        assertEquals("mvc/greeting", attrs.get("spring.mvc.view.name"));
        Object d = attrs.get("spring.mvc.view.render_duration");
        assertTrue(String.valueOf(d), d instanceof Double);
        assertTrue("seconds: " + d, (Double) d >= 0.02 && (Double) d < 5.0);
    }

    @Test
    public void viewNameUnderJakartaNames() {
        Map<String, Object> attrs = serve(viewing(new MvcModelAndView("v", null)), true,
            request(DispatcherType.REQUEST));

        assertEquals("v", attrs.get("spring.mvc.view.name"));
    }

    @Test
    public void redirectAndForwardPrefixesAreRecordedWithoutTheRest() {
        Map<String, Object> attrs = serve(viewing(new MvcModelAndView("redirect:/x?id=1", null)), false,
            request(DispatcherType.REQUEST));
        assertEquals("redirect", attrs.get("spring.mvc.view.name"));

        tearDown();
        setUp();
        attrs = serve(viewing(new MvcModelAndView("forward:/y/42", null)), false, request(DispatcherType.REQUEST));
        assertEquals("forward", attrs.get("spring.mvc.view.name"));
    }

    @Test
    public void viewObjectWithoutANameGivesItsSimpleClassName() {
        Map<String, Object> attrs = serve(viewing(new MvcModelAndView(null, new MvcModelAndView.RedirectView())),
            false, request(DispatcherType.REQUEST));

        assertEquals("RedirectView", attrs.get("spring.mvc.view.name"));
    }

    @Test
    public void anonymousViewClassRecordsNothing() {
        Map<String, Object> attrs = serve(viewing(new MvcModelAndView(null, new Object() { })), false,
            request(DispatcherType.REQUEST));

        assertFalse(attrs.toString(), attrs.containsKey("spring.mvc.view.name"));
        assertFalse(attrs.toString(), attrs.containsKey("spring.mvc.view.render_duration"));
    }

    @Test
    public void renderFailureIsRecordedAndPassesThrough() {
        Scenario s = viewing(new MvcModelAndView("broken", null));
        s.renderFailure = new IllegalArgumentException("no such view");
        Map<String, Object> attrs = serve(s, false, request(DispatcherType.REQUEST));

        assertEquals("broken", attrs.get("spring.mvc.view.name"));
        assertTrue(attrs.containsKey("spring.mvc.view.render_duration"));
        assertSame(s.renderFailure, thrown.get(0));
    }
}
