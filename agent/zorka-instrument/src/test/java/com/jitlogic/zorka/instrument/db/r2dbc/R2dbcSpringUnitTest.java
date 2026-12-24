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
import com.jitlogic.zorka.instrument.test.support.SpanContexts;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
                SpanContexts.assertChild(caller, span);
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

            SpanContexts.assertChild(caller, onlySpan());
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

            SpanContexts.assertChild(subscriber, onlySpan());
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

    /** A template operation whose function finds no place loses its entity, not its Span. */
    @Test
    public void aRefusedFunctionIsCountedAndCostsOnlyTheEntity() {
        R2dbcSpans spans = restartLimited(3);
        List<Object> held = new ArrayList<Object>();
        Map<String, Object> rec = new HashMap<String, Object>();
        spans.enter(rec, R2dbcSpans.ENTITY_ATTRS, Collections.<String, Object>singletonMap("a", "b"));
        for (int i = 0; i < 3; i++) {
            Object function = new Object();
            held.add(function);
            spans.function(function);
        }
        spans.frame().entity = null;
        long before = overflow();

        Object s = open("pg-1.1");
        steps(s, "select");
        assertEquals(1, overflow() - before);
        steps(s, "apply", "subscribe", "ready");

        TraceRecord span = onlySpan("complete");
        assertEquals("database_client", attr(span, "spring.r2dbc.api"));
        assertNull(attr(span, "spring.data.entity.name"));
        assertEquals("nothing else was refused", 1, overflow() - before);
        assertEquals(3, held.size());
    }

    /** A finished statement gives its place in the tracer's table back at the first garbage collection, not later. */
    @Test
    public void oneCollectionFreesTheHandOffsOfFinishedStatements() {
        int batch = 60;
        for (String kind : new String[] {"pg-1.0", "pg-1.1"}) {
            for (String sql : SQL) {
                restartLimited(300, "tracer.async.max", "100");
                long before = overflow();
                for (int i = 1; i <= 6; i++) {
                    finishedStatements(kind, sql, batch);
                    String which = kind + " " + sql + " batch " + i;
                    assertEquals(which, i * batch, spans().size());
                    assertEquals(which, i * batch, calls());
                    collect();
                }
                assertEquals(before, overflow());
            }
        }
    }

    /** In a method of its own, so that nothing refers to the sessions afterwards. */
    private void finishedStatements(String kind, String sql, int n) {
        for (int i = 0; i < n; i++) {
            Object s = open(kind);
            request(() -> steps(s, "fetch:" + sql)); // outside a Span there is nothing to hand off
            steps(s, "apply", "subscribe", "ready");
        }
    }
}
