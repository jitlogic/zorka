package com.jitlogic.zorka.instrument.db.jdbc;

import com.jitlogic.zorka.instrument.BuiltinModules;
import org.junit.Before;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static java.util.Arrays.asList;
import static org.junit.Assert.assertEquals;

/**
 * Bind values and returned rows of statements shaped like sqlite-jdbc's, whose setters and {@code next} are declared
 * in classes that implement no {@code java.sql} interface: with no pool around them, and behind one.
 */
public class JdbcSqliteParamsRowsUnitTest extends JdbcDispatchBase {

    /** The setters the agent hooks by name in sqlite-jdbc ({@code JDBC_PARAM_SET}) and the value each is given. */
    private static final Object[][] SETTERS = {
        {"setString", String.class, "s"}, {"setInt", int.class, 1},
        {"setLong", long.class, 2L}, {"setShort", short.class, (short) 3}, {"setByte", byte.class, (byte) 4},
        {"setBoolean", boolean.class, true}, {"setDouble", double.class, 1.5d}, {"setFloat", float.class, 2.5f},
        {"setBigDecimal", java.math.BigDecimal.class, new java.math.BigDecimal("12.30")},
        {"setDate", java.sql.Date.class, java.sql.Date.valueOf("2020-01-02")},
        {"setTime", java.sql.Time.class, java.sql.Time.valueOf("03:04:05")},
        {"setTimestamp", java.sql.Timestamp.class, java.sql.Timestamp.valueOf("2020-01-02 03:04:05.6")},
        {"setObject", Object.class, "o"},
    };

    @Before
    public void startAgent() {
        start(BuiltinModules.catalog(), "sql.params", "yes", "jdbc.rows.instrument", "yes");
    }

    @Override
    protected String[] prefixes() {
        return new String[]{PACKAGE, "org.sqlite."};
    }

    private Object sqlite(String method, Object... args) {
        return app.call(PACKAGE + "SqliteScenarios", method, args);
    }

    private Object params(String method, Object... args) {
        return app.call(PACKAGE + "ParamsScenarios", method, args);
    }

    private void set(Object statement, String method, Object key, Class<?> type, Object value) {
        params("set", statement, method, key, type, value);
    }

    private void setAll(Object statement) {
        for (int i = 0; i < SETTERS.length; i++) {
            set(statement, (String) SETTERS[i][0], i + 1, (Class<?>) SETTERS[i][1], SETTERS[i][2]);
        }
    }

    private Object rows(String method, Object... args) {
        return app.call(PACKAGE + "RowsScenarios", method, args);
    }

    /** @return the rows counter; the statements have no connection, so their database is not known */
    private long counted() {
        return ((Number) f.zabbix("db.client.returned_rows.count[other_sql,]")).longValue();
    }

    /** @return the value expected of each setter's parameter, by name of the setter */
    private static Map<String, Object> allValues() {
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        for (int i = 0; i < SETTERS.length; i++) {
            ret.put((String) SETTERS[i][0], String.valueOf(SETTERS[i][2]));
        }
        return ret;
    }

    /** @return the values on the one Span since the last call, by 0-based index of the parameter */
    private Map<String, Object> byParameter() {
        assertEquals(describe(), 1, out.size());
        Map<String, Object> ret = values(out.get(0));
        out.clear();
        return ret;
    }

    /** @return the values of {@code byIndex}, re-keyed by the name of the setter that bound each */
    private Map<String, Object> named(Map<String, Object> byIndex) {
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        for (int i = 0; i < SETTERS.length; i++) {
            ret.put((String) SETTERS[i][0], byIndex.get(String.valueOf(i)));
        }
        return ret;
    }

    @Test
    public void everySetterRecordsItsValueWithoutAPool() {
        Object statement = sqlite("prepared", 0);
        setAll(statement);
        params("execute", statement);
        Map<String, Object> got = byParameter();
        assertEquals(allValues(), named(got));
        assertEquals(SETTERS.length, got.size());
        assertNoSpyErrors();
    }

    @Test
    public void setNullClearParametersAndAddBatchWithoutAPool() {
        Object statement = sqlite("prepared", 0);
        set(statement, "setString", 1, String.class, "a");
        set(statement, "setNull", 2, int.class, java.sql.Types.VARCHAR);
        params("execute", statement);
        assertEquals("{0=a, 1=null}", byParameter().toString());

        params("clearParameters", statement);
        params("execute", statement);
        assertEquals("{}", byParameter().toString());

        set(statement, "setString", 1, String.class, "b");
        params("addBatch", statement);
        params("executeBatch", statement);
        assertEquals("{}", byParameter().toString());
        set(statement, "setString", 2, String.class, "c");
        params("execute", statement);
        assertEquals("addBatch cleared what was bound before it", "{1=c}", byParameter().toString());
        assertNoSpyErrors();
    }

    @Test
    public void behindAPoolTheValuesAreThoseOfThePoolsStatement() {
        Object driver = sqlite("prepared", 0);
        Object statement = sqlite("pooled", driver);
        setAll(statement);
        params("execute", statement);
        assertEquals(allValues(), named(byParameter()));

        // the driver's statement got the values from the pool's setters, and recorded nothing of its own
        params("execute", driver);
        assertEquals("{}", byParameter().toString());
        assertNoSpyErrors();
    }

    @Test
    public void allRowsAreCountedWithoutAPool() {
        Object statement = sqlite("prepared", 5);
        Object rs = rows("query", statement, null);
        assertEquals(5, rows("read", rs, Integer.MAX_VALUE));
        rows("close", rs);
        assertEquals(describe(), asList((Object) 5L), fetched());
        assertEquals(5L, counted());
        assertNoSpyErrors();
    }

    @Test
    public void rowsReadBeforeACloseAreCountedWithoutAPool() {
        Object rs = rows("query", sqlite("prepared", 5), null);
        assertEquals(2, rows("read", rs, 2));
        rows("close", rs);
        assertEquals(describe(), asList((Object) 2L), fetched());
        assertEquals(2L, counted());
        assertNoSpyErrors();
    }

    @Test
    public void executeThenGetResultSetIsCountedWithoutAPool() {
        Object rs = rows("executeThenGet", sqlite("prepared", 3), null);
        rows("read", rs, Integer.MAX_VALUE);
        assertEquals(describe(), asList((Object) 3L), fetched());
        assertEquals(3L, counted());
        assertNoSpyErrors();
    }

    /** The statement has one result set, which the driver closes when the next execution begins. */
    @Test
    public void eachExecutionOfAStatementIsOneFetch() {
        Object statement = sqlite("prepared", 4);
        rows("read", rows("query", statement, null), 1);
        rows("read", rows("query", statement, null), Integer.MAX_VALUE);
        assertEquals(describe(), asList((Object) 1L, 4L), fetched());
        assertEquals(5L, counted());
        assertNoSpyErrors();
    }

    @Test
    public void behindAPoolTheRowsAreCountedOnce() {
        Object statement = sqlite("pooled", sqlite("prepared", 5));
        Object rs = rows("query", statement, null);
        rows("read", rs, Integer.MAX_VALUE);
        rows("close", rs);
        rs = rows("query", statement, null);
        rows("read", rs, 2);
        rows("close", rs);
        rows("read", rows("executeThenGet", statement, null), Integer.MAX_VALUE);
        assertEquals(describe(), asList((Object) 5L, 2L, 5L), fetched());
        assertEquals(12L, counted());
        assertNoSpyErrors();
    }
}
