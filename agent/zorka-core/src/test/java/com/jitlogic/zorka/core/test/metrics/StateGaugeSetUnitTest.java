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

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.dyn.DynImpl;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.metrics.MetricDefinition;
import com.jitlogic.zorka.core.metrics.MetricKind;
import com.jitlogic.zorka.core.metrics.MetricStore;
import com.jitlogic.zorka.core.metrics.StateGaugeSet;
import com.jitlogic.zorka.core.metrics.StoredGauge;
import com.jitlogic.zorka.core.metrics.TrackStateProcessor;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/** State gauges: {@link StateGaugeSet} tracking, naming, bound, collection, keys and close, on a bare store. */
public class StateGaugeSetUnitTest {

    /** A pool whose getters count their calls. */
    public static class Pool {
        public final AtomicInteger reads = new AtomicInteger();
        public volatile int active = 3, idle = 5;
        public volatile boolean running = true;

        public int getActive() {
            reads.incrementAndGet();
            return active;
        }

        public int getIdle() {
            reads.incrementAndGet();
            return idle;
        }

        public boolean isRunning() {
            reads.incrementAndGet();
            return running;
        }

        public int getBroken() {
            reads.incrementAndGet();
            throw new IllegalStateException("broken");
        }

        public String getLabel() {
            return "text";
        }
    }

    private int seriesMax = 1000;
    /** Calls of the store's {@code metrics.series.max} supplier (the agent configuration in production). */
    private final AtomicInteger seriesMaxReads = new AtomicInteger();
    private final MetricStore store = new MetricStore(() -> {
        seriesMaxReads.incrementAndGet();
        return seriesMax;
    });
    private final ZabbixKeyRegistry keys = new ZabbixKeyRegistry();
    private final Map<String, AtomicInteger> dynCalls = new ConcurrentHashMap<String, AtomicInteger>();
    private final List<MetricDefinition> declared = new ArrayList<MetricDefinition>();
    /** Run (once) before the next {@code Dyn} call, or null. */
    private volatile Runnable beforeDyn;

    /** A Dyn that counts its calls per method name and delegates to the agent's. */
    private final Dyn dyn = (Dyn) Proxy.newProxyInstance(Dyn.class.getClassLoader(), new Class<?>[] { Dyn.class },
            (proxy, method, args) -> {
                dynCalls.computeIfAbsent(method.getName(), k -> new AtomicInteger()).incrementAndGet();
                Runnable r = beforeDyn;
                if (r != null) {
                    beforeDyn = null;
                    r.run();
                }
                try {
                    return method.invoke(DynImpl.instance(), args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            });

    @Before
    public void setUp() {
        AgentDiagnostics.clear(AgentDiagnostics.CONFIG_ERRORS);
        AgentDiagnostics.clear(AgentDiagnostics.STATE_DROPPED);
    }

    private StateGaugeSet set(String family) {
        return new StateGaugeSet(store, keys, family, "fixture.pool.name", null, "test", dyn, declared::add);
    }

    private StateGaugeSet poolSet() {
        StateGaugeSet s = set("fixture.pool");
        s.gauge("fixture.pool.connection.count", "{connection}", "state=active", "active")
                .gauge("fixture.pool.connection.count", "{connection}", "state=idle", "idle")
                .gauge("fixture.pool.running", "{instance}", null, "running");
        return s;
    }

    private StoredGauge gauge(String name) {
        return (StoredGauge) store.find(name);
    }

    private Double count(String instance, String state) {
        return gauge("fixture.pool.connection.count").value(instance, state);
    }

    private Object key(String key, String... args) {
        ZabbixKeyInfo info = keys.lookup(key);
        assertNotNull("key " + key, info);
        try {
            return info.invoke(new Object[] { args });
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    public void testTrackedObjectIsReadOnEachCycle() {
        StateGaugeSet s = poolSet();
        Pool p = new Pool();
        s.track(p, "p1");
        s.collect();

        assertEquals(3.0, count("p1", "active"), 0);
        assertEquals(5.0, count("p1", "idle"), 0);
        assertEquals(1.0, gauge("fixture.pool.running").value("p1"), 0);
        assertEquals(Arrays.asList("fixture.pool.connection.count", "fixture.pool.running"), names(declared));
        assertArrayEquals(new String[] { "fixture.pool.name", "state" },
                gauge("fixture.pool.connection.count").definition().labelAttrs());

        p.active = 7;
        p.running = false;
        s.collect();
        assertEquals(7.0, count("p1", "active"), 0);
        assertEquals(0.0, gauge("fixture.pool.running").value("p1"), 0);
    }

    private static List<String> names(List<MetricDefinition> defs) {
        List<String> res = new ArrayList<String>();
        for (MetricDefinition d : defs) {
            res.add(d.otelName());
        }
        return res;
    }

    @Test
    public void testZabbixKeysAndDiscovery() {
        StateGaugeSet s = poolSet();
        s.track(new Pool(), "p1");
        assertEquals("{\"data\":[]}", key("fixture.pool.discovery"));
        s.collect();

        assertEquals(3.0, key("fixture.pool.count", "p1", "active"));
        assertEquals(5.0, key("fixture.pool.count", "p1", "idle"));
        assertEquals(1.0, key("fixture.pool.running", "p1"));
        assertNull(key("fixture.pool.count", "p1"));
        assertNull(key("fixture.pool.count", "p2", "active"));
        assertNull(key("fixture.pool.count", "p1", "busy"));
        assertEquals("{\"data\":[{\"{#NAME}\":\"p1\"}]}", key("fixture.pool.discovery"));
        assertEquals(2, keys.lookup("fixture.pool.count").maxArgs());
        assertEquals(1, keys.lookup("fixture.pool.running").maxArgs());
        assertEquals(-1, keys.lookup("fixture.pool.discovery").maxArgs());
    }

    @Test
    public void testInstanceNames() {
        StateGaugeSet s = poolSet();
        Pool a = new Pool(), b = new Pool(), c = new Pool();
        s.track(a, "p1");
        s.track(a, "p1");
        s.collect();
        s.track(a, "other");
        s.track(b, "p1");
        s.enqueue(c, null);
        s.collect();

        String generated = "Pool@" + Integer.toHexString(System.identityHashCode(c));
        assertEquals(Arrays.asList("p1", "p1#2", generated), s.instances());
        assertEquals(3.0, count(generated, "active"), 0);
        assertEquals(3, gauge("fixture.pool.running").series().size());
    }

    @Test
    public void testEmptyAndThrowingNamesAreGenerated() {
        StateGaugeSet s = poolSet();
        Pool a = new Pool(), b = new Pool();
        s.enqueue(a, "");
        s.enqueue(b, new Object() {
            @Override
            public String toString() {
                throw new IllegalStateException();
            }
        });
        s.collect();
        assertEquals(Arrays.asList("Pool@" + Integer.toHexString(System.identityHashCode(a)),
                "Pool@" + Integer.toHexString(System.identityHashCode(b))), s.instances());
    }

    @Test
    public void testNamesAreUniqueAcrossSetsOfOneLabel() {
        StateGaugeSet s1 = poolSet();
        StateGaugeSet s2 = set(null).gauge("fixture.pool.running", "{instance}", null, "running");
        s1.track(new Pool(), "p1");
        s2.track(new Pool(), "p1");
        s1.collect();
        s2.collect();
        assertEquals(Arrays.asList("p1"), s1.instances());
        assertEquals(Arrays.asList("p1#2"), s2.instances());
        assertEquals(2, gauge("fixture.pool.running").series().size());
    }

    @Test
    public void testBoundDropsAndCounts() {
        seriesMax = 3;
        StateGaugeSet s = poolSet();
        List<Pool> pools = new ArrayList<Pool>();
        try (MetricLogCapture logs = new MetricLogCapture()) {
            for (int i = 0; i < 5; i++) {
                Pool p = new Pool();
                pools.add(p);
                s.track(p, "p" + i);
            }
            s.collect();
            assertEquals(3, s.instances().size());
            assertEquals(2L, AgentDiagnostics.get(AgentDiagnostics.STATE_DROPPED));
            assertEquals(1, logs.lines(ZorkaLogLevel.WARN, "metrics.series.max").size());

            // Queue empty, set full: the drop happens on the collector, still one warning.
            s.track(pools.get(3), "p3");
            s.collect();
            assertEquals(3, s.instances().size());
            assertEquals(3L, AgentDiagnostics.get(AgentDiagnostics.STATE_DROPPED));
            assertEquals(1, logs.lines(ZorkaLogLevel.WARN, "metrics.series.max").size());
            // Two series per instance for one metric: not capped by metrics.series.max.
            assertEquals(6, gauge("fixture.pool.connection.count").series().size());
        }
    }

    @Test
    public void testCollectedObjectIsRemovedAndFreesItsSlot() {
        seriesMax = 1;
        StateGaugeSet s = poolSet();
        WeakReference<Object> ref = trackAndForget(s, "gone");
        s.collect();
        assertEquals(Arrays.asList("gone"), s.instances());

        awaitCollected(ref);
        s.collect();
        assertTrue(s.instances().isEmpty());
        assertNull(count("gone", "active"));
        assertTrue(gauge("fixture.pool.running").series().isEmpty());

        Pool next = new Pool();
        s.track(next, "gone");
        s.collect();
        assertEquals("the name is free again", Arrays.asList("gone"), s.instances());
    }

    /** Tracks a pool whose only strong reference is dropped on return. */
    private static WeakReference<Object> trackAndForget(StateGaugeSet s, String name) {
        Pool p = new Pool();
        s.track(p, name);
        return new WeakReference<Object>(p);
    }

    static void awaitCollected(WeakReference<?> ref) {
        long end = System.currentTimeMillis() + 10000;
        while (ref.get() != null && System.currentTimeMillis() < end) {
            System.gc();
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        Assume.assumeTrue("object not collected within 10 s", ref.get() == null);
    }

    @Test
    public void testFailingReadsRemoveOnlyTheirSeries() {
        StateGaugeSet s = poolSet();
        s.gauge("fixture.pool.broken", "1", null, "broken")
                .gauge("fixture.pool.missing", "1", null, "noSuchGetter")
                .gauge("fixture.pool.label", "1", null, "label");
        Pool p = new Pool();
        s.track(p, "p1");
        s.collect();

        assertTrue(gauge("fixture.pool.broken").series().isEmpty());
        assertTrue(gauge("fixture.pool.missing").series().isEmpty());
        assertTrue(gauge("fixture.pool.label").series().isEmpty());
        assertEquals(3.0, count("p1", "active"), 0);
        assertEquals(1.0, gauge("fixture.pool.running").value("p1"), 0);
    }

    @Test
    public void testSeriesOfAValueThatTurnsNullIsRemoved() {
        StateGaugeSet s = set("f").gauge("f.items", "1", null, "items");
        Map<String, Object> obj = new HashMap<String, Object>();
        obj.put("items", 4);
        s.track(obj, "m");
        s.collect();
        assertEquals(4.0, gauge("f.items").value("m"), 0);
        obj.remove("items");
        s.collect();
        assertNull(gauge("f.items").value("m"));
    }

    /** A set with {@code idle} as a plain gauge and {@code active} as an optional one (−1: not available). */
    private StateGaugeSet optionalSet() {
        return set("fixture.pool").gauge("fixture.pool.idle", "{connection}", null, "idle")
                .optionalGauge("fixture.pool.active", "{connection}", null, "active");
    }

    @Test
    public void testOptionalGaugeReadingMinusOneHasNoSeriesAndNoValue() {
        StateGaugeSet s = optionalSet();
        Pool p = new Pool();
        p.active = -1;
        s.track(p, "p1");
        s.collect();

        assertTrue(gauge("fixture.pool.active").series().isEmpty());
        assertNull(key("fixture.pool.active", "p1"));
        assertEquals(5.0, key("fixture.pool.idle", "p1"));
        assertEquals("{\"data\":[{\"{#NAME}\":\"p1\"}]}", key("fixture.pool.discovery"));
    }

    @Test
    public void testOptionalGaugeSeriesFollowsTheReadingAcrossCycles() {
        StateGaugeSet s = optionalSet();
        Pool p = new Pool();
        p.active = -1;
        s.track(p, "p1");
        s.collect();
        assertNull(gauge("fixture.pool.active").value("p1"));

        p.active = 4;
        s.collect();
        assertEquals(4.0, gauge("fixture.pool.active").value("p1"), 0);
        assertEquals(4.0, key("fixture.pool.active", "p1"));

        p.active = -1;
        s.collect();
        assertTrue(gauge("fixture.pool.active").series().isEmpty());
        assertNull(key("fixture.pool.active", "p1"));
    }

    @Test
    public void testOnlyAnOptionalGaugeDropsMinusOneAndOnlyThatNumber() {
        StateGaugeSet s = optionalSet();
        Pool p = new Pool();
        p.idle = -1;
        p.active = -2;
        s.track(p, "p1");
        s.collect();

        assertEquals("a plain gauge exports -1", -1.0, gauge("fixture.pool.idle").value("p1"), 0);
        assertEquals(-2.0, gauge("fixture.pool.active").value("p1"), 0);
    }

    @Test
    public void testConfigErrors() {
        StateGaugeSet s = poolSet();
        String[][] bad = {
                { "f.a", "1", null, "getActive()" },
                { "f.b", "1", null, "pool", "size()" },
                { "f.c", "1", "state", "active" },
                { "f.d", "1", "=x", "active" },
                { "f.e", "1", "a=1,", "active" },
                { "f.f", "1", "fixture.pool.name=x", "active" },
                { "f.g", null, null, "active" },
                { "f.h", "1", null },
                { "other.running", "1", null, "running" },                               // stat of another name
                { "fixture.pool.connection.count", "{connection}", "state=idle", "idle" }, // same const values
                { "fixture.pool.running", "{instance}", "state=x", "running" },          // other label names
        };
        for (String[] b : bad) {
            long errors = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
            s.gauge(b[0], b[1], b[2], Arrays.copyOfRange(b, 3, b.length));
            assertEquals("config error for " + Arrays.toString(b), errors + 1,
                    AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
            s.optionalGauge(b[0], b[1], b[2], Arrays.copyOfRange(b, 3, b.length));
            assertEquals("config error for optional " + Arrays.toString(b), errors + 2,
                    AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
        }
        s.track(new Pool(), "p1");
        s.collect();
        for (String name : new String[] { "f.a", "f.b", "f.c", "f.d", "f.e", "f.f", "f.g", "f.h", "other.running" }) {
            assertNull(name, store.find(name));
        }
        assertEquals(2, gauge("fixture.pool.connection.count").series().size());
        assertEquals(1, gauge("fixture.pool.running").series().size());
        assertNull(keys.lookup("fixture.pool.a"));
    }

    @Test
    public void testFamilyClashKeepsExportWithoutKeys() {
        store.declare(new MetricDefinition(MetricKind.GAUGE, "x.value", "1", "fixture.pool"), null);
        long errors = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
        StateGaugeSet s = poolSet();
        assertEquals(errors + 1, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
        s.track(new Pool(), "p1");
        s.collect();
        assertEquals(3.0, count("p1", "active"), 0);
        assertNull(keys.lookup("fixture.pool.count"));
        assertNull(keys.lookup("fixture.pool.discovery"));
    }

    @Test
    public void testOnlyCollectorReadsAndOnlyThroughGet() {
        StateGaugeSet s = poolSet();
        Pool p = new Pool();
        s.track(p, "p1");
        SpyProcessor proc = new TrackStateProcessor(s, "OBJ", "NAME");
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("OBJ", p);
        rec.put("NAME", "p1");
        assertSame(rec, proc.process(rec));
        assertEquals(0, p.reads.get());
        assertTrue(dynCalls.isEmpty());

        s.collect();
        assertEquals(3, p.reads.get());
        assertEquals(3, dynCalls.get("get").get());
        assertEquals("only Dyn.get: " + dynCalls, 1, dynCalls.size());
    }

    @Test
    public void testApplicationThreadDoesNotReadTheConfiguration() {
        seriesMax = 2;
        StateGaugeSet s = poolSet();
        SpyProcessor proc = new TrackStateProcessor(s, "OBJ", "NAME");
        int reads = seriesMaxReads.get();
        try (MetricLogCapture logs = new MetricLogCapture()) {
            for (int i = 0; i < 4; i++) {
                Map<String, Object> rec = new HashMap<String, Object>();
                rec.put("OBJ", new Pool());
                rec.put("NAME", "r" + i);
                proc.process(rec);
                s.track(new Pool(), "t" + i);
            }
            assertEquals("track/trackState must not call the metrics.series.max supplier", reads, seriesMaxReads.get());
            assertEquals(6L, AgentDiagnostics.get(AgentDiagnostics.STATE_DROPPED));
            assertTrue("no warning on the application thread", logs.lines(ZorkaLogLevel.WARN, "").isEmpty());

            s.collect();
            assertEquals(1, logs.lines(ZorkaLogLevel.WARN, "metrics.series.max").size());
        }
    }

    @Test
    public void testProcessorPassesRecordsWithoutObject() {
        StateGaugeSet s = poolSet();
        SpyProcessor proc = new TrackStateProcessor(s, "OBJ", "NAME");
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("NAME", "p1");
        Map<String, Object> copy = new HashMap<String, Object>(rec);
        assertSame(rec, proc.process(rec));
        rec.put("OBJ", null);
        copy.put("OBJ", null);
        assertSame(rec, proc.process(rec));
        assertEquals(copy, rec);
        s.collect();
        assertTrue(s.instances().isEmpty());
    }

    @Test
    public void testCloseRemovesSeriesKeysMetricsAndNames() {
        StateGaugeSet s = poolSet();
        Pool p = new Pool();
        s.track(p, "p1");
        s.collect();
        s.close();

        assertNull(store.find("fixture.pool.connection.count"));
        assertNull(store.find("fixture.pool.running"));
        assertTrue(keys.names().isEmpty());
        assertTrue(s.instances().isEmpty());
        s.track(p, "p1");
        s.collect();
        assertNull(store.find("fixture.pool.running"));

        StateGaugeSet again = poolSet();
        again.track(new Pool(), "p1");
        again.collect();
        assertEquals("family and name were released", Arrays.asList("p1"), again.instances());
        assertNotNull(keys.lookup("fixture.pool.count"));
    }

    @Test
    public void testCloseDuringReadsLeavesNoSeries() {
        StateGaugeSet s1 = poolSet();
        // A second set keeps the metrics declared, so series written after close() would stay exported.
        StateGaugeSet s2 = set(null).gauge("fixture.pool.running", "{instance}", null, "running")
                .gauge("fixture.pool.connection.count", "{connection}", "state=active", "active")
                .gauge("fixture.pool.connection.count", "{connection}", "state=idle", "idle");
        s1.track(new Pool(), "p1");
        s1.collect();
        assertEquals(3.0, count("p1", "active"), 0);

        beforeDyn = s1::close;
        s1.collect();

        assertNotNull(store.find("fixture.pool.running"));
        assertNull(count("p1", "active"));
        assertNull(count("p1", "idle"));
        assertNull(gauge("fixture.pool.running").value("p1"));
        assertTrue(s1.instances().isEmpty());
        s2.close();
    }

    @Test
    public void testSetWithoutGaugesHoldsNoObject() {
        StateGaugeSet s = set("f").gauge("f.bad", "1", null, "bad()");
        Pool p = new Pool();
        s.track(p, "p1");
        WeakReference<Object> ref = new WeakReference<Object>(p);
        p = null;
        awaitCollected(ref);
    }

    @Test
    public void testCloseKeepsSeriesOfAnotherSetSharingAMetric() {
        StateGaugeSet s1 = poolSet();
        StateGaugeSet s2 = set(null).gauge("fixture.pool.running", "{instance}", null, "running");
        s1.track(new Pool(), "a");
        s2.track(new Pool(), "b");
        s1.collect();
        s2.collect();
        s1.close();
        assertEquals(1.0, gauge("fixture.pool.running").value("b"), 0);
        assertNull(gauge("fixture.pool.running").value("a"));
    }
    /** A pool of another library: other getter paths. */
    public static class OtherPool {
        public int getUsedConnections() {
            return 4;
        }
    }

    @Test
    public void testSetsOfOneFamilyShareKeysAndDiscovery() {
        long errors = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
        StateGaugeSet s1 = poolSet();
        StateGaugeSet s2 = set("fixture.pool")
                .gauge("fixture.pool.connection.count", "{connection}", "state=active", "usedConnections");
        s1.track(new Pool(), "p1");
        s2.track(new OtherPool(), "p2");
        s1.collect();
        s2.collect();

        assertEquals(errors, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
        assertEquals(3.0, key("fixture.pool.count", "p1", "active"));
        assertEquals(4.0, key("fixture.pool.count", "p2", "active"));
        assertNull(key("fixture.pool.count", "p2", "idle"));
        assertEquals(1.0, key("fixture.pool.running", "p1"));
        assertNull(key("fixture.pool.running", "p2"));
        assertEquals("{\"data\":[{\"{#NAME}\":\"p1\"},{\"{#NAME}\":\"p2\"}]}", key("fixture.pool.discovery"));

        s1.close();
        assertEquals("{\"data\":[{\"{#NAME}\":\"p2\"}]}", key("fixture.pool.discovery"));
        assertEquals(4.0, key("fixture.pool.count", "p2", "active"));
        assertNull(key("fixture.pool.count", "p1", "active"));

        s2.close();
        assertTrue(keys.names().isEmpty());
        assertNotNull("family released", store.declare(
                new MetricDefinition(MetricKind.GAUGE, "x.value", "1", "fixture.pool"), null));
        assertEquals(errors, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
    }

    @Test
    public void testSetOfOneFamilyWithAnotherInstanceLabelHasNoKeys() {
        StateGaugeSet s1 = poolSet();
        long errors = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
        StateGaugeSet s2 = new StateGaugeSet(store, keys, "fixture.pool", "other.name", null, "test", dyn, null)
                .gauge("other.size", "1", null, "active");
        assertEquals(errors + 1, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
        s2.track(new Pool(), "x");
        s2.collect();
        assertEquals(3.0, gauge("other.size").value("x"), 0);
        assertNull(keys.lookup("fixture.pool.size"));
        s2.close();
        assertNotNull("the first set keeps its keys", keys.lookup("fixture.pool.discovery"));
        s1.close();
    }

    @Test
    public void testStatOfAnotherArityInOneFamilyHasNoKey() {
        StateGaugeSet s1 = poolSet();
        long errors = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
        StateGaugeSet s2 = set("fixture.pool").gauge("other.count", "1", null, "active");
        assertEquals(errors + 1, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
        assertEquals(2, keys.lookup("fixture.pool.count").maxArgs());
        s2.track(new Pool(), "q");
        s2.collect();
        assertEquals("gauge kept", 3.0, gauge("other.count").value("q"), 0);
        assertNull(key("fixture.pool.count", "q"));
        s1.close();
        s2.close();
        assertTrue(keys.names().isEmpty());
    }

    @Test
    public void testOneObjectKeepsItsNameInEverySetOfOneLabel() {
        StateGaugeSet s1 = poolSet();
        StateGaugeSet s2 = set("fixture.pool.idle").gauge("fixture.pool.idle.max", "{connection}", null, "idle");
        Pool p = new Pool(), other = new Pool();
        s1.track(p, "p1");
        s2.track(p, "p1");
        s2.track(other, "p1");
        s1.collect();
        s2.collect();
        assertEquals(Arrays.asList("p1"), s1.instances());
        assertEquals(Arrays.asList("p1", "p1#2"), s2.instances());
        assertEquals(5.0, key("fixture.pool.idle.max", "p1"));

        // Inside one family the name stays unique: a second set of s1's family gets another name for p.
        StateGaugeSet s4 = set("fixture.pool").gauge("fixture.pool.idle", "{connection}", null, "idle");
        s4.track(p, "p1");
        s4.collect();
        assertEquals(Arrays.asList("p1#3"), s4.instances());
        s4.close();

        s1.close();
        StateGaugeSet s3 = set(null).gauge("fixture.pool.running", "{instance}", null, "running");
        s3.track(new Pool(), "p1");
        s3.collect();
        assertEquals("p1 is still held by s2", Arrays.asList("p1#3"), s3.instances());
        s2.close();
        s3.close();
    }

    @Test
    public void testReplacedObjectCollectedBeforeTheCycleKeepsTheNameInEverySet() {
        StateGaugeSet s1 = poolSet();
        StateGaugeSet s2 = set("fixture.pool.idle").gauge("fixture.pool.idle.max", "{connection}", null, "idle");
        WeakReference<Object> old = trackInBothAndForget(s1, s2, "p1");
        s1.collect();
        s2.collect();
        assertEquals(Arrays.asList("p1"), s1.instances());
        assertEquals(Arrays.asList("p1"), s2.instances());

        Pool replacement = new Pool();
        replacement.active = 7;
        replacement.idle = 9;
        s1.track(replacement, "p1");
        s2.track(replacement, "p1");
        awaitCollected(old);
        s1.collect();
        s2.collect();
        assertEquals(Arrays.asList("p1"), s1.instances());
        assertEquals(Arrays.asList("p1"), s2.instances());
        assertEquals(7.0, count("p1", "active"), 0.0);
        assertEquals(9.0, key("fixture.pool.idle.max", "p1"));

        s1.close();
        StateGaugeSet s3 = set(null).gauge("fixture.pool.running", "{instance}", null, "running");
        s3.track(new Pool(), "p1");
        s3.collect();
        assertEquals("p1 is still held by s2", Arrays.asList("p1#2"), s3.instances());
        s3.close();
        s2.close();
        StateGaugeSet s5 = set(null).gauge("fixture.pool.running", "{instance}", null, "running");
        s5.track(new Pool(), "p1");
        s5.collect();
        assertEquals("every set released p1", Arrays.asList("p1"), s5.instances());
        s5.close();
        assertNotNull(replacement);
    }

    /** Tracks a pool in two sets; its only strong reference is dropped on return. */
    private static WeakReference<Object> trackInBothAndForget(StateGaugeSet s1, StateGaugeSet s2, String name) {
        Pool p = new Pool();
        s1.track(p, name);
        s2.track(p, name);
        return new WeakReference<Object>(p);
    }
}
