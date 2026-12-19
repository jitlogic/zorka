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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.*;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/** The handler side of Async Spans: span contexts for the current thread's Spans, and the group owner rule. */
public class AsyncHandlerUnitTest {

    private static final long MS = 1000000L;

    private final SymbolRegistry symbols = new SymbolRegistry();
    private final List<TraceRecord> records = new ArrayList<TraceRecord>();

    private final LTraceHandler h = new LTraceHandler(new ZorkaSubmitter<SymbolicRecord>() {
        @Override
        public boolean submit(SymbolicRecord obj) {
            return records.add((TraceRecord) obj);
        }
    }, symbols, null);

    private final int t1 = symbols.symbolId("TRACE1");
    private final int t2 = symbols.symbolId("TRACE2");
    private final int m1 = symbols.methodId("some.Class", "one", "()V");
    private final int m2 = symbols.methodId("some.Class", "two", "()V");
    private final int m3 = symbols.methodId("some.Class", "three", "()V");

    private long savedMinTraceTime;

    @Before
    public void setUp() {
        savedMinTraceTime = TraceMarker.getMinTraceTime();
        TraceMarker.setMinTraceTime(50 * MS);
    }

    @After
    public void tearDown() {
        TraceMarker.setMinTraceTime(savedMinTraceTime);
    }

    private TraceRecord member() {
        TraceRecord rec = new TraceRecord(null);
        rec.setMarker(new TraceMarker(t2, 0L));
        return rec;
    }

    @Test
    public void noSpanMeansNoContextGroupOrMid() {
        assertNull(h.currentSpanContext());
        assertNull(h.currentGroup());
        assertEquals(0, h.currentMid());

        h.traceEnter(m1, 100 * MS); // a traced method that is not a Span
        assertNull(h.currentSpanContext());
        assertNull(h.currentGroup());
        assertEquals(m1, h.currentMid());
        h.traceReturn(200 * MS);
    }

    @Test
    public void contextOfAnOutermostSpanIsNewAndRoot() {
        h.traceEnter(m1, 100 * MS);
        h.traceBegin(t1, 1000L, 0);
        h.traceEnter(m2, 101 * MS);

        DTraceContext ctx = h.currentSpanContext();

        assertNotNull(ctx);
        assertTrue(ctx.getTraceId1() != 0 && ctx.getTraceId2() != 0);
        assertTrue(ctx.getSpanId() != 0);
        assertEquals(0, ctx.getParentId());
        assertSame("same context on the second call", ctx, h.currentSpanContext());
        assertSame("the marker keeps it", ctx, h.getDTraceState());
        assertEquals("mid is the innermost traced method", m2, h.currentMid());
    }

    @Test
    public void nestedSpansGetContextsOutermostFirstWithParentLinks() {
        h.traceEnter(m1, 100 * MS);
        h.traceBegin(t1, 1000L, 0);
        TraceRecord outer = h.realTop();
        h.traceEnter(m2, 101 * MS);
        h.traceBegin(t2, 1001L, 0);
        TraceRecord inner = h.realTop();

        DTraceContext innerCtx = h.currentSpanContext();
        DTraceContext outerCtx = outer.getMarker().getDstate();

        assertNotNull(outerCtx);
        assertNotSame(outerCtx, innerCtx);
        assertSame(innerCtx, inner.getMarker().getDstate());
        assertEquals(outerCtx.getTraceId1(), innerCtx.getTraceId1());
        assertEquals(outerCtx.getTraceId2(), innerCtx.getTraceId2());
        assertEquals(outerCtx.getSpanId(), innerCtx.getParentId());
        assertEquals(0, outerCtx.getParentId());
        assertNotEquals(outerCtx.getSpanId(), innerCtx.getSpanId());
        assertTrue(innerCtx.getSpanId() != 0);
    }

    @Test
    public void existingContextsAreNeverChanged() {
        h.traceEnter(m1, 100 * MS);
        h.traceBegin(t1, 1000L, 0);
        DTraceContext given = new DTraceContext(11L, 22L, 5L, 33L, 1000L, 0);
        h.setDTraceState(given);
        h.traceEnter(m2, 101 * MS);
        h.traceBegin(t2, 1001L, 0);

        DTraceContext innerCtx = h.currentSpanContext();

        assertEquals(new DTraceContext(11L, 22L, 5L, 33L, 1000L, 0), given);
        assertEquals(11L, innerCtx.getTraceId1());
        assertEquals(22L, innerCtx.getTraceId2());
        assertEquals(33L, innerCtx.getParentId());
        assertTrue(innerCtx.getSpanId() != 0 && innerCtx.getSpanId() != 33L);
    }

    @Test
    public void groupIsCreatedOnceOnTheOutermostMarkerAndOwnedByIt() {
        h.traceEnter(m1, 100 * MS);
        h.traceBegin(t1, 1000L, 0);
        TraceRecord outer = h.realTop();
        h.traceEnter(m2, 101 * MS);
        h.traceBegin(t2, 1001L, 0);
        TraceRecord inner = h.realTop();

        TraceGroup g = h.currentGroup();

        assertNotNull(g);
        assertSame(g, h.currentGroup());
        assertSame(g, outer.getMarker().getGroup());
        assertTrue(outer.getMarker().isGroupOwner());
        assertNull(inner.getMarker().getGroup());
    }

    @Test
    public void ownerDroppedByItsOwnRuleDropsPendingMembersAndCountsThem() {
        long dropped = AgentDiagnostics.get(AgentDiagnostics.TRACES_DROPPED);
        h.traceEnter(m1, 100 * MS);
        h.traceBegin(t1, 1000L, 0);
        TraceGroup g = h.currentGroup();
        assertEquals(TraceGroup.Decision.PENDING, g.memberEnded(member(), false));

        h.traceReturn(100 * MS + 100); // far below the minimum trace time

        assertEquals(0, records.size());
        assertEquals(TraceGroup.State.DROPPED, g.getState());
        assertEquals(dropped + 2, AgentDiagnostics.get(AgentDiagnostics.TRACES_DROPPED));
    }

    @Test
    public void ownerKeptByAMemberThatWantedTheTraceIsSubmittedBeforeItsPendingMembers() {
        long submitted = AgentDiagnostics.get(AgentDiagnostics.TRACES_SUBMITTED);
        h.traceEnter(m1, 100 * MS);
        h.traceBegin(t1, 1000L, 0);
        TraceGroup g = h.currentGroup();
        TraceRecord pending = member();
        g.memberEnded(pending, false);
        g.memberEnded(member(), true);

        h.traceReturn(100 * MS + 100);

        assertEquals(2, records.size());
        assertEquals(t1, records.get(0).getTraceId());
        assertSame(pending, records.get(1));
        assertTrue(records.get(0).getMarker().hasFlag(TraceMarker.SENT_MARK));
        assertTrue(pending.getMarker().hasFlag(TraceMarker.SENT_MARK));
        assertEquals(submitted + 2, AgentDiagnostics.get(AgentDiagnostics.TRACES_SUBMITTED));
    }

    @Test
    public void ownerSubmittedByItsOwnRuleAlsoSubmitsPendingMembers() {
        h.traceEnter(m1, 100 * MS);
        h.traceBegin(t1, 1000L, 0);
        TraceRecord pending = member();
        h.currentGroup().memberEnded(pending, false);

        h.traceReturn(200 * MS);

        assertEquals(2, records.size());
        assertSame(pending, records.get(1));
    }

    @Test
    public void spansWithoutAGroupBehaveAsBefore() {
        h.traceEnter(m1, 100 * MS);
        h.traceBegin(t1, 1000L, 0);
        h.traceReturn(100 * MS + 100);
        h.traceEnter(m1, 300 * MS);
        h.traceBegin(t1, 1000L, 0);
        h.traceReturn(400 * MS);

        assertEquals(1, records.size());
        assertNull(records.get(0).getMarker().getGroup());
    }
}
