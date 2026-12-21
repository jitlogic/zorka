package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.modules.HttpExtTestModule.PoolFixture;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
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

/** {@link HttpPoolGauges}: the gauge set {@code http.client.pool} of the fixture Module {@code test/http-pool}. */
public class HttpPoolGaugesUnitTest {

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
        InstrumentFixture.Builder b = GaugeScrape.props(InstrumentFixture.builder()
            .catalog(BuiltinModules.catalog(), TestModules.http()).tracer(true)
            .modules("http", "test/http-pool", "metrics"));
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        scrape.attach(f);
    }

    private void track(Object pool, String name) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", pool);
        rec.put("NAME", name);
        f.run("HTTP_EXT_POOL", rec, Spy.ON_ENTER, Spy.ON_RETURN);
    }

    @Test
    public void aTrackedPoolIsExportedWithOTelNamesAndZabbixKeys() {
        start();
        track(new PoolFixture(), "p1");
        scrape.cycle();

        List<String> text = scrape.scrape();
        String pool = "http_client_connection_pool_name=\"p1\"";
        assertEquals(2.0, sample(text, "http_client_open_connections", pool, "http_connection_state=\"active\""), 0);
        assertEquals(3.0, sample(text, "http_client_open_connections", pool, "http_connection_state=\"idle\""), 0);
        assertEquals(5.0, sample(text, "http_client_connection_max", pool), 0);
        assertEquals(1.0, sample(text, "http_client_connection_pending_requests", pool), 0);
        assertEquals(5.0, sample(text, "http_client_connection_count", pool), 0);

        assertEquals(2.0, f.zabbix("http.client.pool.open_connections[p1,active]"));
        assertEquals(3.0, f.zabbix("http.client.pool.open_connections[p1,idle]"));
        assertEquals(5.0, f.zabbix("http.client.pool.max[p1]"));
        assertEquals(1.0, f.zabbix("http.client.pool.pending_requests[p1]"));
        assertEquals(5.0, f.zabbix("http.client.pool.count[p1]"));
        assertEquals("{\"data\":[{\"{#NAME}\":\"p1\"}]}", f.zabbix("http.client.pool.discovery"));
    }

    @Test
    public void aPoolWithoutAGivenNameIsNamedAfterItsClass() {
        start();
        PoolFixture p = new PoolFixture();
        track(p, null);
        scrape.cycle();

        String name = "PoolFixture@" + Integer.toHexString(System.identityHashCode(p));
        assertEquals(5.0, sample(scrape.scrape(), "http_client_connection_max",
            "http_client_connection_pool_name=\"" + name + "\""), 0);
    }

    @Test
    public void aDisabledClientGroupTracksAndExportsNothing() {
        start("http.client.instrument", "no");
        assertFalse(f.sdefs().containsKey("HTTP_EXT_POOL"));
        scrape.cycle();
        assertTrue(containing(scrape.scrape(), "http_client_connection").isEmpty());
        for (String k : f.agent().getZabbixKeyRegistry().names()) {
            assertFalse(k, k.startsWith("http.client.pool."));
        }
    }
}
