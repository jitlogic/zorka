package com.jitlogic.zorka.instrument.libs.webclient;

import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.After;
import org.junit.Assume;
import org.junit.Test;

import java.lang.ref.WeakReference;
import java.util.List;

import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.containing;
import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.sample;
import static org.junit.Assert.*;

/**
 * The Reactor Netty pool gauges: each pool a provider creates for a remote address (both {@code createPool} shapes,
 * HTTP/1.1 and HTTP/2 providers), named {@code <provider>:<host>:<port>}, read through the shaded reactor-pool's
 * {@code metrics()}.
 */
public class WebClientPoolUnitTest extends WebClientTestBase {

    private static final String H1 = "http_client_connection_pool_name=\"http:127.0.0.1:8080\"";

    private final GaugeScrape scrape = new GaugeScrape();

    @After
    public void closeScrape() throws Exception {
        scrape.close();
    }

    private void startPools(String... props) {
        String[] all = new String[props.length + 8];
        System.arraycopy(new String[]{"metrics", "yes", "prometheus", "yes", "zorka.mbs.autoregister", "no",
            "metrics.attr.exclude", "host"}, 0, all, 0, 8);
        System.arraycopy(props, 0, all, 8, props.length);
        startWith(new String[]{"http", "libs/webclient", "metrics"}, all);
        scrape.attach(f);
    }

    @Test
    public void aPoolPassingEveryOverloadIsExportedOnce() {
        startPools();
        Object pool = call("pool", "http", "127.0.0.1", 8080, true);
        call("setPool", pool, 3, 2, 1);
        cycle();

        List<String> text = scrape.scrape();
        assertEquals(3.0, sample(text, "http_client_open_connections", H1, "http_connection_state=\"active\""), 0);
        assertEquals(2.0, sample(text, "http_client_open_connections", H1, "http_connection_state=\"idle\""), 0);
        assertEquals(1.0, sample(text, "http_client_connection_pending_requests", H1), 0);
        assertTrue("no max", containing(text, "http_client_connection_max{").isEmpty());
        assertEquals(3.0, f.zabbix("http.client.pool.open_connections[http:127.0.0.1:8080,active]"));
        assertEquals(2.0, f.zabbix("http.client.pool.open_connections[http:127.0.0.1:8080,idle]"));
        assertEquals(1.0, f.zabbix("http.client.pool.pending_requests[http:127.0.0.1:8080]"));
        assertEquals("{\"data\":[{\"{#NAME}\":\"http:127.0.0.1:8080\"}]}", f.zabbix("http.client.pool.discovery"));
    }

    @Test
    public void theOldestOverloadAndTheHttp2ProviderAreTracked() {
        startPools();
        Object h1 = call("pool", "http", "127.0.0.1", 8080, false);
        Object h2 = call("http2Pool", "h2", "localhost", 8443);
        call("setPool", h1, 1, 0, 0);
        call("setPool", h2, 0, 1, 4);
        cycle();

        List<String> text = scrape.scrape();
        assertEquals(1.0, sample(text, "http_client_open_connections", H1, "http_connection_state=\"active\""), 0);
        assertEquals(4.0, sample(text, "http_client_connection_pending_requests",
            "http_client_connection_pool_name=\"h2:localhost:8443\""), 0);
        assertNotNull(h1);
        assertNotNull(h2);
    }

    @Test
    public void aCollectedPoolDropsItsSeries() throws Exception {
        startPools();
        WeakReference<Object> ref = new WeakReference<Object>(call("pool", "http", "127.0.0.1", 8080, true));
        cycle();
        assertFalse(containing(scrape.scrape(), H1).isEmpty());
        long end = System.currentTimeMillis() + 10000;
        while (ref.get() != null && System.currentTimeMillis() < end) {
            System.gc();
            Thread.sleep(20);
        }
        Assume.assumeTrue("pool not collected within 10 s", ref.get() == null);
        cycle();
        cycle();

        assertTrue(containing(scrape.scrape(), H1).isEmpty());
        assertEquals("{\"data\":[]}", f.zabbix("http.client.pool.discovery"));
    }

    @Test
    public void withTheClientGroupOffThereIsNoProbeAndNoGauge() {
        startPools("http.client.instrument", "no");
        call("pool", "http", "127.0.0.1", 8080, true);
        cycle();

        assertNull(f.sdefs().get("RN_POOL"));
        assertNull(f.sdefs().get("WEBCLIENT_BEGIN"));
        assertTrue(containing(scrape.scrape(), "http_client_").isEmpty());
    }
}
