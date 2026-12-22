package com.jitlogic.zorka.common.http;

import com.jitlogic.zorka.common.util.AgentThread;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.Executor;

public class HttpServer implements Runnable {

    private static Logger log = LoggerFactory.getLogger(HttpServer.class);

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
            try {
                if (sslContext != null) {
                    socket = sslContext.getServerSocketFactory().createServerSocket(listenPort, 0, InetAddress.getByName(listenAddr));
                } else {
                    socket = new ServerSocket(listenPort, 0, InetAddress.getByName(listenAddr));
                }
                thread = new AgentThread(this);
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
        }
    }

    public void run() {
        ServerSocket s = socket;
        while (running && s != null && !s.isClosed()) {
            Socket sock = null;
            try {
                sock = s.accept();
                executor.execute(new HttpServerConnection(config, sock, listener));
            } catch (Exception e) {
                if (running && !s.isClosed()) {
                    log.error("Error occured when processing request", e);
                }
                // A connection the executor rejected is closed here; after a successful execute() the connection owns it.
                ZorkaUtil.close(sock);
            }
        }
    }
}
