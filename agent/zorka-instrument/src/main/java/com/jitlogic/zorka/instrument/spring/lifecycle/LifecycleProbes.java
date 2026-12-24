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
package com.jitlogic.zorka.instrument.spring.lifecycle;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.GaugeMetric;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;

import java.time.Duration;
import java.util.Arrays;

/**
 * The Probes of {@code spring/lifecycle}. The run listeners are one object per run of {@code SpringApplication},
 * called once per stage whatever listeners the application has; of several runs in one JVM the last call wins.
 * {@code ready} is read where it returns: Boot fails a run whose ready listeners throw, and calls {@code failed} with
 * no listeners then. It is left out when the context no longer runs by then: a runner closed it before (Boot 3 does not
 * call {@code ready} then, Boot 4 calls it and tells no listener), or a ready listener closed it, although Boot
 * published the event.
 *
 * <p>{@code SPRING_HEALTH} hooks the indicators themselves, so it sees the checks the application asks for and never
 * asks for one. Its guard makes an adapter and the indicator it calls one check, under the outer one.</p>
 */
final class LifecycleProbes {

    private static final String RUN_LISTENERS = "org.springframework.boot.SpringApplicationRunListeners";
    private static final String CONTEXT = "org.springframework.context.ConfigurableApplicationContext";
    private static final String DURATION = "java.time.Duration";
    private static final String AVAILABILITY = "org.springframework.boot.availability.";

    private static final String BOOT3_HEALTH = "org.springframework.boot.actuate.health.";
    private static final String BOOT4_HEALTH = "org.springframework.boot.health.contributor.";
    private static final String HEALTH_GUARD = "spring.health";

    private static final String TOOK = "TOOK";
    private static final String APP_CONTEXT = "APP_CONTEXT";
    private static final String EVENT = "EVENT";
    private static final String THIS = "THIS";
    private static final String CONTRIBUTOR = "CONTRIBUTOR";
    private static final String RET = "RET";
    private static final String ERR = "ERR";

    private final Spy spy;
    private final Dyn dyn;
    private final ProbeGroup group;

    LifecycleProbes(ModuleContext ctx, ProbeGroup group) {
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.group = group;
    }

    void runListeners(GaugeMetric startedTime, GaugeMetric readyTime, GaugeMetric ready) {
        group.add(
            spy.instrument("SPRING_RUN_STARTING")
                .onEnter(flag(ready, false))
                .include(spy.byMethod(0, RUN_LISTENERS, "starting", null)),
            spy.instrument("SPRING_RUN_STARTED")
                .onEnter(spy.fetchArg(TOOK, 2), seconds(startedTime))
                .include(stage("started")),
            spy.instrument("SPRING_RUN_READY")
                .onReturn(spy.fetchArg(APP_CONTEXT, 1), running(), spy.fetchArg(TOOK, 2), seconds(readyTime),
                    flag(ready, true))
                .include(stage("ready")),
            spy.instrument("SPRING_RUN_FAILED")
                .onEnter(flag(ready, false))
                .include(spy.byMethod(0, RUN_LISTENERS, "failed", null)));
    }

    /** Drops the record of a context that says it does not run. */
    private SpyProcessor running() {
        return rec -> Boolean.FALSE.equals(dyn.get(rec.get(APP_CONTEXT), "running")) ? null : rec;
    }

    /** A stage that carries the time it took; the methods are package private. */
    private SpyMatcher stage(String method) {
        return spy.byMethod(0, RUN_LISTENERS, method, "void", CONTEXT, DURATION, Spy.SM_NOARGS);
    }

    /** The type of the argument leaves out the bridge method of the listener interface. */
    void availability(GaugeMetric availability) {
        group.add(spy.instrument("SPRING_AVAILABILITY")
            .onEnter(spy.fetchArg(EVENT, 1), state(availability))
            .include(spy.byMethod(0, AVAILABILITY + "ApplicationAvailabilityBean", "onApplicationEvent", "void",
                AVAILABILITY + "AvailabilityChangeEvent", Spy.SM_NOARGS)));
    }

    /** A throwing check is an error of its metric and a status of 0. */
    void health(CallMetric duration, GaugeMetric status) {
        HealthContributors contributors = new HealthContributors(dyn);
        group.add(spy.instrument("SPRING_HEALTH")
            .guard(HEALTH_GUARD)
            .onEnter(spy.fetchArg(THIS, 0), contributor(contributors), spy.callEnter(duration))
            .onReturn(spy.fetchRetVal(RET))
            .onError(spy.fetchError(ERR), spy.format(Spy.ERROR_TYPE, "${ERR.class.name}"))
            // no filter before callStats: callEnter would leak
            .onSubmit(spy.callStats(duration, "T", CONTRIBUTOR), status(status))
            .include(
                // 3.x: getHealth(boolean), 4.x: health(boolean)
                indicator(BOOT3_HEALTH, "health"), indicator(BOOT3_HEALTH, "getHealth", "boolean"),
                indicator(BOOT4_HEALTH, "health"), indicator(BOOT4_HEALTH, "health", "boolean")));
    }

    /** A method of exactly these argument types in an indicator class; the interface defaults are not hooked. */
    private SpyMatcher indicator(String pkg, String method, String... argTypes) {
        String[] exact = Arrays.copyOf(argTypes, argTypes.length + 1);
        exact[argTypes.length] = Spy.SM_NOARGS;
        return spy.byAnyInterfaceAndMethod(0, pkg + "HealthIndicator", method, pkg + "Health", exact);
    }

    private static SpyProcessor contributor(HealthContributors contributors) {
        return rec -> {
            rec.put(CONTRIBUTOR, contributors.label(rec.get(THIS)));
            return rec;
        };
    }

    /**
     * 1 for the code {@code UP}, 0 for any other one and for a thrown error. Without a code (a null {@code Health},
     * which Boot 4 allows) nothing was observed and the gauge stays.
     */
    private SpyProcessor status(GaugeMetric gauge) {
        return rec -> {
            Object contributor = rec.get(CONTRIBUTOR);
            if (contributor instanceof String) {
                if (rec.get(ERR) != null) {
                    gauge.set(0, (String) contributor);
                } else {
                    Object code = dyn.get(rec.get(RET), "status", "code");
                    if (code != null) {
                        gauge.set("UP".equals(code) ? 1 : 0, (String) contributor);
                    }
                }
            }
            return rec;
        };
    }

    private static SpyProcessor flag(GaugeMetric gauge, boolean on) {
        return rec -> {
            gauge.set(on ? 1 : 0);
            return rec;
        };
    }

    /** Sets nothing without a duration, which Boot 4 allows. */
    private static SpyProcessor seconds(GaugeMetric gauge) {
        return rec -> {
            Object took = rec.get(TOOK);
            if (took instanceof Duration) {
                Duration d = (Duration) took;
                gauge.set(d.getSeconds() + d.getNano() / 1e9);
            }
            return rec;
        };
    }

    /** States of other types than Boot's two are the application's own, and are left out. */
    private SpyProcessor state(GaugeMetric availability) {
        return rec -> {
            Object state = dyn.get(rec.get(EVENT), "state");
            if (state instanceof Enum) {
                Enum<?> value = (Enum<?>) state;
                String type = value.getDeclaringClass().getSimpleName();
                if ("LivenessState".equals(type)) {
                    availability.set("CORRECT".equals(value.name()) ? 1 : 0, "liveness");
                } else if ("ReadinessState".equals(type)) {
                    availability.set("ACCEPTING_TRAFFIC".equals(value.name()) ? 1 : 0, "readiness");
                }
            }
            return rec;
        };
    }
}
