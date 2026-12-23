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
package com.jitlogic.zorka.instrument.db.jdbc;

/**
 * Carries connection data from a driver's call to the pool's call around it, on one thread: a call that returns a
 * wrapper learns what the call nested in it returned. A call sees only what ran inside it, never an earlier sibling.
 * The thread's state is dropped when its outermost call ends.
 */
final class CallNesting {

    private static final class State {
        int depth;
        ConnectionInfo last;
    }

    private final ThreadLocal<State> states = new ThreadLocal<State>();

    /** Begins a call. @return what {@link #exit} needs to restore */
    ConnectionInfo enter() {
        State s = states.get();
        if (s == null) {
            s = new State();
            states.set(s);
        }
        s.depth++;
        ConnectionInfo before = s.last;
        s.last = null;
        return before;
    }

    /** @return info of the last call that ran inside the current one; null when none did or knew it */
    ConnectionInfo nested() {
        State s = states.get();
        return s != null ? s.last : null;
    }

    /**
     * Ends a call.
     *
     * @param before result of its {@link #enter}
     * @param own    info of what the call returned, for the call around it; null when unknown or failed
     */
    void exit(ConnectionInfo before, ConnectionInfo own) {
        State s = states.get();
        if (s == null) {
            return; // an exit without an entry
        }
        if (--s.depth <= 0) {
            states.remove();
        } else {
            s.last = own != null ? own : before;
        }
    }
}
