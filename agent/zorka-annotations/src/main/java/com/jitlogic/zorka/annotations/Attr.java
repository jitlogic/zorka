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
 * Records a value of the call. On a parameter the value is the argument, on a method it is the result.
 *
 * <pre>{@code
 * Receipt place(@Attr(value = "order.id", expr = "${arg.id}") Order order)
 * }</pre>
 *
 * <p>Without {@link #expr()} the value is recorded as it is, and a null is not recorded. With it, the value is
 * the text the expression gives.</p>
 */
@Documented
@Retention(RetentionPolicy.CLASS)
@java.lang.annotation.Target({ElementType.PARAMETER, ElementType.METHOD})
@Repeatable(Attr.List.class)
public @interface Attr {
    /**
     * Attribute name; with {@link Target#METRICS} also the label name.
     *
     * @return attribute name
     */
    String value();

    /**
     * Text with {@code ${...}} expressions, for example {@code ${arg.customer.name}} or
     * {@code ${arg.city:unknown}/${arg.country}}.
     *
     * @return expression, empty for the annotated value itself
     */
    String expr() default "";

    /**
     * Where the value goes.
     *
     * @return one or more targets
     */
    Target[] to() default Target.TRACE;

    /**
     * Values allowed as a metric label; others become {@code _OTHER}. Traces always get the real value.
     *
     * @return allowed values, empty for the agent's limit on distinct values
     */
    String[] allow() default {};

    /** Holds repeated {@link Attr} annotations; written by the compiler. */
    @Documented
    @Retention(RetentionPolicy.CLASS)
    @java.lang.annotation.Target({ElementType.PARAMETER, ElementType.METHOD})
    @interface List {
        /** @return the repeated annotations */
        Attr[] value();
    }
}
