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
package com.jitlogic.zorka.annotations;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Records each call of the method as a span: the start of a trace, or a child span inside one. The span holds the
 * calls made below the method.
 *
 * <pre>{@code
 * @Trace("place-order")
 * @Trace(value = "nightly-report", type = "job")
 * }</pre>
 */
@Documented
@Retention(RetentionPolicy.CLASS)
@java.lang.annotation.Target(ElementType.METHOD)
public @interface Trace {
    /**
     * Name of the operation, recorded as the attribute {@code app.operation}. May contain {@code ${...}} over
     * parameters and {@code self}.
     *
     * @return operation name
     */
    String value();

    /**
     * Category of the work, one of Zorka's Trace Types: {@code app}, {@code job}, {@code http}, {@code db},
     * {@code messaging}, {@code rpc}, {@code integration} and others.
     *
     * @return Trace Type
     */
    String type() default "app";

    /**
     * Shortest call worth keeping as a trace of its own.
     *
     * @return minimum duration in milliseconds, -1 for the agent's {@code tracer.min.trace.time}
     */
    long minDurationMs() default -1L;

    /**
     * Condition over parameters and {@code self}, checked when the method is entered. When false, the call begins
     * no span; it is still an ordinary method of the call tree.
     *
     * @return condition, empty for always
     */
    String when() default "";
}
