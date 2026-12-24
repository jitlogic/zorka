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

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.test.support.CatalogRuns;
import com.jitlogic.zorka.instrument.test.support.FaultKit;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The processors of {@code sql.params} and {@code jdbc.rows} under faults. */
public class JdbcRowsParamsFaultUnitTest extends JdbcDispatchBase {

    private static final int ALL = Integer.MAX_VALUE;

    /** Whether the faulty processors return null after their work; else they throw instead of it. */
    private static volatile boolean returnNull;

    /**
     * The one ENTER extension that is faulted ({@code enter0}, {@code enter1}), the others work: a record one of them
     * drops never reaches the RETURN extension. Empty for none, null for all.
     */
    private static volatile String faultyEnter;

    /** What was faulted: the Probes' names, and the extension processors by list and position. */
    private static final Set<String> FAULTED = Collections.synchronizedSet(new LinkedHashSet<String>());

    private static SpyProcessor faulty(String what, SpyProcessor p) {
        return rec -> {
            if (what.startsWith("enter") && faultyEnter != null && !faultyEnter.equals(what)) {
                return p.process(rec);
            }
            FAULTED.add(what);
            if (returnNull) {
                p.process(rec);
                return null;
            }
            throw new IllegalStateException("injected fault");
        };
    }

    private static List<SpyProcessor> faulty(String list, List<SpyProcessor> extensions) {
        List<SpyProcessor> ret = new ArrayList<SpyProcessor>();
        for (SpyProcessor p : extensions) {
            ret.add(faulty(list + ret.size(), p));
        }
        return ret;
    }

    /** @return the group, which registers every definition with faulty processors */
    private static ProbeGroup faulty(ProbeGroup group) {
        return (ProbeGroup) Proxy.newProxyInstance(ProbeGroup.class.getClassLoader(), new Class<?>[]{ProbeGroup.class},
            (proxy, method, args) -> {
                if ("add".equals(method.getName())) {
                    for (SpyDefinition d : (SpyDefinition[]) args[0]) {
                        com.jitlogic.zorka.core.spy.SpyDefinition core = (com.jitlogic.zorka.core.spy.SpyDefinition) d;
                        group.add(core.mapProcessors(p -> faulty(core.getName(), p)));
                    }
                    return null;
                }
                try {
                    return method.invoke(group, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            });
    }

    /** JDBC whose params and rows Probes and extension processors fail; the Probes of {@code jdbc} itself do not. */
    public static class FaultyModule extends AgentModule {

        public FaultyModule(ModuleContext ctx) {
            super(ctx);
            JdbcStatements statements = new JdbcStatements(ctx.dyn(), 1000);
            List<SpyProcessor> spanEnter = new ArrayList<SpyProcessor>();
            List<SpyProcessor> executeReturn = new ArrayList<SpyProcessor>();
            ProbeGroup group = ctx.group("jdbc");
            new JdbcParamsProbes(ctx, faulty(group), spanEnter);
            new JdbcRowsProbes(ctx, faulty(ctx.optionalGroup("jdbc.rows")), statements, spanEnter, executeReturn);
            new JdbcProbes(ctx, group, statements, faulty("enter", spanEnter), faulty("return", executeReturn), null);
        }
    }

    private static final ModuleCatalog FAULTY = ModuleCatalog.of(
        ModuleCatalog.entry("jdbc", FaultyModule.class.getName(), ctx -> new FaultyModule(ctx), "java.sql."),
        ModuleCatalog.entry("tracer", TracerModule.class.getName(), ctx -> new TracerModule(ctx)));

    @Test
    public void noProcessorThrowsOnAnUnusableValue() {
        List<CatalogRuns.Run> runs = new ArrayList<CatalogRuns.Run>();
        for (CatalogRuns.Run r : CatalogRuns.builtin()) {
            if ("jdbc".equals(r.entry().id())) {
                runs.add(r);
            }
        }
        FaultKit.Report report = FaultKit.run(BuiltinModules.catalog(), runs);

        assertEquals(report.sites().toString(), Collections.emptyList(), report.failures());
        for (String ran : new String[]{"JDBC_PARAM_SET RETURN", "JDBC_PARAM_NULL RETURN", "JDBC_PARAM_CLEAR RETURN",
            "JDBC_ROWS_OPEN RETURN", "JDBC_ROWS_NEXT RETURN", "JDBC_ROWS_CLOSE ENTER", "JDBC_EXEC ENTER",
            "JDBC_EXEC RETURN"}) {
            assertTrue(ran, report.ran().contains(ran + " ENTER>RETURN>SUBMIT HostileObject"));
        }
    }

    @Test
    public void throwingProcessorsChangeNoCall() {
        assertCallsUnchanged(false);
        assertFaulted("enter0", "enter1", "return0");
    }

    @Test
    public void processorsReturningNullChangeNoCall() {
        assertCallsUnchanged(true);
        assertFaulted("enter0");
    }

    @Test
    public void aReturnExtensionReturningNullChangesNoCall() {
        faultyEnter = "";
        assertCallsUnchanged(true);
        assertFaulted("return0");
    }

    @Test
    public void theSecondEnterExtensionReturningNullChangesNoCall() {
        faultyEnter = "enter1";
        assertCallsUnchanged(true);
        assertFaulted("enter1");
        assertTrue("only enter1 is faulted, and a record it drops has no RETURN: " + FAULTED,
            !FAULTED.contains("enter0") && !FAULTED.contains("return0"));
        assertNoSpyErrors();
    }

    private Object params(String method, Object... args) {
        return app.call(PACKAGE + "ParamsScenarios", method, args);
    }

    private Object rows(String method, Object... args) {
        return app.call(PACKAGE + "RowsScenarios", method, args);
    }

    @Before
    public void reset() {
        faultyEnter = null;
        FAULTED.clear();
    }

    private static void assertFaulted(String... what) {
        for (String w : what) {
            assertTrue(w + " in " + FAULTED, FAULTED.contains(w));
        }
    }

    private void assertCallsUnchanged(boolean dropRecord) {
        returnNull = dropRecord;
        start(FAULTY, "jdbc.rows.instrument", "yes");
        Object source = source("pool", URL);
        Object connection = scenario("connection", source);
        rows("rows", source, connection, 2);
        Object statement = params("prepare", connection, "UPDATE t SET a = ?");

        params("set", statement, "setString", 1, String.class, "a");
        params("set", statement, "setNull", 2, int.class, 12);
        params("clearParameters", statement);
        params("addBatch", statement);
        assertArrayEquals(new int[]{3}, (int[]) params("executeBatch", statement));
        assertEquals(3, params("execute", statement));
        assertEquals("[setString 1 a, setNull 2 12, clearParameters]", params("got", statement).toString());

        Object rs = rows("query", statement, null);
        assertEquals(2, rows("read", rs, ALL));
        rows("close", rs);
        rs = rows("executeThenGet", statement, null);
        assertEquals(true, rows("next", rs));
        assertEquals(true, rows("next", rs));
        assertEquals(false, rows("next", rs));
        rows("close", rs);
        rows("close", statement);

        Object open = rows("query", params("prepare", connection, "SELECT 1"), null);
        SQLException failure = new SQLException("x", "1");
        scenario("fail", source, failure);
        assertFails(failure, () -> params("set", statement, "setString", 1, String.class, "b"));
        assertFails(failure, () -> params("execute", statement));
        assertFails(failure, () -> rows("query", statement, null));
        assertFails(failure, () -> rows("executeThenGet", statement, null));
        assertFails(failure, () -> rows("next", open));
        assertFails(failure, () -> rows("close", open));

        assertFaulted("JDBC_PARAM_SET", "JDBC_PARAM_NULL", "JDBC_PARAM_CLEAR", "JDBC_ROWS_OPEN", "JDBC_ROWS_NEXT",
            "JDBC_ROWS_CLOSE");
    }

    /** The call fails with the very exception the driver threw. */
    private static void assertFails(SQLException failure, Runnable call) {
        try {
            call.run();
            fail("no exception");
        } catch (RuntimeException e) {
            Throwable t = e;
            while (t != failure && t.getCause() != null) {
                t = t.getCause();
            }
            assertSame(failure, t);
        }
    }
}
