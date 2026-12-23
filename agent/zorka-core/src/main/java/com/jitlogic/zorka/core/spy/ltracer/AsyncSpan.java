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

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.TraceGroup;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * An open Async Span: the root record being built, and the group that decides about its emission. Attributes may
 * be set from any thread until the span is finished. Never refers to its key.
 * <p/>
 * A Span detached from a thread ({@link LTracer#detach}) is <em>attached</em> until its frame returns: the thread
 * still writes its record, so attributes, links and an end that come from other threads meanwhile are kept aside
 * and applied when the thread {@link #release releases} it. Reads see the attributes the record had at the detach
 * and those set from other threads since; ones the thread sets after the detach show only after release.
 */
public final class AsyncSpan extends AsyncTable.Entry {

    /** {@link #end}: the span was ended already (or abandoned). */
    public static final int END_NONE = -1;
    /** {@link #end}: the caller ended the span and finishes it now. */
    public static final int END_NOW = 0;
    /** {@link #end}: the span is still attached; the thread finishes it at release. */
    public static final int END_DEFERRED = 1;
    /** {@link #end}: the span was abandoned by its thread and is ended here for the first time: never emitted. */
    public static final int END_ABANDONED = 2;

    private final TraceRecord record;
    private final TraceGroup group;
    private final boolean owner;
    private boolean ended;
    private boolean abandoned;
    /** The detach made the record's marker a member (or owner) of {@link #group}; an abandon takes that back. */
    private boolean joinedGroup;

    private boolean attached;
    private boolean endPending;
    private long pendingStop;
    private Object pendingError;
    /** Attributes ({@code Integer} id, value) and links ({@code String[]} of attr ids and link) set while attached. */
    private List<Object[]> deferred;
    /** The record's attributes at the detach, read while attached (the thread still writes the record). */
    private Map<Integer, Object> attachedAttrs;

    /**
     * @param record the root record, with marker, ids and first attributes
     * @param group  the group the span belongs to
     * @param owner  true when the span owns the group (a Root Span), false when it is a member of its parent's
     */
    public AsyncSpan(TraceRecord record, TraceGroup group, boolean owner) {
        this(record, group, owner, false);
    }

    /**
     * @param attached true for a Span detached from a thread that has not returned from its frame yet
     */
    public AsyncSpan(TraceRecord record, TraceGroup group, boolean owner, boolean attached) {
        this.record = record;
        this.group = group;
        this.owner = owner;
        this.attached = attached;
        if (attached && record.getAttrs() != null) {
            this.attachedAttrs = new HashMap<Integer, Object>(record.getAttrs());
        }
    }

    public TraceGroup getGroup() {
        return group;
    }

    /** @return the Span's distributed trace context (set at begin, never changed) */
    public DTraceContext getContext() {
        return record.getMarker().getDstate();
    }

    public boolean isOwner() {
        return owner;
    }

    /** @return the Span's record (for the thread that detached it) */
    TraceRecord getRecord() {
        return record;
    }

    /** Sets an attribute unless the span has been finished already. */
    public synchronized void setAttr(int attrId, Object value) {
        if (ended) {
            return;
        }
        if (attached) {
            defer(new Object[]{attrId, value});
        } else {
            record.setAttr(attrId, value);
        }
    }

    /** Adds a link (see {@link LTraceHandler#addLink(TraceRecord, int, int, String)}) unless finished already. */
    public synchronized void addLink(int linksAttr, int droppedAttr, String link) {
        if (ended) {
            return;
        }
        if (attached) {
            defer(new Object[]{linksAttr, droppedAttr, link});
        } else {
            LTraceHandler.addLink(record, linksAttr, droppedAttr, link);
        }
    }

    private void defer(Object[] op) {
        if (deferred == null) {
            deferred = new ArrayList<Object[]>(2);
        }
        deferred.add(op);
    }

    /** @return the attribute, or null when the span has none */
    public synchronized Object getAttr(int attrId) {
        if (deferred != null) {
            for (int i = deferred.size() - 1; i >= 0; i--) {
                Object[] op = deferred.get(i);
                if (op.length == 2 && (Integer) op[0] == attrId) {
                    return op[1];
                }
            }
        }
        if (attached) {
            return attachedAttrs != null ? attachedAttrs.get(attrId) : null;
        }
        return record.getAttr(attrId);
    }

    /**
     * Ends the span: only the first caller does. An entry may be reachable under two keys for a moment (see
     * {@link AsyncTable#rekey}), so the remover ends it here before finishing it.
     *
     * @return {@link #END_NOW} when the caller finishes it now, {@link #END_DEFERRED} when it is still attached (the
     * end is kept, the thread emits it at release), {@link #END_ABANDONED} the first time after its thread
     * abandoned it, {@link #END_NONE} when it was ended already
     */
    public synchronized int end(long tstop, Object error) {
        if (abandoned) {
            abandoned = false;
            return END_ABANDONED;
        }
        if (ended) {
            return END_NONE;
        }
        ended = true;
        if (attached) {
            endPending = true;
            pendingStop = tstop;
            pendingError = error;
            return END_DEFERRED;
        }
        return END_NOW;
    }

    /** @return start time of the span (the tracer clock) */
    public long getTstart() {
        return record.getTstart();
    }

    /**
     * Called by the detaching thread once the frame has returned: applies what was kept aside.
     *
     * @return true when the span was ended meanwhile: the caller finishes it with {@link #getPendingStop()} and
     * {@link #getPendingError()}
     */
    synchronized boolean release() {
        attached = false;
        attachedAttrs = null;
        if (deferred != null) {
            for (Object[] op : deferred) {
                if (op.length == 2) {
                    record.setAttr((Integer) op[0], op[1]);
                } else {
                    LTraceHandler.addLink(record, (Integer) op[0], (Integer) op[1], (String) op[2]);
                }
            }
            deferred = null;
        }
        return endPending;
    }

    /** Called by {@link LTracer#detach} once the Span is in the table, when it made the marker join the group. */
    void setJoinedGroup() {
        joinedGroup = true;
    }

    /**
     * The thread did not return from the span's frame as expected: the span is never emitted (it expires). A nested
     * Span that the detach made a member of its trace's group leaves it again, so its frame pops as a plain Span.
     */
    synchronized void abandon() {
        if (joinedGroup && !owner) {
            record.getMarker().setGroup(null, false);
        }
        abandoned = !ended;
        ended = true;
        attached = false;
        endPending = false;
        deferred = null;
        attachedAttrs = null;
    }

    synchronized long getPendingStop() {
        return pendingStop;
    }

    synchronized Object getPendingError() {
        return pendingError;
    }

    /**
     * Finishes the span: end time, error, exceptions in symbolic form. An error makes the Span kept, like
     * {@code markError()} does for a synchronous one.
     *
     * @param tstop  end time (table clock)
     * @param error  null or {@code Boolean.FALSE}: none; a Throwable: error and exception; any other: error
     * @param symbols symbol registry of the agent
     * @return the record, ready to be submitted
     */
    public synchronized TraceRecord finish(long tstop, Object error, SymbolRegistry symbols) {
        ended = true;
        record.setTstop(tstop);
        if (error != null && !Boolean.FALSE.equals(error)) {
            record.getMarker().markFlags(TraceMarker.ERROR_MARK | TraceMarker.SUBMIT_TRACE);
            record.setErrors(Math.max(1, record.getErrors()));
            if (error instanceof Throwable) {
                record.setException(error);
            }
        }
        record.fixup(symbols, TraceHandler.getExceptionMessageRule());
        return record;
    }
}
