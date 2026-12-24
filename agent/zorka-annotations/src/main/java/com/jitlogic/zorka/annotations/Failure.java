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
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Changes which calls count as failed, for the span and the metrics of the method. The application sees no
 * difference: results and exceptions pass unchanged.
 *
 * <pre>{@code
 * @Failure(when = "${result.status} == 'REJECTED'", type = "rejected")
 * @Failure(ignore = OrderNotFoundException.class)
 * }</pre>
 */
@Documented
@Retention(RetentionPolicy.CLASS)
@java.lang.annotation.Target(ElementType.METHOD)
@Repeatable(Failure.List.class)
public @interface Failure {
    /**
     * Condition that makes a normal return a failure.
     *
     * @return condition, empty when only {@link #ignore()} is meant
     */
    String when() default "";

    /**
     * Error type of the calls that {@link #when()} selects, recorded as {@code error.type}. May contain
     * {@code ${...}}, with few distinct values.
     *
     * @return error type, empty for {@code _OTHER}
     */
    String type() default "";

    /**
     * Exceptions, with their subclasses, that are a normal outcome of the method.
     *
     * @return exception classes
     */
    Class<? extends Throwable>[] ignore() default {};

    /** Holds repeated {@link Failure} annotations; written by the compiler. */
    @Documented
    @Retention(RetentionPolicy.CLASS)
    @java.lang.annotation.Target(ElementType.METHOD)
    @interface List {
        /** @return the repeated annotations */
        Failure[] value();
    }
}
