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
 * {@link HttpClient} and an {@code Error} thrown out of a call: the connection still holds the response, so the next
 * call must not use it. The server keeps its connections open and answers each request with its number.
 */
public class HttpClientErrorUnitTest {

    /** The decoder asks for the line limit after the request was written, before it reads the response. */
    private static final class FailingConfig extends HttpConfig {
        private Error failure;

        @Override
        public int getMaxLineSize() {
            Error e = failure;
            if (e != null) {
                failure = null;
                throw e;
            }
            return super.getMaxLineSize();
        }
    }

    private final AtomicInteger connections = new AtomicInteger();
    private final AtomicInteger requests = new AtomicInteger();
    private final FailingConfig config = new FailingConfig();

    private ServerSocket server;
    private HttpClient client;

    @After
    public void closeServer() throws IOException {
        if (client != null) client.close();
        if (server != null) server.close();
    }

    private void startServer() throws IOException {
        server = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"));
        start(new Runnable() {
            @Override
            public void run() {
                try {
                    while (true) {
                        final Socket s = server.accept();
                        connections.incrementAndGet();
                        start(new Runnable() {
                            @Override
                            public void run() {
                                serve(s);
                            }
                        });
                    }
                } catch (IOException e) {
                    // The server socket was closed: the test is over.
                }
            }
        });
        client = new HttpClient(config, "http://127.0.0.1:" + server.getLocalPort() + "/", new MethodCallStatistics());
    }

    private static void start(Runnable task) {
        Thread t = new Thread(task);
        t.setDaemon(true);
        t.start();
    }

    /** Reads request heads (the requests of this test have no body) until the client closes the connection. */
    private void serve(Socket s) {
        try (Socket socket = s) {
            InputStream is = socket.getInputStream();
            StringBuilder head = new StringBuilder();
            for (int c = is.read(); c >= 0; c = is.read()) {
                head.append((char) c);
                if (head.toString().endsWith("\r\n\r\n")) {
                    head.setLength(0);
                    String body = String.valueOf(requests.incrementAndGet());
                    socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: " + body.length()
                            + "\r\n\r\n" + body).getBytes("US-ASCII"));
                    socket.getOutputStream().flush();
                }
            }
        } catch (IOException e) {
            // The client reset the connection.
        }
    }

    private String get() {
        return client.handle(HttpMessage.GET("/")).getBodyAsString();
    }

    @Test(timeout = 15000)
    public void connectsAgainAfterAnErrorWhileAResponseIsRead() throws Exception {
        startServer();
        assertEquals("1", get());

        Error error = new OutOfMemoryError("simulated");
        config.failure = error;
        HttpMessage failed = HttpMessage.GET("/");
        try {
            client.handle(failed);
            fail("the Error was not passed on");
        } catch (Error e) {
            assertSame(error, e);
        }
        assertEquals("the request of the failed call is not sent again", 1, failed.getSends());

        assertEquals("the response of its own request", "3", get());
        assertEquals("connections", 2, connections.get());
    }
}
