package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpClient;
import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.http.HttpMethod;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/**
 * {@link HttpClient} and a HEAD call: the answer to HEAD has no body, so the client must not wait for one, and the
 * connection stays open for the next call (RFC 9110, 9.3.2). The server is written by hand and keeps the connection
 * open; a client that waits for bytes that do not come fails by the timeout of its test.
 */
public class HttpClientHeadUnitTest {

    private final AtomicInteger connections = new AtomicInteger();
    private final AtomicInteger requests = new AtomicInteger();

    private ServerSocket server;

    @After
    public void closeServer() throws IOException {
        if (server != null) server.close();
    }

    private static void daemon(Runnable r) {
        Thread t = new Thread(r);
        t.setDaemon(true);
        t.start();
    }

    /** Starts a server that answers each HEAD request with {@code headAnswer} and each other request with {@code getAnswer}. */
    private int startServer(final String headAnswer, final String getAnswer) throws IOException {
        server = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"));
        daemon(new Runnable() {
            @Override
            public void run() {
                try {
                    while (true) {
                        final Socket s = server.accept();
                        connections.incrementAndGet();
                        daemon(new Runnable() {
                            @Override
                            public void run() {
                                answer(s, headAnswer, getAnswer);
                            }
                        });
                    }
                } catch (IOException e) {
                    // The server socket was closed: the test is over.
                }
            }
        });
        return server.getLocalPort();
    }

    /** Answers the request heads (the requests of this test have no body) of one connection, in order. */
    private void answer(Socket s, String headAnswer, String getAnswer) {
        try {
            InputStream is = s.getInputStream();
            OutputStream os = s.getOutputStream();
            StringBuilder req = new StringBuilder();
            for (int c = is.read(); c >= 0; c = is.read()) {
                req.append((char) c);
                if (req.toString().endsWith("\r\n\r\n")) {
                    boolean head = req.toString().startsWith("HEAD ");
                    req.setLength(0);
                    requests.incrementAndGet();
                    os.write((head ? headAnswer : getAnswer).getBytes("US-ASCII"));
                    os.flush();
                }
            }
            s.close();
        } catch (IOException e) {
            // The client closed the connection; the counters tell the test what happened.
        }
    }

    /** Calls HEAD, then GET, with one client; returns the answer to HEAD. */
    private HttpMessage headThenGet(String headAnswer, String getAnswer) throws IOException {
        HttpConfig config = new HttpConfig();
        config.setMaxRetries(1);
        HttpClient client = new HttpClient(config, "http://127.0.0.1:" + startServer(headAnswer, getAnswer) + "/",
                new MethodCallStatistics());
        try {
            HttpMessage head = client.handle(new HttpMessage(false).setMethod(HttpMethod.HEAD).setUri("/"));
            assertEquals(200, head.getStatus());
            assertNull("a body after the answer to HEAD", head.getBody());

            HttpMessage get = client.handle(HttpMessage.GET("/"));
            assertEquals(200, get.getStatus());
            assertEquals("hello", get.getBodyAsString());
            return head;
        } finally {
            client.close();
        }
    }

    private void assertTwoRequestsOnOneConnection() {
        assertEquals("requests", 2, requests.get());
        assertEquals("connections", 1, connections.get());
    }

    @Test(timeout = 5000)
    public void headAnswerWithContentLengthHasNoBody() throws Exception {
        HttpMessage head = headThenGet(
                "HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\n",
                "HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nhello");
        assertEquals("5", head.getHeader("Content-Length"));
        assertTwoRequestsOnOneConnection();
    }

    @Test(timeout = 5000)
    public void headAnswerWithChunkedEncodingHasNoBody() throws Exception {
        headThenGet(
                "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n",
                "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n5\r\nhello\r\n0\r\n\r\n");
        assertTwoRequestsOnOneConnection();
    }

    @Test(timeout = 5000)
    public void headAnswerWithoutLengthHasNoBody() throws Exception {
        headThenGet(
                "HTTP/1.1 200 OK\r\n\r\n",
                "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n5\r\nhello\r\n0\r\n\r\n");
        assertTwoRequestsOnOneConnection();
    }
}
