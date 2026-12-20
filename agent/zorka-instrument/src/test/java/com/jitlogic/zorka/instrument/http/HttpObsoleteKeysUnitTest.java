package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.util.List;

import static org.junit.Assert.*;

/** Every key the HTTP span model retires logs exactly one warning naming what replaces it. */
public class HttpObsoleteKeysUnitTest {

    private static final String[][] KEYS = {
        {"http.instrument.servlet", "http.server.instrument"},
        {"http.instrument.catalina", "http.server.instrument"},
        {"http.instrument.jetty", "http.server.instrument"},
        {"http.instrument.undertow", "http.server.instrument"},
        {"spring.instrument.all", "http.server.instrument"},
        {"spring.instrument.invocable.handler", "http.server.instrument"},
        {"spring.http.client", "http.client.instrument"},
        {"jvm.httpclient.trace", "http.client.instrument"},
        {"spring.http.client.trace", "http.trace"},
        {"spring.http.client.trace.time", "http.trace.time"},
        {"apache.httpclient.trace", "http.trace"},
        {"apache.httpclient.trace.time", "http.trace.time"},
        {"http.stats.congestion", "http.server.active_requests"},
        {"http.headers.exclude", "http.headers.include"},
    };

    @Test
    public void eachObsoleteKeyWarnsOnceWithItsHint() {
        try (LogCapture log = LogCapture.start()) {
            InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true)
                .modules("http", "apache/catalina", "servers/jetty", "servers/undertow", "libs/spring5",
                    "apache/httpclient", "jvm", "http/spring-client", "http/jdk-client");
            for (String[] k : KEYS) {
                b.prop(k[0], "no");
            }
            try (InstrumentFixture f = b.start()) {
                List<String> warns = log.lines(ZorkaLogLevel.WARN);
                for (String[] k : KEYS) {
                    int n = 0;
                    for (String l : warns) {
                        if (l.contains("'" + k[0] + "'") && l.contains("obsolete") && l.contains(k[1])) {
                            n++;
                        }
                    }
                    assertEquals(k[0] + " in " + warns, 1, n);
                }
                assertNotNull("old switches switch nothing off", f.sdefs().get("CATALINA_HTTP"));
            }
        }
    }
}
