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
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** The Span of each synchronous call of r2dbc-h2. */
public class R2dbcH2UnitTest extends R2dbcTestBase {

    private TraceRecord failed(String sql, String error) {
        TraceRecord span = onlySpan();
        assertTrue(isError(span));
        assertEquals(sql, attr(span, "db.query.text"));
        assertEquals(error, attr(span, "error.type"));
        assertNotNull(span.getException());
        assertNull(attr(span, "zorka.db.async.outcome"));
        assertEquals(1, calls());
        assertTrue(series().toString(), series().keySet().iterator().next().endsWith("] " + error));
        return span;
    }

    @Test
    public void aQueryIsOneSpanWithoutAnOutcome() {
        Object s = open("h2");
        assertEquals("the driver's own CALL H2VERSION()", 0, spans().size());
        assertEquals("complete", steps(s, "sql:SELECT * FROM item", "execute", "subscribe"));

        TraceRecord span = onlySpan(null);
        assertEquals("h2database", attr(span, "db.system.name"));
        assertEquals("SELECT * FROM item", attr(span, "db.query.text"));
        assertEquals("SELECT", attr(span, "db.operation.name"));
        assertEquals("TESTDB", attr(span, "db.namespace"));
        assertNull(attr(span, "server.address"));
        assertEquals("CLIENT", attr(span, "span.kind"));
        assertEquals(Collections.singletonMap("[h2database, TESTDB, SELECT, null, null]", 1L), series());
    }

    @Test
    public void anUpdateIsOneSpan() {
        steps(open("h2"), "sql:UPDATE item SET v = 1", "execute", "subscribe");

        assertEquals("UPDATE", attr(onlySpan(null), "db.operation.name"));
    }

    @Test
    public void eachPartBindingAndBatchEntryIsACallOfItsOwn() {
        Object s = open("h2");
        steps(s, "sql:DELETE FROM a; DELETE FROM b", "execute", "subscribe");
        steps(s, "sql:INSERT INTO a VALUES ($1)", "bind:1", "add", "bind:2", "execute", "subscribe");
        steps(s, "batch:DELETE FROM c|DELETE FROM d", "execute", "subscribe");

        List<TraceRecord> spans = spans();
        assertEquals(6, spans.size());
        assertEquals("DELETE FROM b", attr(spans.get(1), "db.query.text"));
        assertEquals("INSERT INTO a VALUES ($1)", attr(spans.get(3), "db.query.text"));
        assertEquals("DELETE FROM d", attr(spans.get(5), "db.query.text"));
        assertEquals(6, calls());
    }

    @Test
    public void whatQueryAndUpdateThrowIsAnError() {
        for (String sql : new String[] {"SELECT fails", "DELETE fails"}) {
            restart(true);
            steps(open("h2"), "sql:" + sql, "execute", "subscribe");
            failed(sql, "java.lang.IllegalStateException");
        }
    }

    @Test
    public void sqlThatCannotBePreparedIsOneErrorSpan() {
        Object s = open("h2");
        TraceRecord request = request(() -> steps(s, "sql:BAD SQL", "execute", "subscribe"));

        TraceRecord span = failed("BAD SQL", "io.r2dbc.spi.R2dbcBadGrammarException");
        assertEquals("other", attr(span, "db.operation.name"));
        SpanContexts.assertChild(request, span);
    }

    @Test
    public void whatTheDriverRunsForItselfHasNoSpan() {
        Object s = open("h2");
        steps(s, "commit", "validate");
        assertEquals(0, spans().size());
        steps(s, "sql:SELECT 1", "execute", "subscribe", "commit", "validate");
        onlySpan(null);
    }

    @Test
    public void aStatementAssembledBeforeAnotherOneIsStillFound() {
        Object s = open("h2");
        steps(s, "sql:DELETE FROM a", "execute", "execute-other:DELETE FROM b", "subscribe");

        assertEquals("DELETE FROM a", attr(onlySpan(null), "db.query.text"));
    }

    /** A statement is found again by its client: on one the agent could not remember it has no Span. */
    @Test
    public void aStatementOnAClientThatFindsNoPlaceIsCounted() {
        restartLimited(1);
        List<Object> held = new ArrayList<Object>();
        held.add(open("h2"));
        steps(held.get(0), "execute-other:DELETE FROM a");
        collect(); // that statement, but not its connection and client
        Object s = open("h2");
        steps(s, "sql:DELETE FROM b"); // there is room for it: a refused one would not get as far as its client
        long before = overflow();

        steps(s, "execute");
        assertEquals(1, overflow() - before);
        steps(s, "subscribe");

        assertEquals(0, spans().size());
        assertEquals(0, calls());
        assertEquals(1, held.size());
    }
}
