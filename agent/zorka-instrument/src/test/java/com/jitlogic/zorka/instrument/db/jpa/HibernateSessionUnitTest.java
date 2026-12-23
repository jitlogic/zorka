package com.jitlogic.zorka.instrument.db.jpa;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class HibernateSessionUnitTest extends JpaTestBase {

    private static final String SCENARIOS = "com.example.jpaapp.HibernateScenarios";

    private Object open(String kind) {
        return app.call(SCENARIOS, "open", kind);
    }

    private void work(Object session, int statements, int batches, int flushes, int entities) {
        app.call(SCENARIOS, "work", session, statements, batches, flushes, entities);
    }

    private void close(Object session) {
        assertEquals(true, app.call(SCENARIOS, "close", session));
    }

    /** Closes the session inside an {@code outer} Span. @return that Span */
    private TraceRecord closeInSpan(Object session) {
        out.clear();
        traced(() -> {
            close(session);
            return null;
        });
        return outerSpan();
    }

    private void assertCounts(TraceRecord span, Integer statements, Integer flushes, Integer entities) {
        assertEquals(describe(), statements + " " + flushes + " " + entities,
            attr(span, "hibernate.session.statements") + " " + attr(span, "hibernate.session.flushes") + " "
                + attr(span, "hibernate.session.entities"));
        // on the Span, not on the Method Call of close() in it
        assertNoneBelow(span);
    }

    private void assertNoneBelow(TraceRecord record) {
        for (int i = 0; i < record.numChildren(); i++) {
            TraceRecord child = record.getChild(i);
            assertNull(describe(), attr(child, "hibernate.session.statements"));
            assertNoneBelow(child);
        }
    }

    private int tracked() {
        return f.module(JpaModule.class).hibernate.sessions();
    }

    @Test
    public void aSessionPutsItsCountsOnTheSpanItClosesIn() {
        start();
        Object session = open("session");
        work(session, 11, 1, 2, 20);
        assertEquals(1, tracked());

        TraceRecord span = closeInSpan(session);

        assertTrue("close() is a Method Call of the Span", span.numChildren() > 0);
        assertCounts(span, 12, 2, 20);
        assertEquals(0, tracked());
        assertNoSpyErrors();
    }

    @Test
    public void interleavedSessionsKeepTheirOwnCounts() {
        start();
        Object one = open("session");
        Object other = open("session");
        work(one, 1, 0, 0, 1);
        work(other, 2, 1, 1, 5);
        work(one, 1, 0, 1, 1);

        assertCounts(closeInSpan(one), 2, 1, 2);
        assertCounts(closeInSpan(other), 3, 1, 5);
        assertEquals(0, tracked());
    }

    @Test
    public void aSessionWithoutWorkWritesNothing() {
        start();
        Object idle = open("session");
        assertCounts(closeInSpan(idle), null, null, null);

        Object flushedNothing = open("session");
        work(flushedNothing, 0, 0, 1, 0);
        assertCounts(closeInSpan(flushedNothing), null, null, null);
        assertEquals(0, tracked());
    }

    @Test
    public void entitiesAloneOrStatementsAloneAreWork() {
        start();
        Object cached = open("session");
        work(cached, 0, 0, 0, 3);
        assertCounts(closeInSpan(cached), 0, 0, 3);

        Object scalar = open("session");
        work(scalar, 1, 0, 0, 0);
        assertCounts(closeInSpan(scalar), 1, 0, 0);
        assertCounts(closeInSpan(scalar), null, null, null);
    }

    @Test
    public void aStatelessSessionHasNoEntities() {
        start();
        Object session = open("stateless");
        work(session, 2, 0, 0, 7);
        assertCounts(closeInSpan(session), 2, 0, 0);
    }

    @Test
    public void anUnreadableContextLeavesTheEntitiesOut() {
        start();
        Object session = open("unreadable");
        work(session, 2, 0, 0, 7);
        assertCounts(closeInSpan(session), 2, 0, null);
    }

    @Test
    public void withoutTracingTheSessionProbesAreNotRegistered() {
        startWithoutTracing();
        for (String probe : probes()) {
            assertTrue(probe, !probe.startsWith("HIBERNATE_STATEMENT") && !probe.startsWith("HIBERNATE_FLUSH_END")
                && !probe.equals("HIBERNATE_SESSION_CLOSE"));
        }
    }
}
