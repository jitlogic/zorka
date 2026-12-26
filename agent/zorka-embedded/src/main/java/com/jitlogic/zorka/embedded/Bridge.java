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
package com.jitlogic.zorka.embedded;

import com.jitlogic.zorka.core.metrics.MetricRow;
import com.jitlogic.zorka.core.metrics.MetricSubscriptions;

/**
 * Meeting point of the Embedded Agent and the application that it runs in (Agent design § 3, "Bridge"): named services,
 * made of JDK types only. The application's side is loaded by other class loaders. It finds this class by its name in the
 * bootstrap loader and never links to it; the constants are copied into it by the compiler.
 */
public final class Bridge {

    /** Raised when an existing contract changes; compared by the Starter before it registers anything. */
    public static final int PROTOCOL = 1;

    /*
     * Names of the services (Agent design § 3, "Services").
     */

    /** Offered by the Spring Adapter: {@code Map<String, Object>} of operations. */
    public static final String SPANS = "spans";
    /** Offered by the Agent: {@code Map<String, Object>} of operations. */
    public static final String SPAN_CONTROL = "span-control";
    /** Offered by the Agent: {@code Function<Consumer<List<Object[]>>, Runnable>}. */
    public static final String METRICS = MetricSubscriptions.SERVICE;
    /** Offered by Embedded zico: {@code Function<Object[], Boolean>}. */
    public static final String TRACES = "traces";
    /** Offered by the Agent: {@code Consumer<Set<String>>}. */
    public static final String READY = "ready";

    /*
     * Rows of the service metrics, by position (metrics design § 7). A row with METRIC_REMOVE ends after METRIC_ID.
     */

    /** {@code Integer}: {@link #METRIC_ADD} or {@link #METRIC_REMOVE}. */
    public static final int METRIC_OPERATION = MetricRow.OPERATION;
    /** {@code Long}: id of the series, unique in the JVM and never used again. */
    public static final int METRIC_ID = MetricRow.ID;
    /** {@code String}: {@link #METRIC_CALL}, {@link #METRIC_COUNTER} or {@link #METRIC_GAUGE}. */
    public static final int METRIC_KIND = MetricRow.KIND;
    /** {@code String}: OpenTelemetry name. */
    public static final int METRIC_NAME = MetricRow.NAME;
    /** {@code String}: UCUM unit. */
    public static final int METRIC_UNIT = MetricRow.UNIT;
    /** {@code String[]}: label keys. */
    public static final int METRIC_LABEL_KEYS = MetricRow.LABEL_KEYS;
    /** {@code String[]}: label values, empty for an absent one. */
    public static final int METRIC_LABEL_VALUES = MetricRow.LABEL_VALUES;
    /** {@code LongSupplier}: count of a call metric, else null. */
    public static final int METRIC_COUNT = MetricRow.COUNT;
    /** {@code DoubleSupplier}: sum in seconds of a call metric, else the value. */
    public static final int METRIC_VALUE = MetricRow.VALUE;

    /** Operation: a new series. */
    public static final int METRIC_ADD = MetricRow.ADD;
    /** Operation: the series is gone. */
    public static final int METRIC_REMOVE = MetricRow.REMOVE;

    /** Kind of metric. */
    public static final String METRIC_CALL = MetricRow.CALL;
    /** Kind of metric. */
    public static final String METRIC_COUNTER = MetricRow.COUNTER;
    /** Kind of metric. */
    public static final String METRIC_GAUGE = MetricRow.GAUGE;

    /** Removes nothing: what {@link #provide} returns when it did not take the service. */
    static final Runnable NOTHING = () -> { };

    /** Null unless the Agent runs. */
    private static volatile ServiceRegistry registry;

    private Bridge() {
    }

    /** Makes the services reachable, when the start has succeeded. @param services null closes the Bridge, for tests */
    static void open(ServiceRegistry services) {
        registry = services;
    }

    /**
     * Offers a service of the caller under a name. Never throws.
     *
     * @return removes the service, at once and without waiting for a running call; further calls of it do nothing. Never
     *         null: it does nothing when the Agent does not run or does not take the service
     */
    public static Runnable provide(String name, Object service) {
        ServiceRegistry services = registry;
        return services != null ? services.provide(name, service) : NOTHING;
    }

    /** @return a service of the Agent, or null when this Runtime has none of that name or does not run */
    public static Object find(String name) {
        ServiceRegistry services = registry;
        return services != null ? services.find(name) : null;
    }
}
