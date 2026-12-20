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

package com.jitlogic.zorka.core.test.spy.support;

/**
 * Instrumented by the detach tests. The {@code serve*} methods begin a Span "P" and detach it on their return or
 * error path; the Probes are in the tests.
 */
public class AsyncDetachFixture {

    /** Calls a nested method that sleeps {@code ms}, then returns. */
    public void serve(Object key, long ms) {
        nested(ms);
    }

    /** Like {@link #serve}, with the direct form of detach. */
    public void serveDirect(Object key, long ms) {
        nested(ms);
    }

    /** Like {@link #serve}; the Probe ends the Span on another thread between the detach and the return. */
    public void serveLatched(Object key, long ms) {
        nested(ms);
    }

    /** Like {@link #serve}; its Span has an attribute, which the Probe reads on another thread while attached. */
    public void serveRouted(Object key, long ms) {
        nested(ms);
    }

    /** Like {@link #serve} but throws after the nested call. */
    public void serveFail(Object key, long ms) {
        nested(ms);
        throw new IllegalStateException("fail");
    }

    /** Hands {@code task} off ({@link #submit}), then sleeps {@code ms}; its Span "P" has the global minimum time. */
    public void serveHandOff(Object key, Runnable task, long ms) {
        submit(task);
        nested(ms);
    }

    /** Like {@link #serveHandOff}; its Span "P" is flagged SUBMIT_TRACE. */
    public void serveHandOffSubmit(Object key, Runnable task, long ms) {
        submit(task);
        nested(ms);
    }

    /** Begins a Span "O" and calls {@link #serve} inside it: the detached Span is nested. */
    public void outer(Object key, long ms) {
        serveNested(key, ms);
    }

    /** Begins a Span "N" (nested in "O") and detaches it on return. */
    public void serveNested(Object key, long ms) {
        nested(ms);
    }

    /** Begins a Span "O" and calls {@link #serveEarly} inside it. */
    public void outerEarly(Object key, Runnable detach) {
        serveEarly(key, detach);
    }

    /**
     * Begins a Span "N", runs {@code detach} (the direct form of detach, called early), then calls {@link #inner},
     * whose Span returns before "N" does and so abandons the detach.
     */
    public void serveEarly(Object key, Runnable detach) {
        detach.run();
        inner();
    }

    /** Begins a Span "I". */
    public void inner() {
        nested(1);
    }

    /** Begins a Span "P" and calls {@link #untraced}, whose detach Probe must not touch "P". */
    public void serveCallsUntraced(Object key) {
        untraced(key);
    }

    /** Not traced; has a detach Probe. */
    public void untraced(Object key) {
    }

    /** Traced, begins no Span, has a detach Probe. */
    public void noSpan(Object key) {
        nested(1);
    }

    /** The submit point of a hand-off. */
    public void submit(Runnable task) {
    }

    /** Resumes the key's context (a detached Span) on this thread. */
    public void work(Object key) {
        nested(1);
    }

    public void nested(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
