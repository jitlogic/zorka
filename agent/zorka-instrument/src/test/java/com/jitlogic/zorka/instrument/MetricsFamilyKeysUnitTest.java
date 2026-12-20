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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.core.ext.Extension;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.metrics.StoredMetric;
import com.jitlogic.zorka.core.mod.ModuleSlot;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.test.modules.MetricTestModules;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Zabbix family keys of the fixture Modules' metrics ({@link MetricTestModules}), asked through the agent's Zabbix
 * dispatcher ({@link InstrumentFixture#zabbix}).
 */
public class MetricsFamilyKeysUnitTest {

    private static final long MS = 1000000L;

    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;
    private InstrumentFixture f;

    @Before
    public void installScheduler() {
        savedScheduler = TaskScheduler.instance();
        taskScheduler = TestTaskScheduler.instance();
    }

    @After
    public void tearDown() throws Exception {
        if (f != null) {
            f.close();
        }
        Field instance = TaskScheduler.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, savedScheduler);
    }

    private InstrumentFixture start(String modules, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder()
            .catalog(TestModules.metrics())
            .extension(MetricTestModules.EXT, MetricTestModules.extCatalog())
            .tracer(true)
            .modules(modules.split(","));
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        return f;
    }

    private static Map<String, Object> rec(long nanos, String route, String method) {
        Map<String, Object> r = new HashMap<String, Object>();
        r.put("T", nanos);
        r.put("ROUTE", route);
        r.put("METHOD", method);
        return r;
    }

    private void ok(long nanos, String route, String method) {
        f.run("FX_CALLS", rec(nanos, route, method), Spy.ON_ENTER, Spy.ON_RETURN, Spy.ON_SUBMIT);
    }

    /** 2 successful calls (10 ms, 25 ms) and 1 failed with error type 500 (4 ms) on {@code /a}, {@code GET}. */
    private void fixtureCalls() {
        ok(10 * MS, "/a", "GET");
        ok(25 * MS, "/a", "GET");
        Map<String, Object> failed = rec(4 * MS, "/a", "GET");
        failed.put(Spy.ERROR_TYPE, "500");
        f.run("FX_CALLS", failed, Spy.ON_ENTER, Spy.ON_ERROR, Spy.ON_SUBMIT);
    }

    private ZabbixKeyRegistry keys() {
        return f.agent().getZabbixKeyRegistry();
    }

    @Test
    public void testCallStatsOfTheFixture() {
        start("test/metrics,fixext/collide");
        fixtureCalls();
        ok(7 * MS, "/b", "POST");
        f.module(MetricTestModules.ExtCollide.class).calls.record(MS, null, "/x");
        taskScheduler.runCycle("*");

        assertEquals(3L, f.zabbix("fixture.calls.calls[/a,GET]"));
        assertEquals(1L, f.zabbix("fixture.calls.errors[/a,GET]"));
        assertEquals(3L, f.zabbix("fixture.calls.calls[/a]"));
        assertEquals(4L, f.zabbix("fixture.calls.calls[]"));
        assertEquals(4L, f.zabbix("fixture.calls.calls"));
        assertEquals(1L, f.zabbix("fixture.calls.calls[,POST]"));
        assertEquals(39L, f.zabbix("fixture.calls.time[/a,GET]"));
        assertEquals(46L, f.zabbix("fixture.calls.time[]"));
        assertEquals(25.0, (Double) f.zabbix("fixture.calls.max[/a,GET]"), 1e-9);
        assertEquals(25.0, (Double) f.zabbix("fixture.calls.max"), 1e-9);
        assertEquals(7.0, (Double) f.zabbix("fixture.calls.max[/b]"), 1e-9);
        assertEquals(0L, f.zabbix("fixture.calls.calls[/nosuch]"));
        assertEquals(0L, f.zabbix("fixture.calls.errors[/nosuch,GET]"));
        assertEquals(0.0, (Double) f.zabbix("fixture.calls.max[/nosuch]"), 0.0);

        assertNull("first read", f.zabbix("fixture.calls.avg1[/a,GET]"));
        ok(20 * MS, "/a", "GET");
        ok(40 * MS, "/a", "GET");
        assertEquals(30.0, (Double) f.zabbix("fixture.calls.avg1[/a,GET]"), 1e-9);
        assertNull("its own window", f.zabbix("fixture.calls.avg5[/a,GET]"));
        assertNull("unknown route", f.zabbix("fixture.calls.avg1[/nosuch]"));
        assertNull("unknown route, every read", f.zabbix("fixture.calls.avg1[/nosuch]"));

        assertEquals("sequential calls", 1L, f.zabbix("fixture.calls.threads"));
        assertEquals("fed", 1L, f.zabbix("fixext.collide.calls"));
        assertEquals("a family fed without callEnter", 0L, f.zabbix("fixext.collide.threads"));
    }

    @Test
    public void testThreadsIsThePeakOfOverlappingCallsInTheLastInterval() {
        start("test/metrics");
        List<Map<String, Object>> calls = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < 3; i++) {
            Map<String, Object> r = rec(MS, "/a", "GET");
            calls.add(r);
            f.run("FX_CALLS", r, Spy.ON_ENTER);
        }
        for (Map<String, Object> r : calls) {
            f.run("FX_CALLS", r, Spy.ON_RETURN, Spy.ON_SUBMIT);
        }
        assertEquals("not rolled yet", 0L, f.zabbix("fixture.calls.threads"));

        taskScheduler.runCycle("*");
        assertEquals(3L, f.zabbix("fixture.calls.threads"));
        assertEquals("args ignored", 3L, f.zabbix("fixture.calls.threads[/nosuch]"));

        taskScheduler.runCycle("*");
        assertEquals(0L, f.zabbix("fixture.calls.threads"));
        assertEquals(0.0, (Double) f.zabbix("fixture.calls.max"), 0.0);
    }

    @Test
    public void testDiscoveryCounterAndGauge() {
        start("test/metrics");
        fixtureCalls();
        ok(MS, "/b", "POST");
        f.run("FX_COUNT", rec(1L, "/a", "GET"), Spy.ON_SUBMIT);
        f.run("FX_COUNT", rec(1L, "/a", "GET"), Spy.ON_SUBMIT);
        f.run("FX_COUNT", rec(1L, "/b", "GET"), Spy.ON_SUBMIT);
        taskScheduler.runCycle("*"); // the observer sets the gauge

        assertEquals("{\"data\":[{\"{#ROUTE}\":\"\\/a\",\"{#METHOD}\":\"GET\"},"
            + "{\"{#ROUTE}\":\"\\/b\",\"{#METHOD}\":\"POST\"}]}", f.zabbix("fixture.calls.discovery"));
        assertEquals("{\"data\":[{\"{#ROUTE}\":\"\\/a\"},{\"{#ROUTE}\":\"\\/b\"}]}",
            f.zabbix("fixture.hits.discovery"));
        assertEquals(3L, f.zabbix("fixture.hits.count"));
        assertEquals(2L, f.zabbix("fixture.hits.count[/a]"));
        assertEquals(0L, f.zabbix("fixture.hits.count[/nosuch]"));
        assertEquals(MetricTestModules.LEVEL, (Double) f.zabbix("fixture.level.value"), 0.0);
        assertEquals("{\"data\":[{}]}", f.zabbix("fixture.level.discovery"));
    }

    @Test
    public void testSeriesPastTheCapHaveNoDiscoveryRowButCountInTotals() {
        start("test/metrics", "metrics.series.max", "2");
        ok(MS, "/a", "GET");
        ok(MS, "/b", "GET");
        ok(MS, "/c", "GET");

        assertEquals(3L, f.zabbix("fixture.calls.calls[]"));
        assertEquals(0L, f.zabbix("fixture.calls.calls[/c]"));
        assertEquals("{\"data\":[{\"{#ROUTE}\":\"\\/a\",\"{#METHOD}\":\"GET\"},"
            + "{\"{#ROUTE}\":\"\\/b\",\"{#METHOD}\":\"GET\"}]}", f.zabbix("fixture.calls.discovery"));
    }

    @Test
    public void testKeysExistOnlyWhileTheGroupIsEnabled() {
        start("test/metrics", "fixture.metrics.instrument", "no");
        assertFalse(keys().names().contains("fixture.calls.calls"));
        assertNull(keys().lookup("fixture.hits.count"));
        f.close();

        start("test/metrics", "fixture.metrics.instrument", "yes");
        assertTrue(keys().names().contains("fixture.calls.calls"));
        assertTrue(keys().names().contains("fixture.calls.discovery"));
        assertTrue(keys().names().contains("fixture.hits.count"));
        assertTrue(keys().names().contains("fixture.level.value"));
    }

    @Test
    public void testExtensionFamilyWithoutPrefixGetsNoKeysAndOneConfigurationError() {
        start("fixext/calls");
        Extension ext = f.agent().getExtensionManager().extension(MetricTestModules.EXT);

        for (String n : keys().names()) {
            assertFalse(n, n.startsWith(MetricTestModules.EXT_FAMILY));
        }
        assertEquals(1, f.configErrors());
        assertEquals(1, ext.configErrors());

        f.module(MetricTestModules.ExtCalls.class).calls.record(MS, null, "/x");
        StoredMetric<?> m = f.agent().getMetricStore().find("fixture.ext.duration");
        assertNotNull(m);
        assertEquals(1, m.series().size());
    }

    @Test
    public void testFamilyCollidingWithBuiltinKeyLeavesTheBuiltinKey() {
        start("test/metrics-collide,fixext/collide");
        Extension ext = f.agent().getExtensionManager().extension(MetricTestModules.EXT);

        assertEquals("builtin", f.zabbix("fixext.collide.calls"));
        assertEquals("test/metrics-collide", keys().lookup("fixext.collide.calls").owner());
        assertEquals(0L, f.zabbix("fixext.collide.errors"));
        assertEquals(1, ext.configErrors());
    }

    @Test
    public void testKeysGoWithTheLastModuleDeclaringTheMetric() {
        start("test/metrics,test/metrics-same,fixext/collide");
        ok(MS, "/a", "GET");
        ModuleSlot first = slot("test/metrics"), second = slot("test/metrics-same");

        first.stop();
        assertEquals("the second Module still holds the metric", 1L, f.zabbix("fixture.calls.calls"));
        assertNull("declared by the first Module only", keys().lookup("fixture.hits.count"));
        assertNull(keys().lookup("fixture.hits.discovery"));

        second.stop();
        for (String n : keys().names()) {
            assertFalse(n, n.startsWith("fixture."));
        }
        try {
            f.zabbix("fixture.calls.calls");
            fail("the key is gone");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("unknown key"));
        }
        assertEquals("keys of other Modules stay", 0L, f.zabbix("fixext.collide.calls"));
    }

    private ModuleSlot slot(String id) {
        for (ModuleSlot s : f.slots()) {
            if (s.id().equals(id)) {
                return s;
            }
        }
        throw new IllegalArgumentException(id);
    }
}
