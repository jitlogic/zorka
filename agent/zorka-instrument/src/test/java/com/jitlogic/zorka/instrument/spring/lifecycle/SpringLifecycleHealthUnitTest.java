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
package com.jitlogic.zorka.instrument.spring.lifecycle;

import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The last status and the check duration of each health contributor, from the calls of its indicator. */
public class SpringLifecycleHealthUnitTest extends SpringLifecycleTestBase {

    private static final String STATUS = "spring_health_status";
    private static final String COUNT = "spring_health_check_duration_seconds_count";
    private static final String SUM = "spring_health_check_duration_seconds_sum";

    private static String contributor(String name) {
        return "spring_health_contributor=\"" + name + "\"";
    }

    private Object indicator(String kind) {
        return call("indicator", kind);
    }

    private Object check(Object indicator, Boolean details) {
        return call("check", indicator, details);
    }

    private void assertHealth(String name, double status, double count) {
        assertEquals(name, status, value(STATUS, contributor(name)), 0);
        assertEquals(name, count, value(COUNT, contributor(name)), 0);
    }

    /** UP is 1, any other status 0; no health leaves the status as it was. */
    private void assertOutcomes(String kind, String name) {
        Object indicator = indicator(kind);
        assertEquals("UP", check(indicator, null));
        assertHealth(name, 1, 1);

        call("outcome", indicator, "DOWN");
        assertEquals("DOWN", check(indicator, null));
        assertHealth(name, 0, 2);

        call("outcome", indicator, "UP");
        check(indicator, null);
        call("outcome", indicator, "OUT_OF_SERVICE");
        check(indicator, null);
        assertHealth(name, 0, 4);
    }

    @Test
    public void aBoot3IndicatorShowsItsStatusAndChecks() {
        start();
        assertOutcomes("plain", "plain");

        assertEquals(0.0, f.zabbix("spring.health.status.value[plain]"));
        assertEquals(4L, f.zabbix("spring.health.check.duration.calls[plain]"));
        assertTrue(value(SUM, contributor("plain")) > 0);
        String discovery = String.valueOf(f.zabbix("spring.health.status.discovery"));
        assertTrue(discovery, discovery.contains("{#CONTRIBUTOR}") && discovery.contains("\"plain\""));
    }

    @Test
    public void aBoot4IndicatorShowsItsStatusAndChecks() {
        start();
        assertOutcomes("ping", "ping");
    }

    /** The final method of the base class has the label of the indicator that extends it. */
    @Test
    public void anIndicatorIsNamedAfterItsOwnClass() {
        start();
        assertOutcomes("toggle", "toggle");
        check(indicator("proxy"), null);

        assertHealth("toggle", 1, 5);
    }

    @Test
    public void theMethodsWithDetailsCountOnce() {
        start();
        check(indicator("plain"), true);
        check(indicator("ping"), false);
        check(indicator("mongo"), true);
        check(indicator("cache"), true);

        assertHealth("plain", 1, 1);
        assertHealth("ping", 1, 1);
        assertHealth("mongo", 1, 1);
        assertHealth("cache", 1, 1);
    }

    @Test
    public void noHealthLeavesTheStatus() {
        start();
        Object indicator = indicator("ping");
        call("outcome", indicator, (Object) null);
        assertNull(check(indicator, null));
        assertNull(value(STATUS, contributor("ping")));
        assertEquals(1.0, value(COUNT, contributor("ping")), 0);

        call("outcome", indicator, "UP");
        check(indicator, null);
        call("outcome", indicator, (Object) null);
        check(indicator, null);
        assertHealth("ping", 1, 3);
    }

    @Test
    public void aThrowingIndicatorIsAnErrorAndDown() {
        start();
        Object indicator = indicator("plain");
        check(indicator, null);
        IllegalStateException thrown = new IllegalStateException("no connection");
        call("outcome", indicator, thrown);
        try {
            check(indicator, null);
            fail("no exception");
        } catch (IllegalStateException e) {
            assertSame(thrown, e);
        }

        assertEquals(0.0, value(STATUS, contributor("plain")), 0);
        List<String> errors = GaugeScrape.containing(series(COUNT), "error_type=\"java.lang.IllegalStateException\"");
        assertEquals(errors.toString(), 1, errors.size());
        assertTrue(errors.get(0), errors.get(0).contains(contributor("plain")) && errors.get(0).endsWith(" 1"));
        assertEquals(2L, f.zabbix("spring.health.check.duration.calls[plain]"));
        assertEquals(1L, f.zabbix("spring.health.check.duration.errors[plain]"));
    }

    @Test
    public void anAdapterAndTheIndicatorItCallsCountAsOneCheck() {
        start();
        check(indicator("cache"), null);
        check(indicator("mongo"), null);

        assertHealth("cache", 1, 1);
        assertHealth("mongo", 1, 1);
    }

    @Test
    public void aDelegatingIndicatorCountsAsItself() {
        start();
        check(indicator("delegating"), null);

        assertHealth("delegating", 1, 1);
        assertNull(value(COUNT, contributor("ping")));
    }
}
