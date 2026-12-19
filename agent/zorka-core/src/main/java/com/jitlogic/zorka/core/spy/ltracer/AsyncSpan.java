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

/**
 * An open Async Span: the root record being built, and the group that decides about its emission. Attributes may
 * be set from any thread until the span is finished. Never refers to its key.
 */
public final class AsyncSpan extends AsyncTable.Entry {

    private final TraceRecord record;
    private final TraceGroup group;
    private final boolean owner;
    private boolean ended;

    /**
     * @param record the root record, with marker, ids and first attributes
     * @param group  the group the span belongs to
     * @param owner  true when the span owns the group (a Root Span), false when it is a member of its parent's
     */
    public AsyncSpan(TraceRecord record, TraceGroup group, boolean owner) {
        this.record = record;
        this.group = group;
        this.owner = owner;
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

    /** Sets an attribute unless the span has been finished already. */
    public synchronized void setAttr(int attrId, Object value) {
        if (!ended) {
            record.setAttr(attrId, value);
        }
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
            record.setErrors(1);
            if (error instanceof Throwable) {
                record.setException(error);
            }
        }
        record.fixup(symbols);
        return record;
    }
}
