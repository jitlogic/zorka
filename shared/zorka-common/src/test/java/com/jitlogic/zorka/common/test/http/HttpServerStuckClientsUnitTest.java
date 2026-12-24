package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.http.HttpServer;
import com.jitlogic.zorka.common.util.TlsContextBuilder;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Clients that keep {@link HttpServer} waiting, plain and TLS. It serves {@link HttpServer#MAX_CONNECTIONS} connections
 * at once. With more of them open it closes those that have kept it waiting for more than a second, to serve the
 * others; a client that sends its request and takes its response is never closed for another, however long it waits
 * for the agent. It closes every one that keeps it waiting past its limit, the keep-alive time and 2 seconds.
 * <p>
 * No assertion depends on a short time: where a connection must be closed to serve a new one, the time limit is a
 * minute, far past what the client waits for its answer. Scenarios that have to wait run {@link #together}.
 */
public class HttpServerStuckClientsUnitTest {

    private enum Stuck {
        /** A request answered, no further one. */
        IDLE,
        /** No byte sent; with TLS the handshake done. */
        SILENT,
        HALF_A_REQUEST,
        /** A request line that never ends, a byte every 200 ms. */
        ONE_BYTE_AT_A_TIME,
        /** TLS only: a TCP connection on which no handshake is made. */
        NO_HANDSHAKE,
        /** Asks for more than the socket buffers take and reads none of it. */
        NOT_READING
    }

    /** Seconds; gives a time limit that no test here reaches. */
    private static final int LONG_KEEP_ALIVE = 60;
    /** Seconds; gives a time limit of 5 s, within which a client on a busy machine gets through its setup. */
    private static final int SHORT_KEEP_ALIVE = 3;

    /** How long a client waits for what must happen: far more than it takes, less than the long time limit. */
    private static final int PATIENCE_MS = 20000;

    private static final byte[] BIG = new byte[32 * 1024 * 1024];
    /** More than one write and one read of a socket take. */
    private static final byte[] BURST = new byte[200 * 1024];

    @ClassRule
    public static TemporaryFolder tmp = new TemporaryFolder();

    private static SSLContext serverContext;
    private static SSLContext clientContext;

    private final ThreadPoolExecutor pool = new ThreadPoolExecutor(HttpServer.MAX_CONNECTIONS,
        HttpServer.MAX_CONNECTIONS, 60, TimeUnit.SECONDS, new ArrayBlockingQueue<Runnable>(64));

    private final MemoryTrapper trapper = new MemoryTrapper();
    private ZorkaTrapper oldTrapper;

    private final List<Socket> clients = Collections.synchronizedList(new ArrayList<Socket>());
    private final Semaphore bigHandled = new Semaphore(0);
    private final Semaphore slowHandled = new Semaphore(0);
    private final CountDownLatch slowRelease = new CountDownLatch(1);
    private final ExecutorService callers = Executors.newCachedThreadPool();

    private HttpServer server;
    private boolean tls;

    @BeforeClass
    public static void createContexts() throws Exception {
        File keystore = new File(tmp.getRoot(), "keystore.jks");
        Process keytool = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/keytool").getPath(),
            "-genkeypair", "-keystore", keystore.getPath(), "-storetype", "jks", "-storepass", "changeit",
            "-keypass", "changeit", "-alias", "zorka", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=localhost")
            .inheritIO().start();
        assertEquals("keytool", 0, keytool.waitFor());
        serverContext = TlsContextBuilder.svrContext(keystore.getPath(), "changeit");
        clientContext = SSLContext.getInstance("TLS");
        clientContext.init(null, new TrustManager[] {new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        }}, null);
    }

    @Before
    public void captureLog() {
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain(); // a swap hands over what the old memory trapper held
    }

    @After
    public void tearDown() throws Exception {
        close();
        trapper.drain();
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    private void close() throws IOException {
        slowRelease.countDown();
        if (server != null) {
            server.stop(); // closes the connections; first, as closing a TLS client may wait for the server to read
        }
        for (Socket client : clients) {
            try {
                client.close();
            } catch (IOException e) {
                // a TLS socket whose TCP socket is closed already
            }
        }
        callers.shutdownNow();
        pool.shutdownNow();
    }

    /** What the server of one instance of this class goes through. */
    private interface Scenario {
        void run(HttpServerStuckClientsUnitTest on) throws Exception;
    }

    /**
     * Runs the scenarios at the same time, each with its own server and clients, so that their waits are one wait.
     * Their log is this test's.
     */
    private void together(Map<String, Scenario> scenarios) throws Exception {
        Map<String, Future<?>> running = new LinkedHashMap<>();
        for (Map.Entry<String, Scenario> e : scenarios.entrySet()) {
            final Scenario scenario = e.getValue();
            running.put(e.getKey(), callers.submit(new Callable<Void>() {
                @Override
                public Void call() throws Exception {
                    HttpServerStuckClientsUnitTest on = new HttpServerStuckClientsUnitTest();
                    try {
                        scenario.run(on);
                    } finally {
                        on.close();
                    }
                    return null;
                }
            }));
        }
        List<String> failed = new ArrayList<>();
        for (Map.Entry<String, Future<?>> e : running.entrySet()) {
            try {
                e.getValue().get();
            } catch (ExecutionException ex) {
                failed.add(e.getKey() + ": " + ex.getCause());
            }
        }
        assertTrue(failed.toString(), failed.isEmpty());
        assertNothingLoggedAsError();
    }

    private void start(boolean tls, int keepAliveTimeout) {
        start(tls, keepAliveTimeout, pool);
    }

    /**
     * {@code /big} answers with {@link #BIG}, {@code /burst} with {@link #BURST} after a moment, {@code /slow} when
     * released, anything else at once.
     */
    private void start(boolean tls, int keepAliveTimeout, ExecutorService executor) {
        this.tls = tls;
        HttpConfig config = new HttpConfig();
        config.setKeepAliveTimeout(keepAliveTimeout);
        server = new HttpServer("stuck-test", "127.0.0.1", 0, config, new HttpHandler() {
            @Override
            public HttpMessage handle(HttpMessage message) {
                if ("/big".equals(message.getUri())) {
                    bigHandled.release();
                    return HttpMessage.RESP(200, BIG);
                }
                try {
                    if ("/burst".equals(message.getUri())) {
                        Thread.sleep(20);
                        return HttpMessage.RESP(200, BURST);
                    }
                    if ("/slow".equals(message.getUri())) {
                        slowHandled.release();
                        slowRelease.await();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return HttpMessage.RESP(200, "OK");
            }
        }, executor, tls ? serverContext : null);
        server.start();
    }

    private Socket connectTcp(int receiveBuffer) throws IOException {
        Socket tcp = new Socket();
        clients.add(tcp);
        if (receiveBuffer > 0) {
            tcp.setReceiveBufferSize(receiveBuffer);
        }
        tcp.connect(new InetSocketAddress("127.0.0.1", server.getLocalPort()), PATIENCE_MS);
        tcp.setSoTimeout(PATIENCE_MS);
        return tcp;
    }

    /** A client of the server, over TLS when the server speaks it; the handshake comes with the first write. */
    private Socket connect(int receiveBuffer) throws IOException {
        Socket tcp = connectTcp(receiveBuffer);
        if (!tls) {
            return tcp;
        }
        Socket s = clientContext.getSocketFactory().createSocket(tcp, "127.0.0.1", server.getLocalPort(), true);
        clients.add(s); // after its TCP socket: closing that one first, the TLS socket has nothing to wait for
        return s;
    }

    private static void send(Socket s, String text) throws IOException {
        s.getOutputStream().write(text.getBytes("US-ASCII"));
        s.getOutputStream().flush();
    }

    private static void sendGet(Socket s, String path) throws IOException {
        send(s, "GET " + path + " HTTP/1.1\r\nHost: x\r\n\r\n");
    }

    private static String readLine(InputStream is) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int c = is.read(); c >= 0 && c != '\n'; c = is.read()) {
            if (c != '\r') {
                sb.append((char) c);
            }
        }
        return sb.toString();
    }

    /**
     * Reads one response, whole, waiting {@code pauseMs} after each {@code piece} bytes of its body.
     *
     * @return its status line
     * @throws EOFException when the connection ends before the response does
     */
    private static String readResponse(Socket s, int piece, long pauseMs) throws IOException, InterruptedException {
        InputStream is = s.getInputStream();
        String status = readLine(is);
        if (status.isEmpty()) {
            throw new EOFException("closed without a response");
        }
        int length = 0;
        for (String h = readLine(is); !h.isEmpty(); h = readLine(is)) {
            if (h.toLowerCase().startsWith("content-length:")) {
                length = Integer.parseInt(h.substring(h.indexOf(':') + 1).trim());
            }
        }
        byte[] buf = new byte[65536];
        int read = 0;
        for (int next = piece; read < length; ) {
            int n = is.read(buf, 0, Math.min(buf.length, length - read));
            if (n < 0) {
                throw new EOFException("response cut after " + read + " of " + length + " bytes");
            }
            read += n;
            if (pauseMs > 0 && read >= next) {
                next += piece;
                Thread.sleep(pauseMs);
            }
        }
        return status;
    }

    private static String readResponse(Socket s) throws IOException {
        try {
            return readResponse(s, 0, 0);
        } catch (InterruptedException e) {
            throw new AssertionError(e); // no pause, no sleep
        }
    }

    private static void assertAnswered(String what, Socket s) {
        try {
            sendGet(s, "/a");
            assertEquals(what, "HTTP/1.1 200 OK", readResponse(s));
        } catch (IOException e) {
            fail(what + ": " + e);
        }
    }

    /** Reads what the server still sends and expects the connection to end. @return the number of bytes read */
    private static long readToEnd(String what, Socket s) {
        long total = 0;
        try {
            byte[] buf = new byte[65536];
            InputStream is = s.getInputStream();
            for (int n = is.read(buf); n >= 0; n = is.read(buf)) {
                total += n;
            }
        } catch (SocketTimeoutException e) {
            fail(what + ": the server holds the connection open");
        } catch (IOException e) {
            // reset, or a TLS connection cut without close_notify: closed as well
        }
        return total;
    }

    private static void drip(final Socket s) {
        Thread t = new Thread("drip") {
            @Override
            public void run() {
                try {
                    OutputStream os = s.getOutputStream();
                    send(s, "GET /");
                    while (!s.isClosed()) {
                        Thread.sleep(200);
                        os.write('a');
                        os.flush();
                    }
                } catch (IOException e) {
                    // the server has closed the connection
                } catch (InterruptedException e) {
                    // nothing interrupts it
                }
            }
        };
        t.setDaemon(true);
        t.start();
    }

    /** Opens a connection and leaves the server waiting for this client. */
    private Socket stuck(Stuck kind) throws Exception {
        if (kind == Stuck.NO_HANDSHAKE) {
            return connectTcp(0);
        }
        Socket s = connect(kind == Stuck.NOT_READING ? 4096 : 0);
        switch (kind) {
            case IDLE:
                assertAnswered("a request of an idle client", s);
                break;
            case SILENT:
                if (tls) {
                    ((SSLSocket) s).startHandshake();
                }
                break;
            case HALF_A_REQUEST:
                send(s, "GET /a HTTP/1.1\r\nHo");
                break;
            case ONE_BYTE_AT_A_TIME:
                drip(s);
                break;
            case NOT_READING:
                sendGet(s, "/big");
                assertTrue("request handled", bigHandled.tryAcquire(PATIENCE_MS, TimeUnit.MILLISECONDS));
                break;
            default:
                throw new AssertionError(kind);
        }
        return s;
    }

    private void assertNothingLoggedAsError() {
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            assertFalse("logged at ERROR: " + m, m.getLogLevel() == ZorkaLogLevel.ERROR);
        }
    }

    private void newRequestIsAnswered(boolean tls, Stuck kind) throws Exception {
        start(tls, LONG_KEEP_ALIVE);
        for (int i = 0; i < HttpServer.MAX_CONNECTIONS + 4; i++) {
            stuck(kind);
        }

        assertAnswered("a new request", connect(0));
    }

    /** More clients of one kind than the server serves at once, for each kind, plain and TLS. */
    @Test(timeout = 60000)
    public void newRequestIsAnsweredWhileManyClientsAreStuck() throws Exception {
        Map<String, Scenario> scenarios = new LinkedHashMap<>();
        for (final boolean tls : new boolean[] {false, true}) {
            for (final Stuck kind : Stuck.values()) {
                if (tls || kind != Stuck.NO_HANDSHAKE) {
                    scenarios.put(kind + (tls ? " over TLS" : ""), on -> on.newRequestIsAnswered(tls, kind));
                }
            }
        }
        together(scenarios);
    }

    @Test(timeout = 60000)
    public void connectionJustUsedIsNotTheOneClosedForANewOne() throws Exception {
        start(false, LONG_KEEP_ALIVE);
        Socket first = stuck(Stuck.IDLE);
        for (int i = 1; i < HttpServer.MAX_CONNECTIONS; i++) {
            stuck(Stuck.IDLE);
        }
        assertAnswered("a second request on the oldest connection", first);

        assertAnswered("a request on a further connection", connect(0));

        assertAnswered("a third request on the oldest connection", first);
    }

    /**
     * One client of each kind, a handler that takes long and a connection in use, no more than the server serves at
     * once: the time limit alone closes connections, the stuck ones only.
     */
    private void onlyStuckConnectionsAreClosedInTime(boolean tls) throws Exception {
        start(tls, SHORT_KEEP_ALIVE);
        Socket used = connect(0);
        assertAnswered("the first request", used);
        Socket slow = connect(0);
        sendGet(slow, "/slow");
        assertTrue("slow request handled", slowHandled.tryAcquire(PATIENCE_MS, TimeUnit.MILLISECONDS));
        List<Stuck> kinds = new ArrayList<>();
        List<Socket> sockets = new ArrayList<>();
        for (Stuck kind : Stuck.values()) {
            if (tls || kind != Stuck.NO_HANDSHAKE) {
                kinds.add(kind);
                sockets.add(stuck(kind));
            }
        }
        assertTrue(kinds.size() + 2 <= HttpServer.MAX_CONNECTIONS);

        // Nothing is read before the server is done with them: a client that reads again is no longer stuck.
        long deadline = System.currentTimeMillis() + PATIENCE_MS;
        while (pool.getCompletedTaskCount() < kinds.size()) {
            assertTrue("the server still holds " + (kinds.size() - pool.getCompletedTaskCount()) + " connections",
                System.currentTimeMillis() < deadline);
            Thread.sleep(200);
            assertAnswered("a request on the connection in use", used);
        }

        for (int i = 0; i < kinds.size(); i++) {
            long read = readToEnd(kinds.get(i).name(), sockets.get(i));
            assertTrue(kinds.get(i) + " read " + read + " bytes", read < BIG.length);
        }
        // Both were there before the stuck ones: the time limit has passed for them too.
        assertAnswered("a request after the time limit on the connection in use", used);
        slowRelease.countDown();
        assertEquals("the handler past the time limit", "HTTP/1.1 200 OK", readResponse(slow));
    }

    /** {@code count} clients send one request each at the same moment, a few times over: all get their response. */
    private void burstIsAnswered(boolean tls, int count) throws Exception {
        start(tls, LONG_KEEP_ALIVE);
        for (int round = 1; round <= 3; round++) {
            final CyclicBarrier together = new CyclicBarrier(count);
            List<Future<String>> answers = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                answers.add(callers.submit(new Callable<String>() {
                    @Override
                    public String call() throws Exception {
                        together.await();
                        try {
                            Socket s = connect(0);
                            sendGet(s, "/burst");
                            String status = readResponse(s);
                            s.close();
                            return status;
                        } catch (IOException e) {
                            return e.toString();
                        }
                    }
                }));
            }
            List<String> failed = new ArrayList<>();
            for (Future<String> answer : answers) {
                if (!"HTTP/1.1 200 OK".equals(answer.get())) {
                    failed.add(answer.get());
                }
            }
            assertTrue("round " + round + ": " + failed.size() + " of " + count + " not answered: " + failed,
                failed.isEmpty());
        }
        assertNothingLoggedAsError();
    }

    @Test(timeout = 60000)
    public void twentyPlainRequestsAtOnceAreAnswered() throws Exception {
        burstIsAnswered(false, 20);
    }

    @Test(timeout = 60000)
    public void fiftyPlainRequestsAtOnceAreAnswered() throws Exception {
        burstIsAnswered(false, 50);
    }

    @Test(timeout = 60000)
    public void twentyTlsRequestsAtOnceAreAnswered() throws Exception {
        burstIsAnswered(true, 20);
    }

    @Test(timeout = 60000)
    public void fiftyTlsRequestsAtOnceAreAnswered() throws Exception {
        burstIsAnswered(true, 50);
    }

    /**
     * A client that takes some seconds over a large response, while the server has more connections than it serves:
     * the others are in the handler or wait for a thread, so it is the only one the server waits for.
     */
    private void slowReaderGetsItsWholeResponse(boolean tls) throws Exception {
        start(tls, LONG_KEEP_ALIVE);
        List<Socket> waiting = new ArrayList<>();
        for (int i = 1; i < HttpServer.MAX_CONNECTIONS; i++) {
            Socket s = connect(0);
            sendGet(s, "/slow");
            waiting.add(s);
        }
        assertTrue("slow requests handled",
            slowHandled.tryAcquire(waiting.size(), PATIENCE_MS, TimeUnit.MILLISECONDS));
        Socket reader = connect(0);
        sendGet(reader, "/big");
        assertTrue("request handled", bigHandled.tryAcquire(PATIENCE_MS, TimeUnit.MILLISECONDS));
        Socket queued = connect(0);
        Future<String> answer = callers.submit(new Callable<String>() {
            @Override
            public String call() throws Exception {
                sendGet(queued, "/a");
                return readResponse(queued);
            }
        });

        // 1 MB every 100 ms: the server is never a second without the client taking more, and it takes over 3 s
        assertEquals("HTTP/1.1 200 OK", readResponse(reader, 1024 * 1024, 100));

        reader.close();
        slowRelease.countDown();
        for (Socket s : waiting) {
            assertEquals("HTTP/1.1 200 OK", readResponse(s));
        }
        assertEquals("the request that waited for a thread", "HTTP/1.1 200 OK", answer.get());
    }

    @Test(timeout = 60000)
    public void slowReaderOfAResponseIsNotClosedForOthers() throws Exception {
        Map<String, Scenario> scenarios = new LinkedHashMap<>();
        scenarios.put("plain", on -> on.slowReaderGetsItsWholeResponse(false));
        scenarios.put("TLS", on -> on.slowReaderGetsItsWholeResponse(true));
        together(scenarios);
    }

    /** A request that no thread is free for waits longer than the time limit allows a client to. */
    private void requestThatWaitsForAThreadIsAnswered() throws Exception {
        ExecutorService oneThread = Executors.newFixedThreadPool(1);
        try {
            start(false, 1, oneThread);
            Socket slow = connect(0);
            sendGet(slow, "/slow");
            assertTrue("request handled", slowHandled.tryAcquire(PATIENCE_MS, TimeUnit.MILLISECONDS));
            Socket queued = connect(0);
            sendGet(queued, "/a");

            Thread.sleep(4500); // the time limit is 3 s; sleeping longer changes nothing
            slowRelease.countDown();

            assertEquals("HTTP/1.1 200 OK", readResponse(slow));
            slow.close(); // frees the thread
            assertEquals("the request that waited", "HTTP/1.1 200 OK", readResponse(queued));
        } finally {
            oneThread.shutdownNow();
        }
    }

    /** The time limit closes the connections whose clients keep the server waiting, and no other. */
    @Test(timeout = 60000)
    public void onlyStuckConnectionsAreClosedInTime() throws Exception {
        Map<String, Scenario> scenarios = new LinkedHashMap<>();
        scenarios.put("plain", on -> on.onlyStuckConnectionsAreClosedInTime(false));
        scenarios.put("TLS", on -> on.onlyStuckConnectionsAreClosedInTime(true));
        scenarios.put("a request that waits for a thread", on -> on.requestThatWaitsForAThreadIsAnswered());
        together(scenarios);
    }

    @Test(timeout = 60000)
    public void keepAliveTimeOfTheServerIsAdvertised() throws Exception {
        start(false, SHORT_KEEP_ALIVE);
        Socket s = connect(0);
        sendGet(s, "/a");

        InputStream is = s.getInputStream();
        List<String> headers = new ArrayList<>();
        for (String h = readLine(is); !h.isEmpty(); h = readLine(is)) {
            headers.add(h.toLowerCase());
        }
        assertTrue(headers.toString(), headers.contains("keep-alive: timeout=" + SHORT_KEEP_ALIVE));
    }
}
