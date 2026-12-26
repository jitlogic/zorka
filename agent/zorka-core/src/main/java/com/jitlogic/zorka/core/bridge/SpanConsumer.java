/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.jitlogic.zorka.core.bridge;

import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;

import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * One registration of the service {@code spans} (tracing design § 10), as the tracer calls it. The operations are
 * function objects of the application, made of JDK types only:
 *
 * <table>
 * <caption>Operations</caption>
 * <tr><th>Operation</th><th>Type</th><th>Arguments and result</th></tr>
 * <tr><td>{@code begin}</td><td>{@code Function<Object[], Object[]>}</td><td>row {@code BEGIN_…} &rarr; row
 *     {@code BEGUN_…}, or null: no span wanted</td></tr>
 * <tr><td>{@code enter}</td><td>{@code BiFunction<Object, Object, Object>}</td><td>link, captured object &rarr; scope, or
 *     null: nothing to close</td></tr>
 * <tr><td>{@code leave}</td><td>{@code Consumer<Object>}</td><td>scope</td></tr>
 * <tr><td>{@code capture}</td><td>{@code Supplier<Object>}</td><td>&rarr; captured object, or null: no current
 *     span</td></tr>
 * <tr><td>{@code inject}</td><td>{@code BiConsumer<Object, BiConsumer<String, String>>}</td><td>link, setter of a
 *     header</td></tr>
 * <tr><td>{@code end}</td><td>{@code Consumer<Object[]>}</td><td>row {@code END_…}</td></tr>
 * <tr><td>{@code drop}</td><td>{@code Consumer<Object>}</td><td>link</td></tr>
 * </table>
 *
 * Numbers and booleans in rows are boxed; new elements only at the end of a row. Links, scopes and captured objects are
 * the application's: the Agent only keeps them and gives them back.
 *
 * <p>Every method may be called on any thread and never throws. It gives null, or does nothing, when the operation is
 * missing or fails. During the call the thread is quiet: nothing that the application does in it is traced or submitted.
 * The argument {@code handler} is the calling thread's, null when the caller has none at hand.
 *
 * <p>The object stands for its registration, and what it gave belongs to it. Callers keep the consumer beside a link
 * and compare it with {@link #active()}: every operation but {@code leave} goes only to the active consumer, {@code leave}
 * to the one that opened the scope, also after its removal. This class does not check it; all methods work after the
 * removal, only a failure is silent then.
 */
public final class SpanConsumer {

    /** Any object or null: link of the Span around the new one. */
    public static final int BEGIN_PARENT = 0;
    /** Any object or null: what {@code capture} gave where the work was handed off. */
    public static final int BEGIN_CAPTURED = 1;
    /** {@code String} or null: kind of the Span. */
    public static final int BEGIN_KIND = 2;
    /** {@code Long}: start in microseconds since the epoch. */
    public static final int BEGIN_START = 3;
    /** {@code Function<String, String>} or null: reads a header of the carrier, only during the call. */
    public static final int BEGIN_HEADER = 4;

    /** Any object or null: the application's object for the Span. */
    public static final int BEGUN_LINK = 0;
    /** {@code String}. */
    public static final int BEGUN_TRACE_ID = 1;
    /** {@code String} or null. */
    public static final int BEGUN_PARENT_ID = 2;
    /** {@code String} or null. */
    public static final int BEGUN_SPAN_ID = 3;

    /** Any object: link of the Span. */
    public static final int END_LINK = 0;
    /** {@code Long}: end in microseconds since the epoch. */
    public static final int END_TIME = 1;
    /** {@code String}: Trace Type. */
    public static final int END_TYPE = 2;
    /** {@code Map<String, Object>}. */
    public static final int END_ATTRIBUTES = 3;
    /** {@code String} or null: no error. */
    public static final int END_ERROR_TYPE = 4;
    /** {@code Throwable} or null. */
    public static final int END_ERROR = 5;
    /** {@code Boolean}: whether the Span is to be exported by its own rules ({@code ownSubmit}). */
    public static final int END_KEEP = 6;

    private enum Operation { BEGIN, ENTER, LEAVE, CAPTURE, INJECT, END, DROP }

    private static volatile SpanConsumer active;

    private final boolean idsOnly;
    private final Function<Object[], Object[]> begin;
    private final BiFunction<Object, Object, Object> enter;
    private final Consumer<Object> leave;
    private final Supplier<Object> capture;
    private final BiConsumer<Object, BiConsumer<String, String>> inject;
    private final Consumer<Object[]> end;
    private final Consumer<Object> drop;
    private final ServiceFailures failures;

    /**
     * Each operation may be null: it is missing then.
     *
     * @param idsOnly  the state of the service: it only gives and takes ids and is no output of Spans
     * @param failures those of this registration
     */
    public SpanConsumer(boolean idsOnly,
                        Function<Object[], Object[]> begin,
                        BiFunction<Object, Object, Object> enter,
                        Consumer<Object> leave,
                        Supplier<Object> capture,
                        BiConsumer<Object, BiConsumer<String, String>> inject,
                        Consumer<Object[]> end,
                        Consumer<Object> drop,
                        ServiceFailures failures) {
        this.idsOnly = idsOnly;
        this.begin = begin;
        this.enter = enter;
        this.leave = leave;
        this.capture = capture;
        this.inject = inject;
        this.end = end;
        this.drop = drop;
        this.failures = failures;
    }

    /** One volatile read. @return the consumer of the oldest registration, null when there is none */
    public static SpanConsumer active() {
        return active;
    }

    /** Only for the service {@code spans} of the Embedded Agent, and tests. @param consumer null clears the slot */
    public static void setActive(SpanConsumer consumer) {
        active = consumer;
    }

    /** @return whether the service only gives and takes ids, and gets no Spans */
    public boolean idsOnly() {
        return idsOnly;
    }

    /**
     * A Span begins.
     *
     * @return a row {@code BEGUN_…}, at least up to {@link #BEGUN_SPAN_ID} and with ids that are texts or null; null when
     *         no span is wanted
     */
    public Object[] begin(TraceHandler handler, Object parentLink, Object captured, String kind, long startMicros,
                          Function<String, String> header) {
        if (begin == null) {
            return null;
        }
        Object[] row = {parentLink, captured, kind, startMicros, header};
        return (Object[]) call(Operation.BEGIN, handler, row, null);
    }

    /**
     * A frame of the Span begins on this thread, or work resumes with what was captured; one of both may be null.
     *
     * @return the scope for {@link #leave}, null when there is nothing to close
     */
    public Object enter(TraceHandler handler, Object link, Object captured) {
        return enter != null ? call(Operation.ENTER, handler, link, captured) : null;
    }

    /** The frame returns, on the thread of {@link #enter}. */
    public void leave(TraceHandler handler, Object scope) {
        if (leave != null) {
            call(Operation.LEAVE, handler, scope, null);
        }
    }

    /** @return what the thread has now, for the one that takes over its work; null when it is in no span */
    public Object capture(TraceHandler handler) {
        return capture != null ? call(Operation.CAPTURE, handler, null, null) : null;
    }

    /** Writes the headers of an outbound call. */
    public void inject(TraceHandler handler, Object link, BiConsumer<String, String> header) {
        if (inject != null) {
            call(Operation.INJECT, handler, link, header);
        }
    }

    /** The Span has ended. */
    public void end(TraceHandler handler, Object link, long endMicros, String traceType, Map<String, Object> attributes,
                    String errorType, Throwable error, boolean keep) {
        if (end != null) {
            Object[] row = {link, endMicros, traceType, attributes, errorType, error, keep};
            call(Operation.END, handler, row, null);
        }
    }

    /** The tracer has given the Span up. */
    public void drop(TraceHandler handler, Object link) {
        if (drop != null) {
            call(Operation.DROP, handler, link, null);
        }
    }

    /** Every call goes through here. Failures are reported before the thread is loud again: logging one runs its code. */
    private Object call(Operation operation, TraceHandler handler, Object first, Object second) {
        // before currentHandler(): a thread's first call creates the handler
        boolean inSubmit = MainSubmitter.setInSubmit(true);
        TraceHandler own = handler;
        boolean disabled = false;
        try {
            if (own == null) {
                own = MainSubmitter.currentHandler();
            }
            if (own != null) {
                disabled = own.setDisabled(true);
            }
            return apply(operation, first, second);
        } catch (Throwable e) {
            failures.failed(e);
            return null;
        } finally {
            if (own != null) {
                own.setDisabled(disabled); // the one from above, even if the tracer has been replaced meanwhile
            }
            MainSubmitter.setInSubmit(inSubmit);
        }
    }

    /** Casts the results too, so that one of a wrong type is a failure of the call. */
    @SuppressWarnings("unchecked")
    private Object apply(Operation operation, Object first, Object second) {
        switch (operation) {
            case BEGIN:
                return begun(begin.apply((Object[]) first));
            case ENTER:
                return enter.apply(first, second);
            case LEAVE:
                leave.accept(first);
                return null;
            case CAPTURE:
                return capture.get();
            case INJECT:
                inject.accept(first, (BiConsumer<String, String>) second);
                return null;
            case END:
                end.accept((Object[]) first);
                return null;
            default:
                drop.accept(first);
                return null;
        }
    }

    private static Object[] begun(Object[] row) {
        if (row == null) {
            return null;
        }
        if (row.length <= BEGUN_SPAN_ID) {
            throw new IllegalArgumentException("begin gave a row of " + row.length + " elements");
        }
        for (int i = BEGUN_TRACE_ID; i <= BEGUN_SPAN_ID; i++) {
            if (row[i] != null && !(row[i] instanceof String)) {
                throw new IllegalArgumentException("begin gave an id that is no String at position " + i);
            }
        }
        return row;
    }
}
