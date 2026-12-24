package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpClient;
import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.http.HttpServer;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** HttpServer.stop() must end the accept thread and free the port without Thread.stop() (unsupported since JDK 20),
 * and close the connections it accepted. */
public class HttpServerStopUnitTest {

    private static final String THREAD_NAME = "ZORKA-stop-test-http";

    private static boolean acceptThreadAlive() {
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (THREAD_NAME.equals(t.getName()) && t.isAlive()) {
                return true;
            }
        }
        return false;
    }

    @Test(timeout = 10000)
    public void testStopEndsAcceptThreadFreesPortAndAllowsRestart() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            HttpServer server = new HttpServer("stop-test", "127.0.0.1", 0, new HttpConfig(),
                new HttpHandler() {
                    @Override
                    public HttpMessage handle(HttpMessage message) {
                        return HttpMessage.RESP(200, "OK");
                    }
                }, executor, null);

            server.start();
            int port = server.getLocalPort();
            assertTrue("server should listen", port > 0);
            assertTrue("accept thread should run", acceptThreadAlive());

            long t0 = System.nanoTime();
            server.stop();
            long ms = (System.nanoTime() - t0) / 1000000;
            assertTrue("stop() took " + ms + " ms", ms < 1000);

            assertFalse("accept thread should be gone", acceptThreadAlive());

            ServerSocket probe = new ServerSocket(port, 0, InetAddress.getByName("127.0.0.1"));
            probe.close();

            server.stop(); // second stop is a no-op

            server.start();
            try {
                HttpClient cli = new HttpClient(new HttpConfig(), "http://localhost:" + server.getLocalPort(), new MethodCallStatistics());
                HttpMessage msg = cli.handle(HttpMessage.GET("a/b"));
                assertEquals(200, msg.getStatus());
                assertEquals("OK", msg.getBodyAsString());
            } finally {
                server.stop();
            }
            assertFalse("accept thread should be gone after restart cycle", acceptThreadAlive());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test(timeout = 10000)
    public void testStopClosesAcceptedConnections() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(1);
        try {
            HttpServer server = new HttpServer("stop-test", "127.0.0.1", 0, new HttpConfig(),
                new HttpHandler() {
                    @Override
                    public HttpMessage handle(HttpMessage message) {
                        return HttpMessage.RESP(200, "OK");
                    }
                }, executor, null);
            server.start();
            int port = server.getLocalPort();
            // one connection is served by the only pool thread, the other waits for it in the queue
            try (Socket served = new Socket("127.0.0.1", port); Socket queued = new Socket("127.0.0.1", port)) {
                served.setSoTimeout(5000);
                queued.setSoTimeout(5000);
                served.getOutputStream().write("GET /a HTTP/1.1\r\nHost: x\r\n\r\n".getBytes("US-ASCII"));
                assertTrue("answered", served.getInputStream().read() >= 0);

                server.stop();

                readToEnd(served);
                readToEnd(queued);
                // the pool thread is free again: the connection tasks of the stopped server have ended
                executor.submit(new Runnable() {
                    @Override
                    public void run() {
                    }
                }).get(5, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    /** Reads until the server's end of the connection is closed; fails when it stays open. */
    private static void readToEnd(Socket socket) throws IOException {
        try {
            InputStream is = socket.getInputStream();
            while (is.read() >= 0) {
                // rest of the answer
            }
        } catch (SocketException e) {
            // reset: closed as well
        }
    }
}
