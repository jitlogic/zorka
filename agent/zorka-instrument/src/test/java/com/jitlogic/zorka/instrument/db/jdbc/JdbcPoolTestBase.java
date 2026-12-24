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

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.util.List;

import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.containing;
import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.sample;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** A running agent with Module {@code jdbc}, and the fake pool libraries of {@code PoolScenarios} instrumented by it. */
public abstract class JdbcPoolTestBase {

    static final String SCENARIOS = "com.jitlogic.zorka.instrument.db.jdbc.fake.PoolScenarios";

    private final GaugeScrape gauges = new GaugeScrape();
    protected InstrumentFixture f;
    protected TransformingLoader app;
    private long spyErrors;

    protected void start(String... props) {
        start(true, props);
    }

    protected void startWithoutTracer(String... props) {
        start(false, props);
    }

    private void start(boolean tracer, String... props) {
        InstrumentFixture.Builder b = GaugeScrape.props(InstrumentFixture.builder()
            .catalog(BuiltinModules.catalog()).modules("jdbc", "metrics").tracer(tracer));
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        gauges.attach(f);
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), "com.jitlogic.zorka.instrument.db.jdbc.fake.", "com.zaxxer.hikari.",
            "org.apache.commons.dbcp2.", "org.apache.commons.pool2.", "org.apache.tomcat.jdbc.pool.",
            "oracle.ucp.", "org.vibur.dbcp.");
        spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
    }

    @After
    public void stopAgent() throws Exception {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
        }
        gauges.close();
    }

    protected Object scenario(String method, Object... args) {
        return app.call(SCENARIOS, method, args);
    }

    /** @return a new pool of a library, made as the application makes it */
    protected Object create(String library, Object... args) {
        return scenario(library, args);
    }

    protected Object borrow(Object pool) {
        return scenario("borrow", pool);
    }

    /** @return what the borrow of a pool that throws {@code failure} threw to the application */
    protected Throwable borrowFails(Object pool, Exception failure) {
        scenario("fail", pool, failure);
        return thrown(pool);
    }

    /** @return what the borrow of a pool that gives up waiting threw to the application */
    protected Throwable exhausted(Object pool) {
        scenario("exhaust", pool);
        return thrown(pool);
    }

    private Throwable thrown(Object pool) {
        try {
            borrow(pool);
        } catch (IllegalStateException e) {
            // TransformingLoader.call wraps a checked exception
            return e.getCause() != null ? e.getCause() : e;
        } catch (RuntimeException e) {
            return e;
        }
        fail("no exception");
        return null;
    }

    protected void cycle() {
        gauges.cycle();
    }

    protected List<String> scrape() {
        return gauges.scrape();
    }

    protected static String pool(String name) {
        return "db_client_connection_pool_name=\"" + name + "\"";
    }

    protected static double count(List<String> text, String name, String state) {
        return sample(text, "db_client_connection_count", pool(name), "db_client_connection_state=\"" + state + "\"");
    }

    protected static void assertAbsent(List<String> text, String metric) {
        List<String> found = containing(text, metric + "{");
        assertTrue(found.toString(), found.isEmpty());
    }

    /** @return the sum of the samples of a metric of a pool; 0 when it has none */
    private double sum(String metric, String name) {
        double ret = 0;
        for (String l : containing(containing(scrape(), metric + "{"), pool(name))) {
            ret += Double.parseDouble(l.substring(l.lastIndexOf(' ') + 1));
        }
        return ret;
    }

    /** @return borrows recorded for a pool, failed ones included */
    protected double waits(String name) {
        return sum("db_client_connection_wait_time_seconds_count", name);
    }

    protected double timeouts(String name) {
        return sum("db_client_connection_timeouts_total", name);
    }

    protected void assertNoSpyErrors() {
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }
}
