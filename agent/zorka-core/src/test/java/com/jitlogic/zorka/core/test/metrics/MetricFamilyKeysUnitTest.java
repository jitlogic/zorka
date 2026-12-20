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
package com.jitlogic.zorka.core.test.metrics;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.ext.Extension;
import com.jitlogic.zorka.core.ext.ExtensionManager;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.metrics.FamilyKeys;
import com.jitlogic.zorka.core.metrics.MetricDefinition;
import com.jitlogic.zorka.core.metrics.MetricKind;
import com.jitlogic.zorka.core.metrics.MetricStore;
import com.jitlogic.zorka.core.metrics.StoredCall;
import com.jitlogic.zorka.core.metrics.StoredCounter;
import com.jitlogic.zorka.core.metrics.StoredGauge;
import com.jitlogic.zorka.core.metrics.StoredMetric;
import com.jitlogic.zorka.core.test.support.ZorkaTestUtil;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Properties;
import java.util.TreeSet;

import static org.junit.Assert.*;

/** Zabbix family keys of declared metrics: {@link FamilyKeys} between a {@link MetricStore} and the key registry. */
public class MetricFamilyKeysUnitTest {

    private static final long MS = 1000000L;

    private final ZabbixKeyRegistry registry = new ZabbixKeyRegistry();
    private final MetricStore store = new MetricStore(() -> 1000);
    private ZorkaTestUtil util;

    @Before
    public void setUp() {
        util = ZorkaTestUtil.setUp();
        AgentDiagnostics.clear(AgentDiagnostics.CONFIG_ERRORS);
        store.addListener(new FamilyKeys(registry));
    }

    @After
    public void tearDown() {
        ZorkaTestUtil.tearDown();
    }

    private static MetricDefinition def(MetricKind kind, String name, String family, String... labels) {
        return new MetricDefinition(kind, name, kind == MetricKind.CALL ? "s" : "1", family, labels);
    }

    private StoredCall call(String family, String... labels) {
        return (StoredCall) store.declare(def(MetricKind.CALL, family + ".duration", family, labels), null);
    }

    private Object get(String key, String... args) {
        ZabbixKeyInfo info = registry.lookup(key);
        assertNotNull("key " + key, info);
        try {
            return info.invoke(new Object[]{args});
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static TreeSet<String> set(String... names) {
        return new TreeSet<String>(Arrays.asList(names));
    }

    @Test
    public void testKeysPerKind() {
        call("f.c", "http.route");
        store.declare(def(MetricKind.COUNTER, "f.n.count", "f.n", "a"), null);
        store.declare(def(MetricKind.GAUGE, "f.g.value", "f.g"), null);

        assertEquals(set("f.c.avg1", "f.c.avg15", "f.c.avg5", "f.c.calls", "f.c.discovery", "f.c.errors",
                "f.c.max", "f.c.threads", "f.c.time", "f.g.discovery", "f.g.value", "f.n.count", "f.n.discovery"),
                registry.names());
        assertEquals(1, registry.lookup("f.c.calls").maxArgs());
        assertEquals(0, registry.lookup("f.g.value").maxArgs());
        assertEquals(-1, registry.lookup("f.c.threads").maxArgs());
        assertEquals(-1, registry.lookup("f.c.discovery").maxArgs());
        assertEquals("metric f.c.duration", registry.lookup("f.c.calls").owner());
    }

    @Test
    public void testCallStatsSumMatchingSeries() {
        StoredCall m = call("f", "http.route", "http.request.method");
        m.record(10 * MS, null, "/a", "GET");
        m.record(30 * MS, null, "/a", "GET");
        m.record(5 * MS, "500", "/a", "GET");
        m.record(7 * MS, null, "/a", "POST");
        m.record(1 * MS, null, "/b", "GET");

        assertEquals(3L, get("f.calls", "/a", "GET"));
        assertEquals(1L, get("f.errors", "/a", "GET"));
        assertEquals(4L, get("f.calls", "/a"));
        assertEquals(4L, get("f.calls", "", "GET"));
        assertEquals(5L, get("f.calls"));
        assertEquals(1L, get("f.errors"));
        assertEquals(53L, get("f.time"));
        assertEquals(45L, get("f.time", "/a", "GET"));
        assertEquals(0L, get("f.calls", "/nosuch"));
        assertEquals(0L, get("f.time", "/nosuch"));
        assertEquals(0L, get("f.errors", "/b"));
    }

    @Test
    public void testTimeIsDividedAfterSumming() {
        StoredCall m = call("f", "r");
        m.record(MS / 2, null, "/a");
        m.record(MS / 2, null, "/b");
        assertEquals(1L, get("f.time"));
    }

    @Test
    public void testTimeAndAveragesSurviveASumPastLongMax() {
        StoredCall m = call("f", "r");
        m.record(Long.MAX_VALUE, null, "/a");
        m.record(Long.MAX_VALUE, null, "/a");

        long time = (Long) get("f.time");
        assertTrue("time must not saturate or wrap: " + time, time > 18000000000000L);
        assertEquals((long) (2.0 * Long.MAX_VALUE / 1e6), time, time * 1e-12);

        util.mockCurrentTimeMillis(1000);
        assertNull(get("f.avg1"));
        m.record(40 * MS, null, "/a");
        util.mockCurrentTimeMillis(2000);
        assertEquals("double rounding at 1e19 ns is about 2 us", 40.0, (Double) get("f.avg1"), 1e-2);
    }

    @Test
    public void testMaxAndThreadsComeFromTheLastInterval() {
        StoredCall m = call("f", "r");
        m.enter();
        m.enter();
        m.record(30 * MS, null, "/a");
        m.exit();
        m.record(12 * MS, null, "/b");
        m.exit();

        assertEquals(0.0, (Double) get("f.max"), 0.0);
        assertEquals(0L, get("f.threads"));

        store.rollInterval();

        assertEquals(30.0, (Double) get("f.max"), 0.0);
        assertEquals(12.0, (Double) get("f.max", "/b"), 0.0);
        assertEquals(0.0, (Double) get("f.max", "/nosuch"), 0.0);
        assertEquals(2L, get("f.threads"));
        assertEquals("args ignored", 2L, get("f.threads", "/nosuch", "x", "y"));
    }

    @Test
    public void testAveragesNeedTwoReads() {
        StoredCall m = call("f", "r", "m");
        m.record(10 * MS, null, "/a", "GET");

        util.mockCurrentTimeMillis(1000);
        assertNull(get("f.avg1", "/a"));
        assertNull(get("f.avg5"));

        m.record(30 * MS, null, "/a", "GET");
        m.record(20 * MS, null, "/a", "GET");
        m.record(100 * MS, null, "/b", "GET");
        util.mockCurrentTimeMillis(2000);
        assertEquals(25.0, (Double) get("f.avg1", "/a"), 1e-9);
        assertEquals("the same args, written differently", 25.0, (Double) get("f.avg1", "/a", ""), 1e-9);
        assertEquals(50.0, (Double) get("f.avg5"), 1e-9);
        assertNull("a new arg set starts its own window", get("f.avg15", "/a"));

        util.mockCurrentTimeMillis(3000);
        assertEquals("measured from the oldest read in the window", 50.0, (Double) get("f.avg5"), 1e-9);
        assertNull(get("f.avg1", "/nosuch"));
        assertNull(get("f.avg1", "/b"));
        util.mockCurrentTimeMillis(4000);
        assertNull("no matching series, on every read", get("f.avg1", "/nosuch"));
        assertNull(get("f.avg1", "/nosuch", "GET"));
        assertEquals("a matched series with no calls in between", 0.0, (Double) get("f.avg1", "/b"), 1e-9);

        m.record(40 * MS, null, "/a", "GET");
        util.mockCurrentTimeMillis(2000 + 60001);
        assertEquals("read more than one horizon after the previous read: measured from that read",
            40.0, (Double) get("f.avg1", "/a"), 1e-9);
    }

    @Test
    public void testAverageFirstReadIsNullAndLaterReadsSlide() {
        StoredCall m = call("f", "r", "m");
        m.record(10 * MS, null, "/a", "GET");
        util.mockCurrentTimeMillis(1000);
        assertNull("first read", get("f.avg1"));

        m.record(30 * MS, null, "/a", "GET");
        util.mockCurrentTimeMillis(1000 + 60001);
        assertEquals("one horizon + 1 ms after the first read", 30.0, (Double) get("f.avg1"), 1e-9);

        m.record(50 * MS, null, "/a", "GET");
        util.mockCurrentTimeMillis(1000 + 70000);
        assertEquals("from the oldest read in the window, not the older read before it", 50.0,
            (Double) get("f.avg1"), 1e-9);

        m.record(70 * MS, null, "/a", "GET");
        util.mockCurrentTimeMillis(1000 + 60001 + 60001);
        assertEquals("reads older than the window dropped while a later read remains", 70.0,
            (Double) get("f.avg1"), 1e-9);
    }

    @Test
    public void testCounterAndGauge() {
        StoredCounter c = (StoredCounter) store.declare(def(MetricKind.COUNTER, "n.total", "n", "a", "b"), null);
        StoredGauge g = (StoredGauge) store.declare(def(MetricKind.GAUGE, "g.value", "g", "a"), null);
        c.add(2, "x", "1");
        c.add(3, "x", "2");
        c.add(4, "y", "1");
        g.set(1.5, "x");
        g.set(2.0, "y");

        assertEquals(9L, get("n.count"));
        assertEquals(5L, get("n.count", "x"));
        assertEquals(6L, get("n.count", "", "1"));
        assertEquals(0L, get("n.count", "z"));
        assertEquals(3.5, (Double) get("g.value"), 0.0);
        assertEquals(2.0, (Double) get("g.value", "y"), 0.0);
        assertNull(get("g.value", "z"));

        StoredGauge empty = (StoredGauge) store.declare(def(MetricKind.GAUGE, "e.value", "e"), null);
        assertNull("no series yet", get("e.value"));
        empty.set(4.0);
        assertEquals(4.0, (Double) get("e.value"), 0.0);
    }

    @Test
    public void testCounterErrorTypeLabelIsFolded() {
        StoredCounter c = (StoredCounter) store.declare(def(MetricKind.COUNTER, "s.messages", "s",
                "sys", "op", "dst", "grp", "error.type"), null);
        c.add(1, "kafka", "publish", "orders", null, null);
        c.add(1, "kafka", "publish", "orders", null, "x.Err");
        c.add(1, "kafka", "publish", "other", null, "x.Err");

        assertEquals(4, registry.lookup("s.count").maxArgs());
        assertEquals(3L, get("s.count"));
        assertEquals(2L, get("s.count", "kafka", "publish", "orders", ""));
        assertEquals(1L, get("s.count", "", "", "other"));
        assertEquals(0L, get("s.count", "", "", "", "", "x.Err"));
        assertEquals("{\"data\":[{\"{#SYS}\":\"kafka\",\"{#OP}\":\"publish\",\"{#DST}\":\"orders\",\"{#GRP}\":\"\"},"
                + "{\"{#SYS}\":\"kafka\",\"{#OP}\":\"publish\",\"{#DST}\":\"other\",\"{#GRP}\":\"\"}]}",
                get("s.discovery"));
    }

    @Test
    public void testErrorTypeInTheMiddleIsSkippedByPosition() {
        StoredCounter c = (StoredCounter) store.declare(def(MetricKind.COUNTER, "m.total", "m",
                "a", "error.type", "b"), null);
        c.add(1, "x", "E1", "y");
        c.add(1, "x", null, "y");
        c.add(1, "x", null, "z");

        assertEquals(2, registry.lookup("m.count").maxArgs());
        assertEquals(2L, get("m.count", "x", "y"));
        assertEquals(1L, get("m.count", "", "z"));
        assertEquals(0L, get("m.count", "E1"));
        assertEquals("{\"data\":[{\"{#A}\":\"x\",\"{#B}\":\"y\"},{\"{#A}\":\"x\",\"{#B}\":\"z\"}]}",
                get("m.discovery"));
    }

    @Test
    public void testCallMetricErrorTypeLabelIsFolded() {
        StoredCall m = call("f", "r", "error.type");
        m.record(MS, null, "/a", "E1");
        m.record(MS, null, "/a", null);

        assertEquals(1, registry.lookup("f.calls").maxArgs());
        assertEquals(2L, get("f.calls", "/a"));
        assertEquals("{\"data\":[{\"{#R}\":\"\\/a\"}]}", get("f.discovery"));
    }

    @Test
    public void testMacrosLeaveOutErrorType() {
        assertArrayEquals(new String[]{"{#MESSAGING_SYSTEM}", "{#MESSAGING_OPERATION_NAME}",
                "{#MESSAGING_DESTINATION_NAME}", "{#MESSAGING_CONSUMER_GROUP_NAME}"},
                FamilyKeys.macros(new String[]{"messaging.system", "messaging.operation.name",
                    "messaging.destination.name", "messaging.consumer.group.name", "error.type"}));
        assertArrayEquals(new String[]{"{#A}"}, FamilyKeys.macros(new String[]{"error.type", "x.a"}));
    }

    @Test
    public void testAbsentLabelMatchesOnlyAnEmptyArg() {
        StoredCall m = call("f", "r", "m");
        m.record(MS, null, null, "GET");
        m.record(MS, null, "/a", "GET");

        assertEquals(2L, get("f.calls", "", "GET"));
        assertEquals(1L, get("f.calls", "/a"));
        assertEquals(0L, get("f.calls", "null"));
    }

    @Test
    public void testOverflowCountsOnlyForAllAnyQueries() {
        MetricStore store = new MetricStore(() -> 3);
        store.addListener(new FamilyKeys(registry));
        StoredCall m = (StoredCall) store.declare(def(MetricKind.CALL, "f.duration", "f", "r"), null);
        for (String r : new String[]{"/a", "/b", "/c", "/d", "/e"}) {
            m.record(MS, null, r);
        }

        assertEquals(5L, get("f.calls"));
        assertEquals(5L, get("f.calls", ""));
        assertEquals(0L, get("f.calls", "/d"));
        assertEquals(1L, get("f.calls", "/a"));
        assertEquals("{\"data\":[{\"{#R}\":\"\\/a\"},{\"{#R}\":\"\\/b\"},{\"{#R}\":\"\\/c\"}]}",
                get("f.discovery"));
    }

    @Test
    public void testDiscoveryFoldsErrorTypes() {
        StoredCall m = call("f", "http.route", "http.request.method");
        m.record(MS, null, "/b", "GET");
        m.record(MS, "500", "/a", "GET");
        m.record(MS, null, "/a", "GET");
        m.record(MS, "IOException", "/a", "GET");
        m.record(MS, null, null, "POST");

        assertEquals("{\"data\":[{\"{#ROUTE}\":\"\",\"{#METHOD}\":\"POST\"},"
                        + "{\"{#ROUTE}\":\"\\/a\",\"{#METHOD}\":\"GET\"},{\"{#ROUTE}\":\"\\/b\",\"{#METHOD}\":\"GET\"}]}",
                get("f.discovery"));
        assertEquals("args ignored", get("f.discovery"), get("f.discovery", "x"));
    }

    @Test
    public void testDiscoveryOfEmptyMetric() {
        call("f", "r");
        assertEquals("{\"data\":[]}", get("f.discovery"));
    }

    @Test
    public void testMacroCollisionUsesFullNames() {
        StoredCall m = call("f", "server.address", "client.address", "http.request.method");
        m.record(MS, null, "s", "c", "GET");

        assertEquals("{\"data\":[{\"{#SERVER_ADDRESS}\":\"s\",\"{#CLIENT_ADDRESS}\":\"c\","
                + "\"{#HTTP_REQUEST_METHOD}\":\"GET\"}]}", get("f.discovery"));
    }

    @Test
    public void testMacroSanitizesLastSegment() {
        StoredCall m = call("f", "db.system-name", "plain");
        m.record(MS, null, "pg", "x");

        assertEquals("{\"data\":[{\"{#SYSTEM_NAME}\":\"pg\",\"{#PLAIN}\":\"x\"}]}", get("f.discovery"));
    }

    @Test
    public void testNoFamilyAndRejectedFamilyGetNoKeys() {
        store.declare(def(MetricKind.CALL, "nofamily.duration", null, "r"), null);
        call("f", "r");
        long e0 = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
        StoredMetric<?> dup = store.declare(def(MetricKind.CALL, "other.duration", "f", "r"), null);

        assertFalse(dup.familyAccepted());
        assertEquals("only the store's error", e0 + 1, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
        assertEquals("metric f.duration", registry.lookup("f.calls").owner());
        assertEquals(9, registry.names().size());

        store.release(dup);
        assertEquals("the holder's keys stay", "metric f.duration", registry.lookup("f.calls").owner());
    }

    @Test
    public void testExtensionFamilyWithoutPrefixGetsNoKeysAndOneError() {
        Properties props = ZorkaConfig.defaultProperties(AgentConfig.DEFAULT_CONF_PATH);
        props.setProperty("zorka.home.dir", System.getProperty("java.io.tmpdir"));
        ExtensionManager manager = new ExtensionManager(new AgentConfig(props));
        Extension ext = manager.attach("ex", "0.1", ModuleCatalog.of());

        store.declare(def(MetricKind.CALL, "a.duration", "other.calls", "r"), ext);

        assertTrue(registry.names().isEmpty());
        assertEquals(1, ext.configErrors());
        assertEquals(1L, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));

        store.declare(def(MetricKind.CALL, "b.duration", "ex.calls", "r"), ext);
        assertSame(ext, registry.lookup("ex.calls.calls").extension());
        assertEquals(9, registry.names().size());
        assertEquals(1, ext.configErrors());
    }

    @Test
    public void testReleaseRemovesKeys() {
        StoredMetric<?> a = call("a", "r");
        StoredMetric<?> a2 = call("a", "r");
        call("b", "r");
        assertSame(a, a2);

        store.release(a);
        assertNotNull("still held", registry.lookup("a.calls"));

        store.release(a2);
        for (String n : registry.names()) {
            assertTrue(n, n.startsWith("b."));
        }
        assertEquals(9, registry.names().size());

        StoredCall again = call("a", "r");
        again.record(MS, null, "x");
        assertEquals("a new metric under the same family answers", 1L, get("a.calls"));
    }

    @Test
    public void testKeyTakenByAnotherOwnerSurvivesRelease() {
        ZabbixKeyInfo own = registry.register(null, "core-ish", "f.calls",
                args -> "mine", 0);
        StoredMetric<?> m = call("f", "r");
        assertSame(own, registry.lookup("f.calls"));

        store.release(m);

        assertSame(own, registry.lookup("f.calls"));
        assertNull(registry.lookup("f.errors"));
    }
}
