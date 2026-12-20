package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.ZorkaLib;
import com.jitlogic.zorka.core.integ.HttpTextEndpoint;
import com.jitlogic.zorka.core.mod.ModuleSlot;
import com.jitlogic.zorka.core.perfmon.PerfMonLib;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.test.modules.StateTestModules;
import com.jitlogic.zorka.instrument.test.modules.StateTestModules.StateFixture;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.ModuleSnapshot;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

import javax.management.MBeanServerBuilder;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * State gauges of the fixture Module {@code test/state} ({@link StateTestModules}): {@code trackState} Probe →
 * collection cycle → Prometheus text (an {@link HttpTextEndpoint} fed by a Prometheus output the test adds) and
 * Zabbix keys ({@link InstrumentFixture#zabbix}); golden lines, disabled group and Module stop.
 */
public class StateGaugesUnitTest {

    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;
    private InstrumentFixture f;
    private HttpTextEndpoint endpoint;

    @Before
    public void installScheduler() {
        savedScheduler = TaskScheduler.instance();
        taskScheduler = TestTaskScheduler.instance();
        AgentDiagnostics.clear(AgentDiagnostics.STATE_DROPPED);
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

    private void start(String... props) {
        startModule("test/state", props);
    }

    private void startModule(String module, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder()
            .catalog(BuiltinModules.catalog(), TestModules.state()).tracer(true)
            .modules(module, "metrics")
            .prop("metrics", "yes")
            .prop("prometheus", "yes")
            .prop("zorka.mbs.autoregister", "no")
            .prop("metrics.attr.exclude", "host");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();

        ZorkaLib zorka = f.agent().getZorkaLib();
        zorka.registerMbs("java", new MBeanServerBuilder().newMBeanServer("test", null, null));
        PerfMonLib perfmon = f.agent().getPerfMonLib();
        Map<String, String> cattr = zorka.mapCfg("metrics.attr.set");
        endpoint = perfmon.httpTextEndpoint("/metrics", 20000, "\n");
        f.agent().getTracerLib().output(perfmon.prometheusPushOutput(zorka.mapCfg("prometheus"), cattr,
            perfmon.attrFilter(cattr, zorka.listCfg("metrics.attr.include"), zorka.listCfg("metrics.attr.exclude")),
            perfmon.sampleFilter(zorka.mapCfg("metrics.filter.include"), zorka.mapCfg("metrics.filter.exclude")),
            endpoint));
    }

    /** Runs the {@code FX_STATE} Probe on a record with the object and its name; the record is dropped. */
    private void track(Object obj, String name) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", obj);
        rec.put("NAME", name);
        f.run("FX_STATE", rec, Spy.ON_ENTER, Spy.ON_RETURN);
    }

    private void cycle() {
        taskScheduler.runCycle("*");
    }

    private List<String> scrape() {
        String text = endpoint.handle(HttpMessage.GET("/metrics")).getBodyAsString();
        List<String> lines = new ArrayList<String>();
        for (String l : text.split("\n")) {
            if (!l.isEmpty()) {
                lines.add(l);
            }
        }
        return lines;
    }

    private static List<String> containing(List<String> lines, String part) {
        List<String> res = new ArrayList<String>();
        for (String l : lines) {
            if (l.contains(part)) {
                res.add(l);
            }
        }
        return res;
    }

    /** @return the value of the one sample line that starts with the name and contains every label pair */
    private static double sample(List<String> lines, String name, String... labels) {
        List<String> found = new ArrayList<String>();
        for (String l : lines) {
            if (l.startsWith(name + "{") && Arrays.stream(labels).allMatch(l::contains)) {
                found.add(l);
            }
        }
        assertEquals(name + " " + Arrays.toString(labels) + " in " + lines, 1, found.size());
        String l = found.get(0);
        return Double.parseDouble(l.substring(l.lastIndexOf(' ') + 1));
    }

    private static final String P1 = "fixture_pool_name=\"p1\"";

    @Test
    public void testTrackedFixtureIsExportedAfterOneCycle() {
        start();
        StateFixture p = new StateFixture();
        track(p, "p1");
        cycle();

        List<String> text = scrape();
        assertEquals(3.0, sample(text, "fixture_pool_connection_count", P1, "state=\"active\""), 0);
        assertEquals(5.0, sample(text, "fixture_pool_connection_count", P1, "state=\"idle\""), 0);
        assertEquals(1.0, sample(text, "fixture_pool_running", P1), 0);
        assertEquals(Arrays.asList("# TYPE fixture_pool_connection_count gauge"),
            containing(text, "# TYPE fixture_pool_connection_count"));
        assertEquals(Arrays.asList("# TYPE fixture_pool_running gauge"), containing(text, "# TYPE fixture_pool_running"));

        assertEquals(3.0, f.zabbix("fixture.pool.count[p1,active]"));
        assertEquals(5.0, f.zabbix("fixture.pool.count[p1,idle]"));
        assertEquals(1.0, f.zabbix("fixture.pool.running[p1]"));
        assertEquals("{\"data\":[{\"{#NAME}\":\"p1\"}]}", f.zabbix("fixture.pool.discovery"));
    }

    @Test
    public void testChangedValuesShowAfterTheNextCycle() {
        start();
        StateFixture p = new StateFixture();
        track(p, "p1");
        cycle();
        p.active = 9;
        p.running = false;
        assertEquals("not before the cycle", 3.0, f.zabbix("fixture.pool.count[p1,active]"));
        cycle();

        List<String> text = scrape();
        assertEquals(9.0, sample(text, "fixture_pool_connection_count", P1, "state=\"active\""), 0);
        assertEquals(0.0, sample(text, "fixture_pool_running", P1), 0);
        assertEquals(9.0, f.zabbix("fixture.pool.count[p1,active]"));
        assertEquals(0.0, f.zabbix("fixture.pool.running[p1]"));
    }

    @Test
    public void testCollectedFixtureLeavesExportAndKeys() {
        start();
        WeakReference<Object> ref = trackAndForget("p1");
        cycle();
        assertFalse(containing(scrape(), P1).isEmpty());

        long end = System.currentTimeMillis() + 10000;
        while (ref.get() != null && System.currentTimeMillis() < end) {
            System.gc();
            sleep(20);
        }
        Assume.assumeTrue("fixture not collected within 10 s", ref.get() == null);
        cycle();
        cycle();

        assertEquals(new ArrayList<String>(), containing(containing(scrape(), "fixture_pool_"), P1));
        assertNull(f.zabbix("fixture.pool.count[p1,active]"));
        assertEquals("{\"data\":[]}", f.zabbix("fixture.pool.discovery"));
    }

    private WeakReference<Object> trackAndForget(String name) {
        StateFixture p = new StateFixture();
        track(p, name);
        return new WeakReference<Object>(p);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    public void testInstanceNamesAndDeduplication() {
        start();
        StateFixture a = new StateFixture(), b = new StateFixture(), c = new StateFixture();
        track(a, "p1");
        track(a, "p1");
        track(b, "p1");
        track(c, null);
        cycle();

        String hex = Integer.toHexString(System.identityHashCode(c));
        List<String> running = containing(scrape(), "fixture_pool_running{");
        assertEquals(running.toString(), 3, running.size());
        assertEquals(1.0, sample(running, "fixture_pool_running", P1), 0);
        assertEquals(1.0, sample(running, "fixture_pool_running", "fixture_pool_name=\"p1#2\""), 0);
        assertEquals(1.0, sample(running, "fixture_pool_running", "fixture_pool_name=\"StateFixture@" + hex + "\""), 0);
    }

    @Test
    public void testBoundBySeriesMax() {
        start("metrics.series.max", "3");
        List<StateFixture> live = new ArrayList<StateFixture>();
        for (int i = 0; i < 5; i++) {
            StateFixture p = new StateFixture();
            live.add(p);
            track(p, "p" + i);
        }
        cycle();
        assertEquals(3, containing(scrape(), "fixture_pool_running{").size());
        assertEquals(2L, AgentDiagnostics.get(AgentDiagnostics.STATE_DROPPED));

        WeakReference<Object> ref = new WeakReference<Object>(live.remove(0));
        long end = System.currentTimeMillis() + 10000;
        while (ref.get() != null && System.currentTimeMillis() < end) {
            System.gc();
            sleep(20);
        }
        Assume.assumeTrue("fixture not collected within 10 s", ref.get() == null);
        cycle();
        track(live.get(3), "p4");
        cycle();
        List<String> running = containing(scrape(), "fixture_pool_running{");
        assertEquals(running.toString(), 3, running.size());
        assertEquals(1.0, sample(running, "fixture_pool_running", "fixture_pool_name=\"p4\""), 0);
    }

    @Test
    public void testFailingGettersLeaveNoSeries() {
        start();
        StateFixture p = new StateFixture();
        track(p, "p1");
        cycle();
        List<String> text = scrape();
        assertEquals(new ArrayList<String>(), containing(text, "fixture_pool_broken{"));
        assertEquals(new ArrayList<String>(), containing(text, "fixture_pool_missing{"));
        assertEquals(1.0, sample(text, "fixture_pool_running", P1), 0);
        assertNull(f.zabbix("fixture.pool.broken[p1]"));
    }

    @Test
    public void testMethodCallInPathIsAConfigError() {
        startModule("test/state-call");
        assertEquals(1, f.configErrors());
        cycle();
        assertEquals(new ArrayList<String>(), containing(scrape(), "fixture_call_"));
        assertNull(f.agent().getMetricStore().find("fixture.call.size"));
    }

    @Test
    public void testTrackStateNeitherReadsNorChangesTheRecord() {
        start();
        assertEquals(0, f.configErrors());
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("NAME", "p1");
        Map<String, Object> out = f.run("FX_STATE", rec, Spy.ON_RETURN);
        assertSame(rec, out);
        assertEquals("p1", out.get("NAME"));
        assertFalse(out.containsKey("THIS"));

        StateFixture p = new StateFixture();
        track(p, "p1");
        assertEquals(0, p.reads.get());
        cycle();
        assertTrue(p.reads.get() > 0);
    }

    @Test
    public void testDisabledGroupDeclaresAndExportsNothing() {
        start("fixture.pool.instrument", "no");
        assertFalse("no Probe in a disabled group", f.sdefs().containsKey("FX_STATE"));
        f.module(StateTestModules.State.class).set.track(new StateFixture(), "p1");
        cycle();
        for (String l : ModuleSnapshot.lines(f, entry("test/state"))) {
            assertFalse(l, l.startsWith("metric gauge fixture.") || l.startsWith("gaugeset "));
        }
        assertEquals(new ArrayList<String>(), containing(scrape(), "fixture_pool_"));
        for (String k : f.agent().getZabbixKeyRegistry().names()) {
            assertFalse(k, k.startsWith("fixture.pool."));
        }
    }

    @Test
    public void testGoldenLines() {
        start();
        List<String> lines = ModuleSnapshot.lines(f, entry("test/state"));
        assertTrue(lines.toString(), lines.contains("gaugeset fixture.pool instance=fixture.pool.name group=fixture.pool"));
        assertTrue(lines.toString(), lines.contains("metric gauge fixture.pool.connection.count unit={connection} "
            + "zabbix=- labels=fixture.pool.name,state group=fixture.pool"));
        assertTrue(lines.toString(), lines.contains("metric gauge fixture.pool.running unit={instance} "
            + "zabbix=- labels=fixture.pool.name group=fixture.pool"));
        assertEquals("one metric line per name", 4, containing(lines, "metric gauge fixture.pool.").size());
    }

    @Test
    public void testModuleStopRemovesSeriesAndKeys() {
        start();
        track(new StateFixture(), "p1");
        cycle();
        assertNotNull(f.agent().getZabbixKeyRegistry().lookup("fixture.pool.count"));

        slot("test/state").stop();
        cycle();
        assertEquals(new ArrayList<String>(), containing(scrape(), "fixture_pool_"));
        for (String k : f.agent().getZabbixKeyRegistry().names()) {
            assertFalse(k, k.startsWith("fixture.pool."));
        }
        assertNull(f.agent().getMetricStore().find("fixture.pool.running"));
    }

    private ModuleSlot slot(String id) {
        for (ModuleSlot s : f.slots()) {
            if (s.id().equals(id)) {
                return s;
            }
        }
        throw new AssertionError("no slot " + id);
    }

    private static ModuleCatalog.Entry entry(String id) {
        for (ModuleCatalog.Entry e : TestModules.state().entries()) {
            if (e.id().equals(id)) {
                return e;
            }
        }
        throw new AssertionError("no entry " + id);
    }
}
