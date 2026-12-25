package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.common.tracedata.TraceRecord;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** What the tests of the drivers' fakes share: running a statement, and what its Span has to show for an error. */
public abstract class R2dbcDriverTestBase extends R2dbcTestBase {

    /** Restarts the agent and runs a statement on a new session of {@code kind} up to its subscription. */
    protected Object subscribed(String kind, String... sql) {
        restart(true);
        Object s = open(kind);
        steps(s, sql);
        steps(s, "execute", "subscribe");
        return s;
    }

    /** The one Span, of an error the server answered with, and the one call of it. */
    protected TraceRecord serverError(String code) {
        TraceRecord span = onlySpan();
        assertTrue(isError(span));
        assertEquals("error", attr(span, "zorka.db.async.outcome"));
        assertEquals(code, attr(span, "db.response.status_code"));
        assertEquals(code, attr(span, "error.type"));
        assertNull(span.getException());
        assertEquals(1, calls());
        assertTrue(series().toString(), series().keySet().iterator().next().endsWith("] " + code));
        return span;
    }

    /** The one Span, ended by an exception, and the one call of it. */
    protected TraceRecord ioError(Class<? extends Throwable> type) {
        TraceRecord span = onlySpan();
        assertTrue(isError(span));
        assertEquals("error", attr(span, "zorka.db.async.outcome"));
        assertEquals(type.getName(), attr(span, "error.type"));
        assertNull(attr(span, "db.response.status_code"));
        assertNotNull(span.getException());
        assertEquals(Collections.singletonList(1L), new java.util.ArrayList<Long>(series().values()));
        return span;
    }
}
