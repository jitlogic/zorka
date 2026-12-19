package com.jitlogic.zorka.instrument.sql;

import com.jitlogic.zorka.common.stats.MethodCallStatistic;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.ZorkaCallback;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import com.jitlogic.zorka.instrument.test.support.ChainRunner;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Statistics, tags and Zabbix Keys of {@link SqlModule}, on records run through its chains. */
public class SqlModuleUnitTest {

    private InstrumentFixture fixture;
    private String mbean;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    /**
     * Starts a fixture with the tracer on and {@code sql} loaded ({@code jvm} registers the {@code java} MBean
     * server the stats go to), using an MBean of its own (stats MBeans are
     * JVM-wide), and registers a statement definition {@code T_STMT} whose database name is the record's DBNAME.
     */
    private void start(String name, String... props) {
        mbean = "zorka:type=ZorkaStats,name=SqlStats" + name;
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).modules("jvm", "sql")
            .prop("jvm.hiccup", "no").prop("sql.stats.mbean", mbean);
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        fixture.agent().getSpyLib().add(fixture.module(SqlModule.class).instrumentStmt("T_STMT", "${DBNAME}")
            .include(fixture.agent().getSpyLib().byMethod("fake.Statement", "execute")));
    }

    private void execute(String sql, String db) {
        execute(sql, db, 1);
    }

    /** Runs a statement that took {@code ms} milliseconds. */
    private void execute(String sql, String db, long ms) {
        Map<String, Object> args = new HashMap<String, Object>();
        args.put("THIS", new Object());
        args.put("SQL", sql);
        args.put("DBNAME", db);
        args.put("T", ms * 1000000L);
        ChainRunner.Result r = ChainRunner.run(fixture, "T_STMT", args);
        assertNotNull(r.record());
    }

    private long count(String attr, String key, String field) {
        Object v = fixture.agent().getZorkaLib().jmx("java", mbean, attr, key, field);
        return v != null ? ((Number) v).longValue() : 0;
    }

    @Test
    public void statsChainCountsAllAndTheDatabase() {
        start("Stats");
        execute("SELECT 1", "db1");
        execute("SELECT 2", "db1");
        execute("SELECT 3", "db2");

        assertEquals(3, count("stats", "ALL", "calls"));
        assertEquals(2, count("stats", "db1", "calls"));
        assertEquals(1, count("stats", "db2", "calls"));
        assertNull(fixture.agent().getZorkaLib().jmx("java", mbean, "byTag", "OTHER", "calls"));
    }

    @Test
    public void tagsChainSortsStatementsIntoTags() {
        start("Tags", "sql.tags", "yes", "sql.tags.1.sql", "^SELECT.*", "sql.tags.1", "SELECT");
        execute("SELECT * FROM t", "db1");
        execute("UPDATE t SET a = 1", "db1");

        assertEquals(1, count("byTag", "SELECT", "calls"));
        assertEquals(1, count("byTag", "OTHER", "calls"));
        assertEquals(2, count("stats", "ALL", "calls"));
    }
    // Zabbix Keys

    /** Answers a Zabbix request as the agent does; fails on an error. */
    private Object query(String request) throws Exception {
        final Object[] ret = new Object[2];
        final CountDownLatch done = new CountDownLatch(1);
        fixture.agent().getZabbixKeyDispatcher().dispatch(request, new ZorkaCallback() {
            @Override
            public void handleResult(Object rslt) {
                ret[0] = rslt;
                done.countDown();
            }

            @Override
            public void handleError(Throwable e) {
                ret[1] = e;
                done.countDown();
            }
        });
        assertTrue("no answer to " + request, done.await(5, TimeUnit.SECONDS));
        if (ret[1] != null) {
            throw new AssertionError(request + ": " + ret[1], (Throwable) ret[1]);
        }
        return ret[0];
    }

    private void assertKey(String name) {
        ZabbixKeyInfo info = fixture.agent().getZabbixKeyRegistry().lookup(name);
        assertNotNull("no key " + name + " in " + fixture.agent().getZabbixKeyRegistry().names(), info);
        assertEquals("sql", info.owner());
        assertTrue(name + " does not accept 2 arguments", info.accepts(2));
    }

    @Test
    public void everySqlKeyOfTheTemplatesIsRegistered() {
        start("Registry");
        // sql.avg1 is in Template_Zorka_SQL_Multi.xml, but no script ever produced it (removed with TEMPLATES)
        for (String key : new String[]{"discovery", "calls", "errors", "peak", "threads", "avg5", "avg15"}) {
            assertKey("sql." + key);
        }
    }

    @Test
    public void keysAnswerAsTheScriptDid() throws Exception {
        start("Keys", "sql.tags", "yes", "sql.tags.1.sql", "^SELECT.*", "sql.tags.1", "SELECT");
        execute("SELECT 1", "db1", 7);
        execute("SELECT 2", "db1", 3);
        execute("UPDATE t SET a = 1", "db1", 5);

        com.jitlogic.zorka.core.ZorkaLib zorka = fixture.agent().getZorkaLib();
        assertEquals(3L, ((Number) query("sql.calls[\"stats\",\"ALL\"]")).longValue());
        assertEquals(zorka.jmx("java", mbean, "stats", "ALL", "calls"), query("sql.calls[\"stats\",\"ALL\"]"));
        assertEquals(zorka.jmx("java", mbean, "byTag", "SELECT", "calls"), query("sql.calls[\"byTag\",\"SELECT\"]"));
        assertEquals(zorka.jmx("java", mbean, "stats", "ALL", "errors"), query("sql.errors[\"stats\",\"ALL\"]"));
        // maxTimeCLR clears on read: the key sees the longest call, and a second read sees nothing
        // (it would still be 7 if the key read maxTime)
        assertEquals(7L, query("sql.peak[\"stats\",\"ALL\"]"));
        assertEquals(0L, query("sql.peak[\"stats\",\"ALL\"]"));
        assertEquals(Integer.valueOf(0), query("sql.calls[\"nosuchattr\",\"ALL\"]"));
        assertEquals(Integer.valueOf(0), query("sql.errors[\"nosuchattr\",\"ALL\"]"));
        assertEquals(Integer.valueOf(0), query("sql.peak[\"nosuchattr\",\"ALL\"]"));

        String expected = fixture.agent().getZabbixLib().discovery(
            zorka.query("java", mbean, "name", "type").get("byTag").listAs("**", "TAG"));
        assertTrue(expected, expected.contains("SELECT") && expected.contains("OTHER"));
        assertEquals(expected, query("sql.discovery[\"byTag\",\"TAG\"]"));
    }

    @Test
    public void threadsReturnsPeakNumberOfThreadsOrZero() throws Exception {
        start("Threads");
        execute("SELECT 1", "db1");
        // the stats chains of SqlModule never mark enter/exit, so raise the thread count on the statistic itself
        MethodCallStatistic all = ((MethodCallStatistics) fixture.agent().getZorkaLib()
            .jmx("java", mbean, "stats")).getMethodCallStatistic("ALL");
        all.markEnter();
        all.markEnter();
        all.markExit();

        assertEquals(2L, query("sql.threads[\"stats\",\"ALL\"]"));
        assertEquals("maxThreadsCLR clears on read", 0L, query("sql.threads[\"stats\",\"ALL\"]"));
        // the errors attribute is 0 here, so a key reading it would not return 2
        assertEquals(Integer.valueOf(0), query("sql.threads[\"nosuchattr\",\"ALL\"]"));
    }

    /** A clock the test sets by hand; {@code RateAggregate} reads its time from {@link ZorkaUtil}. */
    private static final class Clock extends ZorkaUtil {
        private volatile long now = 1000000000000L;

        static Clock install() {
            Clock clock = new Clock();
            instanceRef.set(clock);
            return clock;
        }

        static void uninstall() {
            instanceRef.set(null);
        }

        @Override
        public long currentTimeMillis() {
            return now;
        }
    }

    /** Runs the same {@code n} statements of {@code ms} milliseconds on both databases. */
    private void executeOnBoth(int n, long ms) {
        for (int i = 0; i < n; i++) {
            execute("SELECT " + i, "db1", ms);
            execute("SELECT " + i, "db2", ms);
        }
    }

    /**
     * {@code zorka.rate} keeps its samples per path, so the key reads database {@code db1} and the script's own call
     * reads {@code db2}, which got the same statements at the same times; their answers are compared with each other
     * and with the expected time per call.
     */
    @Test
    public void averagesAreRatesOfTimePerCall() throws Exception {
        start("Rates");
        Clock clock = Clock.install();
        try {
            // 2 calls of 2 ms: the first sample of each horizon (no rate yet)
            executeOnBoth(2, 2);
            assertSameRates(0.0, 0.0);
            // a minute later 3 calls of 4 ms: both horizons see (16 - 4) ms / (5 - 2) calls
            clock.now += 60000L;
            executeOnBoth(3, 4);
            assertSameRates(4.0, 4.0);
            // ten minutes later 2 calls of 10 ms: the 5 minutes horizon lost the older samples, the 15 minutes one
            // did not: (36 - 4) ms / (7 - 2) calls
            clock.now += 600000L;
            executeOnBoth(2, 10);
            assertSameRates(0.0, 6.4);
        } finally {
            Clock.uninstall();
        }
    }

    private void assertSameRates(double avg5, double avg15) throws Exception {
        assertRate(avg5, "5");
        assertRate(avg15, "15");
    }

    private void assertRate(double expected, String horizon) throws Exception {
        Object key = query("sql.avg" + horizon + "[\"stats\",\"db1\"]");
        Double script = fixture.agent().getZorkaLib().rate("java", mbean, "stats", "db2", "time", "calls", "AVG" + horizon);
        assertEquals("script, AVG" + horizon, expected, script, 1e-9);
        assertEquals("key, AVG" + horizon, script, key);
    }
}
