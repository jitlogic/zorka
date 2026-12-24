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
package com.jitlogic.zorka.instrument.logging;

import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Base of the tests of Module {@code logging}: the fakes of both backends behind the agent's transformer. */
public abstract class LoggingTestBase {

    static final String APP = "com.example.loggingapp.LoggingScenarios";

    static final String[] LEVELS = {"fatal", "error", "warn", "info", "debug", "trace"};

    private static final String[] PREFIXES = {"ch.qos.logback.", "org.apache.logging.log4j.",
        "com.example.loggingapp."};

    protected final GaugeScrape scrape = new GaugeScrape();
    protected InstrumentFixture f;
    protected TransformingLoader app;
    /** Calls of the appenders {@link #counting} makes. */
    protected final AtomicInteger appended = new AtomicInteger();

    protected void start(String... props) {
        InstrumentFixture.Builder b = GaugeScrape.props(InstrumentFixture.builder().tracer(true)
            .modules("logging", "metrics"));
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        scrape.attach(f);
        MainSubmitter.setTracer(f.agent().getTracer());
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), PREFIXES);
    }

    @After
    public void stopAgent() throws Exception {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
        }
        scrape.close();
    }

    protected Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    /** A Logback logger with one counting appender. */
    protected Object logger() {
        return counting(call("logger", (Object) null));
    }

    /** A Log4j2 logger config with one counting appender. */
    protected Object config() {
        return counting(call("config", (Object) null));
    }

    protected Object counting(Object target) {
        call("appender", target, (Runnable) appended::incrementAndGet);
        return target;
    }

    /** The Prometheus text after a collection cycle. */
    protected List<String> collected() {
        return scrape.collected();
    }

    /** @return the count of a level; 0 without the series */
    protected double events(String level) {
        return scrape.value("logging_events_total", "logging_level=\"" + level + "\"");
    }

    /** Exactly the counts given, in the order of {@link #LEVELS}. */
    protected void assertCounts(int... counts) {
        StringBuilder expected = new StringBuilder();
        StringBuilder actual = new StringBuilder();
        for (int i = 0; i < LEVELS.length; i++) {
            expected.append(LEVELS[i]).append('=').append(counts[i]).append(' ');
            actual.append(LEVELS[i]).append('=').append((int) events(LEVELS[i])).append(' ');
        }
        org.junit.Assert.assertEquals(expected.toString(), actual.toString());
    }
}
