package com.jitlogic.zorka.instrument.sql;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;
import org.slf4j.impl.ZorkaTrapperLogger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Statistics, tags, attributes and the obsolete key of {@link SqlModule}, on records run through its chains: the
 * statistics are the metric {@code db.client.operation.duration}, read with its Zabbix family keys.
 */
public class SqlModuleUnitTest {

    private InstrumentFixture fixture;
    private final List<String> warnings = new ArrayList<String>();
    private ZorkaTrapper previous;

    @Before
    public void captureLog() {
        previous = ZorkaLoggerFactory.getInstance().swapTrapper(new ZorkaTrapper() {
            @Override
            public void trap(ZorkaLogLevel level, String tag, String msg, Throwable e, Object... args) {
                String text = ZorkaTrapperLogger.format(msg, args != null ? args : new Object[0]);
                if (level == ZorkaLogLevel.WARN && text.contains("sql.stats.mbean")) {
                    warnings.add(text);
                }
                if (previous != null) {
                    previous.trap(level, tag, msg, e, args);
                }
            }
        });
        warnings.clear(); // the swap replays the lines the old trapper held
    }

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
        ZorkaLoggerFactory.getInstance().swapTrapper(previous);
    }

    /** Starts a fixture with the tracer on and {@code sql} loaded. */
    private void start(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).modules("sql");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
    }

    /** Registers a statement definition {@code T_STMT} whose {@code DB} value is the record's DBNAME. */
    private void define(String dbSystem, SqlModule.DbValue kind) {
        Spy spy = fixture.agent().getSpyLib();
        fixture.agent().getSpyLib().add(fixture.module(SqlModule.class)
            .instrumentStmt("T_STMT", dbSystem, kind, "${DBNAME}").include(spy.byMethod("fake.Statement", "execute")));
    }

    private Map<String, Object> execute(String sql, String db) {
        return execute(sql, db, 1, null);
    }

    /** Runs a statement of {@code ms} milliseconds; with {@code error} the statement failed with it. */
    private Map<String, Object> execute(String sql, String db, long ms, Throwable error) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new Object());
        rec.put("SQL", sql);
        rec.put("DBNAME", db);
        rec.put("T", ms * 1000000L);
        if (error != null) {
            rec.put("ERR", error);
            Map<String, Object> r = fixture.run("T_STMT", rec, Spy.ON_ENTER, Spy.ON_ERROR, Spy.ON_SUBMIT);
            assertNotNull(r);
            return r;
        }
        Map<String, Object> r = fixture.run("T_STMT", rec, Spy.ON_ENTER, Spy.ON_RETURN, Spy.ON_SUBMIT);
        assertNotNull(r);
        return r;
    }

    // statistics

    @Test
    public void callsGoIntoTheDbClientMetricByDatabase() {
        start();
        define("postgresql", SqlModule.DbValue.NAME);
        execute("SELECT 1", "db1");
        execute("SELECT 2", "db1");
        execute("SELECT 3", "db2");

        assertEquals(3L, fixture.zabbix("db.client.calls[]"));
        assertEquals(3L, fixture.zabbix("db.client.calls[postgresql]"));
        assertEquals(2L, fixture.zabbix("db.client.calls[postgresql,db1]"));
        assertEquals(1L, fixture.zabbix("db.client.calls[postgresql,db2]"));
        assertEquals(0L, fixture.zabbix("db.client.calls[mysql]"));
        String discovery = (String) fixture.zabbix("db.client.discovery");
        assertTrue(discovery, discovery.contains("postgresql") && discovery.contains("db1") && discovery.contains("db2"));
    }

    @Test
    public void failedCallsCountAsErrorsWithTheExceptionClass() {
        start();
        define("postgresql", SqlModule.DbValue.NAME);
        execute("SELECT 1", "db1");
        Map<String, Object> r = execute("SELECT 2", "db1", 2, new IllegalStateException("boom"));

        assertEquals("java.lang.IllegalStateException", r.get(Spy.ERROR_TYPE));
        assertEquals(2L, fixture.zabbix("db.client.calls[postgresql,db1]"));
        assertEquals(1L, fixture.zabbix("db.client.errors[postgresql]"));
        assertEquals(0L, fixture.zabbix("db.client.errors[mysql]"));
    }

    @Test
    public void tagsGoIntoTheTagMetric() {
        start("sql.tags", "yes", "sql.tags.1.sql", "^SELECT.*", "sql.tags.1", "SELECT");
        define("postgresql", SqlModule.DbValue.NAME);
        execute("SELECT * FROM t", "db1");
        execute("UPDATE t SET a = 1", "db1");

        assertEquals(1L, fixture.zabbix("zorka.tag.calls[sql,SELECT]"));
        assertEquals(1L, fixture.zabbix("zorka.tag.calls[sql,OTHER]"));
        assertEquals(2L, fixture.zabbix("zorka.tag.calls[sql]"));
        assertEquals(2L, fixture.zabbix("db.client.calls[]"));
    }

    @Test
    public void noTagMetricWithoutTags() {
        start();
        define("postgresql", SqlModule.DbValue.NAME);
        execute("SELECT 1", "db1");
        assertNull(fixture.agent().getZabbixKeyRegistry().lookup("zorka.tag.calls"));
    }

    @Test
    public void statsOffKeepsAttributesAndDeclaresNothing() {
        start("sql.stats", "no");
        define("postgresql", SqlModule.DbValue.NAME);
        execute("SELECT 1", "db1");

        assertEquals("SELECT 1", fixture.traceAttrs().get("db.query.text"));
        assertEquals("db1", fixture.traceAttrs().get("db.namespace"));
        assertNull(fixture.agent().getZabbixKeyRegistry().lookup("db.client.calls"));
    }

    @Test
    public void metricsWorkWithTracingOff() {
        fixture = InstrumentFixture.builder().tracer(false).modules("sql").start();
        define("postgresql", SqlModule.DbValue.NAME);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new Object());
        rec.put("SQL", "SELECT 1");
        rec.put("DBNAME", "db1");
        rec.put("T", 1000000L);
        assertNotNull(fixture.run("T_STMT", rec, Spy.ON_ENTER, Spy.ON_RETURN, Spy.ON_SUBMIT));
        assertEquals(1L, fixture.zabbix("db.client.calls[postgresql,db1]"));
    }

    @Test
    public void longDatabaseNamesAreAttributesButNotLabels() {
        start();
        define("postgresql", SqlModule.DbValue.NAME);
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 65; i++) {
            longName.append('d');
        }
        execute("SELECT 1", longName.toString());
        assertEquals(longName.toString(), fixture.traceAttrs().get("db.namespace"));
        execute("SELECT 1", "d");

        assertEquals(2L, fixture.zabbix("db.client.calls[postgresql]"));
        assertEquals(1L, fixture.zabbix("db.client.calls[postgresql,d]"));
        assertFalse(((String) fixture.zabbix("db.client.discovery")).contains(longName));
    }

    // keys

    @Test
    public void noSqlZabbixKeyIsRegisteredAndTheMbeanKeyIsObsolete() {
        start("sql.stats.mbean", "zorka:type=ZorkaStats,name=SqlStats");

        assertEquals(warnings.toString(), 1, warnings.size());
        assertEquals("Configuration key 'sql.stats.mbean' is obsolete and ignored: "
            + "SQL statistics are the metric db.client.operation.duration, read with the Zabbix keys db.client.*",
            warnings.get(0));
        for (String name : fixture.agent().getZabbixKeyRegistry().names()) {
            assertFalse(name, name.startsWith("sql."));
        }
    }

    @Test
    public void unsetMbeanKeyDrawsNoWarning() {
        start();
        assertEquals(warnings.toString(), 0, warnings.size());
    }

    // attributes by kind of the DB value

    @Test
    public void urlKindParsesTheUrlAndNeverRecordsIt() {
        start();
        define("postgresql", SqlModule.DbValue.URL);
        execute("SELECT 1", "jdbc:postgresql://scott:tiger@pg.example.com:5433/shop?password=secret");

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("db", a.get("component"));
        assertEquals("SELECT 1", a.get("db.query.text"));
        assertEquals("postgresql", a.get("db.system.name"));
        assertEquals("pg.example.com", a.get("server.address"));
        assertEquals("5433", String.valueOf(a.get("server.port")));
        assertEquals("shop", a.get("db.namespace"));
        for (Object v : a.values()) {
            assertFalse(String.valueOf(v), String.valueOf(v).contains("jdbc:") || String.valueOf(v).contains("tiger"));
        }
        assertEquals(1L, fixture.zabbix("db.client.calls[postgresql,shop]"));
    }

    @Test
    public void unparseableUrlGivesOnlyTheSystem() {
        start();
        define("h2database", SqlModule.DbValue.URL);
        execute("SELECT 1", "not a url");

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("h2database", a.get("db.system.name"));
        assertNull(a.get("server.address"));
        assertNull(a.get("server.port"));
        assertNull(a.get("db.namespace"));
        assertEquals(1L, fixture.zabbix("db.client.calls[h2database]"));
        assertEquals(0L, fixture.zabbix("db.client.calls[h2database,not a url]"));
    }

    @Test
    public void nameKindIsTheNamespace() {
        start();
        define("mysql", SqlModule.DbValue.NAME);
        execute("SELECT 1", "shop");

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("mysql", a.get("db.system.name"));
        assertEquals("shop", a.get("db.namespace"));
        assertNull(a.get("server.address"));
    }

    @Test
    public void poolKindIsThePoolName() {
        start();
        define("other_sql", SqlModule.DbValue.POOL);
        execute("SELECT 1", "jdbc/shopDS");

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("other_sql", a.get("db.system.name"));
        assertEquals("jdbc/shopDS", a.get("db.client.connection.pool.name"));
        assertNull(a.get("db.namespace"));
        assertEquals(1L, fixture.zabbix("db.client.calls[other_sql]"));
        assertEquals("no namespace label", 0L, fixture.zabbix("db.client.calls[other_sql,jdbc/shopDS]"));
    }

    @Test
    public void noneKindHasOnlyTheSystem() {
        start();
        define("ibm.db2", SqlModule.DbValue.NONE);
        execute("SELECT 1", "ignored");

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("ibm.db2", a.get("db.system.name"));
        assertNull(a.get("db.namespace"));
        assertNull(a.get("server.address"));
        assertNull(a.get("db.client.connection.pool.name"));
    }

    @Test
    public void unknownSystemComesFromTheUrlPerCall() {
        start();
        define(null, SqlModule.DbValue.URL);
        execute("SELECT 1", "jdbc:jtds:sqlserver://sql.example.com:1433/master;instance=X");
        assertEquals("microsoft.sql_server", fixture.traceAttrs().get("db.system.name"));
        execute("SELECT 1", "jdbc:jtds:sybase://syb.example.com:5000/pubs");
        assertEquals("sap.ase", fixture.traceAttrs().get("db.system.name"));
        execute("SELECT 1", "jdbc:frob://frob.example.com/stock");
        assertEquals("other_sql", fixture.traceAttrs().get("db.system.name"));

        assertEquals(1L, fixture.zabbix("db.client.calls[microsoft.sql_server,master]"));
        assertEquals(1L, fixture.zabbix("db.client.calls[sap.ase,pubs]"));
        assertEquals(1L, fixture.zabbix("db.client.calls[other_sql,stock]"));
    }

    @Test
    public void metricIsDeclaredOnceForAllDriversAndLdap() {
        fixture = InstrumentFixture.builder().tracer(true).modules("sql", "ldap").start();
        assertNotNull(fixture.agent().getZabbixKeyRegistry().lookup("db.client.calls"));
        define("postgresql", SqlModule.DbValue.NAME);
        execute("SELECT 1", "shop");
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("BASE", "dc=example,dc=com");
        rec.put("FILTER", "(cn=ann)");
        rec.put("T", 1000000L);
        assertNotNull(fixture.run("LDAP_SEARCH", rec, Spy.ON_ENTER, Spy.ON_RETURN, Spy.ON_SUBMIT));
        assertEquals(2L, fixture.zabbix("db.client.calls[]"));
        assertEquals(1L, fixture.zabbix("db.client.calls[postgresql]"));
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap]"));
        try {
            fixture.zabbix("sql.calls[stats,ALL]");
            fail("sql.calls must be gone");
        } catch (IllegalStateException expected) {
            // the key is not registered
        }
    }
}
