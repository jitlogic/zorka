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
package com.jitlogic.zorka.instrument.db.jdbc;

import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.db.DbParams;
import com.jitlogic.zorka.instrument.db.WeakIdentityMap;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Bind values on JDBC Spans ({@code sql.params=yes}), group {@code jdbc}: the setters of a statement are recorded and
 * the values are copied to the Span of its execution. The Probes share the re-entry guard {@code jdbc.params}, so
 * that only the outermost statement records, the one the Span is made for. Values are recorded on return: a setter
 * that threw bound nothing. {@code addBatch} drops them, so a batch carries none. Which values there are, their
 * format and their limits are {@link DbParams}'.
 */
final class JdbcParamsProbes {

    private static final String GUARD = "jdbc.params";

    private static final String PREPARED = "java.sql.PreparedStatement";
    private static final String CALLABLE = "java.sql.CallableStatement";
    /**
     * sqlite-jdbc declares its setters (all but {@code setNString}), {@code clearParameters} and {@code addBatch} in
     * this class, which does not name {@code PreparedStatement}, only its subclass does: hooked by name, or a
     * statement without a pool around it records no value.
     */
    private static final String SQLITE_PREPARED = "org.sqlite.jdbc3.JDBC3PreparedStatement";

    /** Setters and the type of their value argument. No pattern: {@code setFetchSize} and its like must not match. */
    private static final String[][] SETTERS = {
        {"setString", "java.lang.String"}, {"setNString", "java.lang.String"}, {"setInt", "int"}, {"setLong", "long"},
        {"setShort", "short"}, {"setByte", "byte"}, {"setBoolean", "boolean"}, {"setDouble", "double"},
        {"setFloat", "float"}, {"setBigDecimal", "java.math.BigDecimal"}, {"setDate", "java.sql.Date"},
        {"setTime", "java.sql.Time"}, {"setTimestamp", "java.sql.Timestamp"}, {"setObject", "java.lang.Object"}
    };

    private final Spy spy;
    private final Tracer tracer;
    private final WeakIdentityMap<DbParams.Values> values =
        new WeakIdentityMap<DbParams.Values>(JdbcStatements.MAX_ENTRIES);

    /** Registers the Probes and appends to {@code spanEnter} the processor that copies the values to a Span. */
    JdbcParamsProbes(ModuleContext ctx, ProbeGroup group, List<SpyProcessor> spanEnter) {
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();

        List<SpyMatcher> setters = new ArrayList<SpyMatcher>();
        for (String[] s : SETTERS) {
            setters.add(method(PREPARED, s[0], "int", s[1]));
            setters.add(method(CALLABLE, s[0], "java.lang.String", s[1]));
            if (!"setNString".equals(s[0])) {
                setters.add(sqliteMethod(s[0], "int", s[1]));
            }
        }
        group.add(
            probe("JDBC_PARAM_SET", this::set, spy.fetchArg("THIS", 0), spy.fetchArg("KEY", 1),
                spy.fetchArg("VALUE", 2))
                .include(setters.toArray(new SpyMatcher[0])),
            probe("JDBC_PARAM_NULL", this::setNull, spy.fetchArg("THIS", 0), spy.fetchArg("KEY", 1))
                .include(method(PREPARED, "setNull", "int", "int"),
                    method(CALLABLE, "setNull", "java.lang.String", "int"),
                    sqliteMethod("setNull", "int", "int")),
            probe("JDBC_PARAM_CLEAR", this::clear, spy.fetchArg("THIS", 0))
                .include(method(PREPARED, "clearParameters"), method(PREPARED, "addBatch"),
                    sqliteMethod("clearParameters"), sqliteMethod("addBatch")));

        spanEnter.add(this::copy);
    }

    private SpyMatcher method(String iface, String name, String... types) {
        return spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, iface, name, null, exactly(types));
    }

    /** {@link #method} of {@link #SQLITE_PREPARED}, by its name. */
    private SpyMatcher sqliteMethod(String name, String... types) {
        return spy.byMethod(Spy.AC_PUBLIC, SQLITE_PREPARED, name, null, exactly(types));
    }

    /** Exactly these argument types: without the end marker the list would be a prefix. */
    private static String[] exactly(String[] types) {
        String[] args = new String[types.length + 1];
        System.arraycopy(types, 0, args, 0, types.length);
        args[types.length] = Spy.SM_NOARGS;
        return args;
    }

    private SpyDefinition probe(String name, SpyProcessor done, SpyDefArg... fetch) {
        return spy.instrument(name).guard(GUARD).onEnter(fetch).onReturn(done);
    }

    private Map<String, Object> set(Map<String, Object> rec) {
        bind(rec, rec.get("VALUE"));
        return rec;
    }

    private Map<String, Object> setNull(Map<String, Object> rec) {
        bind(rec, null);
        return rec;
    }

    private void bind(Map<String, Object> rec, Object value) {
        Object statement = rec.get("THIS");
        Object key = rec.get("KEY");
        if (statement == null || !(key instanceof Integer || key instanceof String)) {
            return;
        }
        DbParams.Values bound = values.get(statement);
        if (bound == null) {
            bound = new DbParams.Values();
            values.put(statement, bound);
        }
        if (key instanceof Integer) {
            bound.set((Integer) key - 1, value);
        } else {
            bound.set((String) key, value);
        }
    }

    private Map<String, Object> clear(Map<String, Object> rec) {
        DbParams.Values bound = values.get(rec.get("THIS"));
        if (bound != null) {
            bound.clear();
        }
        return rec;
    }

    /** On ENTER of a Span: not on a commit or rollback, nor on a batch. */
    private Map<String, Object> copy(Map<String, Object> rec) {
        Object statement = rec.get("STMT");
        if (rec.get("JDBC_TX") != null
            || statement instanceof StatementInfo && ((StatementInfo) statement).batchCount() > 0) {
            return rec;
        }
        DbParams.Values bound = values.get(rec.get("THIS"));
        if (bound != null) {
            bound.forEach(tracer::newAttr);
        }
        return rec;
    }
}
