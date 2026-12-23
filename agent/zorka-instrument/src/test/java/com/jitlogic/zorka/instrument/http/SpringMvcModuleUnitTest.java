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
import org.junit.Before;
import org.junit.Test;
import org.springframework.web.method.HandlerMethod;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * {@code http/spring-mvc} through the real dispatch: the stub {@code DispatcherServlet} runs inside an instrumented
 * servlet, so its Probes reach the request the server begin point bound. Route, handler, resolved exception and
 * view render, under the javax and the jakarta names.
 */
public class SpringMvcModuleUnitTest extends SpringMvcTestBase {

    static final String SHOW = MvcHandlerMethod.Controller.class.getName() + ".show";

    private static Scenario matched() {
        Scenario s = new Scenario();
        s.chain = new MvcChain(MvcHandlerMethod.show());
        return s;
    }

    private static MvcRequest request(String pattern) {
        return MvcRequest.of(DispatcherType.REQUEST, "GET", "/items/7", pattern);
    }

    @Test
    public void requestDispatchSetsRouteAndHandlerJavax() {
        Map<String, Object> attrs = serve(matched(), false, request("/items/{id}"));

        assertEquals("/items/{id}", attrs.get("http.route"));
        assertEquals(SHOW, attrs.get("code.function.name"));
        assertEquals(1L, f.zabbix("http.server.calls[GET,/items/{id},200]"));
    }

    @Test
    public void requestDispatchSetsRouteAndHandlerJakarta() {
        Map<String, Object> attrs = serve(matched(), true, request("/items/{id}"));

        assertEquals("/items/{id}", attrs.get("http.route"));
        assertEquals(SHOW, attrs.get("code.function.name"));
    }

    /** A parked request holds its attributes, so equal values of all requests are one String. */
    @Test
    public void requestsShareTheHandlerNameAndTheProtocolVersion() {
        Map<String, Object> a = serve(matched(), true, request("/items/{id}"));
        Map<String, Object> b = serve(matched(), true, request("/items/{id}"));

        assertSame(a.get("code.function.name"), b.get("code.function.name"));
        assertEquals("1.1", a.get("network.protocol.version"));
        assertSame(a.get("network.protocol.version"), b.get("network.protocol.version"));
    }

    @Test
    public void noMatchingHandlerSetsNothingAndIsCountedAsUnmatched() {
        Scenario s = new Scenario();
        Map<String, Object> attrs = serve(s, false, request("/leftover/{x}"));

        assertFalse(attrs.containsKey("http.route"));
        assertFalse(attrs.containsKey("code.function.name"));
        assertEquals(1L, f.zabbix("http.server.calls[GET,(unmatched),404]"));
    }

    @Test
    public void requestWithoutAPatternAttributeHasNoRouteButTheHandler() {
        Map<String, Object> attrs = serve(matched(), false, request(null));

        assertFalse(attrs.containsKey("http.route"));
        assertEquals(SHOW, attrs.get("code.function.name"));
    }

    @Test
    public void errorForwardAndAsyncDispatchesNeverReplaceTheRoute() {
        for (DispatcherType type : new DispatcherType[]{DispatcherType.ERROR, DispatcherType.FORWARD,
            DispatcherType.ASYNC, DispatcherType.INCLUDE}) {
            tearDown();
            setUp();
            Map<String, Object> attrs = serve(matched(), false, request("/items/{id}"),
                MvcRequest.of(type, "GET", "/error", "/error"));

            assertEquals(type.name(), "/items/{id}", attrs.get("http.route"));
            assertEquals(type.name(), SHOW, attrs.get("code.function.name"));
        }
    }

    @Test
    public void nonRequestDispatchAloneSetsNoRoute() {
        Map<String, Object> attrs = serve(matched(), false, MvcRequest.of(DispatcherType.ERROR, "GET", "/error",
            "/error"));

        assertFalse(attrs.containsKey("http.route"));
        assertFalse(attrs.containsKey("code.function.name"));
    }

    @Test
    public void functionalHandlerHasARouteAndNoFunctionName() {
        Scenario s = new Scenario();
        s.chain = new MvcChain((Runnable) () -> { });
        Map<String, Object> attrs = serve(s, false, request("/fn/{name}"));

        assertEquals("/fn/{name}", attrs.get("http.route"));
        assertFalse(attrs.containsKey("code.function.name"));
    }

    /** A controller with an overloaded method and one that {@link Other} has too. */
    public static class Overloaded {
        public String show(String id) {
            return id;
        }

        public String show(Integer id) {
            return "" + id;
        }

        public String list() {
            return "";
        }
    }

    /** A second controller with a method of the same name. */
    public static class Other {
        public String list() {
            return "";
        }
    }

    private Object function(Object handler) {
        Scenario s = new Scenario();
        s.chain = new MvcChain(handler);
        return serve(s, true, request("/items/{id}")).get("code.function.name");
    }

    @Test
    public void springsHandlerMethodsAreNamedByBeanClassAndMethod() {
        String prefix = SpringMvcModuleUnitTest.class.getName();
        for (int i = 0; i < 2; i++) { // the second time from what was kept
            assertEquals(prefix + "$Overloaded.show",
                function(HandlerMethod.of(Overloaded.class, "show", String.class)));
            assertEquals(prefix + "$Overloaded.show",
                function(HandlerMethod.of(Overloaded.class, "show", Integer.class)));
            assertEquals(prefix + "$Overloaded.list", function(HandlerMethod.of(Overloaded.class, "list")));
            assertEquals(prefix + "$Other.list", function(HandlerMethod.of(Other.class, "list")));
        }
        assertNull("no method", function(new HandlerMethod(Other.class, null)));
        assertNull("no bean type", function(new HandlerMethod(null, null)));
    }

    @Test
    public void aRequestWithoutADispatcherTypeSetsNothing() {
        Map<String, Object> attrs = serve(matched(), false, MvcRequest.of(null, "GET", "/items/7", "/items/{id}"));

        assertFalse(attrs.containsKey("http.route"));
        assertFalse(attrs.containsKey("code.function.name"));
    }
}
