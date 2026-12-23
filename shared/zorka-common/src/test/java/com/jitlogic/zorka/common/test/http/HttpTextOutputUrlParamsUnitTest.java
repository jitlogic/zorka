package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.http.HttpServer;
import com.jitlogic.zorka.common.http.HttpTextOutput;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.common.tracedata.PerfTextChunk;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.Assert.*;

/**
 * URL parameters of a push output carry credentials (the InfluxDB password): they reach the server percent-encoded and
 * do not show up in the agent log.
 */
public class HttpTextOutputUrlParamsUnitTest {

    private static final String VALUE = "za\u017c\u00f3\u00a7";

    private static final String ENCODED = "za%C5%BC%C3%B3%C2%A7";

    @Test(timeout = 15000)
    public void testParameterValuesAreSentButNotLogged() throws Exception {
        final List<String> queries = new CopyOnWriteArrayList<String>();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        HttpServer server = new HttpServer("test", "127.0.0.1", 0, new HttpConfig(), new HttpHandler() {
            @Override
            public HttpMessage handle(HttpMessage message) {
                queries.add(message.getQuery());
                return HttpMessage.RESP(400, "refused-test");
            }
        }, executor, null);
        server.start();

        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        try {
            trapper.drain(); // a swap hands over what the old memory trapper held
            HttpTextOutput output = new HttpTextOutput("test",
                    ZorkaUtil.<String, String>map("qlen", "0",
                            "url", "http://127.0.0.1:" + server.getLocalPort() + "/write"),
                    ZorkaUtil.<String, String>map("p", VALUE),
                    null, new MethodCallStatistics());
            output.start();
            output.submit(new PerfTextChunk("test", new byte[] { 'x' }));

            assertEquals(1, queries.size());
            assertTrue(queries.get(0), queries.get(0).contains("p=" + ENCODED));

            boolean warned = false;
            for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
                String text = m + " " + Arrays.deepToString(m.getArgs());
                assertFalse(text, text.contains(ENCODED) || text.contains(VALUE));
                warned |= m.getLogLevel() == ZorkaLogLevel.WARN && text.contains("refused-test");
            }
            assertTrue("refused push not logged: " + trapper.getAll(), warned);
        } finally {
            trapper.drain();
            ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
            server.stop();
            executor.shutdownNow();
        }
    }

    /** A configured URL with RFC 3986 characters in its path and query is accepted and sent as written. */
    @Test(timeout = 15000)
    public void testUrlWithRfcCharactersIsCreatedAndSent() throws Exception {
        final List<String> uris = new CopyOnWriteArrayList<String>();
        final List<String> queries = new CopyOnWriteArrayList<String>();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        HttpServer server = new HttpServer("test", "127.0.0.1", 0, new HttpConfig(), new HttpHandler() {
            @Override
            public HttpMessage handle(HttpMessage message) {
                uris.add(message.getUri());
                queries.add(message.getQuery());
                return HttpMessage.RESP(200, "ok-test");
            }
        }, executor, null);
        server.start();
        try {
            HttpTextOutput output = new HttpTextOutput("test",
                    ZorkaUtil.<String, String>map("qlen", "0",
                            "url", "http://127.0.0.1:" + server.getLocalPort() + "/a+b/write?db=my.db"),
                    ZorkaUtil.<String, String>map("p", "x"),
                    null, new MethodCallStatistics());
            output.start();
            output.submit(new PerfTextChunk("test", new byte[] { 'x' }));

            assertEquals(1, uris.size());
            assertEquals("/a+b/write", uris.get(0));
            assertEquals("?db=my.db&p=x", queries.get(0));
        } finally {
            server.stop();
            executor.shutdownNow();
        }
    }
}
