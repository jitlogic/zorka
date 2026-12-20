package com.jitlogic.zorka.instrument.http;

import com.example.http.HostileResponse;
import com.example.http.TestRequest;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * A forced Probe failure ({@code InjectedFault} from every getter the chain reads) in {@code SERVLET_HTTP} and
 * {@code SPRING_WEB_HTTP_CLIENT} through the real dispatch: the application call runs and returns as without the
 * agent, and no request stays open.
 */
public class HttpForcedFailureUnitTest {

    private HttpDispatchFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    @Test
    public void servletBodyRunsAndReturnsNormally() {
        f = HttpDispatchFixture.start(new String[]{"http"});
        final boolean[] ran = new boolean[1];
        javax.servlet.Servlet s = (javax.servlet.Servlet) f.instantiate("com.example.http.TestServlet",
            (Runnable) () -> ran[0] = true);

        s.service(new TestRequest("GET", "/f"), new HostileResponse());

        assertTrue(ran[0]);
        assertEquals("the Probe ran", 1, f.spans().size());
        HttpModule http = f.fixture().module(HttpModule.class);
        assertEquals(0L, http.activeRequests());
        assertFalse(http.serverActive());
    }

    @Test
    public void springClientResultIsUnchanged() throws Exception {
        f = HttpDispatchFixture.start(new String[]{"http", "http/spring-client"});
        Object req = f.instantiate("org.springframework.http.client.AbstractClientHttpRequest");

        assertEquals("response", req.getClass().getMethod("execute").invoke(req));
        assertFalse(f.fixture().module(HttpModule.class).clientActive());
        assertEquals("the Probe ran", 1, f.spans().size());
    }
}
