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

import com.jitlogic.zorka.common.util.AgentThread;
import com.jitlogic.zorka.common.ZorkaService;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.TlsContextBuilder;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ServerSocketFactory;
import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

public class TcpService implements Runnable, ZorkaService {

    private static final Logger log = LoggerFactory.getLogger(TcpService.class);

    private int listenPort;
    private InetAddress listenAddr;

    private int defaultPort;
    private String defaultAddr;

    private String prefix;
    private ZorkaConfig config;
    private Executor executor;
    private TcpSessionFactory sessionFactory;

    private ServerSocket socket;
    private volatile ServerSocketFactory socketFactory = null;

    private volatile Thread thread;
    private volatile boolean running = false;
    private volatile List<InetAddress> allowedAddrs = Collections.emptyList();

    /** Addresses of the entries of {@code <prefix>.server.addr} as last resolved, by entry. */
    private volatile Map<String, InetAddress> serverAddrs = Collections.emptyMap();


    public TcpService(ZorkaConfig config, Executor executor, TcpSessionFactory sessionFactory,
                      String prefix, String defaultAddr, int defaultPort) {
        this.prefix = prefix;
        this.config = config;
        this.executor = executor;
        this.sessionFactory = sessionFactory;
        this.defaultAddr = defaultAddr;
        this.defaultPort = defaultPort;
    }


    void setup() {
        String la = config.stringCfg(prefix + ".listen.addr", defaultAddr);
        try {
            listenAddr = InetAddress.getByName(la.trim());
        } catch (UnknownHostException e) {
            if (listenAddr == null) {
                log.error("Cannot parse {}.listen.addr in zorka.properties", prefix, e);
            } else {
                log.error("Cannot resolve {}.listen.addr = '{}', keeping the previous listen address {}",
                        prefix, la, listenAddr, e);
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
                    log.error("Cannot parse {}.server.addr in zorka.properties", prefix, e);
                } else {
                    resolved.put(name, previous);
                    log.error("Cannot resolve '{}' in {}.server.addr, keeping its previous address {}",
                            name, prefix, previous, e);
                }
            }
        }
        serverAddrs = resolved;
        allowedAddrs = Collections.unmodifiableList(new ArrayList<InetAddress>(resolved.values()));

        ServerSocketFactory factory = null; // plain text
        if (config.boolCfg(prefix + ".tls", false)) {
            SSLContext ctx = TlsContextBuilder.fromMap("tls.", config.mapCfg(prefix));
            if (ctx != null) {
                factory = ctx.getServerSocketFactory();
            } else {
                log.warn("TLS context not created. Switching back to plain text.");
            }
        }
        // assigned once: a start() during another reload sees the old factory or the new one, never none in between
        socketFactory = factory;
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
                socket = createSocket();
                running = true;
                thread = new AgentThread(this);
                thread.setName("ZORKA-" + prefix + "-main");
                thread.setDaemon(true);
                thread.start();
                log.info("ZORKA-{} is listening at {}:{}", prefix, listenAddr, listenPort);
            } catch (IOException e) {
                log.error("I/O error while starting {} core.", prefix, e);
            }
        }
    }

    private ServerSocket createSocket() throws IOException {
        return socketFactory != null
                ? socketFactory.createServerSocket(listenPort, 0, listenAddr)
                : new ServerSocket(listenPort, 0, listenAddr);
    }


    /**
     * Closes the socket and stops agent thread. A thread that doesn't end within a second is left to end by itself.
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
        while (running && s != null && !s.isClosed()) {
            Socket sock = null;
            try {
                sock = s.accept();
                if (!allowedAddr(sock)) {
                    log.warn("Illegal '{}' connection attempt from '{}'.", prefix, sock.getInetAddress());
                    sock.close();
                } else {
                    Runnable r = sessionFactory.getSession(sock);
                    if (r != null) {
                        executor.execute(r);
                    } else {
                        ZorkaUtil.close(sock);
                    }
                }
            } catch (Exception e) {
                if (running && !s.isClosed()) {
                    log.error("Error occured when handling {} connection", prefix, e);
                }
                // no session took the connection over (e.g. the pool rejected it)
                ZorkaUtil.close(sock);
            }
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
