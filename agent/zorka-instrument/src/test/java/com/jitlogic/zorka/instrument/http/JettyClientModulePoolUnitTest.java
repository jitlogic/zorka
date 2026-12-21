package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.eclipse.jetty.client.DuplexConnectionPool;
import org.eclipse.jetty.client.Origin;
import org.junit.After;
import org.junit.Assume;
import org.junit.Test;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.containing;
import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.sample;
import static org.junit.Assert.*;

/**
 * The pool gauges of {@code http/jetty-client}: each {@code AbstractConnectionPool} (11 and 12), tracked at
 * constructor return and named by its destination's origin.
 */
public class JettyClientModulePoolUnitTest {

    private static final String POOL = "http_client_connection_pool_name=\"http://svc:8080\"";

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
            .modules("http/jetty-client", "metrics"));
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        scrape.attach(f);
    }

    private void constructed(Object pool) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", pool);
        f.run("JETTY_CLIENT_POOL", rec, Spy.ON_RETURN);
    }

    private static Origin origin() {
        return new Origin("http", "svc", 8080);
    }

    private void assertExported(int queued) {
        List<String> text = scrape.scrape();
        assertEquals(2.0, sample(text, "http_client_open_connections", POOL, "http_connection_state=\"active\""), 0);
        assertEquals(1.0, sample(text, "http_client_open_connections", POOL, "http_connection_state=\"idle\""), 0);
        assertEquals(64.0, sample(text, "http_client_connection_max", POOL), 0);
        assertEquals(queued, sample(text, "http_client_connection_pending_requests", POOL), 0);
        assertTrue("no count", containing(text, "http_client_connection_count{").isEmpty());
        assertEquals(64.0, f.zabbix("http.client.pool.max[http://svc:8080]"));
        assertEquals(2.0, f.zabbix("http.client.pool.open_connections[http://svc:8080,active]"));
        assertEquals("JSON escapes the slashes", "{\"data\":[{\"{#NAME}\":\"http:\\/\\/svc:8080\"}]}",
            f.zabbix("http.client.pool.discovery"));
    }

    @Test
    public void aJetty12PoolIsNamedByItsOrigin() {
        start();
        org.eclipse.jetty.client.transport.HttpDestination dest =
            new org.eclipse.jetty.client.transport.HttpDestination(origin());
        dest.queued = 3;
        constructed(new DuplexConnectionPool(dest, 64));
        scrape.cycle();

        assertExported(3);
    }

    @Test
    public void aJetty11PoolIsNamedByItsOrigin() {
        start();
        constructed(new DuplexConnectionPool(new org.eclipse.jetty.client.HttpDestination(origin()), 64));
        scrape.cycle();

        assertExported(4);
    }

    @Test
    public void aSecondLivePoolOfTheSameOriginIsASeriesOfItsOwn() {
        start();
        DuplexConnectionPool a = new DuplexConnectionPool(new org.eclipse.jetty.client.HttpDestination(origin()), 64);
        DuplexConnectionPool b = new DuplexConnectionPool(new org.eclipse.jetty.client.HttpDestination(origin()), 8);
        constructed(a);
        constructed(b);
        scrape.cycle();

        assertEquals(8.0, sample(scrape.scrape(), "http_client_connection_max",
            "http_client_connection_pool_name=\"http://svc:8080#2\""), 0);
        assertNotNull(a);
    }

    @Test
    public void aCollectedPoolDropsItsSeries() throws Exception {
        start();
        WeakReference<Object> ref = trackAndForget();
        scrape.cycle();
        assertFalse(containing(scrape.scrape(), POOL).isEmpty());

        long end = System.currentTimeMillis() + 10000;
        while (ref.get() != null && System.currentTimeMillis() < end) {
            System.gc();
            Thread.sleep(20);
        }
        Assume.assumeTrue("pool not collected within 10 s", ref.get() == null);
        scrape.cycle();
        scrape.cycle();

        assertTrue(containing(scrape.scrape(), POOL).isEmpty());
        assertEquals("{\"data\":[]}", f.zabbix("http.client.pool.discovery"));
    }

    private WeakReference<Object> trackAndForget() {
        Object pool = new DuplexConnectionPool(new org.eclipse.jetty.client.transport.HttpDestination(origin()), 64);
        constructed(pool);
        return new WeakReference<Object>(pool);
    }

    @Test
    public void withTheClientGroupOffThereIsNoProbe() {
        start("http.client.instrument", "no");

        assertNull(f.sdefs().get("JETTY_CLIENT_POOL"));
        assertNull(f.sdefs().get("JETTY_CLIENT_SEND"));
    }
}
