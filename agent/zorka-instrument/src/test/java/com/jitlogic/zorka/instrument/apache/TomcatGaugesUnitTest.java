package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;

import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.containing;
import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.sample;
import static org.junit.Assert.*;

/**
 * The thread and connection gauges of {@code apache/tomcat}: the endpoint is tracked at {@code start()} return and read
 * through its getters on the collector thread; the MBean keys of the former Module are gone.
 */
public class TomcatGaugesUnitTest {

    /** Tomcat's own pool ({@code org.apache.tomcat.util.threads.ThreadPoolExecutor}). */
    public static class Pool implements Executor {
        public int getPoolSize() {
            return 12;
        }

        public int getActiveCount() {
            return 5;
        }

        public int getMaximumPoolSize() {
            return 200;
        }

        public LinkedBlockingQueue<Runnable> getQueue() {
            LinkedBlockingQueue<Runnable> q = new LinkedBlockingQueue<Runnable>();
            q.add(() -> { });
            q.add(() -> { });
            q.add(() -> { });
            return q;
        }

        @Override
        public void execute(Runnable command) {
        }
    }

    /** What {@code AbstractEndpoint} offers. */
    public static class Endpoint {
        private final Executor executor;

        Endpoint(Executor executor) {
            this.executor = executor;
        }

        public String getName() {
            return "http-nio-8080";
        }

        public long getConnectionCount() {
            return 7;
        }

        public long getMaxConnections() {
            return 8192;
        }

        public int getMaxThreads() {
            return executor instanceof Pool ? 200 : -1;
        }

        public Executor getExecutor() {
            return executor;
        }
    }

    private static final String[] REMOVED = {"tomcat.thread_util", "tomcat.servlet.discovery", "tomcat.servlet.requests",
        "tomcat.servlet.errors", "tomcat.servlet.time", "tomcat.servlet.peak", "tomcat.jsp.discovery",
        "tomcat.jsp.count", "tomcat.jsp.reloads"};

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
            .modules("apache/tomcat", "metrics"));
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        scrape.attach(f);
    }

    private void started(Object endpoint) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", endpoint);
        f.run("TOMCAT_ENDPOINT", rec, Spy.ON_RETURN);
    }

    @Test
    public void aTomcatPoolEndpointIsExportedWithEveryGauge() {
        start();
        started(new Endpoint(new Pool()));
        scrape.cycle();

        List<String> text = scrape.scrape();
        String c = "tomcat_connector_name=\"http-nio-8080\"";
        assertEquals(12.0, sample(text, "tomcat_thread_count", c), 0);
        assertEquals(5.0, sample(text, "tomcat_thread_busy", c), 0);
        assertEquals(200.0, sample(text, "tomcat_thread_limit", c), 0);
        assertEquals(3.0, sample(text, "tomcat_thread_queued", c), 0);
        assertEquals(7.0, sample(text, "tomcat_connection_count", c), 0);
        assertEquals(8192.0, sample(text, "tomcat_connection_limit", c), 0);

        assertEquals(12.0, f.zabbix("tomcat.threads.count[http-nio-8080]"));
        assertEquals(5.0, f.zabbix("tomcat.threads.busy[http-nio-8080]"));
        assertEquals(200.0, f.zabbix("tomcat.threads.limit[http-nio-8080]"));
        assertEquals(3.0, f.zabbix("tomcat.threads.queued[http-nio-8080]"));
        assertEquals(7.0, f.zabbix("tomcat.connections.count[http-nio-8080]"));
        assertEquals(8192.0, f.zabbix("tomcat.connections.limit[http-nio-8080]"));
        assertTrue(String.valueOf(f.zabbix("tomcat.threads.discovery")).contains("\"http-nio-8080\""));
        assertTrue(String.valueOf(f.zabbix("tomcat.connections.discovery")).contains("\"http-nio-8080\""));
    }

    @Test
    public void anExternalExecutorHasNoThreadSeriesButItsConnectionSeries() {
        start();
        started(new Endpoint(command -> { }));
        scrape.cycle();

        List<String> text = scrape.scrape();
        assertTrue(text.toString(), containing(text, "tomcat_thread_").isEmpty());
        String c = "tomcat_connector_name=\"http-nio-8080\"";
        assertEquals(7.0, sample(text, "tomcat_connection_count", c), 0);
        assertEquals(8192.0, sample(text, "tomcat_connection_limit", c), 0);
    }

    /** {@code max-connections=-1} (or a stopped connector): Tomcat counts no connections and answers -1. */
    @Test
    public void anEndpointThatDoesNotCountConnectionsHasNoCountSeries() {
        start();
        started(new Endpoint(new Pool()) {
            @Override
            public long getConnectionCount() {
                return -1;
            }

            @Override
            public long getMaxConnections() {
                return -1;
            }
        });
        scrape.cycle();

        List<String> text = scrape.scrape();
        assertTrue(text.toString(), containing(text, "tomcat_connection_count").isEmpty());
        assertNull(f.zabbix("tomcat.connections.count[http-nio-8080]"));
        String c = "tomcat_connector_name=\"http-nio-8080\"";
        assertEquals("-1: unlimited", -1.0, sample(text, "tomcat_connection_limit", c), 0);
        assertEquals(12.0, sample(text, "tomcat_thread_count", c), 0);
        assertTrue(String.valueOf(f.zabbix("tomcat.connections.discovery")).contains("\"http-nio-8080\""));
    }

    @Test
    public void withTheServerGroupOffThereIsNoProbeAndNoGauge() {
        start("http.server.instrument", "no");

        assertNull(f.sdefs().get("TOMCAT_ENDPOINT"));
        scrape.cycle();
        assertTrue(containing(scrape.scrape(), "tomcat_").isEmpty());
        for (String k : f.agent().getZabbixKeyRegistry().names()) {
            assertFalse(k, k.startsWith("tomcat."));
        }
    }

    @Test
    public void theMBeanKeysAreGone() {
        start();
        for (String k : REMOVED) {
            assertNull(k, f.agent().getZabbixKeyRegistry().lookup(k));
        }
        for (Method m : TomcatModule.class.getDeclaredMethods()) {
            assertNull(m.toString(), m.getAnnotation(com.jitlogic.zorka.api.ZabbixKey.class));
        }
    }

    @Test
    public void startingTheEndpointReadsNoGetterOnTheApplicationThread() {
        start();
        final int[] reads = {0};
        started(new Endpoint(new Pool()) {
            @Override
            public long getConnectionCount() {
                reads[0]++;
                return super.getConnectionCount();
            }
        });
        assertEquals(0, reads[0]);
        scrape.cycle();
        assertTrue(reads[0] > 0);
    }
}
