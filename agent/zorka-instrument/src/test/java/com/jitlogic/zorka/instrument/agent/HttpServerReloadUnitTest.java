/*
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
package com.jitlogic.zorka.instrument.agent;

import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.http.HttpService;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.ConnectException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

/**
 * An agent reload stops the built-in HTTP and HTTPS servers and starts them again with the new settings. The
 * {@code metrics} Module starts the {@code zorka.http} server (with TLS when {@code zorka.http.tls = yes}); no
 * Module starts the {@code zorka.https} one, so the tests ask the agent for it.
 */
public class HttpServerReloadUnitTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private InstrumentFixture fixture;

    private int httpPort;
    private int httpsPort;
    private SSLContext trust;
    private File keystore;

    @Before
    public void createKeystore() throws Exception {
        keystore = new File(tmp.getRoot(), "keystore.jks");
        Process keytool = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/keytool").getPath(),
            "-genkeypair", "-keystore", keystore.getPath(), "-storetype", "jks", "-storepass", "changeit",
            "-keypass", "changeit", "-alias", "zorka", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=localhost")
            .inheritIO().start();
        assertEquals("keytool", 0, keytool.waitFor());
        trust = trusting(keystore);
        httpPort = quietPort();
        do {
            httpsPort = quietPort();
        } while (httpsPort == httpPort);
    }

    /**
     * A free port below the ephemeral range. A reload leaves the port free for over a second, and a port that the
     * system gives out (as {@code freePort()} does) can be given to another program's server meanwhile: the new server
     * then cannot bind it, and the other one answers.
     */
    private static int quietPort() {
        while (true) {
            int port = 10000 + ThreadLocalRandom.current().nextInt(20000);
            try (ServerSocket s = new ServerSocket(port)) {
                return port;
            } catch (IOException e) {
                // in use: try another
            }
        }
    }

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    /** Starts an agent publishing {@code /metrics}; {@code extra} are further key, value pairs. */
    private void start(String... extra) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules("metrics")
            .prop("metrics", "yes")
            .prop("prometheus", "yes")
            .prop("zorka.http", "yes")
            .prop("zorka.http.addr", "127.0.0.1")
            .prop("zorka.http.port", String.valueOf(httpPort))
            .prop("zorka.https", "yes")
            .prop("zorka.https.addr", "127.0.0.1")
            .prop("zorka.https.port", String.valueOf(httpsPort))
            .prop("zorka.https.keystore", keystore.getPath());
        for (int i = 0; i < extra.length; i += 2) {
            b.prop(extra[i], extra[i + 1]);
        }
        fixture = b.start();
    }

    private static SSLContext trusting(File keystore) throws Exception {
        KeyStore ks = KeyStore.getInstance("jks");
        try (InputStream is = new FileInputStream(keystore)) {
            ks.load(is, "changeit".toCharArray());
        }
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, tmf.getTrustManagers(), null);
        return ctx;
    }

    private Socket connect(int port, boolean tls) throws IOException {
        Socket s = tls ? trust.getSocketFactory().createSocket("127.0.0.1", port) : new Socket("127.0.0.1", port);
        s.setSoTimeout(5000);
        return s;
    }

    private static int get(Socket s) throws IOException {
        return get(s, "/metrics");
    }

    /** Sends one keep-alive {@code GET} and reads the whole answer. @return the status, -1 when closed */
    private static int get(Socket s, String path) throws IOException {
        s.getOutputStream().write(("GET " + path + " HTTP/1.1\r\nHost: localhost\r\n\r\n")
            .getBytes(StandardCharsets.US_ASCII));
        s.getOutputStream().flush();
        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.ISO_8859_1));
        String status = in.readLine();
        if (status == null) {
            return -1;
        }
        int length = 0;
        for (String h = in.readLine(); h != null && !h.isEmpty(); h = in.readLine()) {
            if (h.toLowerCase().startsWith("content-length:")) {
                length = Integer.parseInt(h.substring(h.indexOf(':') + 1).trim());
            }
        }
        for (int i = 0; i < length; i++) {
            in.read();
        }
        return Integer.parseInt(status.split(" ")[1]);
    }

    private int get(int port, boolean tls) throws IOException {
        try (Socket s = connect(port, tls)) {
            return get(s);
        }
    }

    private void assertNotListening(int port) throws IOException {
        try {
            connect(port, false).close();
            fail("port " + port + " still listening");
        } catch (ConnectException e) {
            // nothing listens
        }
    }

    private static void assertClosed(String name, Socket s) {
        try {
            assertEquals(name + " connection opened before the reload", -1, get(s));
        } catch (SocketTimeoutException e) {
            fail(name + " connection opened before the reload: open, but silent");
        } catch (IOException e) {
            // reset or broken: closed as well
        }
    }

    private static int threads(String name) {
        int n = 0;
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (name.equals(t.getName()) && t.isAlive()) {
                n++;
            }
        }
        return n;
    }

    @Test(timeout = 60000)
    public void metricsAnswerAfterEachOfSeveralReloads() throws Exception {
        start();
        assertEquals("at start", 200, get(httpPort, false));

        for (int i = 1; i <= 3; i++) {
            HttpService old = fixture.agent().getHttpService();

            fixture.agent().reload();

            String after = "after reload " + i + " (port " + httpPort + "): ";
            assertEquals(after + "/metrics", 200, get(httpPort, false));
            HttpService current = fixture.agent().getHttpService();
            assertNotSame(after + "a new server, with its own endpoints", old, current);
            // only this agent's current server knows the path, so it is the one that listens
            current.addEndpoint("/reload-" + i, m -> HttpMessage.RESP(202, "here"));
            try (Socket s = connect(httpPort, false)) {
                assertEquals(after + "the answer of the new server", 202, get(s, "/reload-" + i));
            }
            assertEquals(after + "accept threads", 1, threads("ZORKA-http-http"));
        }
    }

    @Test(timeout = 60000)
    public void metricsOverTlsAnswerAfterReload() throws Exception {
        start("zorka.http.tls", "yes", "zorka.http.keystore", keystore.getPath());
        assertEquals("at start", 200, get(httpPort, true));

        fixture.agent().reload();

        assertEquals("after reload", 200, get(httpPort, true));
    }

    @Test(timeout = 60000)
    public void httpsServerStartsAgainAfterReload() throws Exception {
        start();
        HttpService old = fixture.agent().getHttpsService();
        assertEquals("no endpoint: nothing adds one", 404, get(httpsPort, true));

        fixture.agent().reload();

        assertNotListening(httpsPort);
        assertNotSame(old, fixture.agent().getHttpsService());
        assertEquals(404, get(httpsPort, true));
        assertEquals("accept threads", 1, threads("ZORKA-https-http"));
    }

    @Test(timeout = 60000)
    public void reloadClosesConnectionsOfTheOldServers() throws Exception {
        start();
        fixture.agent().getHttpsService();
        try (Socket plain = connect(httpPort, false); Socket tls = connect(httpsPort, true)) {
            assertEquals(200, get(plain));
            assertEquals(404, get(tls));

            fixture.agent().reload();

            // A scraper that keeps its connection must be made to reconnect: the old server has no endpoints left.
            assertClosed("http", plain);
            assertClosed("https", tls);
        }
        assertEquals(200, get(httpPort, false));
    }

    @Test(timeout = 60000)
    public void reloadThatSwitchesTheServersOffLeavesNoneListening() throws Exception {
        start();
        fixture.agent().getHttpsService();
        assertEquals(200, get(httpPort, false));
        fixture.agent().getConfig().setCfg("zorka.http", "no");
        fixture.agent().getConfig().setCfg("zorka.https", "no");

        fixture.agent().reload();

        assertNull(fixture.agent().getHttpService());
        assertNull(fixture.agent().getHttpsService());
        assertNotListening(httpPort);
        assertNotListening(httpsPort);
        assertEquals(0, threads("ZORKA-http-http"));
        assertEquals(0, threads("ZORKA-https-http"));
    }
}
