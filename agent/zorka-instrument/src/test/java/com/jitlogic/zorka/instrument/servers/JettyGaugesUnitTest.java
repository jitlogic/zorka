package com.jitlogic.zorka.instrument.servers;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.containing;
import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.sample;
import static org.junit.Assert.*;

/**
 * The thread and connection gauges of {@code servers/jetty}: the connector is tracked at the return of
 * {@code AbstractConnector.doStart()} (Boot starts the connectors after the server, which has none until then) with
 * its server, and both are read through their getters on the collector thread.
 */
public class JettyGaugesUnitTest {

    /** {@code QueuedThreadPool}. */
    public static class Pool {
        public int getThreads() {
            return 10;
        }

        public int getBusyThreads() {
            return 4;
        }

        public int getIdleThreads() {
            return 6;
        }

        public int getMaxThreads() {
            return 200;
        }

        public int getQueueSize() {
            return 3;
        }
    }

    /**
     * {@code VirtualThreadPool} (Jetty 12 with virtual threads): a thread pool that does not tell busy threads or queued
     * tasks; {@code getThreads()} answers -1 as it does not track its threads by default.
     */
    public static class VirtualPool {
        public int getThreads() {
            return -1;
        }

        public int getIdleThreads() {
            return 0;
        }

        public int getMaxThreads() {
            return 200;
        }
    }

    /** {@code Server}. */
    public static class Server {
        private final Object pool;

        Server(Object pool) {
            this.pool = pool;
        }

        public Object getThreadPool() {
            return pool;
        }
    }

    /** {@code ServerConnector}. */
    public static class Connector {
        private final Server server;
        private final String name;
        private final int port;

        Connector(Server server, String name, int port) {
            this.server = server;
            this.name = name;
            this.port = port;
        }

        public Server getServer() {
            return server;
        }

        public String getName() {
            return name;
        }

        public int getLocalPort() {
            return port;
        }

        /** A {@code Set}, as Jetty's is: Dyn indexes a List, so {@code size} would not be read from one. */
        public Collection<Object> getConnectedEndPoints() {
            Set<Object> eps = new HashSet<Object>();
            for (int i = 0; i < 5; i++) {
                eps.add(new Object());
            }
            return Collections.unmodifiableSet(eps);
        }
    }

    private final GaugeScrape scrape = new GaugeScrape();
    private InstrumentFixture f;

    @After
    public void tearDown() throws Exception {
        if (f != null) {
            f.close();
        }
        scrape.close();
    }

    private void start(String... props) {
        InstrumentFixture.Builder b = GaugeScrape.props(InstrumentFixture.builder().tracer(true)
            .modules("servers/jetty", "metrics"));
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        scrape.attach(f);
    }

    private Map<String, Object> started(Object connector) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", connector);
        return f.run("JETTY_CONNECTOR", rec, Spy.ON_RETURN);
    }

    @Test
    public void aConnectorAndItsServerAreExportedWithEveryGauge() {
        start();
        started(new Connector(new Server(new Pool()), null, 8080));
        scrape.cycle();

        List<String> text = scrape.scrape();
        String s = "jetty_server_name=\"jetty-8080\"";
        assertEquals(10.0, sample(text, "jetty_thread_count", s), 0);
        assertEquals(4.0, sample(text, "jetty_thread_busy", s), 0);
        assertEquals(6.0, sample(text, "jetty_thread_idle", s), 0);
        assertEquals(200.0, sample(text, "jetty_thread_limit", s), 0);
        assertEquals(3.0, sample(text, "jetty_thread_queued", s), 0);
        assertEquals(5.0, sample(text, "jetty_connection_count", "jetty_connector_name=\"jetty-8080\""), 0);

        assertEquals(10.0, f.zabbix("jetty.threads.count[jetty-8080]"));
        assertEquals(4.0, f.zabbix("jetty.threads.busy[jetty-8080]"));
        assertEquals(6.0, f.zabbix("jetty.threads.idle[jetty-8080]"));
        assertEquals(200.0, f.zabbix("jetty.threads.limit[jetty-8080]"));
        assertEquals(3.0, f.zabbix("jetty.threads.queued[jetty-8080]"));
        assertEquals(5.0, f.zabbix("jetty.connections.count[jetty-8080]"));
        assertTrue(String.valueOf(f.zabbix("jetty.threads.discovery")).contains("\"jetty-8080\""));
        assertTrue(String.valueOf(f.zabbix("jetty.connections.discovery")).contains("\"jetty-8080\""));
    }

    @Test
    public void aNamedConnectorKeepsItsNameAndTheServerIsTrackedOnce() {
        start();
        Server server = new Server(new Pool());
        started(new Connector(server, "http", 8080));
        started(new Connector(server, null, 8443));
        scrape.cycle();

        List<String> text = scrape.scrape();
        assertEquals(5.0, sample(text, "jetty_connection_count", "jetty_connector_name=\"http\""), 0);
        assertEquals(5.0, sample(text, "jetty_connection_count", "jetty_connector_name=\"jetty-8443\""), 0);
        assertEquals("the server is one instance, named by the first connector", 1,
            containing(text, "jetty_thread_count{").size());
        assertEquals(10.0, sample(text, "jetty_thread_count", "jetty_server_name=\"jetty-8080\""), 0);
    }

    @Test
    public void aServerWithoutQueuedThreadPoolHasNoThreadSeries() {
        start();
        started(new Connector(new Server(new Object()), null, 8080));
        scrape.cycle();

        List<String> text = scrape.scrape();
        assertTrue(text.toString(), containing(text, "jetty_thread_").isEmpty());
        assertEquals(5.0, sample(text, "jetty_connection_count", "jetty_connector_name=\"jetty-8080\""), 0);
    }

    @Test
    public void aVirtualThreadPoolHasNoThreadSeries() {
        start();
        started(new Connector(new Server(new VirtualPool()), null, 8080));
        scrape.cycle();

        List<String> text = scrape.scrape();
        assertTrue(text.toString(), containing(text, "jetty_thread_").isEmpty());
        assertNull(f.zabbix("jetty.threads.count[jetty-8080]"));
        assertEquals(5.0, sample(text, "jetty_connection_count", "jetty_connector_name=\"jetty-8080\""), 0);
    }

    @Test
    public void aConnectorWithoutPortOrServerStillStartsAndHasNoSeries() {
        start();
        assertNotNull(started(new Object()));
        scrape.cycle();

        assertTrue(containing(scrape.scrape(), "jetty_").isEmpty());
    }

    @Test
    public void withTheServerGroupOffThereIsNoProbeAndNoGauge() {
        start("http.server.instrument", "no");

        assertNull(f.sdefs().get("JETTY_CONNECTOR"));
        scrape.cycle();
        assertTrue(containing(scrape.scrape(), "jetty_").isEmpty());
        for (String k : f.agent().getZabbixKeyRegistry().names()) {
            assertFalse(k, k.startsWith("jetty."));
        }
    }
}
