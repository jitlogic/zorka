package com.jitlogic.zorka.instrument.http;

import com.example.http.mvc.MvcRequest;
import com.example.http.mvc.MvcResponse;
import com.example.http.mvc.Scenario;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import org.junit.After;
import org.junit.Before;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;

/**
 * Base of the {@code http/spring-mvc} tests: the real dispatch of the stub {@code DispatcherServlet} inside an
 * instrumented servlet, so that its Probes reach the request the server begin point bound.
 */
abstract class SpringMvcTestBase {

    HttpDispatchFixture f;
    /** What each dispatch of the last {@link #serve} threw, in order (null: it returned). */
    final List<Throwable> thrown = new ArrayList<Throwable>();

    @Before
    public void setUp() {
        f = HttpDispatchFixture.start(new String[]{"http", "http/spring-mvc"});
    }

    @After
    public void tearDown() {
        f.close();
    }

    /** Dispatches each request in turn, inside one servlet request; @return the attributes of the one server Span */
    Map<String, Object> serve(Scenario s, boolean jakarta, MvcRequest... dispatches) {
        return serve(s, jakarta, new MvcResponse(), dispatches);
    }

    /** As above, with the response of the test. */
    Map<String, Object> serve(Scenario s, boolean jakarta, final MvcResponse res, MvcRequest... dispatches) {
        final Object dispatcher = f.instantiate("org.springframework.web.servlet.DispatcherServlet", s);
        final Class<?> reqType = jakarta ? jakarta.servlet.http.HttpServletRequest.class
            : javax.servlet.http.HttpServletRequest.class;
        final Class<?> resType = jakarta ? jakarta.servlet.http.HttpServletResponse.class
            : javax.servlet.http.HttpServletResponse.class;
        final Method dispatch;
        try {
            dispatch = dispatcher.getClass().getMethod("dispatch", reqType, resType);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
        final MvcRequest first = dispatches[0];
        final MvcRequest[] all = dispatches;
        Object servlet = f.instantiate(jakarta ? "com.example.http.TestJakartaServlet" : "com.example.http.TestServlet",
            (Runnable) () -> {
                for (MvcRequest r : all) {
                    try {
                        dispatch.invoke(dispatcher, r, res);
                        thrown.add(null);
                    } catch (InvocationTargetException e) {
                        thrown.add(e.getCause());
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                }
            });
        f.clear();
        if (jakarta) {
            ((jakarta.servlet.Servlet) servlet).service(first, res);
        } else {
            ((javax.servlet.Servlet) servlet).service(first, res);
        }
        List<TraceRecord> spans = f.spans();
        assertEquals(spans.toString(), 1, spans.size());
        return f.attrs(spans.get(0));
    }

}
