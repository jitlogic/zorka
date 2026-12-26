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
package com.jitlogic.zorka.instrument.spring.async;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;

import java.lang.reflect.Method;
import java.util.Map;

/**
 * The Probes of {@code @Async} calls (Spring Framework 6.0–7.1). {@code AsyncExecutionInterceptor.invoke} hands the
 * caller's Span off on the {@code MethodInvocation}, which is new for every call; the body of the lambda it submits
 * (the synthetic method {@code lambda$invoke$<n>} of the same class) runs only where the task runs, on any executor
 * and any kind of thread, encloses the {@code @Async} method and resumes the Span there. Tasks, executors and Futures
 * are neither wrapped nor replaced.
 */
final class AsyncProbes {

    static final String INTERCEPTOR = "org.springframework.aop.interceptor.AsyncExecutionInterceptor";
    static final String SUPPORT = "org.springframework.aop.interceptor.AsyncExecutionAspectSupport";
    static final String INVOCATION_TYPE = "org.aopalliance.intercept.MethodInvocation";
    static final String METHOD_TYPE = "java.lang.reflect.Method";

    static final String THIS = "THIS";
    static final String INVOCATION = "INVOCATION";
    static final String METHOD = "METHOD";
    /** Value of {@link #resumed} before the lambda frame of the record. */
    private static final String OUTER = "OUTER";

    /**
     * TRUE while the innermost {@code @Async} lambda frame of the thread is one that began its Span, else unset. A
     * task that runs inline on a thread already in a trace must not mark that trace's Span as an error.
     */
    final ThreadLocal<Boolean> resumed = new ThreadLocal<Boolean>();

    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    /** {@code AsyncExecutionAspectSupport.executors}: read on every call, so through a view. */
    private final DynView<Object> executors;

    AsyncProbes(ModuleContext ctx) {
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.executors = dyn.fieldView("executors");
    }

    void register(ProbeGroup group) {
        // javac numbers the lambda: the exact arguments keep the hook when its index changes
        group.add(
            spy.instrument("ASYNC_SUBMIT")
                .onEnter(spy.fetchArg(INVOCATION, 1), tracer.handOff(INVOCATION))
                .include(spy.byMethod(Spy.AC_PUBLIC, INTERCEPTOR, "invoke", null, INVOCATION_TYPE,
                    Spy.SM_NOARGS)),
            spy.instrument("ASYNC_RUN")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(INVOCATION, 1), spy.fetchArg(METHOD, 2), enter())
                .onReturn(exit())
                .onError(exit())
                .include(spy.byMethod(0, INTERCEPTOR, "lambda$invoke$*", null, INVOCATION_TYPE, METHOD_TYPE,
                    Spy.SM_NOARGS)),
            spy.instrument("ASYNC_ERROR")
                .onEnter(error())
                .include(spy.byMethod(0, SUPPORT, "handleError", "void", "java.lang.Throwable", METHOD_TYPE,
                    "java.lang.Object[]", Spy.SM_NOARGS)));
    }

    /** Entry of the lambda: resumes the caller's Span and names the {@code @Async} method and its executor. */
    SpyProcessor enter() {
        return rec -> {
            rec.put(OUTER, resumed.get() != null);
            boolean begun = tracer.resumeContext(rec.get(INVOCATION), TraceTypes.ASYNC, "async.queue.wait", true);
            set(begun);
            if (begun) {
                try {
                    attrs(rec.get(THIS), rec.get(METHOD));
                } catch (RuntimeException | LinkageError | InternalError e) {
                    // the attributes left unset; the Span and the application are not affected
                }
            }
            return rec;
        };
    }

    /** Exit of the lambda, by return or error: the flag is again that of the frame around it. */
    SpyProcessor exit() {
        return rec -> {
            set(Boolean.TRUE.equals(rec.get(OUTER)));
            return rec;
        };
    }

    /**
     * {@code handleError} gets every exception of an {@code @Async} method, also that of a {@code void} one, which
     * never leaves the lambda.
     */
    SpyProcessor error() {
        return rec -> {
            if (resumed.get() != null) {
                tracer.newFlags(Tracer.ERROR_MARK);
            }
            return rec;
        };
    }

    private void set(boolean value) {
        if (value) {
            resumed.set(Boolean.TRUE);
        } else {
            resumed.remove();
        }
    }

    private void attrs(Object interceptor, Object method) {
        String name = null;
        if (method instanceof Method) {
            Method m = (Method) method;
            tracer.newAttr("code.function.name", m.getDeclaringClass().getSimpleName() + "." + m.getName());
            Object byMethod = executors.of(interceptor);
            if (byMethod instanceof Map) {
                name = ExecutorNames.of(dyn, ((Map<?, ?>) byMethod).get(m));
            }
        }
        if (name == null) {
            name = ExecutorNames.threadPrefix(Thread.currentThread().getName());
        }
        if (name != null) {
            tracer.newAttr("executor.name", name);
        }
    }
}
