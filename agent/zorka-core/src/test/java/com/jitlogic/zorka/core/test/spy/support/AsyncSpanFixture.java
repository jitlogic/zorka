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
 * Instrumented by the Async Span tests: each method is a Probe site. The bodies do nothing; what the tests look
 * at is what the Probes (processors) do on entry.
 */
public class AsyncSpanFixture {

    /** A Span "P" of the global minimum time that begins an Async Span keyed by the first argument. */
    public void inSpan(Object key, Runnable body) {
        if (body != null) {
            body.run();
        }
    }

    /** Like {@link #inSpan} but the Span "P" is always kept. */
    public void inSpanKept(Object key, Runnable body) {
        if (body != null) {
            body.run();
        }
    }

    /** Like {@link #inSpan} but the Span "P" is kept only when it takes 10 s. */
    public void inSpanLong(Object key, Runnable body) {
        if (body != null) {
            body.run();
        }
    }

    /** A Span "P" that begins its Async Span with the direct call form. */
    public void inSpanDirect(Object key, Runnable body) {
        if (body != null) {
            body.run();
        }
    }

    /** A Span "P" whose context is one that drops the trace, then an Async Span with the direct call form. */
    public void inSpanDropped(Object key, Runnable body) {
        if (body != null) {
            body.run();
        }
    }

    /** Begins an Async Span in no Span at all. */
    public void root(Object key) {
    }

    /** An inbound call: begins an Async Span from the trace context of the carrier (second argument). */
    public void inbound(Object key, Object carrier) {
    }

    /** Sets attribute "myattr" of the key's Async Span to the second argument. */
    public void attr(Object key, String value) {
    }

    /** Ends the key's Async Span; the second argument is the error (null: none). */
    public void end(Object key, Object error) {
    }

    /** Ends the key's Async Span (second argument: the error) and counts it into a metric. */
    public void endStats(Object key, Object error) {
    }

    /** Like {@link #endStats}, with {@code ERROR_TYPE} preset by the Probe. */
    public void endPreset(Object key, Object error) {
    }
}
