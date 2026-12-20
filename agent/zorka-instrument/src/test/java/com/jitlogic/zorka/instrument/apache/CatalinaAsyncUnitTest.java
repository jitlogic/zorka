package com.jitlogic.zorka.instrument.apache;

import com.example.http.AsyncRequest;
import com.jitlogic.zorka.instrument.test.support.ServletAsyncContract;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;

/**
 * Servlet async on Tomcat: {@code CATALINA_HTTP} on {@code StandardEngineValve.invoke} (key: the connector Request),
 * terminal event {@code AsyncContextImpl.fireOnComplete}, markers {@code timeout} and {@code setErrorState}.
 */
public class CatalinaAsyncUnitTest extends ServletAsyncContract {

    @Override
    protected String[] modules() {
        return new String[]{"http", "apache/catalina"};
    }

    @Override
    protected boolean recycling() {
        return true;
    }

    @Test
    public void errorPageRunBySetErrorStateBeginsNoSecondServerSpan() throws Exception {
        final Exchange x = pending("/async/timeout");
        onOtherThread(() -> {
            x.timeoutMarker();
            x.req.getResponse().setStatus(500);
            // no listener ended it: Tomcat's setErrorState forwards to the error page, outside the engine valve
            Object servlet = servlet(ServletAsyncContract::work);
            call(x.req.getAsyncContextInternal(), "errorPage", (Runnable) () -> {
                try {
                    call(servlet, "service", x.req, x.req.getResponse());
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            x.errorMarker(null);
            x.terminal(null);
        });

        Map<String, Object> attrs = f.attrs(oneHttpSpan());
        assertEquals(describe(), 1, f.spans().size());
        assertEquals("timeout", attrs.get("zorka.http.async.outcome"));
        assertEquals(1L, calls(""));
    }

    @Override
    protected Exchange exchange(AsyncRequest req) {
        return new Exchange(req) {
            private Object asyncContext;

            private void invoke(Runnable body) throws Exception {
                Object valve = f.instantiate("org.apache.catalina.core.StandardEngineValve", servlet(body));
                call(valve, "invoke", req, req.getResponse());
            }

            @Override
            public void dispatch(Runnable body) throws Exception {
                invoke(body);
            }

            @Override
            public void startAsync() {
                asyncContext = f.instantiate("org.apache.catalina.core.AsyncContextImpl", req);
                req.asyncContext(asyncContext).asyncStarted(true);
            }

            @Override
            public void redispatch(Runnable body) throws Exception {
                // Tomcat: not "async started" while the async dispatch runs; the async context stays
                req.asyncStarted(false);
                invoke(body);
            }

            @Override
            public void terminal(Throwable error) throws Exception {
                if (asyncContext != null) {
                    call(asyncContext, "fireOnComplete");
                }
            }

            @Override
            public void timeoutMarker() throws Exception {
                call(asyncContext, "timeout");
            }

            @Override
            public void errorMarker(Throwable t) throws Exception {
                call(asyncContext, "setErrorState", t, true);
            }

            @Override
            public void recycle() {
                req.asyncStarted(false).asyncContext(null);
            }
        };
    }
}
