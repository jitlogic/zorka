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

import com.jitlogic.zorka.core.bridge.SpanConsumer;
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

    /*
     * Entries of the service spans (tracing design § 10): its operations, each may be missing, and its state.
     */

    /** {@code Function<Object[], Object[]>}: row SPAN_BEGIN_… to row SPAN_BEGUN_…, or null. */
    public static final String SPAN_OP_BEGIN = "begin";
    /** {@code BiFunction<Object, Object, Object>}: link and captured object to scope. */
    public static final String SPAN_OP_ENTER = "enter";
    /** {@code Consumer<Object>}: scope. */
    public static final String SPAN_OP_LEAVE = "leave";
    /** {@code Supplier<Object>}: captured object. */
    public static final String SPAN_OP_CAPTURE = "capture";
    /** {@code BiConsumer<Object, BiConsumer<String, String>>}: link and setter of a header. */
    public static final String SPAN_OP_INJECT = "inject";
    /** {@code Consumer<Object[]>}: row SPAN_END_…. */
    public static final String SPAN_OP_END = "end";
    /** {@code Consumer<Object>}: link. */
    public static final String SPAN_OP_DROP = "drop";
    /** No operation: {@link #SPAN_ACTIVE} or {@link #SPAN_IDS_ONLY}. A service without it is refused. */
    public static final String SPAN_STATE = "state";
    /** State: the service gets the Spans. */
    public static final String SPAN_ACTIVE = "ACTIVE";
    /** State: the service only gives and takes ids. */
    public static final String SPAN_IDS_ONLY = "IDS_ONLY";

    /*
     * Operations of the service span-control.
     */

    /** {@code BiConsumer<String, String>}: trace id and parent id, which may be null. */
    public static final String SPAN_CONTROL_IDS = "ids";
    /** {@code Supplier<Set<String>>}: names of Probe Groups, never null. */
    public static final String SPAN_CONTROL_GROUPS = "spanGroups";

    /*
     * Argument of begin, by position.
     */

    /** Link of the Span around the new one, or null. */
    public static final int SPAN_BEGIN_PARENT = SpanConsumer.BEGIN_PARENT;
    /** Captured object, or null. */
    public static final int SPAN_BEGIN_CAPTURED = SpanConsumer.BEGIN_CAPTURED;
    /** {@code String} or null. */
    public static final int SPAN_BEGIN_KIND = SpanConsumer.BEGIN_KIND;
    /** {@code Long}: microseconds since the epoch. */
    public static final int SPAN_BEGIN_START = SpanConsumer.BEGIN_START;
    /** {@code Function<String, String>}: reads a header, only during the call; or null. */
    public static final int SPAN_BEGIN_HEADER = SpanConsumer.BEGIN_HEADER;

    /*
     * Result of begin, by position.
     */

    /** The application's object for the Span, or null. */
    public static final int SPAN_BEGUN_LINK = SpanConsumer.BEGUN_LINK;
    /** {@code String}. */
    public static final int SPAN_BEGUN_TRACE_ID = SpanConsumer.BEGUN_TRACE_ID;
    /** {@code String} or null. */
    public static final int SPAN_BEGUN_PARENT_ID = SpanConsumer.BEGUN_PARENT_ID;
    /** {@code String} or null. */
    public static final int SPAN_BEGUN_SPAN_ID = SpanConsumer.BEGUN_SPAN_ID;

    /*
     * Argument of end, by position.
     */

    /** Link of the Span. */
    public static final int SPAN_END_LINK = SpanConsumer.END_LINK;
    /** {@code Long}: microseconds since the epoch. */
    public static final int SPAN_END_TIME = SpanConsumer.END_TIME;
    /** {@code String}: Trace Type. */
    public static final int SPAN_END_TYPE = SpanConsumer.END_TYPE;
    /** {@code Map<String, Object>}. */
    public static final int SPAN_END_ATTRIBUTES = SpanConsumer.END_ATTRIBUTES;
    /** {@code String}, or null without an error. */
    public static final int SPAN_END_ERROR_TYPE = SpanConsumer.END_ERROR_TYPE;
    /** {@code Throwable} or null. */
    public static final int SPAN_END_ERROR = SpanConsumer.END_ERROR;
    /** {@code Boolean}: whether the Span is to be exported by its own rules. */
    public static final int SPAN_END_KEEP = SpanConsumer.END_KEEP;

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
