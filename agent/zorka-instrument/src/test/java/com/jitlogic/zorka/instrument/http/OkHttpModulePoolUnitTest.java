package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import okhttp3.ConnectionPool;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.containing;
import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.sample;
import static org.junit.Assert.*;

/** The pool gauges of {@code http/okhttp}: each {@code ConnectionPool}, tracked at constructor return. */
public class OkHttpModulePoolUnitTest {

    private final GaugeScrape scrape = new GaugeScrape();
    private InstrumentFixture f;
    private HttpDispatchFixture d;

    @After
    public void tearDown() throws Exception {
        if (f != null) {
            f.close();
        }
        if (d != null) {
            d.close();
        }
        scrape.close();
    }

    private void start(String... props) {
        InstrumentFixture.Builder b = GaugeScrape.props(InstrumentFixture.builder().tracer(true)
            .modules("http/okhttp", "metrics"));
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        scrape.attach(f);
    }

    /** The Probe at constructor return; chained constructors run it once each. */
    private void constructed(Object pool, int times) {
        for (int i = 0; i < times; i++) {
            Map<String, Object> rec = new HashMap<String, Object>();
            rec.put("THIS", pool);
            f.run("OKHTTP_POOL", rec, Spy.ON_RETURN);
        }
    }

    private static String name(Object o) {
        return o.getClass().getSimpleName() + "@" + Integer.toHexString(System.identityHashCode(o));
    }

    @Test
    public void aPoolIsExportedWithIdleAndAllConnections() {
        start();
        ConnectionPool pool = new ConnectionPool();
        constructed(pool, 3);
        scrape.cycle();

        List<String> text = scrape.scrape();
        String n = name(pool);
        String label = "http_client_connection_pool_name=\"" + n + "\"";
        assertEquals(1.0, sample(text, "http_client_open_connections", label, "http_connection_state=\"idle\""), 0);
        assertEquals(3.0, sample(text, "http_client_connection_count", label), 0);
        assertTrue("no active count", containing(text, "http_connection_state=\"active\"").isEmpty());
        assertTrue("no max", containing(text, "http_client_connection_max{").isEmpty());
        assertEquals("one series", 1, containing(text, "http_client_connection_count{").size());
        assertEquals(1.0, f.zabbix("http.client.pool.open_connections[" + n + ",idle]"));
        assertEquals(3.0, f.zabbix("http.client.pool.count[" + n + "]"));
        assertEquals("{\"data\":[{\"{#NAME}\":\"" + n + "\"}]}", f.zabbix("http.client.pool.discovery"));
    }

    @Test
    public void withTheClientGroupOffThereIsNoProbeAndNoGauge() {
        start("http.client.instrument", "no");

        assertNull(f.sdefs().get("OKHTTP_POOL"));
        scrape.cycle();
        assertTrue(containing(scrape.scrape(), "http_client_connection").isEmpty());
        for (String k : f.agent().getZabbixKeyRegistry().names()) {
            assertFalse(k, k.startsWith("http.client.pool."));
        }
    }

    @Test
    public void chainedConstructorsWithANewInTheirArgumentsLoadInstrumentedAndTrackThePool() throws Exception {
        d = HttpDispatchFixture.start(new String[]{"http", "http/okhttp", "metrics"}, "metrics", "yes",
            "prometheus", "yes", "zorka.mbs.autoregister", "no", "metrics.attr.exclude", "host");
        scrape.attach(d.fixture());
        Object pool = d.instantiate("okhttp3.ConnectionPool");
        scrape.cycle();

        String n = name(pool);
        assertEquals("{\"data\":[{\"{#NAME}\":\"" + n + "\"}]}", d.zabbix("http.client.pool.discovery"));
        assertEquals(3.0, d.zabbix("http.client.pool.count[" + n + "]"));
    }
}
