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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Keeps a Span and its cross-thread members (Async Spans, resumed Spans) submitted or dropped together.
 * <p/>
 * The owner (the outermost Span of a thread's trace, or a root Async Span) calls {@link #close}; members
 * call {@link #memberEnded} when they end. Every transition happens under the group's own monitor and never
 * waits, so application threads are never blocked here.
 */
public class TraceGroup {

    /** Maximum number of ended member records kept while the owner is still open. */
    public static final int MAX_PENDING = 256;

    public enum State { OPEN, SUBMITTED, DROPPED }

    /** What the caller of {@link #memberEnded} does with the member's record. */
    public enum Decision { SUBMIT, DROP, PENDING, OVERFLOW }

    private State state = State.OPEN;

    private boolean wanted;

    private List<TraceRecord> pending;

    public synchronized State getState() {
        return state;
    }

    /**
     * A member ended.
     *
     * @param record    the member's finished record
     * @param ownSubmit true when the member's own rule says submit (it then also makes the owner keep the group)
     */
    public synchronized Decision memberEnded(TraceRecord record, boolean ownSubmit) {
        if (ownSubmit) {
            wanted = true;
            return Decision.SUBMIT;
        }
        switch (state) {
            case SUBMITTED:
                return Decision.SUBMIT;
            case DROPPED:
                return Decision.DROP;
            default:
                if (pending == null) {
                    pending = new ArrayList<TraceRecord>();
                }
                if (pending.size() >= MAX_PENDING) {
                    return Decision.OVERFLOW;
                }
                pending.add(record);
                return Decision.PENDING;
        }
    }

    /**
     * The owner ended: the group is submitted when the owner's own rule says so or a member wanted it, dropped
     * otherwise. Only the first call decides.
     *
     * @return the records that waited for the decision, in the order they ended (never null)
     */
    public synchronized List<TraceRecord> close(boolean ownSubmit) {
        if (state != State.OPEN) {
            return Collections.emptyList();
        }
        state = (ownSubmit || wanted) ? State.SUBMITTED : State.DROPPED;
        List<TraceRecord> ret = pending != null ? pending : Collections.<TraceRecord>emptyList();
        pending = null;
        return ret;
    }
}
