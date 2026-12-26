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

package com.jitlogic.zorka.common.tracedata;

import java.io.IOException;
import java.io.Serializable;
import java.util.Random;

/**
 * Trace marker object marks beginning of a new trace. It can be attached
 * to current trace record at the beginning of a trace.
 */
public class TraceMarker implements SymbolicRecord, Serializable {

    /**
     * Minimum trace execution time required to further process trace
     */
    private static long minTraceTime = 50000000;

    /**
     * Overflow flag (set if some records in current trace have been skipped).
     */
    public static final int OVERFLOW_FLAG = 0x01;

    /**
     * Always submit trace (regardless of trace execution time etc.).
     */
    public static final int SUBMIT_TRACE = 0x02;

    public static final int ALL_METHODS = 0x04;

    /**
     * This flag instructs trace builder algorithm to drop frames whose execution time is too small
     */
    public static final int DROP_INTERIM = 0x08;

    /**
     * This flag instructs trace builder to log all method calls (on entry and on return/error)
     */
    public static final int TRACE_CALLS = 0x10;

    /**
     * Always drop trace (regardless of trace execution time etc.).
     */
    public static final int DROP_TRACE = 0x20;

    /**
     * Always submit method (regardles of its execution time).
     */
    public static final int SUBMIT_METHOD = 0x40;

    /** Add thread name attribute */
    public static final int THREAD_NAME_ATTR = 0x0100;

    /**
     * Trace error mark. This flag is used indicate that this trace ended with error condition (eg. HTTP/500).
     */
    public static final int ERROR_MARK = 0x1000;

    /**
     * Sent record mark. This flag is marked when trace is sent, before the outputs get it: it is the same for all of
     * them. What an output lost afterwards it marks for itself; see {@link #isUnsent}.
     */
    public static final int SENT_MARK = 0x2000;

    /**
     * The exception that leaves the method that began this Span is expected: by itself it does not make the Span an
     * error. Sent to zico, which judges exceptions itself. Nested Spans don't inherit it.
     */
    public static final int EXPECTED_ERROR = 0x4000;

    /**
     * The outputs to zico for {@link #markUnsent} and {@link #isUnsent}: one bit each. They name the receiver, not the
     * instance: after an agent reload the old output and the new one have the same.
     */
    public static final int EXTERNAL = 1, EMBEDDED = 2;

    /**
     * Trace ID (refers to symbol containing trace name)
     */
    private int traceId;

    /**
     * Trace start (wall clock time)
     */
    private long clock;

    /**
     * Minimum execution time of this trace
     */
    private long minimumTime;

    /**
     * Trace marker flags
     */
    private int flags;

    /** Distributed trace state */
    private DTraceContext dstate;

    /** Group that keeps this trace and its cross-thread members submitted or dropped together (not serialised). */
    private transient TraceGroup group;

    /** True when this marker owns {@link #group}, that is decides about it when its trace ends. */
    private transient boolean groupOwner;

    /**
     * See {@link #isUnsent}: the bits of the outputs that lost this Span. Written only under the lock of this marker,
     * as several threads may do so at the same time. Not part of {@link #flags}, which other threads change without it.
     */
    private transient byte unsent;

    /** See {@link #ids}. One reference, null until used: there is a marker for every Span, and few need it. */
    private transient Ids ids;

    /** Ids of a Span without a distributed context, for the outputs that share them. */
    public static final class Ids {

        /** Both halves of the trace id, and the span id. */
        public final long traceId1, traceId2, spanId;

        private Ids(Random rand) {
            traceId1 = rand.nextLong();
            traceId2 = rand.nextLong();
            spanId = rand.nextLong();
        }
    }

    public static long getMinTraceTime() {
        return minTraceTime;
    }


    public static void setMinTraceTime(long traceTime) {
        minTraceTime = traceTime;
    }


    /**
     * Creates new trace marker.
     *
     * @param root    root trace record
     * @param traceId trace ID
     * @param clock   current time (wall clock time)
     */
    public TraceMarker(TraceRecord root, int traceId, long clock) {
        this(traceId, clock);
        TraceMarker parent = root.getMarker();
        if (parent != null) {
            this.minimumTime = parent.getMinimumTime();
            this.flags = parent.getFlags() & ~EXPECTED_ERROR;
        } else {
            this.minimumTime = getMinTraceTime();
            this.flags = 0;
        }
    }


    public TraceMarker(int traceId, long clock) {
        this.traceId = traceId;
        this.clock = clock;
    }


    public int getTraceId() {
        return traceId;
    }

    public void setTraceId(int traceId) {
        this.traceId = traceId;
    }


    public long getClock() {
        return clock;
    }


    public void setClock(long clock) {
        this.clock = clock;
    }


    public long getMinimumTime() {
        return minimumTime;
    }


    public void setMinimumTime(long minimumTime) {
        this.minimumTime = minimumTime;
    }

    public DTraceContext getDstate() {
        return dstate;
    }

    public void setDstate(DTraceContext dstate) {
        this.dstate = dstate;
    }

    public TraceGroup getGroup() {
        return group;
    }

    public boolean isGroupOwner() {
        return groupOwner;
    }

    public void setGroup(TraceGroup group, boolean owner) {
        this.group = group;
        this.groupOwner = owner;
    }

    /**
     * True when this output to zico lost the chunk of this Span and its zico has surely not stored it: the Span's data
     * reaches that zico only in the chunk of a Span around it, which must not have {@link #SENT_MARK} for this Span.
     * <p/>
     * Needs no lock when the output's own thread asks: a Span around this one is queued after it, so that thread comes
     * after both writers of its bit, the application's thread (full queue) and itself (given up). A writer of another
     * bit never clears this one.
     *
     * @param output {@link #EXTERNAL} or {@link #EMBEDDED}
     */
    public boolean isUnsent(int output) {
        return (unsent & output) != 0;
    }

    /**
     * Called by the outputs to zico only, each for itself. Takes the lock of this marker: the threads of two outputs
     * and the application's thread may mark one Span at the same time.
     *
     * @param output {@link #EXTERNAL} or {@link #EMBEDDED}
     */
    public synchronized void markUnsent(int output) {
        unsent |= output;
    }

    /**
     * The ids of this Span for encoders whose outputs share them: the first that asks draws them, all others get the
     * same. Only for a Span without a distributed context ({@link #getDstate()} is null). They are deliberately not
     * made one: the Zipkin output sends every Span that has a context.
     *
     * @param rand the random numbers of the asking output
     */
    public synchronized Ids ids(Random rand) {
        if (ids == null) {
            ids = new Ids(rand);
        }
        return ids;
    }

    public int getFlags() {
        return flags;
    }


    public boolean hasFlag(int flag) {
        return 0 != (flags & flag);
    }


    public void setFlags(int flags) {
        this.flags = flags;
    }


    public void inheritFlags(int flags) {
        this.flags |= flags & OVERFLOW_FLAG;
    }


    public void markFlags(int flag) {
        this.flags |= flag;
    }


    @Override
    public void traverse(MetadataChecker checker) throws IOException {
        traceId = checker.checkSymbol(traceId, this);
    }

    @Override
    public String toString() {
        return "TraceMarker(" + traceId + ")";
    }
}
