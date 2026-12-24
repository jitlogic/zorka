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
     * Sent record mark. This flag is marked when trace is sent, before the outputs get it; see {@link #isUnsent}.
     */
    public static final int SENT_MARK = 0x2000;

    /**
     * The exception that leaves the method that began this Span is expected: by itself it does not make the Span an
     * error. Sent to zico, which judges exceptions itself. Nested Spans don't inherit it.
     */
    public static final int EXPECTED_ERROR = 0x4000;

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
     * See {@link #isUnsent}. Not one of {@link #flags}: the output's thread sets it, and must not write a field that
     * other threads change.
     */
    private transient boolean unsent;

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
     * True when the output to zico lost the chunk of this Span and zico has surely not stored it: the Span's data
     * reaches zico only in the chunk of a Span around it, which must not have {@link #SENT_MARK} for this Span.
     */
    public boolean isUnsent() {
        return unsent;
    }

    /**
     * Called by the output to zico only. Needs no lock: a Span around this one is queued after it, so the output's
     * thread, which reads the mark, comes after both the application's thread (full queue) and itself (given up).
     */
    public void markUnsent() {
        unsent = true;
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
