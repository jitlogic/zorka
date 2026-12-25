/*
 * Copyright (c) 2012-2026 Rafał Lewczuk All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpClient;
import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpException;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.common.util.TlsContextBuilder;
import org.junit.After;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

/**
 * {@link HttpClient} and a server that accepts the connection and stops reading: a request larger than the socket
 * buffers cannot be written, the write timeout (the client's read timeout) ends the call, and the request is not sent
 * again. The server takes each connection as scripted for it (the last script repeats): it never reads it, or reads
 * whole requests and answers each.
 */
public class HttpClientWriteTimeoutUnitTest {

    /** Far more than the socket buffers of both sides hold. */
    private static final byte[] BIG = new byte[16 * 1024 * 1024];
    private static final String OK = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok";
    private static final Pattern CONTENT_LENGTH = Pattern.compile("(?i)\r\nContent-Length: *(\\d+)\r\n");

    private enum Script { NEVER_READ, ANSWER }

    private final AtomicInteger connections = new AtomicInteger();
    private final List<Socket> accepted = new CopyOnWriteArrayList<Socket>();
    private final MethodCallStatistics stats = new MethodCallStatistics();

    @ClassRule
    public static TemporaryFolder tmp = new TemporaryFolder();

    private static SSLContext serverContext;
    private static SSLContext clientContext;

    private ServerSocket server;
    private HttpClient client;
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

    @After
    public void closeServer() throws IOException {
        // The server's side first: it ends a write of the client that is still blocked.
        if (server != null) server.close();
        for (Socket s : accepted) s.close();
        if (client != null) client.close();
    }

    /** @return port of the started server */
    private int startServer(final Script... scripts) throws IOException {
        server = new ServerSocket();
        server.setReceiveBufferSize(64 * 1024);
        server.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0));
        daemon(() -> {
            try {
                while (true) {
                    Socket s = server.accept();
                    accepted.add(s);
                    int n = connections.getAndIncrement();
                    Script script = scripts[Math.min(n, scripts.length - 1)];
                    daemon(() -> serve(s, script));
                }
            } catch (IOException e) {
                // The server socket was closed: the test is over.
            }
        });
        return server.getLocalPort();
    }

    private static void daemon(Runnable task) {
        Thread t = new Thread(task);
        t.setDaemon(true);
        t.start();
    }

    /** Over TLS the handshake is done for every script: the client writes its request only after it. */
    private void serve(Socket tcp, Script script) {
        try {
            Socket s = tcp;
            if (tls) {
                SSLSocket layered = (SSLSocket) serverContext.getSocketFactory()
                    .createSocket(tcp, "127.0.0.1", tcp.getPort(), true);
                layered.setUseClientMode(false);
                layered.startHandshake();
                s = layered;
            }
            if (script == Script.NEVER_READ) return; // open until the end of the test
            InputStream is = s.getInputStream();
            for (StringBuilder head = new StringBuilder(); ; ) {
                int c = is.read();
                if (c < 0) return;
                head.append((char) c);
                if (head.toString().endsWith("\r\n\r\n")) {
                    Matcher m = CONTENT_LENGTH.matcher(head);
                    for (int left = m.find() ? Integer.parseInt(m.group(1)) : 0; left > 0; left--) {
                        if (is.read() < 0) return;
                    }
                    s.getOutputStream().write(OK.getBytes("US-ASCII"));
                    s.getOutputStream().flush();
                    head.setLength(0);
                }
            }
        } catch (IOException e) {
            // The client closed the connection, or the test is over.
        }
    }

    private HttpClient client(int timeout, int port) {
        HttpConfig config = new HttpConfig();
        config.setReadTimeout(timeout);
        if (tls) config.setSslContext(clientContext);
        client = new HttpClient(config, (tls ? "https" : "http") + "://127.0.0.1:" + port + "/", stats);
        return client;
    }

    private long connects() {
        return stats.getMethodCallStatistic("HttpClientConnects").getCalls();
    }

    /** Checks that a call with a large request fails on a timeout. */
    private static void timesOut(HttpClient client) {
        try {
            client.handle(HttpMessage.POST("/", BIG));
        } catch (HttpException e) {
            assertEquals("Error executing HTTP call", e.getMessage());
            for (Throwable t = e.getCause(); t != null; t = t.getCause()) {
                if (t instanceof SocketTimeoutException) return;
            }
            throw new AssertionError("Not a timeout: " + e.getCause(), e);
        }
        throw new AssertionError("The call did not fail");
    }

    @Test(timeout = 15000)
    public void endsTheCallWhenTheServerNeverReads() throws Exception {
        timesOut(client(500, startServer(Script.NEVER_READ)));

        assertEquals("connects", 1, connects());
        assertEquals("connections", 1, connections.get());
    }

    @Test(timeout = 15000)
    public void connectsAgainAfterAWriteTimeout() throws Exception {
        // Long enough for the answered call on a busy machine.
        HttpClient client = client(2000, startServer(Script.NEVER_READ, Script.ANSWER));
        timesOut(client);

        HttpMessage response = client.handle(HttpMessage.GET("/"));

        assertEquals(200, response.getStatus());
        assertEquals("ok", response.getBodyAsString());
        assertEquals("connections", 2, connections.get());
    }

    @Test(timeout = 15000)
    public void anAnsweredCallLeavesNoDeadline() throws Exception {
        HttpClient client = client(2000, startServer(Script.ANSWER));
        assertEquals(200, client.handle(HttpMessage.GET("/")).getStatus());
        Thread.sleep(2500); // the limit of the first call passes

        assertEquals(200, client.handle(HttpMessage.GET("/")).getStatus());

        assertEquals("connects", 1, connects());
        assertEquals("connections", 1, connections.get());
    }

    /**
     * Over TLS the client has to close the plain socket underneath: closing the {@code SSLSocket} waits for the
     * blocked write.
     */
    @Test(timeout = 15000)
    public void endsTheCallOverTls() throws Exception {
        tls = true;
        HttpClient client = client(2000, startServer(Script.NEVER_READ, Script.ANSWER));
        timesOut(client);
        assertEquals("connections", 1, connections.get());

        assertEquals(200, client.handle(HttpMessage.GET("/")).getStatus());
        assertEquals("connections", 2, connections.get());
    }
}
