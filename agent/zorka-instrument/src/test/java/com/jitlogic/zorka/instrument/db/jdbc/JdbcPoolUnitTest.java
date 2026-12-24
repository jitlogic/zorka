/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.db.jdbc;

import org.junit.Assume;
import org.junit.Test;

import java.lang.ref.WeakReference;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.sql.SQLTransientException;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;

import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.containing;
import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.sample;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The Probe Group {@code jdbc.pool}: gauges, wait time and timeouts of the five connection pools. */
public class JdbcPoolUnitTest extends JdbcPoolTestBase {

    @Test
    public void aHikariPoolHasItsGauges() {
        start();
        create("hikari", "orders", 2, 3, 4);
        cycle();

        List<String> text = scrape();
        assertEquals(2.0, count(text, "orders", "used"), 0);
        assertEquals(3.0, count(text, "orders", "idle"), 0);
        assertEquals(10.0, sample(text, "db_client_connection_max", pool("orders")), 0);
        assertEquals(4.0, sample(text, "db_client_connection_pending_requests", pool("orders")), 0);
        assertEquals(1.0, sample(text, "db_client_connection_idle_min", pool("orders")), 0);
        assertAbsent(text, "db_client_connection_idle_max");

        assertEquals(2.0, f.zabbix("db.client.connection.count[orders,used]"));
        assertEquals(10.0, f.zabbix("db.client.connection.max[orders]"));
        assertEquals(1.0, f.zabbix("db.client.connection.idle.min[orders]"));
        assertNoSpyErrors();
    }

    @Test
    public void hikarisOwnDefaultNameIsItsName() {
        start();
        create("hikari", null, 0, 0, 0);
        cycle();

        List<String> max = containing(scrape(), "db_client_connection_max{");
        assertEquals(max.toString(), 1, max.size());
        assertTrue(max.get(0), max.get(0).contains("db_client_connection_pool_name=\"HikariPool-"));
    }

    @Test
    public void aBorrowAddsItsWaitTime() {
        start();
        Object pool = create("hikari", "orders", 0, 1, 0);

        borrow(pool);
        borrow(pool);
        cycle();

        assertEquals(2.0, waits("orders"), 0);
        assertEquals(0.0, timeouts("orders"), 0);
        assertEquals(2L, f.zabbix("db.client.connection.wait.calls[orders]"));
        assertNoSpyErrors();
    }

    @Test
    public void aHikariTimeoutIsCountedOnce() {
        start();
        Object pool = create("hikari", "orders", 10, 0, 1);
        SQLException timeout = new SQLTransientConnectionException("orders - Connection is not available");

        assertSame(timeout, borrowFails(pool, timeout));
        cycle();

        assertEquals(1.0, timeouts("orders"), 0);
        assertEquals(1.0, waits("orders"), 0);
        assertEquals(1.0, sample(scrape(), "db_client_connection_wait_time_seconds_count", pool("orders"),
            "error_type=\"java.sql.SQLTransientConnectionException\""), 0);
        assertEquals(1L, f.zabbix("db.client.connection.timeouts.count[orders]"));
        // what the template's discovery rules read
        String discovered = "{\"data\":[{\"{#NAME}\":\"orders\"}]}";
        for (String family : new String[]{"db.client.connection", "db.client.connection.idle",
            "db.client.connection.timeouts", "db.client.connection.wait"}) {
            assertEquals(family, discovered, f.zabbix(family + ".discovery"));
        }
    }

    @Test
    public void anotherHikariFailureIsNoTimeout() {
        start();
        Object pool = create("hikari", "orders", 0, 0, 0);
        SQLException suspended = new SQLTransientException("pool suspended");
        IllegalStateException broken = new IllegalStateException("broken");

        assertSame(suspended, borrowFails(pool, suspended));
        assertSame(broken, borrowFails(pool, broken));
        cycle();

        assertEquals(0.0, timeouts("orders"), 0);
        assertEquals(2.0, waits("orders"), 0);
    }

    @Test
    public void theGroupOffRegistersNoPoolProbe() {
        start("jdbc.pool.instrument", "no");
        Object pool = create("hikari", "orders", 2, 3, 4);
        borrow(pool);
        cycle();

        for (String probe : f.sdefs().keySet()) {
            assertFalse(probe, probe.matches("(HIKARI|DBCP2|TOMCAT|UCP|VIBUR)_.*"));
        }
        assertTrue(containing(scrape(), "db_client_connection_").toString(),
            containing(scrape(), "db_client_connection_").isEmpty());
        for (String k : f.agent().getZabbixKeyRegistry().names()) {
            assertFalse(k, k.startsWith("db.client.connection"));
        }
    }

    @Test
    public void thePoolGroupNeedsNeitherTheJdbcGroupNorTheTracer() {
        startWithoutTracer("jdbc.instrument", "no");
        Object pool = create("hikari", "orders", 2, 3, 4);
        borrow(pool);
        cycle();

        assertEquals(2.0, count(scrape(), "orders", "used"), 0);
        assertEquals(1.0, waits("orders"), 0);
    }

    @Test
    public void aDbcp2PoolHasItsGauges() {
        start();
        create("dbcp2", 2, 3, 4);
        cycle();

        List<String> text = scrape();
        assertEquals(2.0, count(text, "dbcp2-1", "used"), 0);
        assertEquals(3.0, count(text, "dbcp2-1", "idle"), 0);
        assertEquals(8.0, sample(text, "db_client_connection_max", pool("dbcp2-1")), 0);
        assertEquals(4.0, sample(text, "db_client_connection_pending_requests", pool("dbcp2-1")), 0);
        assertEquals(6.0, sample(text, "db_client_connection_idle_max", pool("dbcp2-1")), 0);
        assertEquals(2.0, sample(text, "db_client_connection_idle_min", pool("dbcp2-1")), 0);
        assertNoSpyErrors();
    }

    @Test
    public void dbcp2PoolsAreNumberedAndOnePoolIsTrackedOnce() {
        start();
        Object first = create("dbcp2", 1, 0, 0);
        create("dbcp2", 2, 0, 0);
        scenario("dbcp2Over", first);
        cycle();

        List<String> text = scrape();
        assertEquals(1.0, count(text, "dbcp2-1", "used"), 0);
        assertEquals(2.0, count(text, "dbcp2-2", "used"), 0);
        assertEquals(text.toString(), 2, containing(text, "db_client_connection_max{").size());
    }

    @Test
    public void aDbcp2BorrowCountsWaitTimeAndOnlyNoSuchElementAsATimeout() {
        start();
        Object pool = create("dbcp2", 0, 0, 0);

        borrow(pool);
        Throwable timeout = exhausted(pool);
        Throwable general = borrowFails(pool, new Exception("validation failed"));
        cycle();

        assertTrue(timeout.toString(), timeout instanceof SQLException
            && timeout.getCause() instanceof NoSuchElementException);
        assertTrue(general.toString(), general instanceof SQLException);
        assertEquals(3.0, waits("dbcp2-1"), 0);
        assertEquals(1.0, timeouts("dbcp2-1"), 0);
        assertNoSpyErrors();
    }

    @Test
    public void aTomcatPoolHasItsGauges() {
        start();
        create("tomcat", "reports", 2, 3, 4);
        cycle();

        List<String> text = scrape();
        assertEquals(2.0, count(text, "reports", "used"), 0);
        assertEquals(3.0, count(text, "reports", "idle"), 0);
        assertEquals(20.0, sample(text, "db_client_connection_max", pool("reports")), 0);
        assertEquals(4.0, sample(text, "db_client_connection_pending_requests", pool("reports")), 0);
        assertEquals(7.0, sample(text, "db_client_connection_idle_max", pool("reports")), 0);
        assertEquals(3.0, sample(text, "db_client_connection_idle_min", pool("reports")), 0);
        assertNoSpyErrors();
    }

    @Test
    public void tomcatsDefaultNameIsNoName() {
        start();
        create("tomcat", null, 1, 0, 0);
        cycle();

        assertEquals(1.0, count(scrape(), "tomcat-jdbc-1", "used"), 0);
    }

    @Test
    public void nestedTomcatBorrowsCountOnceAndOnlyExhaustionIsATimeout() {
        start();
        Object pool = create("tomcat", "reports", 0, 0, 0);

        borrow(pool);
        scenario("borrowAs", pool, "u");
        exhausted(pool);
        borrowFails(pool, new SQLException("connect failed"));
        cycle();

        assertEquals(4.0, waits("reports"), 0);
        assertEquals(1.0, timeouts("reports"), 0);
        assertNoSpyErrors();
    }

    @Test
    public void aViburPoolHasItsGauges() {
        start();
        create("vibur", "cache", true, 2, 3, 4);
        cycle();

        List<String> text = scrape();
        assertEquals(2.0, count(text, "cache", "used"), 0);
        assertEquals(3.0, count(text, "cache", "idle"), 0);
        assertEquals(8.0, sample(text, "db_client_connection_max", pool("cache")), 0);
        assertEquals(4.0, sample(text, "db_client_connection_pending_requests", pool("cache")), 0);
        assertAbsent(text, "db_client_connection_idle_max");
        assertAbsent(text, "db_client_connection_idle_min");
        assertNoSpyErrors();
    }

    @Test
    public void aViburPoolIsTrackedOnce() {
        start();
        Object pool = create("vibur", "cache", true, 2, 3, 0);
        scenario("viburMonitorAgain", pool);
        cycle();

        assertEquals(scrape().toString(), 1, containing(scrape(), "db_client_connection_max{").size());
    }

    @Test
    public void aViburPoolBorrowedBeforeItsStartHasItsGauges() {
        start();
        Object pool = scenario("viburUnstarted", "early");
        borrowFails(pool, new SQLException("not started"));
        scenario("viburStart", pool);
        scenario("viburMonitorAgain", pool);
        cycle();

        List<String> text = scrape();
        assertEquals(text.toString(), 1, containing(text, "db_client_connection_max{").size());
        assertEquals(8.0, sample(text, "db_client_connection_max", pool("early")), 0);
        assertEquals(1.0, waits("early"), 0);
        assertNoSpyErrors();
    }

    @Test
    public void aViburBorrowCountsWaitTimeAndTimeouts() {
        start();
        Object pool = create("vibur", "cache", true, 0, 0, 0);

        borrow(pool);
        exhausted(pool);
        borrowFails(pool, new SQLException("terminated"));
        cycle();

        assertEquals(3.0, waits("cache"), 0);
        assertEquals(1.0, timeouts("cache"), 0);
        assertNoSpyErrors();
    }

    @Test
    public void aViburPoolWithoutMonitoringHasWaitTimeAndNoGauges() {
        start();
        Object pool = create("vibur", "quiet", false, 0, 0, 0);

        borrow(pool);
        cycle();

        assertEquals(1.0, waits("quiet"), 0);
        assertAbsent(scrape(), "db_client_connection_count");
        assertAbsent(scrape(), "db_client_connection_max");
    }

    @Test
    public void aUcpPoolMadeByItsFirstBorrowHasItsGaugesAndTheTotalsOfItsStatistics() {
        start();
        Object pool = create("ucp", "ora", 2, 3);
        borrow(pool);
        scenario("statistics", pool, 4, 7L, 70L, 2);
        cycle();

        List<String> text = scrape();
        assertEquals(2.0, count(text, "ora", "used"), 0);
        assertEquals(3.0, count(text, "ora", "idle"), 0);
        assertEquals(8.0, sample(text, "db_client_connection_max", pool("ora")), 0);
        assertEquals(4.0, sample(text, "db_client_connection_pending_requests", pool("ora")), 0);
        assertAbsent(text, "db_client_connection_idle_max");
        assertAbsent(text, "db_client_connection_idle_min");
        assertEquals(7.0, sample(text, "db_client_connection_wait_time_seconds_count", pool("ora")), 0);
        assertEquals(0.07, sample(text, "db_client_connection_wait_time_seconds_sum", pool("ora")), 1e-9);
        assertEquals(2.0, sample(text, "db_client_connection_timeouts_total", pool("ora")), 0);
        assertEquals(2L, f.zabbix("db.client.connection.timeouts.count[ora]"));

        // totals, not deltas
        scenario("statistics", pool, 0, 9L, 90L, 2);
        borrow(pool);
        cycle();
        assertEquals(9.0, waits("ora"), 0);
        assertEquals(2.0, timeouts("ora"), 0);
        assertNoSpyErrors();
    }

    @Test
    public void aStartedUcpPoolIsTrackedOnce() {
        start();
        Object pool = create("ucp", null, 1, 0);
        scenario("startPool", pool);
        scenario("startPool", pool);
        borrow(pool);
        scenario("statistics", pool, 0, 5L, 10L, 0);
        cycle();

        List<String> text = scrape();
        assertEquals(1.0, count(text, "ucp-1", "used"), 0);
        assertEquals(text.toString(), 1, containing(text, "db_client_connection_max{").size());
        assertEquals(5.0, waits("ucp-1"), 0);
    }

    @Test
    public void ucpPoolsOfOneNameShareTheTotals() {
        start();
        Object first = create("ucp", "ora", 0, 0);
        Object second = create("ucp", "ora", 0, 0);
        scenario("startPool", first);
        scenario("startPool", second);
        scenario("statistics", first, 0, 5L, 10L, 1);
        scenario("statistics", second, 0, 3L, 20L, 2);
        cycle();
        cycle();

        assertEquals(8.0, waits("ora"), 0);
        assertEquals(3.0, timeouts("ora"), 0);
    }

    @Test
    public void theTotalsOfANameDoNotFallWithOneOfItsUcpPools() {
        start();
        Object lost = create("ucp", "ora", 0, 0);
        Object live = create("ucp", "ora", 0, 0);
        scenario("startPool", lost);
        scenario("startPool", live);
        scenario("statistics", lost, 0, 5L, 10L, 1);
        scenario("statistics", live, 0, 3L, 20L, 2);
        cycle();

        scenario("breakStatistics", lost);
        cycle();
        assertEquals(8.0, waits("ora"), 0);
        assertEquals(3.0, timeouts("ora"), 0);

        scenario("statistics", live, 0, 4L, 50L, 3);
        cycle();
        assertEquals(9.0, waits("ora"), 0);
        assertEquals(0.06, sample(scrape(), "db_client_connection_wait_time_seconds_sum", pool("ora")), 1e-9);
        assertEquals(4.0, timeouts("ora"), 0);
    }

    @Test
    public void aUcpPoolWhoseStatisticsBeginAgainAddsToTheTotals() {
        start();
        Object pool = create("ucp", "ora", 0, 0);
        scenario("startPool", pool);
        scenario("statistics", pool, 0, 5L, 100L, 2);
        cycle();
        scenario("statistics", pool, 0, 3L, 20L, 1);
        cycle();

        assertEquals(8.0, waits("ora"), 0);
        assertEquals(0.12, sample(scrape(), "db_client_connection_wait_time_seconds_sum", pool("ora")), 1e-9);
        assertEquals(3.0, timeouts("ora"), 0);
    }

    @Test
    public void theTimeoutsOfAUcpAndAHikariPoolOfOneNameAddUp() {
        start();
        Object ucp = create("ucp", "main", 0, 0);
        Object hikari = create("hikari", "main", 0, 0, 0);
        scenario("startPool", ucp);
        scenario("statistics", ucp, 0, 5L, 10L, 2);
        exhausted(hikari);
        cycle();
        exhausted(hikari);
        cycle();

        assertEquals(4.0, timeouts("main"), 0);
    }

    @Test
    public void aUcpPoolWithoutReadableStatisticsIsSkipped() {
        start();
        Object broken = create("ucp", "broken", 1, 0);
        Object unstarted = create("ucp", "unstarted", 1, 0);
        Object healthy = create("ucp", "ora", 1, 0);
        scenario("startPool", broken);
        scenario("startPool", healthy);
        scenario("breakStatistics", broken);
        scenario("statistics", healthy, 0, 5L, 10L, 0);
        scenario("unreachable", unstarted);
        try {
            scenario("startPool", unstarted);
            fail("no exception");
        } catch (IllegalStateException e) {
            assertTrue(e.getCause() instanceof SQLException);
        }
        cycle();

        assertEquals(0.0, waits("broken"), 0);
        assertEquals(0.0, waits("unstarted"), 0);
        assertEquals(5.0, waits("ora"), 0);
    }

    /** An application may close a pool and make it again: the totals of its name go on. */
    @Test
    public void aUcpPoolMadeAnewUnderItsNameAddsToTheTotals() {
        start();
        WeakReference<Object> first = startUcpAndForget("ora", 5L);
        cycle();
        collect(first);
        cycle();
        Object second = create("ucp", "ora", 0, 0);
        scenario("startPool", second);
        scenario("statistics", second, 0, 3L, 20L, 0);
        cycle();

        assertEquals(8.0, waits("ora"), 0);
    }

    /** An application that keeps making UCP pools: what is kept per name does not pile up. */
    @Test
    public void theUcpTotalsOfCollectedPoolsDoNotPileUp() {
        start();
        List<WeakReference<Object>> gone = new ArrayList<WeakReference<Object>>();
        for (int i = 0; i < PoolNames.MAX; i++) {
            gone.add(startUcpAndForget(null, 1L));
        }
        cycle();
        assertEquals(PoolNames.MAX, ucpNames());

        for (WeakReference<Object> ref : gone) {
            collect(ref);
        }
        Object live = create("ucp", null, 0, 0);
        scenario("startPool", live);
        cycle();

        assertEquals(1, ucpNames());
    }

    private int ucpNames() {
        return f.module(JdbcModule.class).poolProbes().ucpNames();
    }

    private WeakReference<Object> startUcpAndForget(String name, long borrowed) {
        Object pool = create("ucp", name, 0, 0);
        scenario("startPool", pool);
        scenario("statistics", pool, 0, borrowed, 10L, 0);
        return new WeakReference<Object>(pool);
    }

    /** Waits until a pool is collected; the test is skipped when it is not within 10 s. */
    private static void collect(WeakReference<Object> ref) {
        long end = System.currentTimeMillis() + 10000;
        while (ref.get() != null && System.currentTimeMillis() < end) {
            System.gc();
            sleep(20);
        }
        Assume.assumeTrue("pool not collected within 10 s", ref.get() == null);
    }

    /** Each pool object the agent holds, it holds weakly: the gauges go with the pool. */
    @Test
    public void theGaugesOfACollectedPoolGo() {
        start();
        WeakReference<Object> ref = createAndForget();
        cycle();
        assertEquals(2.0, count(scrape(), "gone", "used"), 0);

        collect(ref);
        cycle();
        cycle();

        assertTrue(containing(containing(scrape(), "db_client_connection_count{"), pool("gone")).isEmpty());
        assertEquals("{\"data\":[]}", f.zabbix("db.client.connection.discovery"));
    }

    private WeakReference<Object> createAndForget() {
        Object pool = create("hikari", "gone", 2, 0, 0);
        borrow(pool);
        return new WeakReference<Object>(pool);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
