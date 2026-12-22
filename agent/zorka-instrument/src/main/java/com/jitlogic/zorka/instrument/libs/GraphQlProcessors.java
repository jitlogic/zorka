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
package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;

import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/** The processors of {@link GraphQlModule} that are not tracer or Spy processors. None of them throws. */
final class GraphQlProcessors {

    static final String TYPE = "graphql.operation.type";
    static final String NAME = "graphql.operation.name";
    static final String ERROR_COUNT = "graphql.operation.error_count";
    static final String ERROR_TYPE = "error.type";

    /** The name label of an unnamed operation or of an execution with no operation selected. */
    static final String ANONYMOUS = "(anonymous)";
    /** The error type of an error without a classification. */
    static final String OTHER = "_OTHER";

    private GraphQlProcessors() {
    }

    /** {@code executeAsync} entry, after {@code asyncBegin}: the execution's key in {@code INPUT} is the thread's. */
    static final class Remember implements SpyProcessor {
        private final GraphQlStash stash;

        Remember(GraphQlStash stash) {
            this.stash = stash;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            stash.set(r.get("INPUT"));
            return r;
        }
    }

    /**
     * {@code executeAsync} exit (return or error): the thread has no execution any more. The clear on error drops
     * the request input held on the thread.
     */
    static final class Forget implements SpyProcessor {
        private final GraphQlStash stash;

        Forget(GraphQlStash stash) {
            this.stash = stash;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            stash.clear();
            return r;
        }
    }

    /**
     * {@code executeOperation} entry: takes the thread's execution and puts the type and the name of the operation
     * definition in {@code OP} on its Span.
     */
    static final class Operation implements SpyProcessor {
        private final Dyn dyn;
        private final Tracer tracer;
        private final GraphQlStash stash;

        Operation(Dyn dyn, Tracer tracer, GraphQlStash stash) {
            this.dyn = dyn;
            this.tracer = tracer;
            this.stash = stash;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object key = stash.take();
            Object op = r.get("OP");
            if (key == null || op == null) {
                return r;
            }
            String type = text(dyn.call(op, "getOperation"));
            if (type != null) {
                tracer.asyncSpanAttr(key, TYPE, type.toLowerCase(Locale.ROOT));
            }
            Object name = dyn.call(op, "getName");
            if (name instanceof String) {
                tracer.asyncSpanAttr(key, NAME, name);
            }
            return r;
        }
    }

    /**
     * Response constructor exit: ends the Span of the {@code ExecutionInput} in {@code INPUT} with the errors of the
     * {@code ExecutionResult} in {@code RESULT}, and records the metric for the call that ended it.
     */
    static final class End implements SpyProcessor {
        private final Dyn dyn;
        private final Tracer tracer;
        private final CallMetric metric;

        End(Dyn dyn, Tracer tracer, CallMetric metric) {
            this.dyn = dyn;
            this.tracer = tracer;
            this.metric = metric;
        }

        @Override
        public Map<String, Object> process(Map<String, Object> r) {
            Object key = r.get("INPUT");
            if (key == null) {
                return r;
            }
            Object errors = dyn.call(r.get("RESULT"), "getErrors");
            Object size = dyn.call(errors, "size");
            int count = size instanceof Integer ? (Integer) size : 0;
            String errorType = null;
            if (count > 0) {
                errorType = text(dyn.call(first(errors), "getErrorType"));
                if (errorType == null) {
                    errorType = OTHER;
                }
                tracer.asyncSpanAttr(key, ERROR_COUNT, (long) count);
                tracer.asyncSpanAttr(key, ERROR_TYPE, errorType);
            }
            Object type = tracer.asyncSpanGet(key, TYPE);
            Object name = tracer.asyncSpanGet(key, NAME);
            long duration = tracer.asyncSpanEnd(key, count > 0 ? Boolean.TRUE : null);
            if (duration >= 0) {
                metric.record(duration, errorType, type instanceof String ? (String) type : null,
                    name instanceof String ? (String) name : ANONYMOUS);
            }
            return r;
        }

        private Object first(Object list) {
            Object it = dyn.call(list, "iterator");
            if (!(it instanceof Iterator)) {
                return null;
            }
            try {
                Iterator<?> i = (Iterator<?>) it;
                return i.hasNext() ? i.next() : null;
            } catch (RuntimeException e) {
                return null;
            }
        }
    }

    /** {@code toString()} of a value, null for null or a value whose {@code toString()} throws or gives null. */
    static String text(Object o) {
        if (o == null) {
            return null;
        }
        try {
            return o.toString();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
