package com.jitlogic.zorka.instrument.db;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.ZorkaLib;
import com.jitlogic.zorka.core.integ.HttpTextEndpoint;
import com.jitlogic.zorka.core.perfmon.PerfMonLib;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.modules.DbTestModules;
import com.jitlogic.zorka.instrument.test.modules.DbTestModules.Db;
import com.jitlogic.zorka.instrument.test.modules.DbTestModules.PoolA;
import com.jitlogic.zorka.instrument.test.modules.DbTestModules.PoolB;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.management.MBeanServerBuilder;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * {@link DbMetrics} through the fixture Module {@code test/db} ({@link DbTestModules}): sharing across groups and
 * Modules, absent labels, the namespace bound, cardinality, rows, pool gauges of two libraries, and processors that
 * never throw. Prometheus text of a push output the test adds, Zabbix keys of {@link InstrumentFixture#zabbix}.
 */
public class DbMetricsUnitTest {

    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;
    private InstrumentFixture f;
    private HttpTextEndpoint endpoint;
    private Db db;
    private long errorsBefore;

    @Before
    public void setUp() {
        savedScheduler = TaskScheduler.instance();
        taskScheduler = TestTaskScheduler.instance();
        f = InstrumentFixture.builder()
            .catalog(BuiltinModules.catalog(), TestModules.db()).tracer(true)
            .modules("test/db", "metrics")
            .prop("metrics", "yes")
            .prop("prometheus", "yes")
            .prop("zorka.mbs.autoregister", "no")
            .prop("metrics.attr.exclude", "host")
            .start();
        ZorkaLib zorka = f.agent().getZorkaLib();
        zorka.registerMbs("java", new MBeanServerBuilder().newMBeanServer("test", null, null));
        PerfMonLib perfmon = f.agent().getPerfMonLib();
        Map<String, String> cattr = zorka.mapCfg("metrics.attr.set");
        endpoint = perfmon.httpTextEndpoint("/metrics", 20000, "\n");
        f.agent().getTracerLib().output(perfmon.prometheusPushOutput(zorka.mapCfg("prometheus"), cattr,
            perfmon.attrFilter(cattr, zorka.listCfg("metrics.attr.include"), zorka.listCfg("metrics.attr.exclude")),
            perfmon.sampleFilter(zorka.mapCfg("metrics.filter.include"), zorka.mapCfg("metrics.filter.exclude")),
            endpoint));
        db = f.module(Db.class);
        errorsBefore = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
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

    private List<String> scrape() {
        taskScheduler.runCycle("*");
        String text = endpoint.handle(HttpMessage.GET("/metrics")).getBodyAsString();
        List<String> lines = new ArrayList<String>();
        for (String l : text.split("\n")) {
            if (!l.isEmpty() && !l.startsWith("#")) {
                lines.add(l);
            }
        }
        return lines;
    }

    private static List<String> starting(List<String> lines, String prefix) {
        List<String> res = new ArrayList<String>();
        for (String l : lines) {
            if (l.startsWith(prefix)) {
                res.add(l);
            }
        }
        return res;
    }

    private static double value(String line) {
        return Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1));
    }

    private static Map<String, Object> rec(Object... kv) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("T", 1000000L);
        for (int i = 0; i < kv.length; i += 2) {
            rec.put((String) kv[i], kv[i + 1]);
        }
        return rec;
    }

    private static final String COUNT = "db_client_operation_duration_seconds_count";

    @Test
    public void operationsAreSharedAcrossGroupsAndModule() {
        Spy spy = db.spy;
        db.opsA.stats(spy, "T").process(rec(DbMetrics.SYSTEM, "postgresql", DbMetrics.OPERATION, "SELECT"));
        db.opsB.stats(spy, "T").process(rec(DbMetrics.SYSTEM, "postgresql", DbMetrics.OPERATION, "SELECT"));
        db.opsModule.stats(spy, "T").process(rec(DbMetrics.SYSTEM, "postgresql", DbMetrics.OPERATION, "SELECT"));
        List<String> counts = starting(scrape(), COUNT);
        assertEquals(counts.toString(), 1, counts.size());
        assertEquals(3.0, value(counts.get(0)), 0);
        assertEquals(0, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS) - errorsBefore);
        assertEquals(0, f.configErrors());
    }

    @Test
    public void missingLabelFieldsAreAbsent() {
        Map<String, Object> ok = rec(DbMetrics.SYSTEM, "mongodb", DbMetrics.OPERATION, "find");
        assertSame(ok, db.opsA.stats(db.spy, "T").process(ok));
        assertFalse("private field removed", ok.containsKey("_DB_NS_LABEL"));
        assertEquals(1L, ((Number) f.zabbix("db.client.calls[mongodb,,find]")).longValue());
        Map<String, Object> err = rec(DbMetrics.SYSTEM, "mongodb", DbMetrics.OPERATION, "find",
            ".STAGES", 1 << Spy.ON_ERROR, Spy.ERROR_TYPE, "timeout");
        db.opsA.stats(db.spy, "T").process(err);

        List<String> counts = starting(scrape(), COUNT);
        assertEquals(Arrays.asList(
            COUNT + "{db_system_name=\"mongodb\",db_operation_name=\"find\",error_type=\"timeout\"} 1",
            COUNT + "{db_system_name=\"mongodb\",db_operation_name=\"find\"} 1"),
            sorted(counts));
        assertEquals(2L, ((Number) f.zabbix("db.client.calls[mongodb,,find]")).longValue());
        assertEquals(1L, ((Number) f.zabbix("db.client.errors[mongodb,,find]")).longValue());
    }

    private static List<String> sorted(List<String> l) {
        List<String> s = new ArrayList<String>(l);
        Collections.sort(s);
        return s;
    }

    private static String chars(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append((char) ('a' + i % 26));
        }
        return sb.toString();
    }

    @Test
    public void longNamespaceIsLeftOutOfLabels() {
        String ns64 = chars(64), ns65 = chars(65);
        Map<String, Object> r65 = rec(DbMetrics.SYSTEM, "h2database", DbMetrics.NAMESPACE, ns65);
        db.opsA.stats(db.spy, "T").process(r65);
        assertEquals("caller's field kept", ns65, r65.get(DbMetrics.NAMESPACE));
        db.opsA.stats(db.spy, "T").process(rec(DbMetrics.SYSTEM, "mysql", DbMetrics.NAMESPACE, ns64));
        db.opsA.record(1000L, null, "derby", ns65, "SELECT", null, null);

        List<String> counts = starting(scrape(), COUNT);
        assertTrue(counts.toString(), counts.contains(COUNT + "{db_system_name=\"h2database\"} 1"));
        assertTrue(counts.toString(), counts.contains(COUNT + "{db_system_name=\"mysql\",db_namespace=\""
            + ns64 + "\"} 1"));
        assertTrue(counts.toString(), counts.contains(COUNT + "{db_system_name=\"derby\",db_operation_name=\"SELECT\"} 1"));
    }

    @Test
    public void distinctStatementsAddOneSeries() {
        int before = starting(scrape(), COUNT).size();
        for (int i = 0; i < 10000; i++) {
            String sql = "SELECT a, b FROM t WHERE id = " + i + " AND name = 'n" + i + "'";
            db.opsA.stats(db.spy, "T").process(rec(DbMetrics.SYSTEM, "postgresql", DbMetrics.NAMESPACE, "shop",
                DbMetrics.SERVER, "db.example.com", DbMetrics.OPERATION, DbOperations.of(sql)));
        }
        List<String> counts = starting(scrape(), COUNT);
        assertEquals(counts.toString(), before + 1, counts.size());
    }

    private static final String ROWS = "db_client_response_returned_rows_total";

    private double rows() {
        double sum = 0;
        for (String l : starting(scrape(), ROWS)) {
            sum += value(l);
        }
        return sum;
    }

    @Test
    public void rowsAreCounted() {
        db.rowsA.add("ROWS").process(rec(DbMetrics.SYSTEM, "postgresql", "ROWS", 1234));
        assertEquals(1234.0, rows(), 0);
        assertTrue(starting(scrape(), ROWS).toString(), starting(scrape(), ROWS).contains(
            ROWS + "{db_system_name=\"postgresql\"} 1234"));
        for (Map<String, Object> r : Arrays.asList(rec("ROWS", -5), rec("ROWS", "12"), rec("X", 1),
            rec("ROWS", null))) {
            assertSame(r, db.rowsB.add("ROWS").process(r));
        }
        db.rowsB.add(-1, "postgresql", null);
        assertEquals(1234.0, rows(), 0);
        db.rowsB.add(6L, "postgresql", null);
        assertEquals(1240.0, rows(), 0);
    }

    @Test
    public void throwingProcessorsReturnTheRecordUnchanged() {
        Map<String, Object> inner = rec(DbMetrics.SYSTEM, "postgresql", "ROWS", 7, "POOL", new PoolA());
        Map<String, Object> r = Collections.unmodifiableMap(inner);
        Map<String, Object> copy = new HashMap<String, Object>(inner);
        assertSame(r, db.opsA.stats(db.spy, "T").process(r));
        assertSame(r, db.rowsA.add("ROWS").process(r));
        assertSame(r, db.poolsA.trackState(db.spy, "POOL", "NAME").process(r));
        Map<String, Object> t = new ThrowingMap(inner);
        assertSame(t, db.opsA.stats(db.spy, "T").process(t));
        assertSame(t, db.rowsA.add("ROWS").process(t));
        assertSame(t, db.poolsA.trackState(db.spy, "POOL", "NAME").process(t));
        assertEquals(copy, inner);
    }

    /** A record whose every read and write throws. */
    private static class ThrowingMap extends HashMap<String, Object> {
        ThrowingMap(Map<String, Object> m) {
            super(m);
        }

        @Override
        public Object get(Object key) {
            throw new IllegalStateException("get");
        }

        @Override
        public Object put(String key, Object value) {
            throw new IllegalStateException("put");
        }

        @Override
        public boolean containsKey(Object key) {
            throw new IllegalStateException("containsKey");
        }
    }

    @Test
    public void poolGaugesOfTwoLibraries() {
        PoolA a = new PoolA();
        PoolB b = new PoolB();
        db.poolsA.track(a, "p1");
        Map<String, Object> r = rec("POOL", b, "NAME", "p2");
        db.poolsB.trackState(db.spy, "POOL", "NAME").process(r);
        List<String> text = scrape();

        assertTrue(text.toString(), text.contains("db_client_connection_count{db_client_connection_pool_name=\"p1\","
            + "db_client_connection_state=\"used\"} 3.0"));
        assertEquals(5.0, ((Number) f.zabbix("db.client.connection.count[p2,idle]")).doubleValue(), 0);
        assertEquals(3.0, ((Number) f.zabbix("db.client.connection.count[p2,used]")).doubleValue(), 0);
        assertEquals(10.0, ((Number) f.zabbix("db.client.connection.max[p1]")).doubleValue(), 0);
        assertEquals(10.0, ((Number) f.zabbix("db.client.connection.max[p2]")).doubleValue(), 0);
        assertEquals(2.0, ((Number) f.zabbix("db.client.connection.pending_requests[p2]")).doubleValue(), 0);
        assertEquals(8.0, ((Number) f.zabbix("db.client.connection.idle.max[p1]")).doubleValue(), 0);
        assertEquals(1.0, ((Number) f.zabbix("db.client.connection.idle.min[p1]")).doubleValue(), 0);
        assertNull(f.zabbix("db.client.connection.idle.max[p2]"));
        String discovery = (String) f.zabbix("db.client.connection.discovery");
        assertTrue(discovery, discovery.contains("\"{#NAME}\":\"p1\"") && discovery.contains("\"{#NAME}\":\"p2\""));
        assertEquals("{\"data\":[{\"{#NAME}\":\"p1\"}]}", f.zabbix("db.client.connection.idle.discovery"));
        assertEquals(0, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS) - errorsBefore);
        assertEquals(0, f.configErrors());
    }

    @Test
    public void poolTimeoutsAndWaitTimeAreShared() {
        db.timeoutsA.add(1, "p1");
        db.timeoutsB.add(1, "p1");
        db.waitA.record(1000L, null, "p1");
        db.waitB.record(1000L, null, "p1");
        List<String> text = scrape();
        assertEquals(Arrays.asList("db_client_connection_timeouts_total{db_client_connection_pool_name=\"p1\"} 2"),
            starting(text, "db_client_connection_timeouts_total"));
        assertEquals(Arrays.asList("db_client_connection_wait_time_seconds_count{db_client_connection_pool_name=\"p1\"} 2"),
            starting(text, "db_client_connection_wait_time_seconds_count"));
        assertEquals(2L, ((Number) f.zabbix("db.client.connection.timeouts.count[p1]")).longValue());
        assertEquals(2L, ((Number) f.zabbix("db.client.connection.wait.calls[p1]")).longValue());
        assertEquals(0, f.configErrors());
    }
}
