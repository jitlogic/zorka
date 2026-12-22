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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.libs;

/**
 * Hand-over between the {@code websocket} Probes of one traced message, owned by one Module instance: the thread's
 * open {@code websocket} trace (a servlet message of W1 or a STOMP dispatch of W3) and the error recorded for it by a
 * nested Probe (W1e, W4), until the beginning Probe exits and attaches it at the trace's root. A trace begun inside
 * another one on the same thread pushes an entry and restores the outer one when it ends.
 */
final class WebSocketStash {

    /** A servlet message trace (W1). */
    static final int MESSAGE = 1;
    /** A STOMP dispatch trace (W3). */
    static final int STOMP = 2;

    /** One open trace of the thread. */
    static final class Open {
        final int kind;
        final Open outer;
        /** {@code error.type} recorded for the trace, or null. */
        String error;

        Open(int kind, Open outer) {
            this.kind = kind;
            this.outer = outer;
        }
    }

    private final ThreadLocal<Open> current = new ThreadLocal<Open>();

    /** A trace of {@code kind} began on this thread; @return its entry */
    Open push(int kind) {
        Open o = new Open(kind, current.get());
        current.set(o);
        return o;
    }

    /** The trace {@code o} ended: the thread's open trace is the one outside it again. */
    void pop(Open o) {
        if (o.outer != null) {
            current.set(o.outer);
        } else {
            current.remove();
        }
    }

    /**
     * Records {@code errorType} for the thread's innermost open trace when it is of {@code kind} and has no error yet.
     */
    void error(int kind, String errorType) {
        Open o = current.get();
        if (o != null && o.kind == kind && o.error == null) {
            o.error = errorType;
        }
    }
}
