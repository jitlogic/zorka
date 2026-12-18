package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.http.HttpService;
import org.junit.Test;

import java.util.HashMap;

import static org.junit.Assert.assertEquals;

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
    public void removingAnUnknownEndpointIsHarmless() {
        HttpService svc = service();
        svc.removeEndpoint("/metrics");
        svc.removeEndpoint("/metrics");
        assertEquals(404, svc.handle(HttpMessage.GET("/metrics")).getStatus());
    }
}
