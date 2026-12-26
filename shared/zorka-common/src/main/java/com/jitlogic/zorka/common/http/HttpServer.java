package com.jitlogic.zorka.common.http;

import com.jitlogic.zorka.common.util.AgentThreadFactory;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

public class HttpServer implements Runnable {

    private static Logger log = LoggerFactory.getLogger(HttpServer.class);

    /** Connections served at once, each by a thread of its own. */
    public static final int MAX_CONNECTIONS = 8;

    /** With more connections open than that: how long a client may stall before its connection makes room. */
    private static final int SURPLUS_STALL_MS = 1000;

    /** On top of the keep-alive time: the time limit on waiting for a client. */
    private static final int WAIT_MARGIN_MS = 2000;
    /** How often the accept thread looks for connections to close, while there are connections. */
    private static final int CHECK_INTERVAL_MS = 1000;
    /** The same while more than {@link #MAX_CONNECTIONS} are open and some wait for a thread. */
    private static final int SURPLUS_CHECK_INTERVAL_MS = 100;

    private volatile boolean running;

    private Thread thread;

    private ServerSocket socket;

    private String name;

    private int listenPort;
    private String listenAddr;

    private HttpHandler listener;

    private Executor executor;

    private HttpConfig config;

    private SSLContext sslContext;

    /** Of {@link #sslContext}, taken by {@link #start()}; null without TLS. */
    private SSLSocketFactory tlsFactory;

    /** The accepted connections that have not ended; {@link #stop()} closes them. */
    private final Set<HttpServerConnection> connections = ConcurrentHashMap.newKeySet();

    public HttpServer(String name, String address, int port, HttpConfig config, HttpHandler listener, Executor executor, SSLContext sslContext) {
        this.name = name;
        this.listenAddr = address;
        this.listenPort = port;
        this.listener = listener;
        this.executor = executor;
        this.config = config;
        this.sslContext = sslContext;
    }


    public synchronized void start() {
        if (!running) {
            if (sslContext != null) {
                try {
                    tlsFactory = sslContext.getSocketFactory();
                } catch (RuntimeException e) { // e.g. the context was never initialised
                    log.error("Cannot set up TLS, ZORKA-" + name + "-http is not listening", e);
                    return;
                }
            }
            try {
                // Plain, TLS or not: TLS is put on top of each accepted socket, see execute().
                socket = new ServerSocket(listenPort, 0, InetAddress.getByName(listenAddr));
                thread = AgentThreadFactory.newThread(this);
                thread.setName("ZORKA-" + name + "-http");
                thread.setDaemon(true);
                running = true;
                thread.start();
                log.info("ZORKA-{}-http is listening at {}:{}", name, listenAddr, listenPort);
            } catch (IOException e) {
                log.error("I/O error while starting ZORKA-{}-http thread: {}", name, e.getMessage());
            }
        }
    }

    public int getLocalPort() {
        return socket != null ? socket.getLocalPort() : 0;
    }

    /**
     * Ends the accept thread, frees the port and closes the accepted connections: a client that keeps its connection
     * open must connect again, to whatever listens then. It does not wait for any client, one that does not read its
     * responses included.
     */
    public synchronized void stop() {
        if (running) {
            running = false;
            Thread t = thread;
            ServerSocket s = socket;
            thread = null;
            socket = null;
            try {
                if (s != null) {
                    s.close(); // unblocks accept()
                }
            } catch (IOException e) {
                log.error("I/O error while closing ZORKA-{}-http socket: {}", name, e.getMessage());
            }
            if (t != null) {
                t.interrupt();
                try {
                    t.join(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                if (t.isAlive()) {
                    log.warn("ZORKA-{}-http thread didn't stop within 1000 milliseconds. Leaving it to end by itself.", name);
                }
            }
            // The accept thread may still run: the join above ends after 1 s, or at once when the caller is
            // interrupted. A connection it adds from now on is closed by execute(), which sees running false.
            for (HttpServerConnection connection : connections) {
                connection.abort();
            }
        }
    }

    public void run() {
        ServerSocket s = socket;
        while (running && s != null && !s.isClosed()) {
            Socket sock = null;
            try {
                closeStalled();
                s.setSoTimeout(connections.isEmpty() ? 0 // nothing to look after: no waking up
                        : connections.size() > MAX_CONNECTIONS ? SURPLUS_CHECK_INTERVAL_MS : CHECK_INTERVAL_MS);
                sock = s.accept();
                execute(sock);
            } catch (SocketTimeoutException e) {
                // time to look at the connections again
            } catch (Exception | OutOfMemoryError e) { // OutOfMemoryError: e.g. no thread could be started
                if (running && !s.isClosed()) {
                    log.error("Error occured when processing request", e);
                }
                // A connection the executor rejected is closed here; after a successful execute() the connection owns it.
                ZorkaUtil.close(sock);
            }
        }
    }

    /**
     * Closes connections whose clients keep the agent waiting: every one past the time limit, the keep-alive time and
     * {@link #WAIT_MARGIN_MS}; and with more than {@link #MAX_CONNECTIONS} open, so that the others get a thread, as
     * many beyond that number as have stalled for {@link #SURPLUS_STALL_MS}, the longest first. A connection that
     * waits for a thread or for the handler is never closed: then it is the agent that is slow.
     */
    private void closeStalled() {
        long limit = TimeUnit.MILLISECONDS.toNanos(config.getKeepAliveTimeout() * 1000L + WAIT_MARGIN_MS);
        int open = 0;
        for (HttpServerConnection connection : connections) {
            if (!connection.isAborted()) {
                if (connection.waitedNanos() > limit) {
                    log.debug("ZORKA-{}-http closes a connection past its time limit", name);
                    connection.abort();
                } else {
                    open++;
                }
            }
        }
        for (; open > MAX_CONNECTIONS; open--) {
            HttpServerConnection longest = null;
            long stalled = TimeUnit.MILLISECONDS.toNanos(SURPLUS_STALL_MS);
            for (HttpServerConnection connection : connections) {
                if (!connection.isAborted()) {
                    long nanos = connection.stalledNanos();
                    if (nanos > stalled) {
                        longest = connection;
                        stalled = nanos;
                    }
                }
            }
            if (longest == null) {
                return;
            }
            log.debug("ZORKA-{}-http closes a stalled connection to serve another one", name);
            longest.abort();
        }
    }

    /**
     * Hands an accepted socket to the executor. With TLS the connection speaks through a TLS socket layered over it and
     * keeps the TCP socket to be closed by {@link #stop()}: closing a TLS socket waits, without limit, while its thread
     * is blocked writing to a client that does not read, and closing the TCP socket under it never waits.
     */
    private void execute(Socket tcp) throws IOException {
        Socket socket = tcp;
        if (tlsFactory != null) {
            // closing it closes the TCP socket too
            SSLSocket tls = (SSLSocket) tlsFactory.createSocket(tcp, tcp.getInetAddress().getHostAddress(),
                    tcp.getPort(), true);
            tls.setUseClientMode(false);
            socket = tls;
        }
        final HttpServerConnection connection = new HttpServerConnection(config, socket, tcp, listener);
        connections.add(connection);
        if (!running) {
            // stop() may have closed the connections already; added first, so that one of the two sees the other
            connection.abort();
        }
        boolean accepted = false;
        try {
            executor.execute(() -> {
                try {
                    connection.run();
                } finally {
                    connections.remove(connection);
                }
            });
            accepted = true;
        } finally {
            if (!accepted) {
                connections.remove(connection);
            }
        }
    }
}
