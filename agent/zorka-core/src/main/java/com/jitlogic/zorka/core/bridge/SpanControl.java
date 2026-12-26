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
package com.jitlogic.zorka.core.bridge;

import java.util.Collections;
import java.util.Set;

/**
 * The tracer's side of the services {@code spans} and {@code span-control} (tracing design § 10): what the application
 * asks the Agent for, and what has to happen when a {@link SpanConsumer} is removed.
 */
public interface SpanControl {

    /** A tracer that has no part in it. */
    SpanControl NONE = new SpanControl() {
        @Override
        public void ids(String traceId, String parentId) {
        }

        @Override
        public Set<String> spanGroups() {
            return Collections.emptySet();
        }

        @Override
        public void removed(SpanConsumer consumer) {
        }
    };

    /**
     * Ids of the application's trace for the outermost Span of the calling thread.
     *
     * @param parentId may be null
     */
    void ids(String traceId, String parentId);

    /** @return names of the Probe Groups that make Spans with this configuration, never null */
    Set<String> spanGroups();

    /**
     * The consumer is no longer active. Drop every link and captured object of it that is kept outside a frame: in the
     * table of Async Spans and in hand-offs. A scope that is open in a frame stays with that frame, which gives it to
     * {@code leave} of the consumer that opened it, also after the removal. Runs under the lock of the service: never
     * call the consumer or other code of the application here.
     */
    void removed(SpanConsumer consumer);
}
