package com.jitlogic.zorka.instrument.db.redis;

import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.containing;
import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.sample;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The gauges, wait times and timeouts of Jedis pools. */
public class JedisPoolUnitTest extends RedisTestBase {

    private static final String APP = "com.example.redisapp.PoolScenarios";
    private static final String LABEL = "db_client_connection_pool_name=";
    private static final Pattern GENERATED = Pattern.compile("db_client_connection_pool_name=\"jedis-(\\d+)\"");

    private final GaugeScrape scrape = new GaugeScrape();

    @Override
    protected void configure(InstrumentFixture.Builder b) {
        GaugeScrape.props(b).modules("db/redis", "metrics");
    }

    private void startPools(String... props) {
        start(props);
        scrape.attach(f);
    }

    @After
    public void restoreScheduler() throws Exception {
        stopAgent();
        scrape.close();
    }

    private Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    private List<String> collect() {
        scrape.cycle();
        return scrape.scrape();
    }

    private void borrowFails(Object pool) {
        try {
            call("borrow", pool);
            fail("not thrown");
        } catch (RuntimeException e) {
            assertEquals("Could not get a resource from the pool", e.getMessage());
        }
    }

    @Test
    public void aPoolIsExportedUnderItsJmxName() {
        startPools();
        Object pool = call("pool", 4, "pool7");
        call("borrow", pool);
        call("borrow", pool);
        call("borrow", pool);
        call("giveBack", pool);

        List<String> text = collect();
        String name = LABEL + "\"pool7\"";
        assertEquals(2.0, sample(text, "db_client_connection_count", name, "db_client_connection_state=\"used\""), 0);
        assertEquals(1.0, sample(text, "db_client_connection_count", name, "db_client_connection_state=\"idle\""), 0);
        assertEquals(4.0, sample(text, "db_client_connection_max", name), 0);
        assertEquals(0.0, sample(text, "db_client_connection_pending_requests", name), 0);
        assertEquals(6.0, sample(text, "db_client_connection_idle_max", name), 0);
        assertEquals(2.0, sample(text, "db_client_connection_idle_min", name), 0);
        assertEquals(3.0, sample(text, "db_client_connection_wait_time_seconds_count", name), 0);
        assertEquals(2.0, ((Number) f.zabbix("db.client.connection.count[pool7,used]")).doubleValue(), 0);
        assertEquals(4.0, ((Number) f.zabbix("db.client.connection.max[pool7]")).doubleValue(), 0);
        assertNoSpyErrors();
    }

    @Test
    public void aPoolWithoutAJmxNameGetsANumberOfItsOwn() {
        startPools();
        Object first = call("chained", 2);
        Object second = call("pool", 3, null);
        call("borrow", first);

        List<String> text = collect();
        List<String> max = containing(text, "db_client_connection_max{");
        assertEquals("one instance per pool: " + max, 2, max.size());
        List<Integer> numbers = new ArrayList<Integer>();
        for (String line : max) {
            Matcher m = GENERATED.matcher(line);
            assertTrue(line, m.find());
            numbers.add(Integer.valueOf(m.group(1)));
        }
        java.util.Collections.sort(numbers);
        assertEquals("construction order", numbers.get(0) + 1, (int) numbers.get(1));
        String name = LABEL + "\"jedis-" + numbers.get(0) + "\"";
        assertEquals(2.0, sample(text, "db_client_connection_max", name), 0);
        assertEquals("the borrow's label is the gauges' name", 1.0,
            sample(text, "db_client_connection_wait_time_seconds_count", name), 0);
    }

    @Test
    public void poolsBeyondTheKeptNamesShareOneName() {
        startPools();
        List<Object> pools = new ArrayList<Object>();
        for (int i = 0; i < 1000; i++) {
            pools.add(call("pool", 1, null));
        }
        Object beyond = call("pool", 2, null);
        call("borrow", beyond);
        call("borrow", beyond);

        assertEquals("one label however often it borrows", 2.0,
            sample(collect(), "db_client_connection_wait_time_seconds_count", LABEL + "\"jedis-other\""), 0);
        assertEquals(1000, pools.size());
    }

    @Test
    public void aBorrowBeyondTheMaximumIsATimeout() {
        startPools();
        Object pool = call("pool", 1, "pool8");
        call("borrow", pool);
        borrowFails(pool);

        List<String> text = collect();
        String name = LABEL + "\"pool8\"";
        assertEquals(1.0, sample(text, "db_client_connection_timeouts_total", name), 0);
        assertEquals(1.0, sample(text, "db_client_connection_wait_time_seconds_count", name,
            "error_type=\"redis.clients.jedis.exceptions.JedisException\""), 0);

        call("breakFactory", pool, new IllegalStateException("cannot connect"));
        borrowFails(pool);
        assertEquals("another cause is no timeout", 1.0,
            sample(collect(), "db_client_connection_timeouts_total", name), 0);
        assertNoSpyErrors();
    }

    @Test
    public void aCollectedPoolFreesItsSeries() throws InterruptedException {
        startPools();
        Object pool = call("pool", 4, "pool9");
        assertEquals(4.0, sample(collect(), "db_client_connection_max", LABEL + "\"pool9\""), 0);

        pool = null;
        for (int i = 0; i < 100 && !containing(collect(), "db_client_connection_max{").isEmpty(); i++) {
            System.gc();
            Thread.sleep(10);
        }
        assertTrue(containing(collect(), "db_client_connection_max{").isEmpty());
    }

    @Test
    public void theGroupOffTracksNothing() {
        startPools("redis.instrument", "no");
        call("borrow", call("pool", 4, "pool10"));

        assertTrue(containing(collect(), "db_client_connection").isEmpty());
    }
}
