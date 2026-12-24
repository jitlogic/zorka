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
package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.GaugeSet;
import com.jitlogic.zorka.api.ProbeGroup;

/** Names and declarations that the circuit breaker Probes of all libraries share. */
public final class BreakerMetrics {

    /** The Probe Group of retries, circuit breakers and limits. */
    public static final String GROUP = "resilience";

    /** Attributes of a {@code breaker} Span and labels of the metrics. */
    public static final String SYSTEM = "breaker.system";
    public static final String NAME = "breaker.name";
    public static final String STATE = "breaker.state";
    public static final String OUTCOME = "breaker.outcome";

    /** Values of {@link #SYSTEM}. */
    public static final String RESILIENCE4J = "resilience4j";
    public static final String HYSTRIX = "hystrix";

    /** Values of {@link #OUTCOME}. */
    public static final String SUCCESS = "success";
    public static final String ERROR = "error";
    public static final String REJECTED = "rejected";

    private BreakerMetrics() {
    }

    /** Calls offered to a breaker, by system, name and outcome. */
    public static CounterMetric calls(ProbeGroup group) {
        return group.metrics().counter("breaker.calls", "{call}", "breaker.calls", SYSTEM, NAME, OUTCOME);
    }

    /** Changes of a breaker's state, by system, name and new state. */
    public static CounterMetric transitions(ProbeGroup group) {
        return group.metrics().counter("breaker.transitions", "{transition}", "breaker.transitions",
            SYSTEM, NAME, STATE);
    }

    /**
     * The state of each tracked breaker, as the order of its {@code State} (0 closed, 1 open, 2 half-open, …). Not of
     * unit {@code 1}, which Prometheus names a ratio.
     */
    public static GaugeSet states(ProbeGroup group) {
        return group.metrics().gaugeSet("breaker", NAME).gauge(STATE, "{state}", null, "state", "order");
    }
}
