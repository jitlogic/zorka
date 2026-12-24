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
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** A label of a single metric, used inside {@link Timed}, {@link Counter} and {@link Gauge}. */
@Documented
@Retention(RetentionPolicy.CLASS)
@java.lang.annotation.Target({})
public @interface Label {
    /**
     * Label name.
     *
     * @return label name
     */
    String value();

    /**
     * Text with {@code ${...}} expressions. Must take few distinct values: never ids, URLs or SQL.
     *
     * @return expression
     */
    String expr();

    /**
     * Allowed values; others become {@code _OTHER}.
     *
     * @return allowed values, empty for the agent's limit on distinct values
     */
    String[] allow() default {};
}
