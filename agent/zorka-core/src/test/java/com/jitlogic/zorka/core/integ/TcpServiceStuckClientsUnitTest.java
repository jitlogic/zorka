package com.jitlogic.zorka.core.integ;

import com.jitlogic.zorka.api.ZabbixKey;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixConnectionHandler;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyDispatcher;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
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
import javax.net.ssl.TrustManagerFactory;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Clients of the Zabbix port that do not send their request, or do not take their answer, lose their connection, so that
 * keys are answered again; slow ones that are waited for by nobody, and those the agent makes wait, keep theirs.
 *
 * <p>Real sockets and pools as in the agent. Limits that must be hit are short, those that must not are a minute, and
 * every wait ends with the event it waits for, so that a busy host only makes the tests slower.</p>
 */
public class TcpServiceStuckClientsUnitTest {

    private static final int THREADS = 4;

    /** For what has to happen; far over what it takes. */
    private static final int PATIENCE = 60000;

    private static final long NEVER = 600000;

    /** Of the accept thread; short, so that the tests do not wait for it. */
    private static final int CHECK_INTERVAL = 50;

    private static final int SOME_CHECKS = 10 * CHECK_INTERVAL;

    private enum Kind {
        /** Sends nothing (with TLS after its handshake). */
        SILENT,
        /** Sends half a request. */
        HALF,
        /** Sends a byte now and then. */
        TRICKLE,
        /** Sends a request and does not read the answer, which is larger than the socket buffers. */
        NOT_READING,
        /** Sends nothing at all on a TLS port. */
        NO_HANDSHAKE,
        /** Sends the start of a TLS handshake. */
        HALF_HANDSHAKE
    }

    private static final Kind[] PLAIN = {Kind.SILENT, Kind.HALF, Kind.TRICKLE, Kind.NOT_READING};

    @ClassRule
    public static TemporaryFolder tmp = new TemporaryFolder();

    private static File keystore;

    private static SSLContext trust;

    private final ThreadPoolExecutor connPool = pool();

    private final ThreadPoolExecutor mainPool = pool();

    private final Keys keys = new Keys();

    /** Every client stays referenced: JDK 8 closes an unreferenced SSLSocket on garbage collection. */
    private final List<Client> clients = new ArrayList<Client>();

    private final MemoryTrapper trapper = new MemoryTrapper();

    private ZorkaTrapper oldTrapper;

    private TcpService service;

    private boolean tls;

    @BeforeClass
    public static void createKeystore() throws Exception {
        keystore = new File(tmp.getRoot(), "keystore.jks");
        Process keytool = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/keytool").getPath(),
                "-genkeypair", "-keystore", keystore.getPath(), "-storetype", "jks", "-storepass", "changeit",
                "-keypass", "changeit", "-keyalg", "RSA", "-keysize", "2048", "-alias", "zorka",
                "-dname", "CN=localhost", "-validity", "2").inheritIO().start();
        assertEquals("keytool", 0, keytool.waitFor());

        KeyStore ks = KeyStore.getInstance("jks");
        try (InputStream is = new FileInputStream(keystore)) {
            ks.load(is, "changeit".toCharArray());
        }
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);
        trust = SSLContext.getInstance("TLS");
        trust.init(null, tmf.getTrustManagers(), null);
    }

    @Before
    public void setUp() {
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain();
    }

    @After
    public void tearDown() throws Exception {
        keys.release.release(1000);
        for (Client client : clients) {
            client.tcp.close();
        }
        if (service != null) {
            service.stop();
        }
        connPool.shutdownNow();
        mainPool.shutdownNow();
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    @Test(timeout = 300000)
    public void keyIsAnsweredAgainWithAllThreadsHeldPlain() throws Exception {
        start(false);
        for (Kind kind : PLAIN) {
            assertPingAnsweredBeside(kind);
        }
    }

    @Test(timeout = 300000)
    public void keyIsAnsweredAgainWithAllThreadsHeldTls() throws Exception {
        start(true);
        for (Kind kind : Kind.values()) {
            assertPingAnsweredBeside(kind);
        }
    }

    /** THREADS clients of the kind hold all threads, and stay; then a key is asked for. */
    private void assertPingAnsweredBeside(Kind kind) throws Exception {
        service.readLimit = NEVER;
        service.busyReadLimit = NEVER; // on a slow host it could close the first client before the last has connected
        service.answerLimit = NEVER;
        List<Client> stuck = new ArrayList<Client>();
        for (int i = 0; i < THREADS; i++) {
            stuck.add(stuckClient(kind));
        }
        awaitThreadsHeld(kind);
        if (kind == Kind.NOT_READING) {
            service.answerLimit = 1000;
            awaitWarnings(THREADS, "request not evaluated or answer not taken", stuck);
            service.answerLimit = NEVER; // not for the ping
        } else {
            // cannot hit the ping, however slow the host: nothing waits any more once a thread has taken it
            service.busyReadLimit = 300;
        }

        assertEquals(kind + ": answer to ping", "1", ask("test.ping"));

        if (kind != Kind.NOT_READING) {
            awaitWarnings(1, "no complete request", stuck);
        }
        for (Client client : stuck) {
            client.tcp.close();
        }
        awaitIdle();
        trapper.drain();
    }

    @Test(timeout = 300000)
    public void keyIsAnsweredBehindMoreStuckClientsThanThreads() throws Exception {
        start(true);
        service.readLimit = NEVER;
        service.busyReadLimit = 1000;
        for (int i = 0; i < 3; i++) {
            for (Kind kind : new Kind[]{Kind.SILENT, Kind.HALF, Kind.TRICKLE, Kind.HALF_HANDSHAKE}) {
                stuckClient(kind);
            }
        }
        awaitThreadsHeld(null);

        assertEquals("1", ask("test.ping"));
    }

    @Test(timeout = 300000)
    public void stuckClientLosesItsConnectionAlsoWhenNothingWaits() throws Exception {
        start(false);
        assertAllClosed(Kind.SILENT, Kind.HALF, Kind.TRICKLE);
        service.stop();
        start(true);
        assertAllClosed(Kind.SILENT, Kind.HALF, Kind.TRICKLE, Kind.NO_HANDSHAKE);
        assertAllClosed(Kind.HALF_HANDSHAKE);
    }

    /** At most as many as there are threads, so that none waits for one. */
    private void assertAllClosed(Kind... kinds) throws Exception {
        service.busyReadLimit = NEVER;
        service.readLimit = 1000;
        List<Client> stuck = new ArrayList<Client>();
        for (Kind kind : kinds) {
            stuck.add(stuckClient(kind));
        }
        awaitWarnings(kinds.length, "no complete request", stuck);
        for (Client client : stuck) {
            client.assertClosedByAgent();
        }
        awaitIdle();
    }

    @Test(timeout = 300000)
    public void requestInTwoPartsIsAnsweredWhileAThreadIsFree() throws Exception {
        start(false);
        service.readLimit = NEVER;
        service.busyReadLimit = 100;

        Client client = client();
        client.send("test.");
        Thread.sleep(SOME_CHECKS);
        client.send("ping\n");

        assertEquals("1", client.answer());
    }

    @Test(timeout = 300000)
    public void limitsForReadingDoNotEndALongKey() throws Exception {
        start(false);
        Client client = client();
        client.send("test.wait\n");
        keys.awaitEntered(1);

        service.readLimit = 0;
        service.busyReadLimit = 0;
        Thread.sleep(SOME_CHECKS);
        keys.release.release();

        assertEquals("waited", client.answer());
    }

    @Test(timeout = 300000)
    public void requestThatWaitsForAThreadKeepsItsConnection() throws Exception {
        start(false);
        List<Client> running = new ArrayList<Client>();
        for (int i = 0; i < THREADS; i++) {
            running.add(client());
            running.get(i).send("test.wait\n");
            keys.awaitEntered(1);
        }
        Client queued = client();
        queued.send("test.ping\n");
        awaitQueued(1);

        service.readLimit = 200;
        service.busyReadLimit = 200;
        Thread.sleep(SOME_CHECKS);
        service.readLimit = NEVER;
        service.busyReadLimit = NEVER;
        keys.release.release(THREADS);

        assertEquals("1", queued.answer());
        for (Client client : running) {
            assertEquals("waited", client.answer());
        }
    }

    @Test(timeout = 300000)
    public void stopClosesConnectionsWithoutARequestAndLeavesRunningKeys() throws Exception {
        start(false);
        service.readLimit = NEVER;
        service.busyReadLimit = NEVER;
        List<Client> running = new ArrayList<Client>();
        for (int i = 0; i < THREADS - 1; i++) {
            running.add(client());
            running.get(i).send("test.wait\n");
            keys.awaitEntered(1);
        }
        Client silent = client();
        awaitActive(THREADS);
        Client queued = client();
        // not a whole request: that one may still be answered, by the thread the silent client gives back
        queued.send("test.pi");
        awaitQueued(1);

        service.stop();

        silent.assertClosedByAgent();
        queued.assertClosedByAgent();
        service.start();
        keys.release.release(THREADS);
        for (Client client : running) {
            assertEquals("waited", client.answer());
        }
        assertEquals("after the restart", "1", ask("test.ping"));
    }

    @Test(timeout = 300000)
    public void requestBeingEvaluatedSurvivesStopBeforeItsSessionEnds() throws Exception {
        final CountDownLatch requestRead = new CountDownLatch(1);
        final CountDownLatch stopped = new CountDownLatch(1);
        final ZabbixConnectionHandler handler = handler();
        // as when zorka.reload[] stops the service before the thread that read the request gets on
        start(false, new TcpSessionFactory() {
            @Override
            public Runnable getSession(Socket socket, Runnable received) {
                final Runnable session = handler.getSession(socket, received);
                return new Runnable() {
                    @Override
                    public void run() {
                        session.run();
                        requestRead.countDown();
                        awaitQuietly(stopped);
                    }
                };
            }
        });
        Client client = client();
        client.send("test.wait\n");
        await(requestRead);
        keys.awaitEntered(1);

        service.stop();
        stopped.countDown();
        keys.release.release();

        assertEquals("waited", client.answer());
    }

    @Test(timeout = 300000)
    public void connectionAcceptedWhileStoppingIsClosed() throws Exception {
        final CountDownLatch accepted = new CountDownLatch(1);
        final CountDownLatch stopped = new CountDownLatch(1);
        final ZabbixConnectionHandler handler = handler();
        start(false, new TcpSessionFactory() {
            @Override
            public Runnable getSession(Socket socket, Runnable received) {
                accepted.countDown();
                awaitQuietly(stopped);
                return handler.getSession(socket, received);
            }
        });
        service.readLimit = NEVER;
        service.busyReadLimit = NEVER;
        Client client = client();
        await(accepted);

        service.stop();
        service.start(); // running again: the old thread must go by its own socket
        stopped.countDown();

        client.assertClosedByAgent();
    }

    private void start(boolean tls) {
        start(tls, handler());
    }

    private ZabbixConnectionHandler handler() {
        ZabbixKeyRegistry registry = new ZabbixKeyRegistry();
        registry.registerCore(keys);
        return new ZabbixConnectionHandler(new ZabbixKeyDispatcher(registry, null, connPool, mainPool, NEVER));
    }

    private void start(boolean tls, TcpSessionFactory sessions) {
        this.tls = tls;
        Properties props = new Properties();
        props.setProperty("stuck.listen.addr", "127.0.0.1");
        props.setProperty("stuck.listen.port", "0");
        props.setProperty("stuck.server.addr", "127.0.0.1");
        props.setProperty("stuck.tls", tls ? "yes" : "no");
        props.setProperty("stuck.tls.keystore", keystore.getPath());
        service = new TcpService(new ZorkaConfig(props), connPool, sessions, "stuck", "127.0.0.1", 10055, NEVER);
        service.checkInterval = CHECK_INTERVAL;
        service.restart();
    }

    private static ThreadPoolExecutor pool() {
        return new ThreadPoolExecutor(THREADS, THREADS, 1000, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<Runnable>(64));
    }

    /** What the agent answers to a request of a new client. */
    private String ask(String request) throws Exception {
        Client client = client();
        client.send(request + "\n");
        return client.answer();
    }

    private Client client() throws IOException {
        Client client = new Client();
        clients.add(client);
        return client;
    }

    /** A client that gets stuck as told, on a thread of its own: its TLS handshake waits for a pool thread too. */
    private Client stuckClient(final Kind kind) throws IOException {
        final Client client = client();
        Thread t = new Thread("stuck-client-" + kind) {
            @Override
            public void run() {
                try {
                    switch (kind) {
                        case SILENT:
                            client.send("");
                            break;
                        case HALF:
                            client.send("test.pi");
                            break;
                        case TRICKLE:
                            while (true) {
                                client.send("x");
                                Thread.sleep(200);
                            }
                        case NOT_READING:
                            client.send("test.large\n");
                            break;
                        case NO_HANDSHAKE:
                            break;
                        case HALF_HANDSHAKE:
                            // header of a handshake record of 256 bytes, and the first of them
                            client.tcp.getOutputStream().write(new byte[]{22, 3, 1, 1, 0, 1, 0, 0, (byte) 252});
                            break;
                        default:
                            throw new IllegalStateException();
                    }
                } catch (IOException e) {
                    // closed by the agent or by the test
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        t.setDaemon(true);
        t.start();
        return client;
    }

    private interface Condition {
        boolean met();
    }

    private static void await(String what, Condition condition) throws InterruptedException {
        long t0 = System.nanoTime();
        while (!condition.met()) {
            if ((System.nanoTime() - t0) / 1000000L > PATIENCE) {
                fail("did not happen: " + what);
            }
            Thread.sleep(10);
        }
    }

    /** All pool threads are taken by stuck clients; those not reading have their answers ready. */
    private void awaitThreadsHeld(Kind kind) throws InterruptedException {
        if (kind == Kind.NOT_READING) {
            await("large answers made", new Condition() {
                @Override
                public boolean met() {
                    return keys.large.availablePermits() >= THREADS;
                }
            });
            keys.large.drainPermits();
        }
        awaitActive(THREADS);
    }

    private void awaitActive(final int n) throws InterruptedException {
        await(n + " active pool threads", new Condition() {
            @Override
            public boolean met() {
                return connPool.getActiveCount() == n;
            }
        });
    }

    private void awaitIdle() throws InterruptedException {
        await("idle pool", new Condition() {
            @Override
            public boolean met() {
                return connPool.getActiveCount() == 0 && connPool.getQueue().isEmpty();
            }
        });
    }

    private void awaitQueued(final int n) throws InterruptedException {
        await(n + " queued tasks", new Condition() {
            @Override
            public boolean met() {
                return connPool.getQueue().size() == n;
            }
        });
    }

    /** Waits until at least n of the clients are named by a warning with the text. */
    private void awaitWarnings(final int n, final String text, final List<Client> of) throws InterruptedException {
        await(n + " warnings with '" + text + "' for " + of, new Condition() {
            @Override
            public boolean met() {
                int found = 0;
                for (Client client : of) {
                    for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
                        if (m.getLogLevel() == ZorkaLogLevel.WARN && m.getMsg().contains(text)
                                && m.getMsg().contains("'stuck' connection from " + client + ":")) {
                            found++;
                            break;
                        }
                    }
                }
                return found >= n;
            }
        });
    }

    private static void await(CountDownLatch latch) throws InterruptedException {
        assertTrue("did not happen in time", latch.await(PATIENCE, TimeUnit.MILLISECONDS));
    }

    /** For threads of the service, which stop() interrupts. */
    private static void awaitQuietly(CountDownLatch latch) {
        while (true) {
            try {
                latch.await();
                return;
            } catch (InterruptedException e) {
                // goes on waiting
            }
        }
    }

    /** A connection to the port; with TLS the first bytes sent do the handshake. */
    private class Client {

        private final Socket tcp = new Socket();
        private final Socket socket;

        Client() throws IOException {
            tcp.setReceiveBufferSize(65536);
            tcp.connect(new InetSocketAddress("127.0.0.1", service.localPort()));
            tcp.setSoTimeout(PATIENCE);
            socket = tls ? trust.getSocketFactory().createSocket(tcp, "127.0.0.1", service.localPort(), true) : tcp;
        }

        void send(String text) throws IOException {
            if (socket != tcp) {
                ((SSLSocket) socket).startHandshake();
            }
            socket.getOutputStream().write(text.getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().flush();
        }

        /** The answer without its header. */
        String answer() throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n = socket.getInputStream().read(buf); n > 0; n = socket.getInputStream().read(buf)) {
                out.write(buf, 0, n);
            }
            String s = new String(out.toByteArray(), StandardCharsets.UTF_8);
            assertTrue("no Zabbix answer: '" + s + "'", s.startsWith("ZBXD\1"));
            return s.substring(13);
        }

        /** Nothing but the end of the connection comes from the agent. */
        void assertClosedByAgent() throws IOException {
            try {
                // the TCP socket: what a TLS server sent before (its session tickets) is no answer
                byte[] buf = new byte[8192];
                int n = tcp.getInputStream().read(buf);
                while (socket != tcp && n > 0) {
                    n = tcp.getInputStream().read(buf);
                }
                assertEquals("read from a closed connection", -1, n);
            } catch (SocketTimeoutException e) {
                throw e;
            } catch (IOException e) {
                // reset: closed with unread bytes of this client
            }
        }

        /** The address as the agent logs it, port included. */
        @Override
        public String toString() {
            return "/127.0.0.1:" + tcp.getLocalPort();
        }
    }

    /** Zabbix Keys of the test. */
    public static class Keys {

        private final Semaphore entered = new Semaphore(0);
        private final Semaphore release = new Semaphore(0);
        private final Semaphore large = new Semaphore(0);

        @ZabbixKey("test.ping")
        public int ping() {
            return 1;
        }

        @ZabbixKey("test.wait")
        public String waitForRelease() throws InterruptedException {
            entered.release();
            release.acquire();
            return "waited";
        }

        @ZabbixKey("test.large")
        public String large() {
            char[] buf = new char[24 * 1024 * 1024];
            Arrays.fill(buf, 'x');
            large.release();
            return new String(buf);
        }

        void awaitEntered(int n) throws InterruptedException {
            assertTrue("key not called", entered.tryAcquire(n, PATIENCE, TimeUnit.MILLISECONDS));
        }
    }
}
