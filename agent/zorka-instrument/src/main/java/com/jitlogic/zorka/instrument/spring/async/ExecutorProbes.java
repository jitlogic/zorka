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

import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.GaugeSet;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.TypeCheck;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * The Probes of Spring's executors (Spring Framework 6.0–7.1). {@code EXECUTOR_TRACK} tracks the JDK pool of every
 * executor and scheduler bean when it is initialized, for the gauges of the set {@code executor}; its getters run
 * only on the collector thread. {@code EXECUTOR_REJECTED} counts the {@code TaskRejectedException}s that leave an
 * executor's entry points, once per call of the application.
 */
final class ExecutorProbes {

    static final String SUPPORT = "org.springframework.scheduling.concurrent.ExecutorConfigurationSupport";
    static final String POOL_EXECUTOR = "org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor";
    static final String POOL_SCHEDULER = "org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler";
    static final String SIMPLE_EXECUTOR = "org.springframework.core.task.SimpleAsyncTaskExecutor";

    /** The methods that accept a task. */
    static final String ENTRY_POINTS = "~(execute|submit|submitListenable|submitCompletable"
        + "|schedule|scheduleAtFixedRate|scheduleWithFixedDelay)";

    static final String THIS = "THIS";
    static final String POOL = "POOL";
    static final String NAME = "NAME";
    static final String EX = "EX";

    private static final TypeCheck REJECTED = TypeCheck.of("org.springframework.core.task.TaskRejectedException");

    private final ProbeGroup group;
    private final Spy spy;
    private final Dyn dyn;
    private final GaugeSet pools;
    private final CounterMetric rejections;

    ExecutorProbes(ModuleContext ctx, ProbeGroup group) {
        this.group = group;
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.pools = group.metrics().gaugeSet("executor", "executor.name")
            .gauge("executor.active", "{thread}", null, "activeCount")
            .gauge("executor.pool.size", "{thread}", null, "poolSize")
            .gauge("executor.pool.max", "{thread}", null, "maximumPoolSize")
            .gauge("executor.queue", "{task}", null, "queue", "size")
            .gauge("executor.completed", "{task}", null, "completedTaskCount");
        this.rejections = group.metrics().counter("executor.rejected", "{task}", "executor.rejected",
            "executor.name");
    }

    void register() {
        group.add(
            spy.instrument("EXECUTOR_TRACK")
                .onReturn(spy.fetchArg(THIS, 0), pool(), spy.trackState(pools, POOL, NAME))
                .include(spy.byMethod(Spy.AC_PUBLIC, SUPPORT, "initialize", "void", Spy.SM_NOARGS)),
            // entry points call each other: the guard leaves the call of the application
            spy.instrument("EXECUTOR_REJECTED")
                .onError(spy.fetchArg(THIS, 0), spy.fetchError(EX), rejected())
                .include(spy.byMethod(POOL_EXECUTOR, ENTRY_POINTS), spy.byMethod(POOL_SCHEDULER, ENTRY_POINTS),
                    spy.byMethod(SIMPLE_EXECUTOR, ENTRY_POINTS))
                .guard("executor.rejected"));
    }

    /** The JDK pool of the executor and its name; an executor that is no {@code ThreadPoolExecutor} is left out. */
    SpyProcessor pool() {
        return rec -> {
            Object executor = rec.get(THIS);
            Object pool = dyn.get(executor, ".executor");
            if (pool instanceof ThreadPoolExecutor) {
                rec.put(POOL, pool);
                rec.put(NAME, ExecutorNames.of(dyn, executor));
            }
            return rec;
        };
    }

    /** Counts a {@code TaskRejectedException} under the executor's name, else that of its class. */
    SpyProcessor rejected() {
        return rec -> {
            Object executor = rec.get(THIS);
            if (executor != null && REJECTED.is(rec.get(EX))) {
                String name = ExecutorNames.of(dyn, executor);
                rejections.add(1, name != null ? name : className(executor.getClass()));
            }
            return rec;
        };
    }

    /** The simple class name; the full one of an anonymous class, which has no simple name. */
    private static String className(Class<?> type) {
        String simple = type.getSimpleName();
        return simple.isEmpty() ? type.getName() : simple;
    }
}
