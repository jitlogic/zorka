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

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** The caller's context and the attributes of {@code DatabaseClient} and {@code R2dbcEntityTemplate}. */
public class R2dbcSpringUnitTest extends R2dbcTestBase {

    private static final String[] KINDS = {"pg-1.0", "pg-1.1", "h2"};

    /** Without and with a parameter: PostgreSQL links them in different ways. */
    private static final String[] SQL = {"SELECT * FROM item", "SELECT * FROM item WHERE id = $1"};

    /** The server's answer, for the drivers that have one. */
    private void ready(String kind, Object session) {
        if (!kind.equals("h2")) {
            io(session, "ready");
        }
    }

    @Test
    public void aStatementAppliedInsideAnotherRequestStaysInTheCallersTrace() {
        for (String kind : KINDS) {
            for (String sql : SQL) {
                restart(true);
                Object s = open(kind);

                TraceRecord caller = request(() -> steps(s, "fetch:" + sql));
                request(() -> steps(s, "apply", "subscribe"));
                ready(kind, s);

                TraceRecord span = onlySpan();
                assertChildOf(caller, span);
                assertEquals("database_client", attr(span, "spring.r2dbc.api"));
                assertNull(attr(span, "spring.data.entity.name"));
            }
        }
    }

    @Test
    public void aStatementAppliedOnABareThreadStaysInTheCallersTrace() {
        for (String kind : KINDS) {
            restart(true);
            Object s = open(kind);

            TraceRecord caller = request(() -> steps(s, "fetch:" + SQL[0]));
            io(s, "apply", "subscribe");
            ready(kind, s);

            assertChildOf(caller, onlySpan());
        }
    }

    @Test
    public void withoutTheClientTheSubscribingThreadIsTheParent() {
        for (String kind : KINDS) {
            restart(true);
            Object s = open(kind);

            request(() -> steps(s, "sql:" + SQL[0], "execute"));
            TraceRecord subscriber = request(() -> steps(s, "subscribe"));
            ready(kind, s);

            assertChildOf(subscriber, onlySpan());
            assertNull(attr(onlySpan(), "spring.r2dbc.api"));
        }
    }

    @Test
    public void withoutAnyRequestItIsARootSpan() {
        for (String kind : KINDS) {
            restart(true);
            Object s = open(kind);
            steps(s, "sql:" + SQL[0], "execute", "subscribe");
            ready(kind, s);

            assertEquals(0, onlySpan().getMarker().getDstate().getParentId());
        }
    }

    @Test
    public void aTemplateOperationNamesItsEntity() {
        for (String step : new String[] {"select", "update", "delete"}) {
            restart(true);
            Object s = open("pg-1.1");
            steps(s, step, "apply", "subscribe", "ready");

            TraceRecord span = onlySpan("complete");
            assertEquals("Item", attr(span, "spring.data.entity.name"));
            assertEquals("entity_template", attr(span, "spring.r2dbc.api"));
        }
    }

    @Test
    public void afterATemplateOperationTheClientHasNoEntity() {
        for (String step : new String[] {"select", "select-fails"}) {
            restart(true);
            Object s = open("pg-1.1");
            steps(s, step, "fetch:SELECT 1", "apply", "subscribe", "ready");

            assertNull(attr(onlySpan("complete"), "spring.data.entity.name"));
            assertEquals("database_client", attr(onlySpan(), "spring.r2dbc.api"));
        }
    }

    @Test
    public void anInsertMakesItsStatementLaterAndHasNoEntity() {
        Object s = open("pg-1.1");
        steps(s, "insert", "deferred", "apply", "subscribe", "ready");

        TraceRecord span = onlySpan("complete");
        assertEquals("INSERT", attr(span, "db.operation.name"));
        assertNull(attr(span, "spring.data.entity.name"));
        assertEquals("database_client", attr(span, "spring.r2dbc.api"));
    }
}
