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

package com.jitlogic.zorka.core.spy.ltracer;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceGroup;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;

import java.util.List;

/**
 * Applies the decisions of a {@link TraceGroup}: submits or drops records and counts them like synchronous traces
 * ({@code TracesSubmitted}, {@code TracesDropped}). Used by the thread's {@link LTraceHandler} for the owner of a
 * group and by every member (Async Spans, resumed Spans).
 */
public final class TraceGroupRules {

    private TraceGroupRules() {
    }

    /**
     * An Async Span (or a detached Span) ended: finishes it and emits it by its own rule and the rules of its group,
     * as the thread's trace would have gone out.
     *
     * @return the finished record
     */
    public static TraceRecord asyncEnded(ZorkaSubmitter<SymbolicRecord> output, SymbolRegistry symbols, AsyncSpan span,
                                         long tstop, Object error) {
        TraceRecord record = span.finish(tstop, error, symbols);
        boolean ownSubmit = ownSubmit(record);
        if (span.isOwner()) {
            ownerEnded(output, symbols, record, ownSubmit);
        } else {
            memberEnded(output, record, span.getGroup(), ownSubmit);
        }
        return record;
    }

    /**
     * The own rule of a Span: submitted when it took its minimum time or made enough calls and is not marked
     * DROP_TRACE, or when it is marked SUBMIT_TRACE.
     */
    public static boolean ownSubmit(TraceRecord record) {
        TraceMarker marker = record.getMarker();
        int flags = marker.getFlags();
        return ((record.getDuration() >= marker.getMinimumTime() || record.getCalls() >= TraceHandler.getMinTraceCalls())
                && 0 == (flags & TraceMarker.DROP_TRACE)) || 0 != (flags & TraceMarker.SUBMIT_TRACE);
    }

    /**
     * The owner of the group ended. Submits or drops the owner's record by the group's decision, then its pending
     * member records in order.
     *
     * @param record    the owner's record (not yet fixed up when it is a thread's trace)
     * @param ownSubmit the owner's own rule says submit
     * @return true when the group, and so the owner's record, was submitted
     */
    public static boolean ownerEnded(ZorkaSubmitter<SymbolicRecord> output, SymbolRegistry symbols,
                                     TraceRecord record, boolean ownSubmit) {
        TraceGroup group = record.getMarker().getGroup();
        List<TraceRecord> pending = group.close(ownSubmit);
        boolean submit = group.getState() == TraceGroup.State.SUBMITTED;

        if (submit) {
            record.fixup(symbols);
            submit(output, record);
        } else {
            AgentDiagnostics.inc(AgentDiagnostics.TRACES_DROPPED);
        }

        for (TraceRecord p : pending) {
            if (submit) {
                submit(output, p);
            } else {
                AgentDiagnostics.inc(AgentDiagnostics.TRACES_DROPPED);
            }
        }
        return submit;
    }

    /**
     * A member of the group ended.
     *
     * @param record    the member's finished record (already fixed up)
     * @param ownSubmit the member's own rule says submit
     * @return the group's decision: SUBMIT (done here), DROP and OVERFLOW (counted here, the record is garbage) or
     * PENDING (the owner decides later: the record must be kept)
     */
    public static TraceGroup.Decision memberEnded(ZorkaSubmitter<SymbolicRecord> output, TraceRecord record, TraceGroup group,
                                      boolean ownSubmit) {
        TraceGroup.Decision decision = group.memberEnded(record, ownSubmit);
        switch (decision) {
            case SUBMIT:
                submit(output, record);
                break;
            case DROP:
                AgentDiagnostics.inc(AgentDiagnostics.TRACES_DROPPED);
                break;
            case OVERFLOW:
                AgentDiagnostics.inc(AgentDiagnostics.TRACES_DROPPED);
                AgentDiagnostics.inc(AgentDiagnostics.ASYNC_OVERFLOW);
                break;
            default: // PENDING: the owner decides later
                break;
        }
        return decision;
    }

    private static void submit(ZorkaSubmitter<SymbolicRecord> output, TraceRecord record) {
        TraceMarker marker = record.getMarker();
        if (record.getException() != null || record.hasFlag(TraceRecord.EXCEPTION_PASS)) {
            marker.markFlags(TraceMarker.ERROR_MARK);
        }
        marker.markFlags(TraceMarker.SENT_MARK);
        output.submit(record);
        AgentDiagnostics.inc(AgentDiagnostics.TRACES_SUBMITTED);
    }
}
