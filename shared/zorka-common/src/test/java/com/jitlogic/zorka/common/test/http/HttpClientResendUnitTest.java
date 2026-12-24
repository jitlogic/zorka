package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpClient;
import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpException;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/**
 * {@link HttpClient} and a failed call: the request is sent again only if no byte of the response was read, as a
 * server that has started to answer has most likely handled the request (nor is it sent again after a read timeout:
 * {@link HttpClientReadTimeoutUnitTest}). The clients have the default number of
 * attempts (3). The server reads one request head on each connection, writes the answer scripted for that
 * connection (the last one repeats) and closes it. Connects are counted by the client's statistic too: a surplus one
 * may still wait in the server's backlog when the call returns.
 */
public class HttpClientResendUnitTest {

    private static final String OK = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok";
    private static final String CUT_BODY = "HTTP/1.1 200 OK\r\nContent-Length: 50\r\n\r\nfour";
    private static final String NOTHING = "";
    /** Like {@link #NOTHING}, but the server stops listening before it closes the connection. */
    private static final String NOTHING_AND_STOP = "stop";

    private final AtomicInteger connections = new AtomicInteger();
    private final AtomicInteger requests = new AtomicInteger();
    private final MethodCallStatistics stats = new MethodCallStatistics();

    private ServerSocket server;
    private HttpClient client;

    @After
    public void closeServer() throws IOException {
        if (client != null) client.close();
        if (server != null) server.close();
    }

    private HttpClient startServer(final String... answers) throws IOException {
        server = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    while (true) {
                        Socket s = server.accept();
                        int n = connections.getAndIncrement();
                        answer(s, answers[Math.min(n, answers.length - 1)]);
                    }
                } catch (IOException e) {
                    // The server socket was closed: the test is over.
                }
            }
        });
        t.setDaemon(true);
        t.start();
        client = new HttpClient(new HttpConfig(), "http://127.0.0.1:" + server.getLocalPort() + "/", stats);
        return client;
    }

    /**
     * Reads the whole request head (the requests of this test have no body): a close with unread input would reset
     * the connection, and the client could lose the answer.
     */
    private void answer(Socket s, String answer) {
        try {
            InputStream is = s.getInputStream();
            StringBuilder req = new StringBuilder();
            for (int c = is.read(); c >= 0; c = is.read()) {
                req.append((char) c);
                if (req.toString().endsWith("\r\n\r\n")) {
                    requests.incrementAndGet();
                    if (NOTHING_AND_STOP.equals(answer)) {
                        server.close(); // before the connection: the client must not get to connect again
                        break;
                    }
                    s.getOutputStream().write(answer.getBytes("US-ASCII"));
                    s.getOutputStream().flush();
                    break;
                }
            }
            s.close();
        } catch (IOException e) {
            // The client reset the connection; the counters tell the test what happened.
        }
    }

    private long connects() {
        return stats.getMethodCallStatistic("HttpClientConnects").getCalls();
    }

    private static HttpException failedCall(HttpClient client) {
        try {
            client.handle(HttpMessage.GET("/"));
        } catch (HttpException e) {
            return e;
        }
        throw new AssertionError("The call did not fail");
    }

    /** Checks that a call fails on the response to its only request, which the decoder rejects. */
    private void failsWithoutResend(String answer) throws IOException {
        HttpException e = failedCall(startServer(answer));

        assertEquals("Error executing HTTP call", e.getMessage());
        assertTrue("cause: " + e.getCause(), e.getCause() instanceof HttpException);
        assertEquals(400, ((HttpException) e.getCause()).getStatus());
        assertEquals("requests", 1, requests.get());
        assertEquals("connects", 1, connects());
    }

    @Test(timeout = 15000)
    public void doesNotResendWhenTheBodyIsCutShort() throws Exception {
        failsWithoutResend(CUT_BODY);
    }

    @Test(timeout = 15000)
    public void doesNotResendAfterAMalformedStatusLine() throws Exception {
        failsWithoutResend("garbage\r\n");
    }

    @Test(timeout = 15000)
    public void doesNotResendAfterAnInterimResponse() throws Exception {
        failsWithoutResend("HTTP/1.1 100 Continue\r\n\r\n");
    }

    @Test(timeout = 15000)
    public void connectsAgainOnTheCallAfterAFailedOne() throws Exception {
        HttpClient client = startServer(CUT_BODY, OK);
        failedCall(client);

        assertEquals("ok", client.handle(HttpMessage.GET("/")).getBodyAsString());
        assertEquals("requests", 2, requests.get());
        assertEquals("connections", 2, connections.get());
    }

    @Test(timeout = 15000)
    public void opensNoConnectionAfterTheLastAttempt() throws Exception {
        HttpException e = failedCall(startServer(NOTHING));

        assertEquals("Error executing HTTP call", e.getMessage());
        assertEquals("requests", 3, requests.get());
        assertEquals("connections", 3, connections.get());
        assertEquals("connects", 3, connects());
    }

    /** A kept-alive connection that the server has closed while idle: the request is sent again on a new one. */
    @Test(timeout = 15000)
    public void resendsOnAStaleConnection() throws Exception {
        HttpClient client = startServer(OK);

        for (int i = 0; i < 2; i++) {
            assertEquals("ok", client.handle(HttpMessage.GET("/")).getBodyAsString());
        }
        assertEquals("requests", 2, requests.get());
        assertEquals("connections", 2, connections.get());
    }

    @Test(timeout = 15000)
    public void endsTheCallWhenItCannotConnectAgain() throws Exception {
        HttpException e = failedCall(startServer(NOTHING_AND_STOP));

        assertTrue(e.getMessage(), e.getMessage().startsWith("Cannot connect to "));
        assertEquals("requests", 1, requests.get());
        assertEquals("connects", 2, connects());
        assertEquals("failed connects", 1, stats.getMethodCallStatistic("HttpClientConnects").getErrors());
    }

    /** The request tells its sender whether the server can have seen it, and more than once. */
    @Test(timeout = 15000)
    public void countsOnTheRequestHowOftenItWasSent() throws Exception {
        HttpMessage resent = HttpMessage.GET("/");
        startServer(NOTHING, OK).handle(resent);
        assertEquals(2, resent.getSends());

        // Bound, but not listening: connects are refused, and nobody else can get the port.
        try (Socket refusing = new Socket()) {
            refusing.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0));
            HttpMessage unsent = HttpMessage.GET("/");
            try {
                new HttpClient(new HttpConfig(), "http://127.0.0.1:" + refusing.getLocalPort() + "/", stats).handle(unsent);
                fail("connected to a port nobody listens on");
            } catch (HttpException e) {
                assertEquals(0, unsent.getSends());
            }
        }
    }
}
