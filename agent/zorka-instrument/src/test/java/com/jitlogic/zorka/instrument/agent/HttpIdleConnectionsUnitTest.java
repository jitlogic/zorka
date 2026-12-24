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

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.Assert.assertEquals;

/**
 * Clients of the built-in HTTP server that keep their connections open and send nothing: neither Zabbix keys nor new
 * requests wait for them.
 */
public class HttpIdleConnectionsUnitTest {

    /** Far more than an answer takes, and less than the 32 s after which the server closes an idle connection. */
    private static final int PATIENCE_MS = 20000;

    private final List<Socket> clients = Collections.synchronizedList(new ArrayList<Socket>());

    private InstrumentFixture fixture;
    private int httpPort;

    @After
    public void tearDown() throws IOException {
        if (fixture != null) {
            fixture.close();
        }
        synchronized (clients) {
            for (Socket client : clients) {
                client.close();
            }
        }
    }

    /** A free port below the ephemeral range, out of the way of other programs' connections. */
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

    private void start(String... extra) {
        httpPort = quietPort();
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules("metrics", "zabbix")
            .prop("metrics", "yes")
            .prop("prometheus", "yes")
            .prop("zorka.req.threads", "4")
            .prop("zorka.http", "yes")
            .prop("zorka.http.addr", "127.0.0.1")
            .prop("zorka.http.port", String.valueOf(httpPort));
        for (int i = 0; i < extra.length; i += 2) {
            b.prop(extra[i], extra[i + 1]);
        }
        fixture = b.start();
    }

    /** Requests {@code /metrics} on a new connection, which stays open. @return the connection */
    private Socket scrape(String what) {
        try {
            Socket s = new Socket();
            clients.add(s);
            s.connect(new InetSocketAddress("127.0.0.1", httpPort), PATIENCE_MS);
            s.setSoTimeout(PATIENCE_MS);
            s.getOutputStream().write("GET /metrics HTTP/1.1\r\nHost: localhost\r\n\r\n"
                .getBytes(StandardCharsets.US_ASCII));
            s.getOutputStream().flush();
            InputStream is = s.getInputStream();
            assertEquals(what, "HTTP/1.1 200 OK", readLine(is));
            int length = 0;
            for (String h = readLine(is); !h.isEmpty(); h = readLine(is)) {
                if (h.toLowerCase().startsWith("content-length:")) {
                    length = Integer.parseInt(h.substring(h.indexOf(':') + 1).trim());
                }
            }
            for (int i = 0; i < length; i++) {
                is.read();
            }
            return s;
        } catch (IOException e) {
            throw new AssertionError(what + ": " + e, e);
        }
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

    private void assertAnsweredWithIdleConnections(int idle) {
        start();
        for (int i = 1; i <= idle; i++) {
            scrape("scrape " + i + ", its connection kept");
        }

        assertEquals("a Zabbix key", 1, fixture.zabbix("agent.ping"));
        scrape("a further scrape");
    }

    /**
     * More requests at once than 8 threads and 64 waiting take, while silent clients keep those threads for a moment:
     * {@code zorka.req.queue} says how many wait, as it did when the request threads served HTTP.
     */
    @Test(timeout = 60000)
    public void asManyRequestsWaitForAThreadAsZorkaReqQueueSays() throws Exception {
        start("zorka.req.queue", "128");
        for (int i = 0; i < 8; i++) {
            clients.add(new Socket("127.0.0.1", httpPort));
        }

        ExecutorService callers = Executors.newFixedThreadPool(100);
        try {
            List<Future<?>> answers = new ArrayList<>();
            for (int i = 1; i <= 100; i++) {
                final String what = "request " + i;
                answers.add(callers.submit(() -> {
                    scrape(what).close();
                    return null;
                }));
            }
            for (Future<?> answer : answers) {
                answer.get();
            }
        } finally {
            callers.shutdownNow();
        }
    }

    @Test(timeout = 60000)
    public void answersWithAsManyIdleConnectionsAsRequestThreads() {
        assertAnsweredWithIdleConnections(4);
    }

    @Test(timeout = 60000)
    public void answersWithMoreIdleConnectionsThanItHolds() {
        assertAnsweredWithIdleConnections(12);
    }
}
