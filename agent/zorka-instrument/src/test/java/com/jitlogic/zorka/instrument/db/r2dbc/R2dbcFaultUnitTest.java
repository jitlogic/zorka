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
package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Values the Probes cannot use, between good statements: nothing is left behind that harms the next one.
 * {@code FaultInjectionUnitTest} covers faulty processors.
 */
public class R2dbcFaultUnitTest extends R2dbcTestBase {

    private static final int[][] SEQUENCES = {
        {SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT}, {SpyLib.ON_ENTER, SpyLib.ON_ERROR, SpyLib.ON_SUBMIT}};

    private static final String[] DRIVERS = {"mysql-1.4", "mariadb", "mssql", "oracle"};

    private void runAllChainsWith(Object value) {
        for (Map.Entry<String, SpyDefinition> e : f.sdefs().entrySet()) {
            if (e.getKey().startsWith("R2DBC_")) {
                for (int[] stages : SEQUENCES) {
                    Map<String, Object> rec = new HashMap<String, Object>();
                    for (String field : new String[] {"THIS", "SQL", "STATEMENT", "FACTORY", "SUBSCRIBER", "MESSAGE",
                        "CAUSE", "COMMAND", "THROWN", "ENTITY", "POOL_CONFIG", "CLIENT", "OPTIONS", "EXCHANGEABLE", "REQUEST"}) {
                        rec.put(field, value);
                    }
                    rec.put("T", 1000L);
                    f.run(e.getKey(), rec, stages);
                }
            }
        }
    }

    @Test
    public void unusableValuesGiveNoSpanAndLeaveTheNextStatementAlone() {
        Object hostile = new Object() {
            @Override
            public String toString() {
                throw new IllegalStateException("fault");
            }

            @Override
            public int hashCode() {
                throw new IllegalStateException("fault");
            }
        };
        for (Object value : new Object[] {null, "text", 1, hostile}) {
            restart(true);
            long errors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
            runAllChainsWith(value);
            assertEquals(0, spans().size());

            Object s = open("pg-1.1");
            assertEquals("result row complete",
                steps(s, "sql:SELECT 1", "execute", "subscribe", "row", "ready"));
            assertNull(attr(onlySpan("complete"), "spring.data.entity.name"));
            int spans = 1;
            for (String kind : DRIVERS) {
                steps(open(kind), "sql:SELECT 1", "execute", "subscribe", "done");
                assertEquals(kind, ++spans, spans().size());
                assertEquals(kind, "complete", attr(spans().get(spans - 1), "zorka.db.async.outcome"));
            }
            assertEquals(errors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
        }
    }

    /** No Probe wraps or replaces a statement, a publisher or a result of the driver. */
    @Test
    public void theApplicationGetsTheDriversOwnObjects() {
        for (String kind : new String[] {"mysql-1.0", "mysql-1.0-prepare", "mysql-1.4", "mysql-1.4-prepare", "mariadb",
            "mariadb-failover", "mariadb-prepare", "mssql", "mssql-1.0.7", "mssql-cursor", "oracle", "oracle-call"}) {
            Object s = open(kind);
            steps(s, "sql:SELECT 1", "execute", "subscribe", "done");

            Object[][] objects = (Object[][]) app.call(APP, "heldAndMade", s);
            assertEquals(kind, 3, objects[1].length);
            for (int i = 0; i < 3; i++) {
                assertSame(kind, objects[1][i], objects[0][i]);
            }
        }
    }

    @Test
    public void aServerErrorWithoutACodeIsStillAnError() {
        Object s = open("pg-1.1");
        steps(s, "sql:SELECT 1", "execute", "subscribe", "error:", "ready");

        TraceRecord span = onlySpan();
        assertTrue(isError(span));
        assertEquals("_OTHER", attr(span, "error.type"));
        assertNull(attr(span, "db.response.status_code"));
    }
}
