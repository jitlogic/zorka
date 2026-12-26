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
package com.jitlogic.zorka.core.metrics;

/**
 * Layout of the rows that a {@link MetricRowSource} gives (metrics design § 7): {@code Object[]} of JDK types, for a
 * subscriber in the application. A row that removes a series ends after {@link #ID}. New elements only at the end.
 */
public final class MetricRow {

    /** {@code Integer}: {@link #ADD} or {@link #REMOVE}. */
    public static final int OPERATION = 0;
    /** {@code Long}: id of the series, unique in the JVM and never used again. */
    public static final int ID = 1;
    /** {@code String}: {@link #CALL}, {@link #COUNTER} or {@link #GAUGE}. */
    public static final int KIND = 2;
    /** {@code String}: OpenTelemetry name. */
    public static final int NAME = 3;
    /** {@code String}: UCUM unit. */
    public static final int UNIT = 4;
    /** {@code String[]}: label keys, {@code error.type} last for {@link #CALL}. */
    public static final int LABEL_KEYS = 5;
    /** {@code String[]}: label values, as many as keys; empty for an absent one, {@code _overflow_} in the overflow series. */
    public static final int LABEL_VALUES = 6;
    /** {@code LongSupplier}: count of a {@link #CALL}, else null. */
    public static final int COUNT = 7;
    /** {@code DoubleSupplier}: sum in seconds of a {@link #CALL}, else the value. */
    public static final int VALUE = 8;

    /** Operation: a new series. */
    public static final int ADD = 0;
    /** Operation: the series is gone. */
    public static final int REMOVE = 1;

    /** Kind: a call metric. */
    public static final String CALL = "call";
    /** Kind: a counter. */
    public static final String COUNTER = "counter";
    /** Kind: a gauge. */
    public static final String GAUGE = "gauge";

    private MetricRow() {
    }
}
