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
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/**
 * {@link HttpClient} and a server that accepts the connection and never answers: the read timeout ends the call, and
 * the request is not sent again, as it was written and the server may have handled it. The clients have the default
 * number of attempts (3). The server reads one request head on each connection and writes the answer scripted for that
 * connection (the last one repeats). A silent connection stays open: a close would be an end of stream, after which the
 * request is sent again.
 */
public class HttpClientReadTimeoutUnitTest {

    private static final String OK = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok";
    private static final String SILENCE = "";

    private final AtomicInteger connections = new AtomicInteger();
    private final AtomicInteger requests = new AtomicInteger();
    private final List<Socket> accepted = new CopyOnWriteArrayList<Socket>();
    private final MethodCallStatistics stats = new MethodCallStatistics();

    private ServerSocket server;
    private HttpClient client;

    @After
    public void closeServer() throws IOException {
        if (client != null) client.close();
        if (server != null) server.close();
        for (Socket s : accepted) s.close();
    }

    /** @return URL of the started server */
    private String startServer(final String... answers) throws IOException {
        server = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    while (true) {
                        Socket s = server.accept();
                        accepted.add(s);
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
        return "http://127.0.0.1:" + server.getLocalPort() + "/";
    }

    /** Reads the whole request head (the requests of this test have no body). */
    private void answer(Socket s, String answer) {
        try {
            InputStream is = s.getInputStream();
            StringBuilder req = new StringBuilder();
            for (int c = is.read(); c >= 0; c = is.read()) {
                req.append((char) c);
                if (req.toString().endsWith("\r\n\r\n")) {
                    requests.incrementAndGet();
                    s.getOutputStream().write(answer.getBytes("US-ASCII"));
                    s.getOutputStream().flush();
                    break;
                }
            }
        } catch (IOException e) {
            // The client reset the connection; the counters tell the test what happened.
        }
    }

    private HttpClient client(int readTimeout, String url) {
        HttpConfig config = new HttpConfig();
        config.setReadTimeout(readTimeout);
        client = new HttpClient(config, url, stats);
        return client;
    }

    /** The server counts a request on its own thread, which may be behind the client's. */
    private int requests(int expected) throws InterruptedException {
        for (int i = 0; i < 500 && requests.get() < expected; i++) {
            Thread.sleep(10);
        }
        return requests.get();
    }

    private long connects() {
        return stats.getMethodCallStatistic("HttpClientConnects").getCalls();
    }

    /** Checks that a call fails on a read timeout. */
    private static void timesOut(HttpClient client) {
        try {
            client.handle(HttpMessage.GET("/"));
        } catch (HttpException e) {
            assertEquals("Error executing HTTP call", e.getMessage());
            for (Throwable t = e.getCause(); t != null; t = t.getCause()) {
                if (t instanceof SocketTimeoutException) return;
            }
            throw new AssertionError("Not a read timeout: " + e.getCause(), e);
        }
        throw new AssertionError("The call did not fail");
    }

    @Test(timeout = 15000)
    public void endsTheCallWhenTheServerNeverAnswers() throws Exception {
        timesOut(client(300, startServer(SILENCE)));

        assertEquals("requests", 1, requests(1));
        assertEquals("connections", 1, connections.get());
        assertEquals("connects", 1, connects());
    }

    @Test(timeout = 15000)
    public void connectsAgainAfterATimeout() throws Exception {
        // Long enough for the answered call on a busy machine.
        HttpClient client = client(2000, startServer(SILENCE, OK));
        timesOut(client);

        HttpMessage response = client.handle(HttpMessage.GET("/"));

        assertEquals(200, response.getStatus());
        assertEquals("ok", response.getBodyAsString());
        assertEquals("requests", 2, requests(2));
        assertEquals("connections", 2, connections.get());
    }

    /** The test's own timeout is below the defaults (30 s, and 60 s of {@code fromMap}): only the value set can pass. */
    @Test(timeout = 15000)
    public void fromMapTakesTheReadTimeout() throws Exception {
        Map<String, String> conf = new HashMap<String, String>();
        conf.put("http.url", startServer(SILENCE));
        conf.put("http.timeout", "300");
        client = HttpClient.fromMap(conf, stats);

        timesOut(client);

        assertEquals("requests", 1, requests(1));
    }

    @Test
    public void defaultReadTimeout() {
        assertEquals(30000, new HttpConfig().getReadTimeout());
    }
}
