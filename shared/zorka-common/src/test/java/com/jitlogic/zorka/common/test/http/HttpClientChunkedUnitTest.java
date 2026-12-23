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
 * {@link HttpClient} against a server that answers chunked, with trailer fields (one with an empty value), and keeps
 * the connection open.
 * The answers are written by hand: the agent's encoder writes no chunked messages.
 */
public class HttpClientChunkedUnitTest {

    private static final String RESPONSE = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n"
            + "5\r\nhello\r\n0\r\nX-Checksum: 1234\r\nX-E:\r\n\r\n";

    private final AtomicInteger connections = new AtomicInteger();
    private final AtomicInteger requests = new AtomicInteger();

    private ServerSocket server;

    @After
    public void closeServer() throws IOException {
        if (server != null) server.close();
    }

    private static Thread daemon(Runnable r) {
        Thread t = new Thread(r);
        t.setDaemon(true);
        t.start();
        return t;
    }

    private int startServer() throws IOException {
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
                                answer(s);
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

    /** Answers every request head (the requests of this test have no body) until the client closes. */
    private void answer(Socket s) {
        try {
            InputStream is = s.getInputStream();
            OutputStream os = s.getOutputStream();
            StringBuilder head = new StringBuilder();
            for (int c = is.read(); c >= 0; c = is.read()) {
                head.append((char) c);
                if (head.toString().endsWith("\r\n\r\n")) {
                    head.setLength(0);
                    requests.incrementAndGet();
                    os.write(RESPONSE.getBytes("US-ASCII"));
                    os.flush();
                }
            }
            s.close();
        } catch (IOException e) {
            // The client reset the connection; the counters tell the test what happened.
        }
    }

    @Test(timeout = 15000)
    public void eachCallIsSentOnceOnOneKeptAliveConnection() throws Exception {
        HttpClient client = new HttpClient(new HttpConfig(), "http://127.0.0.1:" + startServer() + "/",
                new MethodCallStatistics());
        try {
            for (int i = 0; i < 3; i++) {
                HttpMessage res = client.handle(HttpMessage.GET("/"));
                assertEquals(200, res.getStatus());
                assertEquals("hello", res.getBodyAsString());
            }
        } finally {
            client.close();
        }
        assertEquals("requests", 3, requests.get());
        assertEquals("connections", 1, connections.get());
    }
}
