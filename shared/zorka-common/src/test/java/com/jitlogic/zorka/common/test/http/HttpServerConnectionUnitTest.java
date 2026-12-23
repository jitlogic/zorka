package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.http.HttpServer;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

/**
 * How the agent's HttpServer ends a connection: answers to malformed requests and handler errors, a client's
 * Connection: close, and a connection the request pool rejects (closed without an answer). Raw sockets with a read timeout, so a regression fails with SocketTimeoutException and does not
 * hang. Each test starts its own server on an ephemeral port. The server thread is a daemon and the server is not
 * stopped.
 */
public class HttpServerConnectionUnitTest {

    private static final Pattern CONTENT_LENGTH = Pattern.compile("\r\nContent-Length: (\\d+)\r\n");

    /** Runs every connection on its own daemon thread and records what escapes {@code run()}. */
    private static class RecordingExecutor implements Executor {
        final AtomicInteger connections = new AtomicInteger();
        final List<Throwable> escaped = new CopyOnWriteArrayList<Throwable>();
        final CountDownLatch done = new CountDownLatch(1);

        @Override
        public void execute(final Runnable r) {
            connections.incrementAndGet();
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        r.run();
                    } catch (Throwable e) {
                        escaped.add(e);
                    } finally {
                        done.countDown();
                    }
                }
            });
            t.setDaemon(true);
            t.start();
        }
    }

    private final RecordingExecutor executor = new RecordingExecutor();

    private Socket connect(HttpHandler handler) throws IOException {
        return connect(handler, executor);
    }

    private Socket connect(HttpHandler handler, Executor exec) throws IOException {
        HttpServer server = new HttpServer("test", "127.0.0.1", 0, new HttpConfig(), handler, exec, null);
        server.start();
        Socket s = new Socket("127.0.0.1", server.getLocalPort());
        s.setSoTimeout(2000);
        return s;
    }

    private static final HttpHandler HANDLER = new HttpHandler() {
        @Override
        public HttpMessage handle(HttpMessage message) {
            if ("/boom".equals(message.getUri())) throw new RuntimeException("boom-test");
            if ("/null".equals(message.getUri())) return null;
            return HttpMessage.RESP(200, "hello");
        }
    };

    private static void send(Socket s, String request) throws IOException {
        OutputStream os = s.getOutputStream();
        os.write(request.getBytes("US-ASCII"));
        os.flush();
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

    /** Reads a complete response (head, then Content-Length bytes of body); returns head + body. */
    private static String readResponse(InputStream is) throws IOException {
        String head = readHead(is);
        Matcher m = CONTENT_LENGTH.matcher(head);
        assertTrue("no Content-Length in: " + head, m.find());
        byte[] body = new byte[Integer.parseInt(m.group(1))];
        new DataInputStream(is).readFully(body);
        return head + new String(body, "US-ASCII");
    }

    private static int bodyLength(String response) {
        Matcher m = CONTENT_LENGTH.matcher(response);
        assertTrue(response, m.find());
        return Integer.parseInt(m.group(1));
    }

    private static void assertEof(InputStream is, long limitMs) throws IOException {
        long started = System.currentTimeMillis();
        assertEquals("the server did not close the connection", -1, is.read());
        long elapsed = System.currentTimeMillis() - started;
        assertTrue("EOF after " + elapsed + " ms", elapsed < limitMs);
    }

    @Test(timeout = 15000)
    public void connectionCloseIsHonoured() throws Exception {
        Socket s = connect(HANDLER);
        try {
            send(s, "GET /ok HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n");
            String resp = readResponse(s.getInputStream());
            assertTrue(resp, resp.startsWith("HTTP/1.1 200 "));
            assertTrue(resp, resp.contains("\r\nConnection: close\r\n"));
            assertFalse(resp, resp.contains("Keep-Alive:"));
            assertTrue(resp, resp.endsWith("hello"));
            assertEof(s.getInputStream(), 1000);
        } finally {
            s.close();
        }
    }

    @Test(timeout = 15000)
    public void connectionCloseAmongOtherTokensIsHonoured() throws Exception {
        Socket s = connect(HANDLER);
        try {
            send(s, "GET /ok HTTP/1.1\r\nHost: 127.0.0.1\r\nconnection: TE, Close\r\n\r\n");
            String resp = readResponse(s.getInputStream());
            assertTrue(resp, resp.contains("\r\nConnection: close\r\n"));
            assertEof(s.getInputStream(), 1000);
        } finally {
            s.close();
        }
    }

    @Test(timeout = 15000)
    public void http10WithoutKeepAliveIsClosed() throws Exception {
        Socket s = connect(HANDLER);
        try {
            send(s, "GET /ok HTTP/1.0\r\n\r\n");
            String resp = readResponse(s.getInputStream());
            assertTrue(resp, resp.contains("\r\nConnection: close\r\n"));
            assertTrue(resp, resp.endsWith("hello"));
            assertEof(s.getInputStream(), 1000);
        } finally {
            s.close();
        }
    }

    @Test(timeout = 15000)
    public void http10WithKeepAliveStaysOpen() throws Exception {
        Socket s = connect(HANDLER);
        try {
            for (int i = 0; i < 2; i++) {
                send(s, "GET /ok HTTP/1.0\r\nConnection: keep-alive\r\n\r\n");
                String resp = readResponse(s.getInputStream());
                assertTrue(resp, resp.contains("\r\nConnection: keep-alive\r\n"));
                assertTrue(resp, resp.endsWith("hello"));
            }
        } finally {
            s.close();
        }
        assertEquals(1, executor.connections.get());
    }

    @Test(timeout = 15000)
    public void requestAfterChunkedRequestIsAnswered() throws Exception {
        Socket s = connect(HANDLER);
        try {
            send(s, "POST /ok HTTP/1.1\r\nHost: 127.0.0.1\r\nTransfer-Encoding: chunked\r\n\r\n"
                    + "5\r\nhello\r\n0\r\n\r\n");
            String first = readResponse(s.getInputStream());
            assertTrue(first, first.startsWith("HTTP/1.1 200 "));

            send(s, "GET /ok HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n");
            String second = readResponse(s.getInputStream());
            assertTrue(second, second.startsWith("HTTP/1.1 200 "));
            assertTrue(second, second.endsWith("hello"));
        } finally {
            s.close();
        }
        assertEquals(1, executor.connections.get());
    }

    private void assertErrorAnswerThenEof(Socket s, String status) throws Exception {
        String resp = readResponse(s.getInputStream());
        assertTrue(resp, resp.startsWith("HTTP/1.1 " + status + " "));
        assertTrue(resp, resp.contains("\r\nConnection: close\r\n"));
        assertTrue(resp, bodyLength(resp) > 0);
        assertEof(s.getInputStream(), 1000);
        assertTrue("the connection did not end", executor.done.await(5, TimeUnit.SECONDS));
        assertTrue("escaped run(): " + executor.escaped, executor.escaped.isEmpty());
    }

    @Test(timeout = 15000)
    public void connectionRejectedByExecutorIsClosed() throws Exception {
        Executor rejecting = new Executor() {
            @Override
            public void execute(Runnable r) {
                throw new RejectedExecutionException("pool full-test");
            }
        };
        Socket s = connect(HANDLER, rejecting);
        try {
            // Nothing is sent: the server must close the rejected connection on its own, not wait for a request.
            assertEof(s.getInputStream(), 2000);
        } finally {
            s.close();
        }
    }

    @Test(timeout = 15000)
    public void malformedRequestLineIsAnswered400() throws Exception {
        Socket s = connect(HANDLER);
        try {
            send(s, "HELLO WORLD\r\nHost: x\r\n\r\n");
            assertErrorAnswerThenEof(s, "400");
        } finally {
            s.close();
        }
    }

    @Test(timeout = 15000)
    public void malformedHeaderLineIsAnswered400() throws Exception {
        Socket s = connect(HANDLER);
        try {
            send(s, "GET /ok HTTP/1.1\r\nno colon\r\n\r\n");
            assertErrorAnswerThenEof(s, "400");
        } finally {
            s.close();
        }
    }

    @Test(timeout = 15000)
    public void headersOverTheTotalLimitAreAnswered400() throws Exception {
        // Just over 64 KiB, each line far below the line limit; little enough for the server to drain.
        StringBuilder req = new StringBuilder("GET /ok HTTP/1.1\r\n");
        StringBuilder value = new StringBuilder();
        for (int i = 0; i < 1000; i++) value.append('v');
        for (int i = 0; req.length() <= 65536 + 1024; i++) {
            req.append("X-Filler-").append(i).append(": ").append(value).append("\r\n");
        }
        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain(); // a swap hands over what the old memory trapper held
        Socket s = connect(HANDLER);
        try {
            send(s, req.append("\r\n").toString());
            assertErrorAnswerThenEof(s, "400");
            assertNoErrorLogged(trapper);
        } finally {
            s.close();
            trapper.drain();
            ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        }
    }

    @Test(timeout = 15000)
    public void handlerExceptionIsAnswered500AndLogged() throws Exception {
        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain(); // a swap hands over what the old memory trapper held
        Socket s = connect(HANDLER);
        try {
            send(s, "GET /boom HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n");
            assertErrorAnswerThenEof(s, "500");

            boolean logged = false;
            for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
                logged |= m.getLogLevel() == ZorkaLogLevel.ERROR && m.getE() != null
                        && "boom-test".equals(m.getE().getMessage());
            }
            assertTrue("handler exception not logged: " + trapper.getAll(), logged);
        } finally {
            s.close();
            trapper.drain();
            ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        }
    }

    @Test(timeout = 15000)
    public void missingHandlerResponseIsAnswered500() throws Exception {
        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        Socket s = connect(HANDLER);
        try {
            send(s, "GET /null HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n");
            assertErrorAnswerThenEof(s, "500");
        } finally {
            s.close();
            trapper.drain();
            ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        }
    }

    @Test(timeout = 15000)
    public void headAnswerHasNoBodyAndTheNextAnswerOnTheConnectionIsComplete() throws Exception {
        Socket s = connect(HANDLER);
        try {
            send(s, "HEAD /ok HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n");
            String head = readHead(s.getInputStream());
            assertTrue(head, head.startsWith("HTTP/1.1 200 "));
            assertTrue(head, head.contains("\r\nContent-Length: 5\r\n"));

            send(s, "GET /ok HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n");
            String resp = readResponse(s.getInputStream());
            assertTrue(resp, resp.startsWith("HTTP/1.1 200 "));
            assertTrue(resp, resp.endsWith("hello"));
        } finally {
            s.close();
        }
        assertEquals(1, executor.connections.get());
    }

    @Test(timeout = 15000)
    public void headOfAFailingHandlerIsAnsweredWithoutBody() throws Exception {
        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain(); // a swap hands over what the old memory trapper held
        Socket s = connect(HANDLER);
        try {
            send(s, "HEAD /boom HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n");
            String head = readHead(s.getInputStream());
            assertTrue(head, head.startsWith("HTTP/1.1 500 "));
            assertTrue(head, head.contains("\r\nConnection: close\r\n"));
            assertTrue(head, bodyLength(head) > 0);
            assertEof(s.getInputStream(), 1000);
            assertTrue("the connection did not end", executor.done.await(5, TimeUnit.SECONDS));
            assertTrue("escaped run(): " + executor.escaped, executor.escaped.isEmpty());
        } finally {
            s.close();
            trapper.drain();
            ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        }
    }

    /** A line of {@code len} bytes (CR and LF not counted): the prefix, 'a' padding, then the suffix. */
    private static String line(String prefix, String suffix, int len) {
        StringBuilder sb = new StringBuilder(len).append(prefix);
        for (int i = prefix.length() + suffix.length(); i < len; i++) sb.append('a');
        return sb.append(suffix).toString();
    }

    private static void assertNoErrorLogged(MemoryTrapper trapper) {
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            assertFalse("logged at ERROR: " + m, m.getLogLevel() == ZorkaLogLevel.ERROR);
        }
    }

    @Test(timeout = 15000)
    public void requestLineOverMaxLineSizeIsAnswered400() throws Exception {
        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain();
        Socket s = connect(HANDLER);
        try {
            send(s, line("GET /ok?x=", " HTTP/1.1", HttpConfig.MAX_LINE_SIZE + 1) + "\r\nHost: 127.0.0.1\r\n\r\n");
            assertErrorAnswerThenEof(s, "400");
            assertNoErrorLogged(trapper);
        } finally {
            s.close();
            trapper.drain();
            ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        }
    }

    @Test(timeout = 15000)
    public void headerLineOverMaxLineSizeIsAnswered400() throws Exception {
        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain();
        Socket s = connect(HANDLER);
        try {
            send(s, "GET /ok HTTP/1.1\r\nHost: 127.0.0.1\r\n"
                    + line("X-Long: ", "", HttpConfig.MAX_LINE_SIZE + 1) + "\r\n\r\n");
            assertErrorAnswerThenEof(s, "400");
            assertNoErrorLogged(trapper);
        } finally {
            s.close();
            trapper.drain();
            ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        }
    }

    @Test(timeout = 15000)
    public void requestLineOfMaxLineSizeIsAccepted() throws Exception {
        Socket s = connect(HANDLER);
        try {
            send(s, line("GET /ok?x=", " HTTP/1.1", HttpConfig.MAX_LINE_SIZE) + "\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n");
            String resp = readResponse(s.getInputStream());
            assertTrue(resp, resp.startsWith("HTTP/1.1 200 "));
            assertTrue(resp, resp.endsWith("hello"));
            assertEof(s.getInputStream(), 1000);
        } finally {
            s.close();
        }
    }

    @Test(timeout = 15000)
    public void headerLineOfMaxLineSizeIsAccepted() throws Exception {
        Socket s = connect(HANDLER);
        try {
            send(s, "GET /ok HTTP/1.1\r\nHost: 127.0.0.1\r\n"
                    + line("X-Long: ", "", HttpConfig.MAX_LINE_SIZE) + "\r\nConnection: close\r\n\r\n");
            String resp = readResponse(s.getInputStream());
            assertTrue(resp, resp.startsWith("HTTP/1.1 200 "));
            assertTrue(resp, resp.endsWith("hello"));
            assertEof(s.getInputStream(), 1000);
        } finally {
            s.close();
        }
    }

    /** Answers with the path it was given, so the test can compare the path the handler saw with the path sent. */
    private static final HttpHandler ECHO_URI = new HttpHandler() {
        @Override
        public HttpMessage handle(HttpMessage message) {
            return HttpMessage.RESP(200, message.getUri());
        }
    };

    /** A path of about 30,000 characters: {@code unit} repeated after a leading slash. */
    private static String longPath(String unit) {
        StringBuilder sb = new StringBuilder("/");
        while (sb.length() < 30000) sb.append(unit);
        return sb.toString();
    }

    private void assertAnsweredWithPath(String path) throws Exception {
        Socket s = connect(ECHO_URI);
        try {
            send(s, "GET " + path + " HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n");
            String resp = readResponse(s.getInputStream());
            assertTrue("no 200 answer", resp.startsWith("HTTP/1.1 200 "));
            assertEquals("body length", path.length(), bodyLength(resp));
            assertTrue("the handler saw another path", resp.endsWith(path));
            assertEof(s.getInputStream(), 1000);
            assertTrue("the connection did not end", executor.done.await(5, TimeUnit.SECONDS));
            assertTrue("escaped run(): " + executor.escaped, executor.escaped.isEmpty());
        } finally {
            s.close();
        }
    }

    @Test(timeout = 15000)
    public void longPlainPathIsAnswered() throws Exception {
        assertAnsweredWithPath(longPath("a"));
    }

    @Test(timeout = 15000)
    public void longAlternatingPathIsAnswered() throws Exception {
        assertAnsweredWithPath(longPath("a%41"));
    }

    private void assertLongPathWithBarePercentIsAnswered400(String unit) throws Exception {
        Socket s = connect(HANDLER);
        try {
            send(s, "GET " + longPath(unit) + "%/a HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n");
            assertErrorAnswerThenEof(s, "400");
        } finally {
            s.close();
        }
    }

    @Test(timeout = 15000)
    public void longPlainPathWithBarePercentIsAnswered400() throws Exception {
        assertLongPathWithBarePercentIsAnswered400("a");
    }

    @Test(timeout = 15000)
    public void longAlternatingPathWithBarePercentIsAnswered400() throws Exception {
        assertLongPathWithBarePercentIsAnswered400("a%41");
    }
}
