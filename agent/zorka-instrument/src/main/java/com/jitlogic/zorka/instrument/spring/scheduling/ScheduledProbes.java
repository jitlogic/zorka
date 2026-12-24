/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.spring.scheduling;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.WeakIdentityMap;
import com.jitlogic.zorka.instrument.spring.jobs.JobMetrics;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * The Probes of Spring's {@code @Scheduled}, Spring Framework 6.0 to 7.1 (group {@code jobs}).
 *
 * <ul>
 *   <li>{@code SCHEDULED_RUN}: one run of a method: a {@code job} Span and a record of {@code job.duration}.</li>
 *   <li>{@code SCHEDULED_REACTIVE_NAME}: a method that returns a Publisher (from 6.1) is called once, when the bean is
 *       made; the runnable made here subscribes to that Publisher at every run. Only this call sees the bean and the
 *       method, so it keeps the job name for the runnable.</li>
 *   <li>{@code SCHEDULED_REACTIVE_BEGIN}: the subscription of a run, whose subscriber is new for every run and the key
 *       of the run's Async Span.</li>
 *   <li>{@code SCHEDULED_REACTIVE_END}: the terminal signals and the cancel ({@code run()}) of that subscriber, on any
 *       thread. The first of them ends the run; a cancelled run is not counted.</li>
 * </ul>
 *
 * <p>The Publisher is never subscribed to, wrapped or read.</p>
 *
 * <p>A run whose bean or method cannot be read has no name: it gets no Span and is not counted.</p>
 *
 * <p>Record fields: {@code THIS}, {@code BEAN}, {@code METHOD}, {@code RESULT} (the runnable made), {@code SUBSCRIBER},
 * {@code SIGNAL} (name of the ending method), {@code ERR}, {@code JOB_SYSTEM} and {@code JOB_NAME} (the values of the
 * attributes and labels).</p>
 */
final class ScheduledProbes {

    private static final String SCHEDULING = "org.springframework.scheduling.";
    private static final String RUNNABLE = SCHEDULING + "support.ScheduledMethodRunnable";
    private static final String REACTIVE = SCHEDULING + "annotation.ScheduledAnnotationReactiveSupport";
    private static final String SUBSCRIBING_RUNNABLE = REACTIVE + "$SubscribingRunnable";
    private static final String TRACKING_SUBSCRIBER = REACTIVE + "$TrackingSubscriber";

    /** Most reactive methods and most open reactive runs kept, as {@code tracer.async.max}. */
    private static final int MAX_KEPT = 10000;

    private static final String THIS = "THIS";
    private static final String BEAN = "BEAN";
    private static final String METHOD = "METHOD";
    private static final String RESULT = "RESULT";
    private static final String SUBSCRIBER = "SUBSCRIBER";
    private static final String SIGNAL = "SIGNAL";
    private static final String ERR = "ERR";
    private static final String SYSTEM = "JOB_SYSTEM";
    private static final String NAME = "JOB_NAME";

    /** A reactive run between its subscription and its end. */
    private static final class Run {

        private final String name;
        private final long start = System.nanoTime();

        Run(String name) {
            this.name = name;
        }
    }

    private final ModuleContext ctx;
    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final JobMetrics metrics;
    private final TracerModule tracing;

    /** Job names by the runnables of reactive methods. */
    private final WeakIdentityMap<String> names = new WeakIdentityMap<String>(MAX_KEPT);
    /** Open reactive runs by their subscribers. */
    private final WeakIdentityMap<Run> runs = new WeakIdentityMap<Run>(MAX_KEPT);

    ScheduledProbes(ModuleContext ctx, JobMetrics metrics, TracerModule tracing) {
        this.ctx = ctx;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.metrics = metrics;
        this.tracing = tracing;
    }

    /** @return number of reactive runs without an end */
    int runs() {
        return runs.size();
    }

    void register() {
        metrics.group().add(run(), reactiveName(), reactiveBegin(), reactiveEnd());
    }

    private SpyDefinition run() {
        return spy.instrument("SCHEDULED_RUN")
            .include(spy.byMethod(0, RUNNABLE, "run", "void", Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(THIS, 0), runName(), tracing.traceEnabled() ? spy.subchain(
                tracer.begin(TraceTypes.JOB, tracing.minTraceTime()),
                tracer.formatAttrs(ctx.agentAttrs(), JobMetrics.JOB_SYSTEM, JobMetrics.SPRING_SCHEDULING,
                    JobMetrics.JOB_NAME, "${" + NAME + "}"),
                tracing.dtraceEnabled() ? tracer.dtraceInput(tracing.dtraceInputFlags(), Tracer.DFK_JOB) : null) : null)
            .onError(spy.fetchError(ERR), spy.format(Spy.ERROR_TYPE, "${" + ERR + ".class.name}"),
                tracer.markError(), spy.markError())
            .onReturn(metrics.successStats(SYSTEM, NAME))
            .onSubmit(spy.callStats(metrics.duration(), "T", SYSTEM, NAME));
    }

    private SpyDefinition reactiveName() {
        return spy.instrument("SCHEDULED_REACTIVE_NAME")
            .include(spy.byMethod(0, REACTIVE, "createSubscriptionRunnable", "java.lang.Runnable",
                "java.lang.reflect.Method", "java.lang.Object",
                SCHEDULING + "annotation.Scheduled", "java.util.function.Supplier", "java.util.List",
                Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(METHOD, 0), spy.fetchArg(BEAN, 1))
            .onReturn(spy.fetchRetVal(RESULT), (SpyProcessor) rec -> {
                names.put(rec.get(RESULT), jobName(rec.get(BEAN), rec.get(METHOD)));
                return rec;
            });
    }

    private SpyDefinition reactiveBegin() {
        return spy.instrument("SCHEDULED_REACTIVE_BEGIN")
            .include(spy.byMethod(0, SUBSCRIBING_RUNNABLE, "subscribe", "void",
                TRACKING_SUBSCRIBER, "io.micrometer.observation.Observation", Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(SUBSCRIBER, 1), beginRun(),
                tracing.traceEnabled() ? spy.subchain(
                    tracer.asyncBegin(TraceTypes.JOB, SUBSCRIBER),
                    new AgentAttrs(spy, tracer, SUBSCRIBER, ctx.agentAttrs()),
                    tracer.asyncAttr(SUBSCRIBER, JobMetrics.JOB_SYSTEM, SYSTEM),
                    tracer.asyncAttr(SUBSCRIBER, JobMetrics.JOB_NAME, NAME)) : null);
    }

    private SpyDefinition reactiveEnd() {
        return spy.instrument("SCHEDULED_REACTIVE_END")
            .include(spy.byMethod(0, TRACKING_SUBSCRIBER, "onComplete", "void", Spy.SM_NOARGS),
                spy.byMethod(0, TRACKING_SUBSCRIBER, "onError", "void", "java.lang.Throwable", Spy.SM_NOARGS),
                spy.byMethod(0, TRACKING_SUBSCRIBER, "run", "void", Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(THIS, 0), spy.fetchOptArg(ERR, 1), spy.get(SIGNAL, ".CTX", "methodName"), endRun());
    }

    /**
     * Opens the run of the subscriber under the name of its runnable; drops one without a name, and one that finds the
     * map full.
     */
    private SpyProcessor beginRun() {
        return rec -> {
            String name = names.get(rec.get(THIS));
            if (name == null) {
                return null;
            }
            rec.put(SYSTEM, JobMetrics.SPRING_SCHEDULING);
            rec.put(NAME, name);
            // an Async Span of a run that is not kept would have no end
            return runs.put(rec.get(SUBSCRIBER), new Run(name)) ? rec : null;
        };
    }

    /** Ends the open run of the subscriber: of signals that race, the one that takes it out of the map. */
    private SpyProcessor endRun() {
        final CallMetric duration = metrics.duration();
        return rec -> {
            Object subscriber = rec.get(THIS);
            Run run = runs.remove(subscriber);
            if (run == null) {
                return rec;
            }
            long nanos = System.nanoTime() - run.start;
            Object error = rec.get(ERR);
            tracer.asyncSpanEnd(subscriber, error);
            Object signal = rec.get(SIGNAL);
            if ("onError".equals(signal)) {
                duration.record(nanos, error != null ? error.getClass().getName() : null,
                    JobMetrics.SPRING_SCHEDULING, run.name);
            } else if ("onComplete".equals(signal)) {
                duration.record(nanos, null, JobMetrics.SPRING_SCHEDULING, run.name);
                metrics.recordSuccess(JobMetrics.SPRING_SCHEDULING, run.name);
            }
            return rec;
        };
    }

    /** Names the run by the bean and the method of the runnable in {@code THIS}; drops one without a name. */
    private SpyProcessor runName() {
        return rec -> {
            Object runnable = rec.get(THIS);
            String name = jobName(dyn.call(runnable, "getTarget"), dyn.call(runnable, "getMethod"));
            if (name == null) {
                return null;
            }
            rec.put(SYSTEM, JobMetrics.SPRING_SCHEDULING);
            rec.put(NAME, name);
            return rec;
        };
    }

    /**
     * {@code <class>.<method>}: the simple name of the bean's class, without what a CGLIB proxy adds to it; for a JDK
     * proxy that of the interface that declares the method.
     *
     * @return the name; null without a bean or when {@code method} is no {@code Method}
     */
    static String jobName(Object bean, Object method) {
        if (bean == null || !(method instanceof Method)) {
            return null;
        }
        Method m = (Method) method;
        Class<?> c = bean.getClass();
        return simpleName(Proxy.isProxyClass(c) ? m.getDeclaringClass() : c) + "." + m.getName();
    }

    private static String simpleName(Class<?> c) {
        String full = c.getName();
        String last = full.substring(full.lastIndexOf('.') + 1);
        int proxy = last.indexOf("$$");
        if (proxy > 0) {
            String user = last.substring(0, proxy);
            return user.substring(user.lastIndexOf('$') + 1);
        }
        String simple = null;
        try {
            simple = c.getSimpleName();
        } catch (LinkageError e) {
            // a class around this one may be missing
        }
        return simple != null && !simple.isEmpty() ? simple : last;
    }
}
