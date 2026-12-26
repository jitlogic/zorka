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

import com.jitlogic.zorka.core.bridge.ServiceFailures;
import com.jitlogic.zorka.core.bridge.SpanConsumer;
import com.jitlogic.zorka.core.bridge.SpanControl;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The services {@code spans} and {@code span-control} (tracing design § 10): makes a {@link SpanConsumer} from the
 * operations of the application and puts the active one into its slot, and offers the {@link SpanControl} of the tracer.
 */
final class SpanService implements Acceptor<SpanConsumer> {

    private static final String WAITING = "Another application context offers the service spans. Zorka's Spans go to the"
            + " tracing of the oldest context; the next one follows when that closes.";

    private final SpanControl control;

    private SpanService(SpanControl control) {
        this.control = control;
    }

    /** Adds both services. @param control the tracer's side */
    static void addTo(ServiceRegistry services, SpanControl control) {
        services.accept(Bridge.SPANS, WAITING, new SpanService(control));
        services.offer(Bridge.SPAN_CONTROL, operations(control));
    }

    @Override
    @SuppressWarnings("unchecked")
    public SpanConsumer unpack(Object service, ServiceFailures failures) {
        if (!(service instanceof Map)) {
            throw new IllegalArgumentException("it is no Map");
        }
        Map<?, ?> operations = (Map<?, ?>) service;
        Object state = operations.get(Bridge.SPAN_STATE);
        boolean idsOnly = Bridge.SPAN_IDS_ONLY.equals(state);
        if (!idsOnly && !Bridge.SPAN_ACTIVE.equals(state)) {
            throw new IllegalArgumentException("its " + Bridge.SPAN_STATE + " is neither " + Bridge.SPAN_ACTIVE + " nor "
                    + Bridge.SPAN_IDS_ONLY);
        }
        return new SpanConsumer(idsOnly,
                operation(operations, Bridge.SPAN_OP_BEGIN, Function.class, failures),
                operation(operations, Bridge.SPAN_OP_ENTER, BiFunction.class, failures),
                operation(operations, Bridge.SPAN_OP_LEAVE, Consumer.class, failures),
                operation(operations, Bridge.SPAN_OP_CAPTURE, Supplier.class, failures),
                operation(operations, Bridge.SPAN_OP_INJECT, BiConsumer.class, failures),
                operation(operations, Bridge.SPAN_OP_END, Consumer.class, failures),
                operation(operations, Bridge.SPAN_OP_DROP, Consumer.class, failures),
                failures);
    }

    /** @return null when it is missing; one of a wrong type is, and a failure */
    private static <T> T operation(Map<?, ?> operations, String name, Class<T> type, ServiceFailures failures) {
        Object operation = operations.get(name);
        if (operation == null || type.isInstance(operation)) {
            return type.cast(operation);
        }
        failures.failed(new IllegalArgumentException("its operation " + name + " is no " + type.getSimpleName()));
        return null;
    }

    @Override
    public void activate(SpanConsumer consumer) {
        SpanConsumer.setActive(consumer);
    }

    /** The slot is empty first, so that the tracer keeps nothing new of this consumer while it drops the rest. */
    @Override
    public void deactivate(SpanConsumer consumer) {
        SpanConsumer.setActive(null);
        control.removed(consumer);
    }

    /** The service {@code span-control}. Both operations share one first message. */
    private static Map<String, Object> operations(SpanControl control) {
        ServiceFailures failures = new ServiceFailures(Bridge.SPAN_CONTROL);
        // not BiConsumer<String, String>: the cast of an argument would throw at the application
        BiConsumer<Object, Object> ids = (traceId, parentId) -> {
            try {
                control.ids((String) traceId, (String) parentId);
            } catch (Throwable e) {
                failures.failed(e);
            }
        };
        Supplier<Set<String>> spanGroups = () -> {
            try {
                return new HashSet<String>(control.spanGroups());
            } catch (Throwable e) {
                failures.failed(e);
                return new HashSet<String>();
            }
        };
        Map<String, Object> operations = new HashMap<String, Object>();
        operations.put(Bridge.SPAN_CONTROL_IDS, ids);
        operations.put(Bridge.SPAN_CONTROL_GROUPS, spanGroups);
        return Collections.unmodifiableMap(operations);
    }
}
