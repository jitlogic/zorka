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

/** Keeps the last value seen when the method ended. */
@Documented
@Retention(RetentionPolicy.CLASS)
@java.lang.annotation.Target(ElementType.METHOD)
@Repeatable(Gauge.List.class)
public @interface Gauge {
    /**
     * Metric name, for example {@code app.order.pending}.
     *
     * @return metric name
     */
    String value();

    /**
     * The value; arithmetic is allowed. Missing or not a number: the gauge keeps its value.
     *
     * @return numeric expression, by default the method's result
     */
    String sample() default "${result}";

    /**
     * Unit in UCUM notation, for example <code>{item}</code> or {@code By}.
     *
     * @return unit
     */
    String unit() default "1";

    /**
     * Prefix of the Zabbix keys of this metric.
     *
     * @return key prefix, empty for the metric name without a final {@code .duration}
     */
    String family() default "";

    /**
     * Labels of this metric only. Labels for all metrics of the method: {@link Attr} with {@link Target#METRICS}.
     *
     * @return labels
     */
    Label[] labels() default {};

    /**
     * Which calls are sampled.
     *
     * @return outcome
     */
    Outcome on() default Outcome.ANY;

    /**
     * Condition, for example {@code ${arg1.total} > 1000}. With parameters and {@code self} only, it sees their values
     * at entry; with {@code result}, {@code error} or {@code time}, those at the end.
     *
     * @return condition, empty for always
     */
    String when() default "";

    /** Holds repeated {@link Gauge} annotations; written by the compiler. */
    @Documented
    @Retention(RetentionPolicy.CLASS)
    @java.lang.annotation.Target(ElementType.METHOD)
    @interface List {
        /** @return the repeated annotations */
        Gauge[] value();
    }
}
