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
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import org.junit.Before;
import org.junit.Test;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** What other Probes of the package add to the Spans, through the two extension lists of {@link JdbcProbes}. */
public class JdbcExtensionUnitTest extends JdbcDispatchBase {

    private static final List<String> ENTERED = Collections.synchronizedList(new ArrayList<String>());
    private static final List<Object> RETURNED = Collections.synchronizedList(new ArrayList<Object>());
    private static volatile RuntimeException fault;

    /** A Module with a processor in each list; both throw when {@link #fault} is set. */
    public static class ExtendedModule extends AgentModule {

        public ExtendedModule(ModuleContext ctx) {
            super(ctx);
            SpyProcessor enter = rec -> {
                if (fault != null) {
                    throw fault;
                }
                assertNotNull(rec.get("THIS"));
                StatementInfo info = (StatementInfo) rec.get("STMT");
                ENTERED.add(rec.get("SQL") + "|" + (info != null ? info.connection().system() : null) + "|"
                    + rec.get("JDBC_TX"));
                ctx.tracer().newAttr("test.extension", "on");
                return rec;
            };
            SpyProcessor ret = rec -> {
                if (fault != null) {
                    throw fault;
                }
                assertTrue(rec.containsKey("RET"));
                RETURNED.add(rec.get("RET"));
                return rec;
            };
            new JdbcProbes(ctx, ctx.group("jdbc"), new JdbcStatements(ctx.dyn(), 1000), Arrays.asList(enter),
                Arrays.asList(ret), null);
        }
    }

    private static final ModuleCatalog CATALOG = ModuleCatalog.of(
        ModuleCatalog.entry("jdbc", ExtendedModule.class.getName(), ctx -> new ExtendedModule(ctx), "java.sql."),
        ModuleCatalog.entry("tracer", TracerModule.class.getName(), ctx -> new TracerModule(ctx)));

    @Before
    public void reset() {
        ENTERED.clear();
        RETURNED.clear();
        fault = null;
    }

    @Test
    public void bothListsRunOncePerSpan() {
        start(CATALOG);
        Object source = source("pool", URL);
        run(source, "execute(String)", "SELECT 1", 1);
        run(source, "executeUpdate()", "UPDATE t SET a = ?", 1);
        run(source, "batch", "INSERT INTO t VALUES (?)", 1);
        run(source, "commit", null, 1);

        assertEquals(Arrays.asList("SELECT 1|postgresql|null", "UPDATE t SET a = ?|postgresql|null",
            "INSERT INTO t VALUES (?)|postgresql|null", "null|null|true"), ENTERED);
        assertEquals(describe(), 4, out.size());
        for (int i = 0; i < 4; i++) {
            assertEquals("on", attr(out.get(i), "test.extension"));
        }
        assertEquals("a commit returns nothing", 3, RETURNED.size());
        assertEquals(true, RETURNED.get(0));
        assertEquals(3, RETURNED.get(1));
        assertEquals(10, ((int[]) RETURNED.get(2)).length);
        assertNoSpyErrors();
    }

    @Test
    public void withTracingOffOnlyTheReturnListRuns() {
        start(CATALOG, "tracer", "no");
        run(source("pool", URL), "executeUpdate()", "UPDATE t SET a = ?", 1);
        assertTrue(ENTERED.toString(), ENTERED.isEmpty());
        assertEquals(1, RETURNED.size());
        assertEquals(1L, calls());
    }

    @Test
    public void withTheGroupOffNothingRuns() {
        start(CATALOG, "jdbc.instrument", "no");
        assertEquals(3, run(source("pool", URL), "executeUpdate()", "UPDATE t SET a = ?", 1).get(0));
        assertTrue(ENTERED.isEmpty() && RETURNED.isEmpty() && out.isEmpty());
    }

    @Test
    public void throwingProcessorsChangeNoCall() {
        start(CATALOG);
        fault = new IllegalStateException("injected fault");
        Object source = source("pool", URL);
        assertEquals(true, run(source, "execute(String)", "SELECT 1", 1).get(0));
        assertEquals(3, run(source, "executeUpdate()", "UPDATE t SET a = ?", 1).get(0));
        assertArrayEquals(new int[]{3, 3, 3, 3, 3, 3, 3, 3, 3, 3},
            (int[]) run(source, "batch", "INSERT INTO t VALUES (?)", 1).get(0));
        assertNull(run(source, "rollback", null, 1).get(0));
        SQLException failure = new SQLException("x", "1");
        scenario("fail", source, failure);
        try {
            run(source, "executeUpdate()", "UPDATE t SET a = ?", 1);
            fail("no exception");
        } catch (IllegalStateException e) {
            assertSame(failure, e.getCause());
        }
        assertEquals(5L, calls());
        assertFalse(describe(), describe().contains("test.extension"));
        assertEquals(5, out.size());
    }
}
