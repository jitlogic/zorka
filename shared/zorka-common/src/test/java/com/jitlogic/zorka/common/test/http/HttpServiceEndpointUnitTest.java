package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.http.HttpService;
import com.jitlogic.zorka.common.util.ZorkaConfigException;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.Collections;
import java.util.HashMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/** Endpoints of {@link HttpService}, through {@code handle()}: no server is started. */
public class HttpServiceEndpointUnitTest {

    private static HttpService service() {
        return new HttpService("http", new HashMap<String, String>(), null, null);
    }

    private static HttpHandler ok(final String body) {
        return new HttpHandler() {
            @Override
            public HttpMessage handle(HttpMessage message) {
                return HttpMessage.RESP(200, body);
            }
        };
    }

    @Test
    public void removedEndpointAnswers404AndOthersStay() {
        HttpService svc = service();
        svc.addEndpoint("/metrics", ok("m"));
        svc.addEndpoint("/other", ok("o"));
        assertEquals(200, svc.handle(HttpMessage.GET("/metrics")).getStatus());

        svc.removeEndpoint("/metrics");

        assertEquals(404, svc.handle(HttpMessage.GET("/metrics")).getStatus());
        assertEquals("o", svc.handle(HttpMessage.GET("/other")).getBodyAsString());
    }

    @Test
    public void matchedRequestWritesNothingToStdoutOrStderr() {
        HttpService svc = service();
        svc.addEndpoint("/metrics", ok("m"));

        PrintStream origOut = System.out;
        PrintStream origErr = System.err;
        ByteArrayOutputStream capturedOut = new ByteArrayOutputStream();
        ByteArrayOutputStream capturedErr = new ByteArrayOutputStream();
        HttpMessage resp;
        try {
            System.setOut(new PrintStream(capturedOut, true));
            System.setErr(new PrintStream(capturedErr, true));
            resp = svc.handle(HttpMessage.GET("/metrics"));
        } finally {
            System.setOut(origOut);
            System.setErr(origErr);
        }

        assertEquals(200, resp.getStatus());
        assertEquals("", capturedOut.toString());
        assertEquals("", capturedErr.toString());
    }

    @Test
    public void removingAnUnknownEndpointIsHarmless() {
        HttpService svc = service();
        svc.removeEndpoint("/metrics");
        svc.removeEndpoint("/metrics");
        assertEquals(404, svc.handle(HttpMessage.GET("/metrics")).getStatus());
    }

    @Test
    public void unreadableTlsSettingIsNamedAsPrefixDotTls() {
        try {
            new HttpService("http", Collections.singletonMap("tls", "maybe"), null, null);
            fail("no exception");
        } catch (ZorkaConfigException e) {
            assertEquals("http.tls should be set to either 'yes' or 'no' (val=null)", e.getMessage());
        }
    }
}
