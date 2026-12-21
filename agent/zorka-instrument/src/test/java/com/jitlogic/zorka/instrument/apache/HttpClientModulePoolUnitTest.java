package com.jitlogic.zorka.instrument.apache;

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

/** The pool gauges of {@code apache/httpclient}: the four connection managers, tracked at constructor return. */
public class HttpClientModulePoolUnitTest {

    /** {@code PoolStats}. */
    public static class Stats {
        public int getLeased() {
            return 2;
        }

        public int getAvailable() {
            return 3;
        }

        public int getMax() {
            return 5;
        }

        public int getPending() {
            return 1;
        }
    }

    /** What the four managers have in common: {@code getTotalStats()}. */
    public static class Manager {
        public Stats getTotalStats() {
            return new Stats();
        }
    }

    /** The managers, named as the library's classes. */
    public static final class Hc4 {
        public static class PoolingHttpClientConnectionManager extends Manager {
        }

        public static class PoolingNHttpClientConnectionManager extends Manager {
        }
    }

    public static final class Hc5 {
        public static class PoolingHttpClientConnectionManager extends Manager {
        }

        public static class PoolingAsyncClientConnectionManager extends Manager {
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
            .modules("apache/httpclient", "metrics"));
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        scrape.attach(f);
    }

    /** The Probe at the return of a constructor of the manager; as constructors chain, it may run twice. */
    private void constructed(String sdef, Object manager, int times) {
        for (int i = 0; i < times; i++) {
            Map<String, Object> rec = new HashMap<String, Object>();
            rec.put("THIS", manager);
            f.run(sdef, rec, Spy.ON_RETURN);
        }
    }

    private static String name(Object o) {
        return o.getClass().getSimpleName() + "@" + Integer.toHexString(System.identityHashCode(o));
    }

    @Test
    public void everyManagerKindIsExportedWithOTelNamesAndZabbixKeys() {
        start();
        Object[] managers = {new Hc4.PoolingHttpClientConnectionManager(), new Hc4.PoolingNHttpClientConnectionManager(),
            new Hc5.PoolingHttpClientConnectionManager(), new Hc5.PoolingAsyncClientConnectionManager()};
        constructed("APACHE_HTTPCLIENT_4_POOL", managers[0], 2);
        constructed("APACHE_HTTPCLIENT_4_POOL", managers[1], 1);
        constructed("APACHE_HTTPCLIENT_5_POOL", managers[2], 3);
        constructed("APACHE_HTTPCLIENT_5_POOL", managers[3], 1);
        scrape.cycle();

        List<String> text = scrape.scrape();
        String discovery = (String) f.zabbix("http.client.pool.discovery");
        for (Object m : managers) {
            String n = name(m);
            String pool = "http_client_connection_pool_name=\"" + n + "\"";
            assertEquals(n, 5.0, sample(text, "http_client_connection_max", pool), 0);
            assertEquals(n, 3.0, sample(text, "http_client_open_connections", pool, "http_connection_state=\"idle\""), 0);
            assertEquals(n, 2.0, sample(text, "http_client_open_connections", pool, "http_connection_state=\"active\""), 0);
            assertEquals(n, 1.0, sample(text, "http_client_connection_pending_requests", pool), 0);
            assertEquals(n, 5.0, f.zabbix("http.client.pool.max[" + n + "]"));
            assertEquals(n, 3.0, f.zabbix("http.client.pool.open_connections[" + n + ",idle]"));
            assertTrue(discovery, discovery.contains("\"" + n + "\""));
        }
        assertEquals("one series per pool", 4, containing(text, "http_client_connection_max{").size());
    }

    @Test
    public void withTheClientGroupOffThereIsNoProbeAndNoGauge() {
        start("http.client.instrument", "no");

        assertNull(f.sdefs().get("APACHE_HTTPCLIENT_4_POOL"));
        assertNull(f.sdefs().get("APACHE_HTTPCLIENT_5_POOL"));
        scrape.cycle();
        assertTrue(containing(scrape.scrape(), "http_client_connection").isEmpty());
        for (String k : f.agent().getZabbixKeyRegistry().names()) {
            assertFalse(k, k.startsWith("http.client.pool."));
        }
    }

    @Test
    public void aTrackedManagerKeepsNoReadOnTheApplicationThread() {
        start();
        final int[] reads = {0};
        Manager m = new Manager() {
            @Override
            public Stats getTotalStats() {
                reads[0]++;
                return super.getTotalStats();
            }
        };
        constructed("APACHE_HTTPCLIENT_5_POOL", m, 1);

        assertEquals("tracking only enqueues", 0, reads[0]);
        scrape.cycle();
        assertTrue(reads[0] > 0);
    }
}
