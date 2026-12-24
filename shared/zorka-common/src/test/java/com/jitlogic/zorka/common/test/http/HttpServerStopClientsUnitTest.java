package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.http.HttpServer;
import com.jitlogic.zorka.common.util.TlsContextBuilder;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLContextSpi;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLServerSocketFactory;
import javax.net.ssl.SSLSessionContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * What {@link HttpServer#stop()} does to the connections it has accepted, plain and TLS: it returns at once however
 * the client behaves, and a response already sent still reaches a client that reads it.
 */
public class HttpServerStopClientsUnitTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** One thread: a task submitted after stop() runs only when the connection's task has ended. */
    private final ExecutorService pool = Executors.newFixedThreadPool(1);
    private final ExecutorService stopper = Executors.newSingleThreadExecutor();

    private final MemoryTrapper trapper = new MemoryTrapper();
    private ZorkaTrapper oldTrapper;

    private HttpServer server;
    private Socket client;
    private final CountDownLatch handled = new CountDownLatch(1);

    @Before
    public void captureLog() {
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain(); // a swap hands over what the old memory trapper held
    }

    @After
    public void tearDown() throws Exception {
        if (client != null) {
            client.close(); // releases a stop() that waits for the client
        }
        if (server != null) {
            server.stop();
        }
        pool.shutdownNow();
        stopper.shutdownNow();
        trapper.drain();
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    private SSLContext serverContext() throws Exception {
        File keystore = new File(tmp.getRoot(), "keystore.jks");
        Process keytool = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/keytool").getPath(),
            "-genkeypair", "-keystore", keystore.getPath(), "-storetype", "jks", "-storepass", "changeit",
            "-keypass", "changeit", "-alias", "zorka", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=localhost")
            .inheritIO().start();
        assertEquals("keytool", 0, keytool.waitFor());
        return TlsContextBuilder.svrContext(keystore.getPath(), "changeit");
    }

    /** Starts a server answering with {@code size} bytes and sends it one request, reading nothing yet. */
    private void request(boolean tls, final int size, int receiveBuffer) throws Exception {
        server = new HttpServer("clients-test", "127.0.0.1", 0, new HttpConfig(),
            new HttpHandler() {
                @Override
                public HttpMessage handle(HttpMessage message) {
                    handled.countDown();
                    return HttpMessage.RESP(200, new byte[size]);
                }
            }, pool, tls ? serverContext() : null);
        server.start();

        Socket tcp = new Socket();
        client = tcp;
        if (receiveBuffer > 0) {
            tcp.setReceiveBufferSize(receiveBuffer);
        }
        tcp.connect(new InetSocketAddress("127.0.0.1", server.getLocalPort()), 5000);
        tcp.setSoTimeout(5000);
        if (tls) {
            client = trustingAll().getSocketFactory().createSocket(tcp, "127.0.0.1", server.getLocalPort(), true);
        }
        client.getOutputStream().write("GET /a HTTP/1.1\r\nHost: x\r\n\r\n".getBytes("US-ASCII"));
        client.getOutputStream().flush();
        assertTrue("request handled", handled.await(5, TimeUnit.SECONDS));
        // long enough for the server to write what the buffers take
        Thread.sleep(1000);
    }

    private static SSLContext trustingAll() throws Exception {
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, new TrustManager[] {new X509TrustManager() {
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
        return ctx;
    }

    /**
     * {@code context}, its server-side TLS sockets held back until {@code release}: keeps the accept thread between
     * accept() and the connection it hands over.
     */
    private static SSLContext heldBack(final SSLContext context, final CountDownLatch accepted,
                                       final Semaphore release) {
        final SSLSocketFactory real = context.getSocketFactory();
        final SSLSocketFactory held = new SSLSocketFactory() {
            private void hold() {
                accepted.countDown();
                release.acquireUninterruptibly(); // stop() interrupts the accept thread
            }

            @Override
            public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
                hold();
                return real.createSocket(s, host, port, autoClose);
            }

            @Override
            public Socket createSocket(Socket s, InputStream consumed, boolean autoClose) throws IOException {
                hold();
                return real.createSocket(s, consumed, autoClose);
            }

            @Override
            public String[] getDefaultCipherSuites() {
                return real.getDefaultCipherSuites();
            }

            @Override
            public String[] getSupportedCipherSuites() {
                return real.getSupportedCipherSuites();
            }

            @Override
            public Socket createSocket(String host, int port) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Socket createSocket(String host, int port, InetAddress localHost, int localPort) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Socket createSocket(InetAddress host, int port) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) {
                throw new UnsupportedOperationException();
            }
        };
        SSLContextSpi spi = new SSLContextSpi() {
            @Override
            protected void engineInit(KeyManager[] km, TrustManager[] tm, SecureRandom random) {
            }

            @Override
            protected SSLSocketFactory engineGetSocketFactory() {
                return held;
            }

            @Override
            protected SSLServerSocketFactory engineGetServerSocketFactory() {
                return context.getServerSocketFactory();
            }

            @Override
            protected SSLEngine engineCreateSSLEngine() {
                return context.createSSLEngine();
            }

            @Override
            protected SSLEngine engineCreateSSLEngine(String host, int port) {
                return context.createSSLEngine(host, port);
            }

            @Override
            protected SSLSessionContext engineGetServerSessionContext() {
                return context.getServerSessionContext();
            }

            @Override
            protected SSLSessionContext engineGetClientSessionContext() {
                return context.getClientSessionContext();
            }
        };
        return new SSLContext(spi, context.getProvider(), context.getProtocol()) {
        };
    }

    @Test(timeout = 30000)
    public void connectionAcceptedWhileStoppingIsClosed() throws Exception {
        CountDownLatch accepted = new CountDownLatch(1);
        Semaphore release = new Semaphore(0);
        server = new HttpServer("clients-test", "127.0.0.1", 0, new HttpConfig(),
            new HttpHandler() {
                @Override
                public HttpMessage handle(HttpMessage message) {
                    return HttpMessage.RESP(200, "OK");
                }
            }, pool, heldBack(serverContext(), accepted, release));
        server.start();

        try {
            client = new Socket("127.0.0.1", server.getLocalPort());
            client.setSoTimeout(5000);
            assertTrue("accepted", accepted.await(5, TimeUnit.SECONDS));

            // as a cancelled zorka.reload[] leaves its thread: stop() cannot wait for the accept thread
            Thread.currentThread().interrupt();
            server.stop();
            assertTrue("interrupt status of the caller kept", Thread.interrupted());
        } finally {
            release.release();
        }

        try {
            assertEquals("end of stream", -1, client.getInputStream().read());
        } catch (SocketTimeoutException e) {
            fail("the stopped server holds a connection open");
        } catch (SocketException e) {
            // reset: closed as well
        }
    }

    private void stopWhileClientDoesNotRead(boolean tls) throws Exception {
        // far more than the socket buffers take: the server thread is left blocked in write()
        request(tls, 32 * 1024 * 1024, 4096);
        final int port = server.getLocalPort();

        Future<?> stop = stopper.submit(new Runnable() {
            @Override
            public void run() {
                server.stop();
            }
        });
        try {
            stop.get(3, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            fail("stop() waits for a client that does not read");
        }

        new ServerSocket(port, 0, InetAddress.getByName("127.0.0.1")).close();
        pool.submit(new Runnable() {
            @Override
            public void run() {
            }
        }).get(5, TimeUnit.SECONDS);
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            assertFalse("logged at ERROR: " + m, m.getLogLevel() == ZorkaLogLevel.ERROR);
        }
    }

    private void readAfterStop(boolean tls) throws Exception {
        // The server writes it whole, its send buffer taking what the client's small receive buffer does not: at stop()
        // part of the response is still on the server's side, where a reset (SO_LINGER 0) would discard it.
        int size = 48 * 1024;
        request(tls, size, 4096);

        server.stop();

        InputStream is = client.getInputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        try {
            while (total < size) {
                int n = is.read(buf);
                if (n < 0) {
                    break;
                }
                total += n;
            }
        } catch (IOException e) {
            fail("after " + total + " bytes: " + e);
        }
        assertTrue("received " + total + " bytes", total >= size);
    }

    @Test(timeout = 30000)
    public void stopReturnsWhileAPlainClientDoesNotRead() throws Exception {
        stopWhileClientDoesNotRead(false);
    }

    @Test(timeout = 30000)
    public void stopReturnsWhileATlsClientDoesNotRead() throws Exception {
        stopWhileClientDoesNotRead(true);
    }

    @Test(timeout = 30000)
    public void responseSentOverPlainIsStillReceivedAfterStop() throws Exception {
        readAfterStop(false);
    }

    @Test(timeout = 30000)
    public void responseSentOverTlsIsStillReceivedAfterStop() throws Exception {
        readAfterStop(true);
    }
}
