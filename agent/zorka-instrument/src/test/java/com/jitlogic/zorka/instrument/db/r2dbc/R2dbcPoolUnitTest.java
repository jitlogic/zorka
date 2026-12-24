/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

/** The gauges of r2dbc-pool, with and without the tracer, and the switch of the group. */
public class R2dbcPoolUnitTest extends R2dbcTestBase {

    private static final String COUNT = "db_client_connection_count";
    private static final String MAX = "db_client_connection_max";

    private GaugeScrape scrape;
    /** Pools are tracked by weak reference: the tests hold them. */
    private final List<Object> pools = new ArrayList<Object>();

    @After
    public void closeScrape() throws Exception {
        stopAgent();
        if (scrape != null) {
            scrape.close();
            scrape = null;
        }
    }

    private void restartWithMetrics(boolean tracer) throws Exception {
        closeScrape();
        scrape = new GaugeScrape(); // takes the scheduler of the agent started next
        restart(tracer, "metrics", "yes", "prometheus", "yes",
            "zorka.mbs.autoregister", "no", "metrics.attr.exclude", "host");
        scrape.attach(f);
    }

    private Object pool(String name, int max) {
        Object pool = app.call(APP, "pool", name, max);
        pools.add(pool);
        return pool;
    }

    private List<String> collected() {
        scrape.cycle();
        return scrape.scrape();
    }

    private static String label(String pool) {
        return "db_client_connection_pool_name=\"" + pool + "\"";
    }

    @Test
    public void theFourGaugesFollowTheMetricsOfThePool() throws Exception {
        for (boolean tracer : new boolean[] {true, false}) {
            restartWithMetrics(tracer);
            Object pool = pool("orders", 10);
            app.call(APP, "sizes", pool, 5, 2, 3);
            List<String> lines = collected();

            assertEquals(5, GaugeScrape.sample(lines, COUNT, label("orders"), "state=\"used\""), 0);
            assertEquals(2, GaugeScrape.sample(lines, COUNT, label("orders"), "state=\"idle\""), 0);
            assertEquals(10, GaugeScrape.sample(lines, MAX, label("orders")), 0);
            assertEquals(3, GaugeScrape.sample(lines, "db_client_connection_pending_requests", label("orders")), 0);

            app.call(APP, "sizes", pool, 0, 7, 0);
            assertEquals(0, GaugeScrape.sample(collected(), COUNT, label("orders"), "state=\"used\""), 0);
        }
    }

    @Test
    public void poolsWithoutANameAreNumberedInTheirOrder() throws Exception {
        restartWithMetrics(true);
        pool(null, 1);
        pool("  ", 2);
        List<String> lines = collected();

        assertEquals(1, GaugeScrape.sample(lines, MAX, label("r2dbc-pool-1")), 0);
        assertEquals(2, GaugeScrape.sample(lines, MAX, label("r2dbc-pool-2")), 0);
    }

    private List<String> registered() {
        List<String> names = new ArrayList<String>(f.sdefs().keySet());
        names.removeIf(n -> !n.startsWith("R2DBC_"));
        return names;
    }

    @Test
    public void withoutTheTracerOnlyThePoolIsWatched() {
        restart(false);
        assertEquals(Collections.singletonList("R2DBC_POOL"), registered());
    }

    @Test
    public void theGroupSwitchedOffRegistersNothing() {
        restart(true, "r2dbc.instrument", "no");
        assertEquals(Collections.emptyList(), registered());
    }
}
