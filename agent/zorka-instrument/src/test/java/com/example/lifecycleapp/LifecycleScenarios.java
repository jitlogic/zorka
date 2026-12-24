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
package com.example.lifecycleapp;

import org.springframework.boot.RunListenersDriver;
import org.springframework.boot.actuate.autoconfigure.health.HealthEndpointConfiguration;
import org.springframework.boot.availability.ApplicationAvailabilityBean;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.AvailabilityState;
import org.springframework.boot.availability.LivenessState;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.health.contributor.ReactiveHealthIndicatorAdapter;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

/** What an application and Boot do in the tests of {@code spring/lifecycle}. */
public final class LifecycleScenarios {

    private LifecycleScenarios() {
    }

    /** One run of an application up to its readiness; {@code null} durations as on Boot 4. */
    public static void run(Duration started, Duration ready) {
        Object listeners = RunListenersDriver.listeners(null);
        RunListenersDriver.starting(listeners);
        RunListenersDriver.started(listeners, started);
        RunListenersDriver.ready(listeners, ready, true);
    }

    public static Object listeners(Runnable readyListener) {
        return RunListenersDriver.listeners(readyListener);
    }

    public static void starting(Object listeners) {
        RunListenersDriver.starting(listeners);
    }

    public static void started(Object listeners, Duration timeTaken) {
        RunListenersDriver.started(listeners, timeTaken);
    }

    public static void ready(Object listeners, Duration timeTaken) {
        RunListenersDriver.ready(listeners, timeTaken, true);
    }

    /** {@code ready} of a run whose context a runner has closed. */
    public static void readyClosed(Object listeners, Duration timeTaken) {
        RunListenersDriver.ready(listeners, timeTaken, false);
    }

    /** A run whose ready listener closes the context, as a job that does its work there and ends. */
    public static void runClosedByReadyListener(Duration timeTaken) {
        AtomicBoolean running = new AtomicBoolean(true);
        Object listeners = RunListenersDriver.listeners(() -> running.set(false));
        RunListenersDriver.starting(listeners);
        RunListenersDriver.ready(listeners, timeTaken, running::get);
    }

    public static void failed(Object listeners) {
        RunListenersDriver.failed(listeners);
    }

    /**
     * Publishes a state to a new availability bean.
     *
     * @param type  {@code liveness}, {@code readiness} or {@code cache}
     * @param value name of the constant
     * @return name of the state the bean then has
     */
    public static String publish(String type, String value) {
        AvailabilityState state = "liveness".equals(type) ? LivenessState.valueOf(value)
            : "readiness".equals(type) ? ReadinessState.valueOf(value) : CacheState.valueOf(value);
        ApplicationAvailabilityBean bean = new ApplicationAvailabilityBean();
        bean.onApplicationEvent(new AvailabilityChangeEvent<AvailabilityState>(state));
        return String.valueOf(bean.getLast());
    }

    /**
     * @param kind {@code toggle}, {@code proxy} (of the toggle), {@code plain} (all Boot 3), {@code ping},
     *             {@code delegating} (Boot 4), {@code cache} or {@code mongo} (Boot 4 and Boot 3 adapters)
     */
    public static Object indicator(String kind) {
        switch (kind) {
            case "toggle":
                return new ToggleHealthIndicator();
            case "proxy":
                return new ToggleHealthIndicator$$SpringCGLIB$$0();
            case "plain":
                return new PlainHealthIndicator();
            case "ping":
                return new PingHealthIndicator();
            case "delegating":
                return new DelegatingHealthIndicator();
            case "cache":
                return new ReactiveHealthIndicatorAdapter(new CacheHealthIndicator());
            default:
                return HealthEndpointConfiguration.AdaptedReactiveHealthContributors.adapt(new MongoHealthIndicator());
        }
    }

    public static void outcome(Object indicator, Object outcome) {
        ((Outcomes) indicator).set(outcome);
    }

    /**
     * Asks an indicator as the health endpoint does.
     *
     * @param details null calls {@code health()}, else {@code getHealth} (Boot 3) or {@code health} (Boot 4) with it
     * @return the status code, null without a health
     */
    public static String check(Object indicator, Boolean details) {
        if (indicator instanceof org.springframework.boot.actuate.health.HealthIndicator) {
            org.springframework.boot.actuate.health.HealthIndicator boot3 =
                (org.springframework.boot.actuate.health.HealthIndicator) indicator;
            org.springframework.boot.actuate.health.Health health =
                details == null ? boot3.health() : boot3.getHealth(details);
            return health == null ? null : health.getStatus().getCode();
        }
        org.springframework.boot.health.contributor.HealthIndicator boot4 =
            (org.springframework.boot.health.contributor.HealthIndicator) indicator;
        org.springframework.boot.health.contributor.Health health =
            details == null ? boot4.health() : boot4.health(details);
        return health == null || health.getStatus() == null ? null : health.getStatus().getCode();
    }

    /** Publishes an event without a state, which Boot would refuse. */
    public static String publishNothing() {
        ApplicationAvailabilityBean bean = new ApplicationAvailabilityBean();
        bean.onApplicationEvent(new AvailabilityChangeEvent<AvailabilityState>(null));
        return String.valueOf(bean.getLast());
    }
}
