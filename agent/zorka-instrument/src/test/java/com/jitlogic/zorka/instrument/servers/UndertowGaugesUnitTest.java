package com.jitlogic.zorka.instrument.servers;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.containing;
import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.sample;
import static org.junit.Assert.*;

/**
 * The thread and connection gauges of {@code servers/undertow}: the {@code Undertow} server is tracked at the return of
 * {@code start()} (its XNIO worker's MXBean gives the threads), each listener's {@code XnioServerMXBean} at
 * {@code XnioWorker.registerServerMXBean}; both are read through their getters on the collector thread.
 */
public class UndertowGaugesUnitTest {

    /** {@code XnioWorkerMXBean}. */
    public static class WorkerMXBean {
        private final int busy;

        WorkerMXBean(int busy) {
            this.busy = busy;
        }

        public int getWorkerPoolSize() {
            return 16;
        }

        public int getBusyWorkerThreadCount() {
            return busy;
        }

        public int getMaxWorkerPoolSize() {
            return 64;
        }

        public int getWorkerQueueSize() {
            return 2;
        }
    }

    /** {@code XnioWorker}. */
    public static class Worker {
        private final int busy;

        Worker() {
            this(5);
        }

        Worker(int busy) {
            this.busy = busy;
        }

        public String getName() {
            return "XNIO-1";
        }

        public WorkerMXBean getMXBean() {
            return new WorkerMXBean(busy);
        }
    }

    /** {@code io.undertow.Undertow}. */
    public static class Undertow {
        private final Object worker;

        Undertow(Object worker) {
            this.worker = worker;
        }

        public Object getWorker() {
            return worker;
        }
    }

    /** {@code XnioServerMXBean}. */
    public static class ServerMXBean {
        private final String bind;

        ServerMXBean(String bind) {
            this.bind = bind;
        }

        public String getBindAddress() {
            return bind;
        }

        public int getConnectionCount() {
            return 6;
        }

        public int getConnectionLimitHighWater() {
            return 1000;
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
            .modules("servers/undertow", "metrics"));
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        scrape.attach(f);
    }

    private Map<String, Object> started(Object undertow) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", undertow);
        return f.run("UNDERTOW_SERVER", rec, Spy.ON_RETURN);
    }

    private Map<String, Object> registered(Object mxbean) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new Object());
        rec.put("MXBEAN", mxbean);
        return f.run("XNIO_SERVER", rec, Spy.ON_ENTER);
    }

    @Test
    public void theServerAndItsListenerAreExportedWithEveryGauge() {
        start();
        started(new Undertow(new Worker()));
        registered(new ServerMXBean("/0:0:0:0:0:0:0:0:8080"));
        scrape.cycle();

        List<String> text = scrape.scrape();
        String w = "undertow_worker_name=\"XNIO-1\"";
        String l = "undertow_listener_name=\"undertow-8080\"";
        assertEquals(16.0, sample(text, "undertow_thread_count", w), 0);
        assertEquals(5.0, sample(text, "undertow_thread_busy", w), 0);
        assertEquals(64.0, sample(text, "undertow_thread_limit", w), 0);
        assertEquals(2.0, sample(text, "undertow_thread_queued", w), 0);
        assertEquals(6.0, sample(text, "undertow_connection_count", l), 0);
        assertEquals(1000.0, sample(text, "undertow_connection_limit", l), 0);

        assertEquals(16.0, f.zabbix("undertow.threads.count[XNIO-1]"));
        assertEquals(5.0, f.zabbix("undertow.threads.busy[XNIO-1]"));
        assertEquals(64.0, f.zabbix("undertow.threads.limit[XNIO-1]"));
        assertEquals(2.0, f.zabbix("undertow.threads.queued[XNIO-1]"));
        assertEquals(6.0, f.zabbix("undertow.connections.count[undertow-8080]"));
        assertEquals(1000.0, f.zabbix("undertow.connections.limit[undertow-8080]"));
        assertTrue(String.valueOf(f.zabbix("undertow.threads.discovery")).contains("\"XNIO-1\""));
        assertTrue(String.valueOf(f.zabbix("undertow.connections.discovery")).contains("\"undertow-8080\""));
    }

    /** A jboss-threads pool that does not count its active threads answers −1: Undertow's default. */
    @Test
    public void aWorkerThatDoesNotCountBusyThreadsHasNoBusySeries() {
        start();
        started(new Undertow(new Worker(-1)));
        scrape.cycle();

        List<String> text = scrape.scrape();
        String w = "undertow_worker_name=\"XNIO-1\"";
        assertTrue(text.toString(), containing(text, "undertow_thread_busy").isEmpty());
        assertNull(f.zabbix("undertow.threads.busy[XNIO-1]"));
        assertEquals(16.0, sample(text, "undertow_thread_count", w), 0);
        assertEquals(64.0, sample(text, "undertow_thread_limit", w), 0);
        assertEquals(2.0, sample(text, "undertow_thread_queued", w), 0);
        assertTrue(String.valueOf(f.zabbix("undertow.threads.discovery")).contains("\"XNIO-1\""));
    }

    @Test
    public void everyListenerIsOneInstanceNamedByItsPort() {
        start();
        registered(new ServerMXBean("/127.0.0.1:8080"));
        registered(new ServerMXBean("/0:0:0:0:0:0:0:0:8443"));
        scrape.cycle();

        List<String> text = scrape.scrape();
        assertEquals(6.0, sample(text, "undertow_connection_count", "undertow_listener_name=\"undertow-8080\""), 0);
        assertEquals(6.0, sample(text, "undertow_connection_count", "undertow_listener_name=\"undertow-8443\""), 0);
        assertEquals(2, containing(text, "undertow_connection_count{").size());
    }

    @Test
    public void anUnreadableBindAddressLeavesTheGeneratedName() {
        start();
        registered(new ServerMXBean(null));
        registered(new ServerMXBean("no-port"));
        scrape.cycle();

        List<String> text = scrape.scrape();
        assertEquals(2, containing(text, "undertow_connection_count{").size());
        assertTrue(text.toString(), containing(text, "undertow-").isEmpty());
    }

    @Test
    public void aServerWithoutWorkerHasNoSeries() {
        start();
        assertNotNull(started(new Undertow(null)));
        assertNotNull(started(new Object()));
        scrape.cycle();

        assertTrue(containing(scrape.scrape(), "undertow_thread_").isEmpty());
    }

    @Test
    public void withTheServerGroupOffThereIsNoProbeAndNoGauge() {
        start("http.server.instrument", "no");

        assertNull(f.sdefs().get("UNDERTOW_SERVER"));
        assertNull(f.sdefs().get("XNIO_SERVER"));
        scrape.cycle();
        assertTrue(containing(scrape.scrape(), "undertow_").isEmpty());
        for (String k : f.agent().getZabbixKeyRegistry().names()) {
            assertFalse(k, k.startsWith("undertow."));
        }
    }
}
