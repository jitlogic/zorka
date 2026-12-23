package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpClient;
import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpMessage;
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
 * {@link HttpClient} and the connection after a response: closed after one that ends it
 * (<code>Connection: close</code>, or HTTP/1.0 without keep-alive), else used for the next call (RFC 9112, 9.3).
 * The server writes its answers by hand, as the agent's server chooses its <code>Connection</code> header itself.
 * Each client has one try per call, so a request sent on a connection the server has ended fails the call.
 * Interim responses (1xx, RFC 9110, 15.2) before the final one are skipped: the call returns the final response,
 * except for 101 Switching Protocols, which is returned as it is.
 */
public class HttpClientConnectionCloseUnitTest {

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

    /**
     * Starts a server that answers request <i>n</i> with the given status line and fields and the body
     * <code>answer n</code>, chunked if the fields say so, and then closes the connection or keeps it open.
     */
    private int startServer(final String head, final boolean closes) throws IOException {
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
                                answer(s, head, closes);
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

    /** Answers the request heads (the requests of this test have no body) of one connection. */
    private void answer(Socket s, String head, boolean closes) {
        try {
            InputStream is = s.getInputStream();
            OutputStream os = s.getOutputStream();
            StringBuilder req = new StringBuilder();
            for (int c = is.read(); c >= 0; c = is.read()) {
                req.append((char) c);
                if (req.toString().endsWith("\r\n\r\n")) {
                    req.setLength(0);
                    String body = "answer " + requests.incrementAndGet();
                    String rest = head.contains("chunked")
                            ? "\r\n" + Integer.toHexString(body.length()) + "\r\n" + body + "\r\n0\r\n\r\n"
                            : "Content-Length: " + body.length() + "\r\n\r\n" + body;
                    os.write((head + rest).getBytes("US-ASCII"));
                    os.flush();
                    if (closes) break;
                }
            }
            s.close();
        } catch (IOException e) {
            // The client reset the connection; the counters tell the test what happened.
        }
    }

    /** Makes two calls with one client and checks that each is sent once, on the expected number of connections. */
    private void twoCalls(String head, boolean closes, int expectedConnections) throws IOException {
        HttpConfig config = new HttpConfig();
        config.setMaxRetries(1);
        HttpClient client = new HttpClient(config, "http://127.0.0.1:" + startServer(head, closes) + "/",
                new MethodCallStatistics());
        try {
            for (int i = 1; i <= 2; i++) {
                HttpMessage res = client.handle(HttpMessage.GET("/"));
                assertEquals(200, res.getStatus());
                assertEquals("answer " + i, res.getBodyAsString());
            }
        } finally {
            client.close();
        }
        assertEquals("requests", 2, requests.get());
        assertEquals("connections", expectedConnections, connections.get());
    }

    @Test(timeout = 15000)
    public void connectsAgainAfterConnectionClose() throws Exception {
        twoCalls("HTTP/1.1 200 OK\r\nConnection: close\r\n", true, 2);
    }

    @Test(timeout = 15000)
    public void connectsAgainAfterCloseInAListInAnyLetterCase() throws Exception {
        twoCalls("HTTP/1.1 200 OK\r\nconnection: Keep-Alive, Close\r\n", true, 2);
    }

    @Test(timeout = 15000)
    public void connectsAgainAfterAChunkedResponseWithConnectionClose() throws Exception {
        twoCalls("HTTP/1.1 200 OK\r\nConnection: close\r\nTransfer-Encoding: chunked\r\n", true, 2);
    }

    @Test(timeout = 15000)
    public void connectsAgainAfterHttp10WithoutKeepAlive() throws Exception {
        twoCalls("HTTP/1.0 200 OK\r\n", true, 2);
    }

    @Test(timeout = 15000)
    public void keepsTheHttp11Connection() throws Exception {
        twoCalls("HTTP/1.1 200 OK\r\n", false, 1);
    }

    @Test(timeout = 15000)
    public void keepsTheHttp10ConnectionWithKeepAlive() throws Exception {
        twoCalls("HTTP/1.0 200 OK\r\nConnection: keep-alive\r\n", false, 1);
    }

    @Test(timeout = 15000)
    public void skipsA102ProcessingBeforeTheAnswer() throws Exception {
        twoCalls("HTTP/1.1 102 Processing\r\n\r\nHTTP/1.1 200 OK\r\n", false, 1);
    }

    @Test(timeout = 15000)
    public void skipsSeveralInterimResponsesWithFieldsBeforeTheAnswer() throws Exception {
        twoCalls("HTTP/1.1 100 Continue\r\n\r\n"
                + "HTTP/1.1 103 Early Hints\r\nLink: </style.css>; rel=preload\r\n\r\n"
                + "HTTP/1.1 200 OK\r\n", false, 1);
    }

    @Test(timeout = 15000)
    public void returns101SwitchingProtocolsAsItIs() throws Exception {
        HttpConfig config = new HttpConfig();
        config.setMaxRetries(1);
        int port = startServer("HTTP/1.1 101 Switching Protocols\r\n", true);
        HttpClient client = new HttpClient(config, "http://127.0.0.1:" + port + "/", new MethodCallStatistics());
        try {
            assertEquals(101, client.handle(HttpMessage.GET("/")).getStatus());
        } finally {
            client.close();
        }
        assertEquals("requests", 1, requests.get());
    }
}
