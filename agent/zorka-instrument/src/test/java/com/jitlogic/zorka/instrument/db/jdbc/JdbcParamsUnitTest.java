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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.db.jdbc;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.BuiltinModules;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;

/** Bind values on JDBC Spans ({@code sql.params}). */
public class JdbcParamsUnitTest extends JdbcDispatchBase {

    private static final String SQL = "UPDATE t SET a = ? WHERE b = ?";

    private Object connection;

    private void startWithParams() {
        start(BuiltinModules.catalog(), "sql.params", "yes");
        connection = params("connect", source("pool", URL));
    }

    private Object params(String method, Object... args) {
        return app.call(PACKAGE + "ParamsScenarios", method, args);
    }

    private void set(Object statement, String method, Object key, Class<?> type, Object value) {
        params("set", statement, method, key, type, value);
    }

    /** @return the parameter attributes of a Span by key */
    private Map<String, Object> values(TraceRecord r) {
        Map<String, Object> ret = new TreeMap<String, Object>();
        if (r.getAttrs() != null) {
            for (Map.Entry<Integer, Object> e : r.getAttrs().entrySet()) {
                String name = f.symbols().symbolName(e.getKey());
                if (name.startsWith("db.query.parameter.")) {
                    ret.put(name.substring("db.query.parameter.".length()), e.getValue());
                }
            }
        }
        return ret;
    }

    /** @return the parameter attributes of the one Span since the last call */
    private String values() {
        assertEquals(describe(), 1, out.size());
        String ret = values(out.get(0)).toString();
        out.clear();
        return ret;
    }

    @Test
    public void valuesSetOnAStatementAreOnItsSpan() {
        startWithParams();
        Object statement = params("prepare", connection, SQL);
        set(statement, "setString", 1, String.class, "a");
        set(statement, "setInt", 2, int.class, 7);
        set(statement, "setNull", 3, int.class, java.sql.Types.VARCHAR);
        assertEquals(3, params("execute", statement));
        assertEquals("{0=a, 1=7, 2=null}", values());

        // they stay until they are changed or cleared
        set(statement, "setString", 1, String.class, "b");
        params("execute", statement);
        assertEquals("{0=b, 1=7, 2=null}", values());

        params("clearParameters", statement);
        params("execute", statement);
        assertEquals("{}", values());
        assertNoSpyErrors();
    }

    @Test
    public void everySetterRecordsItsValue() {
        startWithParams();
        Object[][] setters = {
            {"setString", String.class, "s"}, {"setNString", String.class, "n"}, {"setInt", int.class, 1},
            {"setLong", long.class, 2L}, {"setShort", short.class, (short) 3}, {"setByte", byte.class, (byte) 4},
            {"setBoolean", boolean.class, true}, {"setDouble", double.class, 1.5d}, {"setFloat", float.class, 2.5f},
            {"setBigDecimal", java.math.BigDecimal.class, new java.math.BigDecimal("12.30")},
            {"setDate", java.sql.Date.class, java.sql.Date.valueOf("2020-01-02")},
            {"setTime", java.sql.Time.class, java.sql.Time.valueOf("03:04:05")},
            {"setTimestamp", java.sql.Timestamp.class, java.sql.Timestamp.valueOf("2020-01-02 03:04:05.6")},
            {"setObject", Object.class, "o"},
        };
        Object statement = params("prepare", connection, SQL);
        Object call = params("prepareCall", connection, "{call p(?)}");
        List<String> expected = new ArrayList<String>();
        for (int i = 0; i < setters.length; i++) {
            set(statement, (String) setters[i][0], i + 1, (Class<?>) setters[i][1], setters[i][2]);
            set(call, (String) setters[i][0], "p" + i, (Class<?>) setters[i][1], setters[i][2]);
            expected.add(String.valueOf(setters[i][2]));
        }
        set(call, "setNull", "nil", int.class, java.sql.Types.VARCHAR);
        set(call, "setString", 20, String.class, "indexed");

        params("execute", statement);
        assertEquals(describe(), 1, out.size());
        Map<String, Object> got = values(out.get(0));
        for (int i = 0; i < setters.length; i++) {
            assertEquals((String) setters[i][0], expected.get(i), got.get(String.valueOf(i)));
        }
        assertEquals(setters.length, got.size());
        out.clear();

        params("execute", call);
        assertEquals(describe(), 1, out.size());
        got = values(out.get(0));
        for (int i = 0; i < setters.length; i++) {
            assertEquals((String) setters[i][0], expected.get(i), got.get("p" + i));
        }
        assertEquals("null", got.get("nil"));
        assertEquals("indexed", got.get("19"));
        assertEquals(setters.length + 2, got.size());
        assertNoSpyErrors();
    }

    @Test
    public void throughAPoolTheValuesAreThoseOfTheApplicationsStatement() {
        startWithParams();
        Object statement = params("prepare", connection, SQL);
        set(statement, "setString", 1, String.class, "a");
        params("execute", statement);
        assertEquals("{0=a}", values());
        assertEquals("[setString 1 a]", params("got", statement).toString());

        // the driver's statement got the value from the pool's setter, and recorded nothing of its own
        params("execute", params("driverOf", statement));
        assertEquals("{}", values());
        assertNoSpyErrors();
    }

    @Test
    public void valuesAreCutBoundedAndNeverAskedForTheirText() {
        startWithParams();
        Object statement = params("prepare", connection, SQL);
        StringBuilder longValue = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            longValue.append('x');
        }
        Object hostile = new Object() {
            @Override
            public String toString() {
                throw new AssertionError("toString() of a bound object");
            }
        };
        set(statement, "setString", 1, String.class, longValue.toString());
        set(statement, "setObject", 2, Object.class, hostile);
        for (int i = 3; i <= 33; i++) {
            set(statement, "setInt", i, int.class, i);
        }
        assertEquals(3, params("execute", statement));

        assertEquals(describe(), 1, out.size());
        Map<String, Object> got = values(out.get(0));
        assertEquals(32, got.size());
        assertEquals(longValue.substring(0, 256), got.get("0"));
        assertEquals("[" + hostile.getClass().getName() + "]", got.get("1"));
        assertEquals("32", got.get("31"));
        assertEquals(null, got.get("32"));
        assertNoSpyErrors();
    }

    @Test
    public void otherSettersAndOverloadsRecordNothing() {
        startWithParams();
        Object statement = params("prepare", connection, SQL);
        params("others", statement, new java.util.Date());
        params("execute", statement);
        assertEquals("{}", values());
        assertNoSpyErrors();
    }

    @Test
    public void batchAndTransactionSpansCarryNoValues() {
        startWithParams();
        Object statement = params("prepare", connection, SQL);
        set(statement, "setString", 1, String.class, "a");
        params("addBatch", statement);
        set(statement, "setString", 1, String.class, "b");
        params("addBatch", statement);
        // bound after the last addBatch: not part of the batch
        set(statement, "setString", 1, String.class, "c");
        params("executeBatch", statement);
        assertEquals("{}", values());

        set(statement, "setString", 2, String.class, "d");
        params("execute", statement);
        assertEquals("addBatch cleared what was bound before it", "{0=c, 1=d}", values());

        params("commit", connection);
        assertEquals("{}", values());
        params("rollback", connection);
        assertEquals("ROLLBACK", attr("db.operation.name"));
        assertEquals("{}", values());
        assertNoSpyErrors();
    }

    @Test
    public void withoutSqlParamsNothingIsRecorded() {
        start(BuiltinModules.catalog());
        connection = params("connect", source("pool", URL));
        Object statement = params("prepare", connection, SQL);
        set(statement, "setString", 1, String.class, "a");
        params("execute", statement);
        assertEquals("{}", values());
    }
}
