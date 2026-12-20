package com.jitlogic.zorka.instrument.libs.webflux;

import com.example.http.Ext;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.*;

/**
 * Epic criterion 11 (1), WebFlux part: the fixture Module {@code test/http-ext} sets an attribute through
 * {@code webExchange(<mutated exchange>)} from another thread, and it is on the server Async Span.
 */
public class WebFluxInterfaceUnitTest extends WebFluxTestBase {

    @Test
    public void attributeThroughAMutatedExchangeFromAnotherThreadIsOnTheServerAsyncSpan() throws Exception {
        start();
        Ext ext = (Ext) app.loadClass("com.example.http.ExtCalls").getConstructor().newInstance();

        Map<String, Object> r = serve("uri", "/webflux/items/1", "route", "/webflux/items/{id}", "action", "ext",
            "ext", ext);

        assertEquals("ext", r.get("body"));
        assertEquals("from-another-thread", attrs(onlyServerSpan()).get("ext.exchange"));
    }
}
