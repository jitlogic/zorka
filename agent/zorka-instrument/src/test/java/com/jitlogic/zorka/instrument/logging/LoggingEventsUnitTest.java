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

import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** {@code logging.events} counts each dispatched event once, by level. */
public class LoggingEventsUnitTest extends LoggingTestBase {

    @Test
    public void logbackEventsCountUnderTheirLevel() {
        start();
        Object logger = logger();

        call("logback", logger, "ERROR");
        assertCounts(0, 1, 0, 0, 0, 0);
        for (String level : new String[]{"WARN", "INFO", "DEBUG", "TRACE"}) {
            call("logback", logger, level);
        }
        assertCounts(0, 1, 1, 1, 1, 1);
        assertEquals(5, appended.get());
    }

    @Test
    public void aLogbackLevelNoEventCanHaveIsNotCounted() {
        start();
        Object logger = logger();

        call("logback", logger, "OFF");
        call("logback", logger, "ALL");
        assertCounts(0, 0, 0, 0, 0, 0);
        assertEquals(2, appended.get());
    }

    @Test
    public void log4j2EventsCountUnderTheirStandardLevel() {
        start();
        Object config = config();

        call("log4j", config, "FATAL");
        assertCounts(1, 0, 0, 0, 0, 0);
        for (String level : new String[]{"ERROR", "WARN", "INFO", "DEBUG", "TRACE"}) {
            call("log4j", config, level);
        }
        assertCounts(1, 1, 1, 1, 1, 1);
        // a custom level of the WARN band (LoggingScenarios makes a new level for each call)
        call("log4j", config, "WARN");
        assertCounts(1, 1, 2, 1, 1, 1);
    }

    @Test
    public void log4j2OffAndAllFallIntoTheOuterLevels() {
        start();
        Object config = config();

        call("log4j", config, "OFF");
        call("log4j", config, "ALL");
        assertCounts(1, 0, 0, 0, 0, 1);
    }

    @Test
    public void theBackgroundPassOfAnAsyncConfigIsNotCounted() {
        start();
        Object config = config();

        call("log4jAs", config, "ERROR", "ASYNCHRONOUS_ONLY");
        assertCounts(0, 0, 0, 0, 0, 0);
        assertEquals(1, appended.get());
        for (String predicate : new String[]{"ALL", "SYNCHRONOUS_ONLY", null}) {
            call("log4jAs", config, "ERROR", predicate);
        }
        assertCounts(0, 3, 0, 0, 0, 0);
    }

    @Test
    public void anEventThatReachesSeveralAppendersThroughAdditivityCountsOnce() {
        start();
        Object logger = counting(call("logger", logger()));

        call("logback", logger, "INFO");
        assertCounts(0, 0, 0, 1, 0, 0);
        assertEquals(2, appended.get());
    }

    @Test
    public void anEventThatParentConfigsDispatchAgainCountsOnce() {
        start();
        Object config = counting(call("config", counting(call("config", config()))));

        call("log4j", config, "INFO");
        assertCounts(0, 0, 0, 1, 0, 0);
        assertEquals(3, appended.get());
    }

    @Test
    public void anEventAnAppenderLogsOnToTheOtherBackendCountsOnce() {
        start();
        Object config = config();
        Object logger = logger();
        call("appender", logger, (Runnable) () -> call("log4j", config, "ERROR"));
        Object back = config();
        call("appender", back, (Runnable) () -> call("logback", logger(), "ERROR"));

        call("logback", logger, "WARN");
        assertCounts(0, 0, 1, 0, 0, 0);
        call("log4j", back, "INFO");
        assertCounts(0, 0, 1, 1, 0, 0);
        assertEquals(4, appended.get());
    }

    @Test
    public void theGuardIsReleasedAfterEachEvent() {
        start();
        Object logger = logger();
        Object config = config();

        call("logback", logger, "INFO");
        // a dropped record releases it too
        call("logback", logger, "OFF");
        call("logback", logger, "INFO");
        call("log4jAs", config, "INFO", "ASYNCHRONOUS_ONLY");
        call("log4j", config, "INFO");
        assertCounts(0, 0, 0, 3, 0, 0);
    }

    @Test
    public void theCountsAreServedByPrometheusAndTheZabbixKeys() {
        start();
        Object logger = logger();
        for (int i = 0; i < 3; i++) {
            call("logback", logger, "ERROR");
        }
        call("logback", logger, "INFO");

        assertTrue(collected().toString(), collected().contains("logging_events_total{logging_level=\"error\"} 3"));
        assertEquals(3L, ((Number) f.zabbix("logging.events.count[error]")).longValue());
        assertEquals(4L, ((Number) f.zabbix("logging.events.count[]")).longValue());
    }

    @Test
    public void withTheGroupOffNothingIsRegisteredDeclaredOrKnown() {
        start("logging.instrument", "no");
        Object logger = logger();

        call("logback", logger, "ERROR");
        assertNull(f.sdefs().get("LOGBACK_EVENTS"));
        assertNull(f.sdefs().get("LOG4J2_EVENTS"));
        assertTrue(GaugeScrape.containing(collected(), "logging_").isEmpty());
        assertNull(f.agent().getZabbixKeyRegistry().lookup("logging.events.count"));
    }
}
