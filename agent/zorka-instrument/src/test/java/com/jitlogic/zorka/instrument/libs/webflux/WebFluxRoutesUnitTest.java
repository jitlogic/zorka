package com.jitlogic.zorka.instrument.libs.webflux;

import org.junit.Test;

import static org.junit.Assert.*;

/** Epic criterion 7, reactive part: route templates keep {@code http.server.request.duration} at one series. */
public class WebFluxRoutesUnitTest extends WebFluxTestBase {

    /** @return the discovery rows (label sets) whose route is {@code route} */
    private int series(String route) {
        String json = String.valueOf(f.zabbix("http.server.discovery"));
        String token = "\"" + route.replace("/", "\\/") + "\"";
        int n = 0;
        for (int i = json.indexOf(token); i >= 0; i = json.indexOf(token, i + 1)) {
            n++;
        }
        return n;
    }

    @Test
    public void tenThousandIdsOnOneRouteAreOneSeriesAndUnmatchedPathsOneMore() {
        start();
        for (int i = 0; i < 10000; i++) {
            serve("uri", "/webflux/items/" + i, "route", "/webflux/items/{id}", "action", "ok");
            out.clear();
        }
        for (int i = 0; i < 100; i++) {
            serve("uri", "/nothing/" + i, "action", "ok");
            out.clear();
        }

        assertEquals(10000L, calls("GET,/webflux/items/{id},200"));
        assertEquals(100L, calls("GET,(unmatched),404"));
        assertEquals(1, series("/webflux/items/{id}"));
        assertEquals(1, series("(unmatched)"));
        String json = String.valueOf(f.zabbix("http.server.discovery"));
        assertFalse(json, json.contains("items\\/1\""));
        assertFalse(json, json.contains("nothing"));
    }
}
