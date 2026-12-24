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
package com.jitlogic.zorka.instrument.spring.integration;

import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.Metrics;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.agent.TracerModule;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * What the Probes of Probe Group {@code integration} have in common: they read Spring Integration's objects (through
 * views, never throwing), and begin and fail the {@code integration} Span of the hooked frame.
 */
final class SiObjects {

    static final String THIS = "THIS";
    static final String ERROR = "ERR";

    /** Attribute and record field: name of the component. */
    static final String ENDPOINT = "integration.endpoint";
    /** Attribute and record field: type of the component. */
    static final String COMPONENT_TYPE = "integration.component.type";

    private static final String ERROR_ATTR = "error.type";
    private static final String REPLY_TIMEOUT = "reply_timeout";
    private static final int MAX_CAUSES = 16;
    private static final int MAX_TIMEOUT_DEPTH = 8;

    private static final TypeCheck MESSAGE = TypeCheck.of("org.springframework.messaging.Message");
    private static final TypeCheck TIMEOUT = TypeCheck.of("org.springframework.integration.MessageTimeoutException");

    private final ModuleContext ctx;
    private final Spy spy;
    private final Dyn dyn;
    private final Tracer tracer;
    private final TracerModule tm;
    private final CounterMetric timeouts;
    private final SpyProcessor failed;

    SiObjects(ModuleContext ctx, Metrics metrics, TracerModule tm) {
        this.ctx = ctx;
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.tracer = ctx.tracer();
        this.tm = tm;
        this.timeouts = metrics.counter("integration.gateway.timeouts", "{timeout}", "integration.gateway", ENDPOINT);
        this.failed = trace()
            ? spy.subchain(tracer.attr(ERROR_ATTR, Spy.ERROR_TYPE), tracer.markError()) : rec -> rec;
    }

    /** @return true when the Probes have Spans */
    boolean trace() {
        return tm.traceEnabled();
    }

    /** {@code integration.endpoint} and {@code integration.component.type} of {@code THIS}; null when it has none. */
    SpyProcessor component() {
        return rec -> {
            SiComponentView c = null;
            Object name = null;
            Object type = null;
            try {
                c = dyn.as(SiComponentView.class, rec.get(THIS));
                name = c != null ? c.getComponentName() : null;
            } catch (Throwable e) {
                // never into the application
            }
            try {
                type = c != null ? c.getComponentType() : null;
            } catch (Throwable e) {
                // never into the application
            }
            rec.put(ENDPOINT, string(name));
            rec.put(COMPONENT_TYPE, string(type));
            return rec;
        };
    }

    /**
     * Begins the Span of the frame, with the component's attributes; null with the tracer off.
     *
     * @param kind {@code Tracer.DFK_*}
     */
    SpyProcessor begin(int kind) {
        return trace() ? spy.subchain(processors(
            tracer.begin(TraceTypes.INTEGRATION, tm.minTraceTime()),
            tm.dtraceEnabled() ? tracer.dtraceInput(tm.dtraceInputFlags(), kind) : null,
            tracer.formatAttrs(ctx.agentAttrs()),
            tracer.attr(ENDPOINT, ENDPOINT),
            tracer.attr(COMPONENT_TYPE, COMPONENT_TYPE))) : null;
    }

    /** {@link Spy#ERROR_TYPE} from the exception in {@code ERR}: Spring Integration wraps what a handler throws. */
    SpyProcessor errorType() {
        return rec -> {
            rec.put(Spy.ERROR_TYPE, rootCause(rec.get(ERROR)));
            return rec;
        };
    }

    /** Marks the Span the thread is in as an error of {@link Spy#ERROR_TYPE}; null with the tracer off. */
    SpyProcessor failed() {
        return trace() ? failed : null;
    }

    /**
     * A reply timeout, by its result or its exception: an error of the Span the thread is in, also when the Probe began
     * none, and one of {@code integration.gateway.timeouts}.
     */
    Map<String, Object> replyTimeout(Map<String, Object> rec) {
        rec.put(Spy.ERROR_TYPE, REPLY_TIMEOUT);
        failed.process(rec);
        timeouts.add(1, string(rec.get(ENDPOINT)));
        return rec;
    }

    /** @return true when the exception in {@code ERR} or one of its causes is Spring Integration's reply timeout */
    static boolean isTimeout(Map<String, Object> rec) {
        try {
            Object error = rec.get(ERROR);
            Throwable c = error instanceof Throwable ? (Throwable) error : null;
            for (int i = 0; c != null && i <= MAX_TIMEOUT_DEPTH; i++) {
                if (TIMEOUT.is(c)) {
                    return true;
                }
                c = c.getCause();
            }
        } catch (Throwable e) {
            // none found so far
        }
        return false;
    }

    /**
     * Copies the trace context headers of the {@code Message} in {@code field} for {@code dtraceInput}; an object that is
     * no message has none.
     */
    SpyProcessor headers(String field) {
        return rec -> {
            try {
                Object message = rec.get(field);
                Object headers = MESSAGE.is(message) ? dyn.as(SiMessageView.class, message).getHeaders() : null;
                if (headers instanceof Map) {
                    for (String name : Tracer.CTX_HEADERS) {
                        Object v = ((Map<?, ?>) headers).get(name);
                        if (v != null) {
                            rec.put(name, v instanceof byte[]
                                ? new String((byte[]) v, StandardCharsets.UTF_8) : v.toString());
                        }
                    }
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** @return class name of the deepest cause */
    private static String rootCause(Object error) {
        if (!(error instanceof Throwable)) {
            return null;
        }
        Throwable c = (Throwable) error;
        try {
            for (int i = 0; i < MAX_CAUSES; i++) {
                Throwable next = c.getCause();
                if (next == null || next == c) {
                    break;
                }
                c = next;
            }
        } catch (Throwable e) {
            // the cause found so far
        }
        return c.getClass().getName();
    }

    private static String string(Object o) {
        return o instanceof String ? (String) o : null;
    }

    /** @return the arguments that are not null */
    static SpyDefArg[] args(SpyDefArg... args) {
        List<SpyDefArg> ret = new ArrayList<SpyDefArg>();
        for (SpyDefArg a : args) {
            if (a != null) {
                ret.add(a);
            }
        }
        return ret.toArray(new SpyDefArg[0]);
    }

    private static SpyProcessor[] processors(SpyProcessor... processors) {
        List<SpyProcessor> ret = new ArrayList<SpyProcessor>();
        for (SpyProcessor p : processors) {
            if (p != null) {
                ret.add(p);
            }
        }
        return ret.toArray(new SpyProcessor[0]);
    }
}
