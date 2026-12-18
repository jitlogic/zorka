package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.http.HttpServer;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Socket;
import java.net.URL;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

/**
 * The agent's HttpServer serves several requests on one kept-alive connection, and every answer, error statuses
 * included, is complete. Each test starts its own server on an ephemeral port. The server thread is a daemon and
 * the server is not stopped: HttpServer.stop() calls Thread.stop(), which fails on JDK 20+ (see
 * 002-AGENT-STREAMING-FIXES/F-JDK17-TESTS).
 */
public class HttpServerKeepAliveUnitTest {

    private static final Pattern CONTENT_LENGTH = Pattern.compile("\r\nContent-Length: (\\d+)\r\n");

    @Test(timeout = 15000)
    public void unknownPathAfterKeptAliveRequestAnswersAtOnce() throws Exception {
        AtomicInteger connections = new AtomicInteger();
        URL base = new URL("http://127.0.0.1:" + startServer(connections).getLocalPort());

        HttpURLConnection ok = (HttpURLConnection) new URL(base, "/ok").openConnection();
        ok.setReadTimeout(10000);
        assertEquals(200, ok.getResponseCode());
        assertEquals("hello", readAll(ok.getInputStream()));

        HttpURLConnection nope = (HttpURLConnection) new URL(base, "/nope").openConnection();
        nope.setReadTimeout(10000);
        long started = System.currentTimeMillis();
        assertEquals(404, nope.getResponseCode());
        InputStream err = nope.getErrorStream();
        assertNotNull("no body after the 404 status line", err);
        String body = readAll(err);
        long elapsed = System.currentTimeMillis() - started;

        assertEquals("Page not found.", body);
        assertTrue("404 read in " + elapsed + " ms", elapsed < 1000);
        // Both requests must have shared one connection, or the test proves nothing about keep-alive.
        assertEquals(1, connections.get());
    }

    @Test(timeout = 15000)
    public void errorStatusesOnOneSocketAreComplete() throws Exception {
        AtomicInteger connections = new AtomicInteger();
        Socket s = new Socket("127.0.0.1", startServer(connections).getLocalPort());
        try {
            s.setSoTimeout(2000);
            OutputStream os = s.getOutputStream();
            InputStream is = s.getInputStream();
            String[][] cases = { {"/ok", "200", "hello"}, {"/nope", "404", "Page not found."}, {"/fail", "500", "boom"} };

            for (String[] c : cases) {
                os.write(("GET " + c[0] + " HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n").getBytes("US-ASCII"));
                os.flush();

                String head = readHead(is);
                assertTrue("status line of " + c[0] + " in: " + head, head.startsWith("HTTP/1.1 " + c[1] + " "));
                Matcher m = CONTENT_LENGTH.matcher(head);
                assertTrue("no Content-Length in: " + head, m.find());
                byte[] body = new byte[Integer.parseInt(m.group(1))];
                new DataInputStream(is).readFully(body);
                assertEquals(c[2], new String(body, "US-ASCII"));
            }
        } finally {
            s.close();
        }
        assertEquals(1, connections.get());
    }

    private static HttpServer startServer(final AtomicInteger connections) {
        HttpHandler handler = new HttpHandler() {
            @Override
            public HttpMessage handle(HttpMessage message) {
                if ("/ok".equals(message.getUri())) return HttpMessage.RESP(200, "hello");
                if ("/fail".equals(message.getUri())) return HttpMessage.RESP(500, "boom");
                // Answered as HttpService answers an unknown path.
                return HttpMessage.RESP(404, "Page not found.");
            }
        };
        Executor countingExecutor = new Executor() {
            private final java.util.concurrent.ExecutorService pool = Executors.newCachedThreadPool(new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r);
                    t.setDaemon(true);
                    return t;
                }
            });

            @Override
            public void execute(Runnable r) {
                connections.incrementAndGet();
                pool.execute(r);
            }
        };
        HttpServer server = new HttpServer("test", "127.0.0.1", 0, new HttpConfig(), handler, countingExecutor, null);
        server.start();
        return server;
    }

    private static String readAll(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            for (int n = in.read(buf); n >= 0; n = in.read(buf)) {
                b.write(buf, 0, n);
            }
            return new String(b.toByteArray(), "US-ASCII");
        } finally {
            in.close();
        }
    }

    /** Reads one response head, up to and including the blank line that ends the headers. */
    private static String readHead(InputStream is) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int c = is.read(); c >= 0; c = is.read()) {
            sb.append((char) c);
            if (sb.toString().endsWith("\r\n\r\n")) break;
        }
        return sb.toString();
    }
}
