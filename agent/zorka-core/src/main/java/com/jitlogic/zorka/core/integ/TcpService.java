/*
 * Copyright 2014 Daniel Makoto Iguchi <daniel.iguchi@gmail.com>
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.integ;

import com.jitlogic.zorka.common.util.AgentThreadFactory;
import com.jitlogic.zorka.common.ZorkaService;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.TlsContextBuilder;
import com.jitlogic.zorka.common.util.ZorkaConfig;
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
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * Listens on a TCP port and runs a session for each accepted connection on a shared pool. The accept thread also closes
 * the connections whose client takes too long to send its request or to take its answer: each holds a pool thread.
 */
public class TcpService implements Runnable, ZorkaService {

    private static final Logger log = LoggerFactory.getLogger(TcpService.class);

    /** How often connections are checked, in milliseconds. */
    volatile int checkInterval = 1000;

    /** Time for a request to arrive, TLS handshake included, in milliseconds: the largest Timeout of a Zabbix server. */
    volatile long readLimit = 30000;

    /** The same while work waits for a pool thread: the default Timeout of a Zabbix server. */
    volatile long busyReadLimit = 3000;

    /** Time from the request to the end of its answer, in milliseconds; the key may have to wait for a pool thread. */
    volatile long answerLimit;

    private int listenPort;
    private InetAddress listenAddr;

    private int defaultPort;
    private String defaultAddr;

    private String prefix;
    private ZorkaConfig config;
    private ThreadPoolExecutor executor;
    private TcpSessionFactory sessionFactory;

    private ServerSocket socket;
    /** Null without TLS. */
    private volatile SSLSocketFactory socketFactory = null;

    /** The accepted connections that have not ended, and ended ones until the next check. */
    private final Set<Connection> connections = ConcurrentHashMap.newKeySet();

    private volatile Thread thread;
    private volatile boolean running = false;
    private volatile List<InetAddress> allowedAddrs = Collections.emptyList();

    /** Addresses of the entries of {@code <prefix>.server.addr} as last resolved, by entry. */
    private volatile Map<String, InetAddress> serverAddrs = Collections.emptyMap();


    /**
     * @param executor      runs the sessions; its queue tells whether work waits for a thread
     * @param answerTimeout time a request may take to be evaluated, in milliseconds
     */
    public TcpService(ZorkaConfig config, ThreadPoolExecutor executor, TcpSessionFactory sessionFactory,
                      String prefix, String defaultAddr, int defaultPort, long answerTimeout) {
        this.prefix = prefix;
        this.config = config;
        this.executor = executor;
        this.sessionFactory = sessionFactory;
        this.defaultAddr = defaultAddr;
        this.defaultPort = defaultPort;
        this.answerLimit = answerTimeout + 30000; // 30 s to wait for a pool thread and to be sent
    }


    void setup() {
        String la = config.stringCfg(prefix + ".listen.addr", defaultAddr);
        try {
            listenAddr = InetAddress.getByName(la.trim());
        } catch (UnknownHostException e) {
            if (listenAddr == null) {
                log.error("Cannot parse {}{}", config.nameOf(prefix + ".listen.addr"), inPropertiesFile(), e);
            } else {
                log.error("Cannot resolve {} = '{}', keeping the previous listen address {}",
                        config.nameOf(prefix + ".listen.addr"), la, listenAddr, e);
            }
            AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
        }

        listenPort = config.intCfg(prefix + ".listen.port", defaultPort);

        log.info("Zorka will listen for '{}' connections on {}:{}", prefix, listenAddr, listenPort);

        // Built from the entries of the setting only: an entry taken out of it loses access.
        Map<String, InetAddress> resolved = new LinkedHashMap<String, InetAddress>();
        for (String sa : config.listCfg(prefix + ".server.addr", "127.0.0.1")) {
            String name = sa.trim();
            try {
                log.info("Zorka will accept '{}' connections from '{}'.", prefix, name);
                resolved.put(name, resolve(name));
            } catch (UnknownHostException e) {
                InetAddress previous = serverAddrs.get(name);
                if (previous == null) {
                    log.error("Cannot parse {}{}", config.nameOf(prefix + ".server.addr"), inPropertiesFile(), e);
                } else {
                    resolved.put(name, previous);
                    log.error("Cannot resolve '{}' in {}, keeping its previous address {}",
                            name, config.nameOf(prefix + ".server.addr"), previous, e);
                }
            }
        }
        serverAddrs = resolved;
        allowedAddrs = Collections.unmodifiableList(new ArrayList<InetAddress>(resolved.values()));

        SSLSocketFactory factory = null; // plain text
        if (config.boolCfg(prefix + ".tls", false)) {
            SSLContext ctx = TlsContextBuilder.fromMap("tls.", config.mapCfg(prefix));
            if (ctx != null) {
                factory = ctx.getSocketFactory();
            } else {
                log.warn("TLS context not created. Switching back to plain text.");
            }
        }
        // assigned once: a start() during another reload sees the old factory or the new one, never none in between
        socketFactory = factory;
    }


    /** Says where a setting can be corrected; nothing without a home directory, where there is no such file. */
    private String inPropertiesFile() {
        return config.homeFile("zorka.properties") != null ? " in zorka.properties" : "";
    }


    /** Resolves a name of {@code <prefix>.server.addr} (tests make one stop resolving). */
    InetAddress resolve(String host) throws UnknownHostException {
        return InetAddress.getByName(host);
    }


    /**
     * Opens socket and starts agent thread.
     */
    public synchronized void start() {
        if (!running) {
            try {
                // Plain, TLS or not: TLS is put on top of each accepted socket, see execute().
                socket = new ServerSocket(listenPort, 0, listenAddr);
                running = true;
                thread = AgentThreadFactory.newThread(this);
                thread.setName("ZORKA-" + prefix + "-main");
                thread.setDaemon(true);
                thread.start();
                log.info("ZORKA-{} is listening at {}:{}", prefix, listenAddr, listenPort);
            } catch (IOException e) {
                log.error("I/O error while starting {} core.", prefix, e);
            }
        }
    }

    /**
     * Closes the socket and stops agent thread. A thread that doesn't end within a second is left to end by itself.
     * Closes the connections whose request has not arrived. The others get their answers: one of them may be the
     * request for the reload that calls this method.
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
                log.error("I/O error while closing ZORKA-{}-main socket: {}", prefix, e.getMessage());
            }
            if (t != null) {
                t.interrupt();
                try {
                    t.join(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                if (t.isAlive()) {
                    log.warn("ZORKA-{}-main thread didn't stop within 1000 milliseconds. Leaving it to end by itself.",
                            prefix);
                }
            }
            // A connection the accept thread adds from now on is closed by execute(), which sees the socket closed.
            for (Connection connection : connections) {
                if (connection.phase != Phase.ANSWERING) {
                    connection.abort();
                }
            }
        }
    }


    public void restart() {
        setup();
        start();
    }


    @Override
    public void shutdown() {
        log.info("Shutting down {} agent ...", prefix);
        stop();
    }


    @Override
    public void run() {
        // Own reference: a thread that outlives stop() must not accept on the socket of a later start().
        ServerSocket s = socket;
        SSLSocketFactory tls = socketFactory;
        while (running && s != null && !s.isClosed()) {
            Socket sock = null;
            try {
                closeStuckConnections();
                s.setSoTimeout(connections.isEmpty() ? 0 : checkInterval);
                sock = s.accept();
                if (!allowedAddr(sock)) {
                    log.warn("Illegal '{}' connection attempt from '{}'.", prefix, sock.getInetAddress());
                    sock.close();
                } else {
                    execute(s, sock, tls);
                }
            } catch (SocketTimeoutException e) {
                // no new connection: time to check the open ones
            } catch (Exception e) {
                if (running && !s.isClosed()) {
                    log.error("Error occured when handling {} connection", prefix, e);
                }
                // no session took the connection over (e.g. the pool rejected it)
                ZorkaUtil.close(sock);
            }
        }
    }


    /**
     * Hands an accepted connection to the executor. With TLS the session speaks through a TLS socket layered over the TCP
     * socket: closing a TLS socket can wait for its blocked writer, closing the TCP socket under it never waits.
     */
    private void execute(ServerSocket s, Socket tcp, SSLSocketFactory tls) throws IOException {
        Socket sock = tcp;
        if (tls != null) {
            // closing it closes the TCP socket too
            SSLSocket ssl = (SSLSocket) tls.createSocket(tcp, tcp.getInetAddress().getHostAddress(), tcp.getPort(), true);
            ssl.setUseClientMode(false);
            sock = ssl;
        }
        Connection connection = new Connection(tcp);
        connection.session = sessionFactory.getSession(sock, connection::received);
        if (connection.session == null) {
            ZorkaUtil.close(tcp);
            return;
        }
        connections.add(connection);
        if (s.isClosed()) {
            // stop() may have closed the connections already; added first, so that one of the two sees the other
            connection.abort();
        }
        executor.execute(connection); // when rejected, run() closes the socket and the next check drops the connection
    }


    /** Closes the connections that are over their limit and drops the ended ones. */
    private void closeStuckConnections() {
        if (connections.isEmpty()) {
            return;
        }
        long reading = executor.getQueue().isEmpty() ? readLimit : busyReadLimit;
        for (Connection connection : connections) {
            Phase phase = connection.phase; // before since, which is set first
            if (connection.tcp.isClosed()) {
                connections.remove(connection);
            } else if (phase != Phase.QUEUED) {
                long limit = phase == Phase.READING ? reading : answerLimit;
                if ((System.nanoTime() - connection.since) / 1000000L > limit) {
                    log.warn("Closing '{}' connection from {}: {} within {} ms.", prefix,
                            connection.tcp.getRemoteSocketAddress(),
                            phase == Phase.READING ? "no complete request" : "request not evaluated or answer not taken", limit);
                    connection.abort();
                }
            }
        }
    }


    private enum Phase {
        /** Waits for a pool thread: no limit. */
        QUEUED,
        /** A pool thread waits for the client's request. */
        READING,
        /** The request is evaluated and its answer sent, maybe on another thread. */
        ANSWERING
    }


    /** An accepted connection with its session. */
    private class Connection implements Runnable {

        private final Socket tcp;
        private Runnable session;

        private volatile Phase phase = Phase.QUEUED;

        /** Start of the phase ({@code System.nanoTime()}); set before it. */
        private volatile long since;

        private volatile boolean aborted;

        Connection(Socket tcp) {
            this.tcp = tcp;
        }

        @Override
        public void run() {
            enter(Phase.READING);
            try {
                session.run();
            } catch (Throwable e) {
                if (aborted) {
                    log.debug("Session of a closed '{}' connection ended", prefix, e);
                } else {
                    log.error("Error handling '{}' connection from {}", prefix, tcp.getRemoteSocketAddress(), e);
                }
                ZorkaUtil.close(tcp);
            } finally {
                received();
            }
        }

        void received() {
            if (phase == Phase.READING) {
                enter(Phase.ANSWERING);
            }
        }

        private void enter(Phase next) {
            since = System.nanoTime();
            phase = next;
        }

        void abort() {
            aborted = true;
            ZorkaUtil.close(tcp);
        }
    }


    private boolean allowedAddr(Socket sock) {
        return allowedAddr(sock.getInetAddress());
    }


    boolean allowedAddr(InetAddress remote) {
        List<InetAddress> addrs = allowedAddrs;
        for (InetAddress addr : addrs) {
            if (addr.equals(remote)) {
                return true;
            }
        }
        return false;
    }


    List<InetAddress> allowedAddrs() {
        return allowedAddrs;
    }

    int localPort() {
        return socket.getLocalPort();
    }

}
