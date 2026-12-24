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
import com.jitlogic.zorka.common.tracedata.*;
import com.jitlogic.zorka.common.util.ThrowableUtil;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.tuner.TracerTuner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * This class receives loose tracer submissions from single thread
 * and constructs traces.
 *
 * @author rafal.lewczuk@jitlogic.com
 */
public class LTraceHandler extends TraceHandler {

    /** One for all handlers: each thread has a handler, and getting a logger takes a lock of the logger factory. */
    private static final Logger log = LoggerFactory.getLogger(LTraceHandler.class);

    /**
     * Output
     */
    private ZorkaSubmitter<SymbolicRecord> output;

    private SymbolRegistry symbols;

    /**
     * Top of trace records stack.
     */
    private TraceRecord ttop = new TraceRecord(null);

    /** A Span detached on this thread whose frame has not returned yet (cleared at the next Span's pop). */
    private AsyncSpan detaching;

    /**
     * The exception that left the last child of the record on top, when that child does not hold it as an object: it
     * passed it on, or was submitted and holds it in symbolic form. Null when there is none. Weak, as a submitted
     * trace keeps no reference to the exception.
     */
    private WeakReference<Object> passed;

    /**
     * Number of records collected so far
     */
    private int numRecords = 0;



    /**
     * Creates new trace builder object.
     *
     * @param output object completed traces will be submitted to
     */
    public LTraceHandler(ZorkaSubmitter<SymbolicRecord> output, SymbolRegistry symbols, TracerTuner tracerTuner) {
        this.output = output;
        this.symbols = symbols;
        this.tuner = tracerTuner;
    }


    @Override
    public void traceBegin(int traceId, long clock, int flags) {

        if (ttop == null) {
            log.error("Attempt to set trace marker on an non-traced method.");
            return;
        }

        if (ttop.hasFlag(TraceRecord.TRACE_BEGIN)) {
            log.error("Trace marker already set on current frame. Skipping.");
            return;
        } else {
            ttop.setMarker(new TraceMarker(ttop, traceId, clock));
            ttop.markFlag(TraceRecord.TRACE_BEGIN);
            ttop.getMarker().markFlags(flags);
        }
    }


    @Override
    public boolean traceBeginIfNone(int traceId, long clock, int flags) {
        // an empty record on top is no frame: at method entry the frame itself is on top
        if (ttop.isEmpty() || ttop.hasFlag(TraceRecord.TRACE_BEGIN)) {
            return false;
        }
        traceBegin(traceId, clock, flags);
        return true;
    }


    /**
     * Begins a Span on the current frame that continues a context handed off from another thread: a Span with the
     * context {@code ctx}, a member of {@code group}. The caller ({@link LTracer#resume}) checks that the frame is in
     * no trace yet.
     *
     * @param ctx   context of the new Span (its parent is the handing-off Span)
     * @param group group the Span joins as a member
     */
    public void resumeSpan(int traceTypeId, DTraceContext ctx, TraceGroup group) {
        traceBegin(traceTypeId, System.currentTimeMillis(), 0);
        TraceMarker marker = ttop.getMarker();
        marker.setDstate(ctx);
        marker.setGroup(group, false);
    }


    public void traceEnter(int mid, long tstamp) {

        if (disabled) {
            return;
        }


        if (log.isTraceEnabled()) {
            if ((ttop.inTrace() && ttop.getMarker().hasFlag(TraceMarker.TRACE_CALLS))) {
                log.trace("traceEnter(" + symbols.methodDesc(mid) + ")");
            }
        }

        if (!ttop.isEmpty()) {
            if (ttop.inTrace()) {
                ttop = new TraceRecord(ttop);
                numRecords++;
            } else {
                ttop.clean();
                numRecords = 0;
            }
        } else {
            numRecords++;
        }

        ttop.setMid(mid);
        ttop.setTstart(tstamp);
        ttop.setCalls(ttop.getCalls() + 1);

        if (numRecords > maxTraceRecords) {
            ttop.markFlag(TraceRecord.OVERFLOW_FLAG);
        }

    }


    public void traceReturn(long tstamp) {

        if (disabled) {
            return;
        }

        if (log.isTraceEnabled()) {
            if ((ttop.inTrace() && ttop.getMarker().hasFlag(TraceMarker.TRACE_CALLS))) {
                TraceRecord tr = ttop;
                if (tr.getMid() == 0 && tr.getParent() != null) {
                    tr = tr.getParent();
                }
                log.trace("traceReturn(" + symbols.methodDesc(tr.getMid()) + ")");
            }
        }

        while (ttop.getMid() == 0 && ttop.getParent() != null) {
            ttop = ttop.getParent();
        }


        ttop.setTstop(tstamp);

        if (tuningEnabled) {
            tuningProbe(ttop.getMid(), tstamp, tstamp - ttop.getTstart());
        }

        if (pop() && tunStats != null) {
            tuningRelease(tstamp);
        }
    }


    public void traceError(Object exception, long tstamp) {

        if (disabled) {
            return;
        }

        if (log.isTraceEnabled()) {
            if ((ttop.inTrace() && ttop.getMarker().hasFlag(TraceMarker.TRACE_CALLS))) {
                TraceRecord tr = ttop;
                if (tr.getMid() == 0 && tr.getParent() != null) {
                    tr = tr.getParent();
                }
                Throwable t = (Throwable) exception;
                // not handed to the logger: printing it would call accessors that may throw
                log.trace("traceError(" + symbols.methodDesc(tr.getMid()) + "): " + t.getClass().getName()
                        + ": " + ThrowableUtil.message(t));
            }
        }

        while (!(ttop.getMid() != 0) && ttop.getParent() != null) {
            ttop = ttop.getParent();
        }

        ttop.setException(exception);
        ttop.setTstop(tstamp);
        ttop.setErrors(ttop.getErrors() + 1);

        if (tuningEnabled) {
            long ttime = tstamp - ttop.getTstart();
            tuningProbe(ttop.getMid(), tstamp, ttime);
            tunStats.markRank(ttop.getMid(), ERROR_PENALTY);
        }

        if (pop() && tunStats != null) {
            tuningRelease(tstamp);
        }
    }


    @Override
    public DTraceContext getDTraceState() {
        TraceRecord top = realTop();
        return top != null && top.getMarker() != null ? top.getMarker().getDstate() : null;
    }

    @Override
    public DTraceContext parentDTraceState() {
        TraceRecord top = realTop();
        if (top != null) {
            for (TraceRecord tr = top.getParent(); tr != null; tr = tr.getParent()) {
                TraceMarker tm = tr.getMarker();
                if (tm != null && tm.getDstate() != null) return tm.getDstate();
            }
        }
        return null;
    }


    @Override
    public void setDTraceState(DTraceContext dtraceState) {
        TraceRecord top = realTop();
        if (top != null && top.getMarker() != null) {
            top.getMarker().setDstate(dtraceState);
        }
    }


    public TraceRecord realTop() {
        if (ttop.isEmpty() && ttop.getParent() != null) {
            return ttop.getParent();
        } else {
            return ttop;
        }
    }


    /**
     * Gives every Span on the calling thread's stack that has no distributed trace context one, outermost first, and
     * returns the context of the innermost Span. Existing contexts are never changed. The outermost new context
     * gets new trace ids and no parent; each one below takes the trace ids of the context above and has it as parent.
     * A Span's context is only given to it here (or by distributed tracing), so that an Async Span can name its
     * parent before the parent is sent.
     *
     * @return context of the innermost Span, or null when the thread is in no Span
     */
    public DTraceContext currentSpanContext() {
        List<TraceMarker> spans = new ArrayList<TraceMarker>(2);
        for (TraceRecord tr = realTop(); tr != null; tr = tr.getParent()) {
            if (tr.hasFlag(TraceRecord.TRACE_BEGIN) && tr.getMarker() != null) {
                spans.add(tr.getMarker());
            }
        }

        DTraceContext ctx = null;
        for (int i = spans.size() - 1; i >= 0; i--) {
            TraceMarker marker = spans.get(i);
            if (marker.getDstate() == null) {
                marker.setDstate(spanContext(ctx));
            }
            ctx = marker.getDstate();
        }
        return ctx;
    }


    /**
     * Returns the group of the calling thread's trace: the group of its outermost Span, created (and owned by that
     * Span) when absent.
     *
     * @return the group, or null when the thread is in no Span
     */
    public TraceGroup currentGroup() {
        TraceMarker outermost = null;
        for (TraceRecord tr = realTop(); tr != null; tr = tr.getParent()) {
            if (tr.hasFlag(TraceRecord.TRACE_BEGIN) && tr.getMarker() != null) {
                outermost = tr.getMarker();
            }
        }
        if (outermost != null && outermost.getGroup() == null) {
            outermost.setGroup(new TraceGroup(), true);
        }
        return outermost != null ? outermost.getGroup() : null;
    }


    /** @return method id of the innermost traced method call on the calling thread, 0 when there is none */
    public int currentMid() {
        return realTop().getMid();
    }


    /**
     * Creates the context of a new Span.
     *
     * @param parent context of the parent Span; null, or one without a span id, makes a Root Span. A parent without a
     *               trace id but with a span id (inbound {@code b3: 0} through {@code dtraceInput}) gives a child
     *               that is dropped too. A child keeps the parent's trace state and a copy of its baggage
     *               ({@code childContext} shares the baggage map instead), so both reach the outbound headers of the
     *               Span
     */
    public static DTraceContext spanContext(DTraceContext parent) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        long spanId = nonZero(rnd);
        if (parent == null || parent.getSpanId() == 0) {
            return new DTraceContext(nonZero(rnd), nonZero(rnd), 0, spanId, System.currentTimeMillis(),
                    TracerLib.F_SAMPLE);
        }
        int flags = parent.getFlags() & (TracerLib.F_SAMPLE | TracerLib.F_DEBUG | TracerLib.F_DROP
                | TracerLib.F_B3_HDR | TracerLib.DFM_MASK);
        DTraceContext ctx = new DTraceContext(parent.getTraceId1(), parent.getTraceId2(), parent.getSpanId(), spanId,
                System.currentTimeMillis(), flags);
        ctx.setTraceState(parent.getTraceState());
        if (parent.hasBaggage()) {
            ctx.getBaggage().putAll(parent.getBaggage());
        }
        return ctx;
    }


    private static long nonZero(ThreadLocalRandom rnd) {
        long id;
        do {
            id = rnd.nextLong();
        } while (id == 0);
        return id;
    }


    @Override
    public void newAttr(int traceId, int attrId, Object attrVal) {
        TraceRecord tr = realTop();

        attrVal = truncAttr(attrVal);

        while (tr != null) {
            if (traceId == -1 || (tr.hasFlag(TraceRecord.TRACE_BEGIN) &&
                (traceId == 0 || tr.getMarker().getTraceId() == traceId))) {
                tr.setAttr(attrId, attrVal);
                break;
            }
            tr = tr.getParent();
        }
    }



    /** Most links kept per Span; the rest are only counted. */
    public static final int MAX_LINKS = 16;

    @Override
    public void addLink(int linksAttr, int droppedAttr, String link) {
        for (TraceRecord tr = realTop(); tr != null; tr = tr.getParent()) {
            if (tr.hasFlag(TraceRecord.TRACE_BEGIN)) {
                addLink(tr, linksAttr, droppedAttr, link);
                return;
            }
        }
    }


    /**
     * Adds a link to a Span's record, unless the Span has it already (a retried call reads the same context again):
     * appended to the space-separated links attribute, or counted in the dropped attribute when the Span has
     * {@link #MAX_LINKS} already.
     */
    public static void addLink(TraceRecord tr, int linksAttr, int droppedAttr, String link) {
        Object cur = tr.getAttr(linksAttr);
        int count = 0;
        if (cur instanceof String) {
            String s = (String) cur;
            // whole entries: a 64-bit trace id may be the tail of a 128-bit one
            if ((" " + s + " ").contains(" " + link + " ")) {
                return;
            }
            count = 1;
            for (int i = 0; i < s.length(); i++) {
                if (s.charAt(i) == ' ') count++;
            }
        }
        if (count < MAX_LINKS) {
            tr.setAttr(linksAttr, cur instanceof String ? cur + " " + link : link);
        } else {
            Object d = tr.getAttr(droppedAttr);
            tr.setAttr(droppedAttr, d instanceof Integer ? (Integer) d + 1 : 1);
        }
    }


    /**
     * This method it called at method return (normal or error). In general it pops current
     * trace record from top of stack but it also implements quite a bit of logic handling
     * various aspects of handling trace records (filtering, limiting number of records in one
     * frame, reusing trace record if suitable etc.).
     *
     * @return true if the popped record was the outermost Span (the handler is back at its empty root)
     */
    private boolean pop() {

        boolean clean = true;

        TraceRecord parent = ttop.getParent();

        boolean traceEnd = parent == null && ttop.hasFlag(TraceRecord.TRACE_BEGIN);

        Object exception = ttop.getException();
        popException();

        if (detaching != null && ttop.hasFlag(TraceRecord.TRACE_BEGIN)) {
            AsyncSpan span = detaching;
            detaching = null;
            if (span.getRecord() == ttop) {
                passed = null;
                popDetached(span, parent);
                return traceEnd;
            }
            span.abandon(); // not the frame that detached it: it expires in the table, never emitted
        }

        // Submit data if trace marker found
        if (ttop.hasFlag(TraceRecord.TRACE_BEGIN)) {
            boolean ownSubmit = TraceGroupRules.ownSubmit(ttop);

            if (ttop.getMarker().isGroupOwner() && ttop.getMarker().getGroup() != null) {
                // Async Spans of this trace decide with it, see TraceGroup
                clean = !TraceGroupRules.ownerEnded(output, symbols, ttop, ownSubmit);
            } else if (ttop.getMarker().getGroup() != null) {
                // a resumed Span: a member of the group of the trace that handed the work off
                ttop.fixup(symbols, TraceHandler.getExceptionMessageRule());
                TraceGroup.Decision d = TraceGroupRules.memberEnded(output, ttop, ttop.getMarker().getGroup(), ownSubmit);
                clean = d == TraceGroup.Decision.DROP || d == TraceGroup.Decision.OVERFLOW;
            } else if (ownSubmit) {
                submit(ttop);
                clean = false;
            } else {
                AgentDiagnostics.inc(AgentDiagnostics.TRACES_DROPPED);
            }


            if (parent != null) {
                parent.getMarker().inheritFlags(ttop.getMarker().getFlags());
            }
        }

        // Determine how the top of stack should be rolled back
        if (parent != null) {
            if ((ttop.getDuration() > minMethodTime || ttop.getErrors() > 0 || ttop.hasFlag(TraceRecord.FORCE_TRACE))
                    || 0 != (ttop.getMarker().getFlags() & TraceMarker.ALL_METHODS)) {


                if (!ttop.hasFlag(TraceRecord.OVERFLOW_FLAG)) {
                    reparentTop(parent);
                    childLeft(exception);
                } else {
                    parent.getMarker().markFlags(TraceMarker.OVERFLOW_FLAG);
                    passed = null;
                }
                clean = false;
            }
            parent.setCalls(parent.getCalls() + ttop.getCalls());
            parent.setErrors(parent.getErrors() + ttop.getErrors());
        }


        if (clean) {
            ttop.clean();
            // with no parent nothing is left to count: calls outside a trace share this one record
            numRecords = parent != null ? numRecords - 1 : 0;
        } else {
            if (parent != null) {
                ttop = parent;
            } else {
                ttop = new TraceRecord(null);
                numRecords = 0;
            }
        }

        return traceEnd;
    }


    /**
     * The Span on top leaves the thread as a detached Async Span: neither submitted nor dropped nor reparented. The
     * handler moves to the parent (or to a new empty root) and keeps no reference to it.
     */
    private void popDetached(AsyncSpan span, TraceRecord parent) {
        TraceRecord detached = ttop;
        if (parent != null) {
            parent.setCalls(parent.getCalls() + detached.getCalls());
            parent.setErrors(parent.getErrors() + detached.getErrors());
            detached.setParent(null);
            ttop = parent;
        } else {
            ttop = new TraceRecord(null);
            numRecords = 0;
        }
        if (span.release()) {
            TraceGroupRules.asyncEnded(output, symbols, span, span.getPendingStop(), span.getPendingError());
        }
    }


    /** @return true while a Span detached on this thread waits for its frame to return */
    public boolean isDetaching() {
        return detaching != null;
    }


    /** Called by {@link LTracer#detach}: the Span's frame returns next, and then it leaves this thread. */
    void setDetaching(AsyncSpan span) {
        detaching = span;
    }


    /**
     * Gets rid of a redundant exception object: a call that only passes on the exception of its last child does not
     * hold it. One that begins a Span drops it only when no other call of the Span failed: a Span that holds none shows
     * the first exception of its calls, which may be one caught earlier.
     */
    private void popException() {
        if (ttop.getException() != null && ttop.numChildren() > 0) {
            Object tex = ttop.getException();
            Object cex = ttop.getChild(ttop.numChildren() - 1).getException();
            Object pex = passed != null ? passed.get() : null;
            boolean pass = ttop.hasFlag(TraceRecord.TRACE_BEGIN)
                    ? cex == tex && ttop.getErrors() == 2 // its own and that of the child
                    : cex == tex || pex == tex;
            if (pass) {
                ttop.setException(null);
                ttop.markFlag(TraceRecord.EXCEPTION_PASS);
            } else {
                Object cause = ThrowableUtil.cause((Throwable) tex);
                if (cause != null && (cex == cause || pex == cause)) {
                    ttop.markFlag(TraceRecord.EXCEPTION_WRAP);
                }
            }
        }
    }


    /**
     * The record on top became the last child of its parent: remembers the exception that left it, if it does not hold
     * it as an object.
     *
     * @param exception the exception that left it, null when it returned
     */
    private void childLeft(Object exception) {
        if (exception == null || ttop.getException() == exception) {
            if (passed != null) {
                passed = null;
            }
        } else if (passed == null || passed.get() != exception) {
            passed = new WeakReference<Object>(exception);
        }
    }


    private void reparentTop(TraceRecord parent) {
        // Drop interim record if necessary
        if (ttop.getMarker().hasFlag(TraceMarker.DROP_INTERIM) && ttop.isInterimDroppable()
                && ttop.getDuration() - ttop.getChild(0).getDuration() < minMethodTime) {
            TraceRecord child = ttop.getChild(0);
            child.setCalls(ttop.getCalls());
            child.setErrors(ttop.getErrors());
            child.markFlag(TraceRecord.DROPPED_PARENT);
            numRecords--;
            parent.addChild(child);
        } else {
            parent.addChild(ttop);
        }
    }


    private void submit(TraceRecord record) {
        record.fixup(symbols, TraceHandler.getExceptionMessageRule());
        TraceGroupRules.submit(output, record);
    }


    @Override
    public void setMinimumTraceTime(long minimumTraceTime) {
        TraceRecord top = realTop();
        if (top.inTrace()) {
            top.getMarker().setMinimumTime(minimumTraceTime);
        }
    }


    @Override
    public void markTraceFlags(int traceId, int flag) {
        for (TraceRecord tr = realTop(); tr != null; tr = tr.getParent()) {
            TraceMarker tm = tr.getMarker();
            if (tm != null && (traceId == 0 || traceId == tm.getTraceId())) {
                tm.markFlags(flag);
                break;
            }
        }
    }

    @Override
    public void markRecordFlags(int flag) {
        TraceRecord tr = realTop();
        if (tr != null) {
            tr.markFlag(flag);
        }
    }

    @Override
    public void markErrorExpected() {
        // a frame without a Span shares the marker of the enclosing Span, which this call is not about
        TraceRecord tr = realTop();
        if (tr.hasFlag(TraceRecord.TRACE_BEGIN)) {
            tr.getMarker().markFlags(TraceMarker.EXPECTED_ERROR);
        }
    }


    @Override
    public boolean isInAnyTrace() {
        for (TraceRecord tr = realTop(); tr != null; tr = tr.getParent()) {
            if (tr.hasFlag(TraceRecord.TRACE_BEGIN) && tr.getMarker() != null) {
                return true;
            }
        }
        return false;
    }


    @Override
    public boolean isInTrace(int traceId) {
        for (TraceRecord tr = realTop(); tr != null; tr = tr.getParent()) {
            TraceMarker tm = tr.getMarker();
            if (tm != null && tm.getTraceId() == traceId) {
                return true;
            }
        }
        return false;
    }

}
