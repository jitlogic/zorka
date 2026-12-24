package com.jitlogic.zorka.instrument.db.mongodb;

import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Gauges of the connection pools and the count of their checkout timeouts, with and without the tracer. */
public class MongoPoolUnitTest extends MongoTestBase {

    private static final String COUNT = "db_client_connection_count";
    private static final String MAX = "db_client_connection_max";
    private static final String TIMEOUTS = "db_client_connection_timeouts_total";

    private final GaugeScrape scrape = new GaugeScrape();

    @Override
    protected InstrumentFixture.Builder builder(boolean tracer) {
        return GaugeScrape.props(super.builder(tracer).modules("db/mongodb", "metrics"));
    }

    @After
    public void restoreScheduler() throws Exception {
        stopAgent();
        scrape.close();
    }

    private static String pool(String name) {
        return "db_client_connection_pool_name=\"" + name + "\"";
    }

    private static String state(String state) {
        return "db_client_connection_state=\"" + state + "\"";
    }

    private void timeOut(Object pool) {
        try {
            app.call(APP, "timeOut", pool);
            fail("no exception");
        } catch (RuntimeException e) {
            assertEquals("com.mongodb.MongoTimeoutException", e.getClass().getName());
        }
    }

    private void assertGaugesAndTimeouts() {
        scrape.attach(f);
        Object first = app.call(APP, "pool", 100, 2, 5);
        scrape.cycle();
        Object second = app.call(APP, "pool", 3, 3, 0);
        scrape.cycle();

        List<String> lines = scrape.scrape();
        assertEquals(2, GaugeScrape.sample(lines, COUNT, pool("mongo-1:27017"), state("used")), 0);
        assertEquals(5, GaugeScrape.sample(lines, COUNT, pool("mongo-1:27017"), state("idle")), 0);
        assertEquals(100, GaugeScrape.sample(lines, MAX, pool("mongo-1:27017")), 0);
        assertEquals(3, GaugeScrape.sample(lines, COUNT, pool("mongo-1:27017#2"), state("used")), 0);
        assertEquals(3, GaugeScrape.sample(lines, MAX, pool("mongo-1:27017#2")), 0);
        assertTrue(GaugeScrape.containing(lines, "db_client_connection_idle_min").isEmpty());
        assertTrue(GaugeScrape.containing(lines, "db_client_connection_pending").isEmpty());

        app.call(APP, "setPool", first, 0, 7);
        timeOut(second);
        timeOut(first);
        scrape.cycle();

        lines = scrape.scrape();
        assertEquals(0, GaugeScrape.sample(lines, COUNT, pool("mongo-1:27017"), state("used")), 0);
        assertEquals("timeouts have no suffix", 2, GaugeScrape.sample(lines, TIMEOUTS, pool("mongo-1:27017")), 0);
        assertEquals(3L, ((Number) f.zabbix("db.client.connection.max[mongo-1:27017#2]")).longValue());
        assertEquals(2L, ((Number) f.zabbix("db.client.connection.timeouts.count[mongo-1:27017]")).longValue());
    }

    @Test
    public void everyPoolHasItsGaugesAndTheServerItsTimeouts() {
        assertGaugesAndTimeouts();
    }

    @Test
    public void thePoolIsWatchedWithoutTheTracerToo() {
        restart(false);

        assertGaugesAndTimeouts();
    }

    @Test
    public void withTheGroupOffNoPoolIsWatched() {
        restart(true, "mongodb.instrument", "no");
        scrape.attach(f);

        app.call(APP, "pool", 100, 2, 5);
        scrape.cycle();

        assertTrue(GaugeScrape.containing(scrape.scrape(), "db_client_").isEmpty());
    }
}
