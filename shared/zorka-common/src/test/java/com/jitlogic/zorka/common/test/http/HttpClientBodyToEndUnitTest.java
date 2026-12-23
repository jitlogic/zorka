package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpClient;
import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/**
 * {@link HttpClient} against a server whose answers have neither Content-Length nor Transfer-Encoding: the body ends
 * with the connection, which cannot carry another request.
 * The answers are written by hand: the agent's encoder always writes a Content-Length.
 */
public class HttpClientBodyToEndUnitTest {

    private final AtomicInteger requests = new AtomicInteger();

    private ServerSocket server;

    @After
    public void closeServer() throws IOException {
        if (server != null) server.close();
    }

    /**
     * Serves one connection after the other. After an answer the server either closes the connection or (halfClose)
     * only ends its output and goes on counting what the client sends, until the client closes.
     */
    private int startServer(final boolean halfClose) throws IOException {
        server = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!server.isClosed()) {
                    try (Socket s = server.accept()) {
                        answer(s, halfClose);
                    } catch (IOException e) {
                        // The test is over, or the client reset the connection; the counter tells what happened.
                    }
                }
            }
        });
        t.setDaemon(true);
        t.start();
        return server.getLocalPort();
    }

    /** Counts every request head (the requests of this test have no body) and answers it. */
    private void answer(Socket s, boolean halfClose) throws IOException {
        InputStream is = s.getInputStream();
        StringBuilder head = new StringBuilder();
        for (int c = is.read(); c >= 0; c = is.read()) {
            head.append((char) c);
            if (head.toString().endsWith("\r\n\r\n")) {
                head.setLength(0);
                int n = requests.incrementAndGet();
                if (!s.isOutputShutdown()) {
                    s.getOutputStream().write(("HTTP/1.1 200 OK\r\n\r\nanswer " + n).getBytes("US-ASCII"));
                    if (!halfClose) return;
                    s.shutdownOutput();
                }
            }
        }
    }

    private void makeTwoCalls(int port) {
        HttpClient client = new HttpClient(new HttpConfig(), "http://127.0.0.1:" + port + "/",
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
    }

    @Test(timeout = 15000)
    public void eachCallGetsTheBodyOfAServerThatClosesTheConnection() throws Exception {
        makeTwoCalls(startServer(false));
    }

    @Test(timeout = 15000)
    public void noRequestIsSentOnAConnectionWhoseStreamHasEnded() throws Exception {
        makeTwoCalls(startServer(true));
    }
}
