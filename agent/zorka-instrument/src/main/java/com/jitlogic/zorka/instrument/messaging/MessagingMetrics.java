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
package com.jitlogic.zorka.instrument.messaging;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.Metrics;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

import java.util.ArrayList;
import java.util.List;

/**
 * The one declaration of the shared messaging metrics: {@code messaging.client.operation.duration},
 * {@code messaging.process.duration}, {@code messaging.client.sent.messages} and
 * {@code messaging.client.consumed.messages}, each with the labels {@link #SYSTEM}, {@link #OPERATION},
 * {@link #DESTINATION} and {@link #GROUP} (in this order; call metrics add {@code error.type}, and the sent counter
 * has {@code error.type} as a fifth label, set for a failed send). Every Module and
 * Probe Group of a messaging client declares them through {@link #declare}, so the declarations are identical and
 * the metrics API shares one metric per name.
 * <p>
 * The label attributes are record fields of the same name: a field missing from the record or holding null leaves
 * its label absent, so a caller sets only what it knows. The processors never throw into the application.
 */
public final class MessagingMetrics {

    public static final String SYSTEM = "messaging.system";
    public static final String OPERATION = "messaging.operation.name";
    public static final String DESTINATION = "messaging.destination.name";
    public static final String GROUP = "messaging.consumer.group.name";

    /** The label attribute of a failed send (the instrumentation package may not import zorka-core's constant). */
    private static final String ERROR_TYPE_ATTR = "error.type";

    private static final String[] LABELS = {SYSTEM, OPERATION, DESTINATION, GROUP};
    private static final String[] SENT_LABELS = {SYSTEM, OPERATION, DESTINATION, GROUP, ERROR_TYPE_ATTR};
    private static final String[] SENT_FIELDS = {SYSTEM, OPERATION, DESTINATION, GROUP, Spy.ERROR_TYPE};

    private final CallMetric operationDuration;
    private final CallMetric processDuration;
    private final CounterMetric sent;
    private final CounterMetric consumed;

    private MessagingMetrics(Metrics metrics) {
        operationDuration = metrics.call("messaging.client.operation.duration", "s", "messaging.client", LABELS);
        processDuration = metrics.call("messaging.process.duration", "s", "messaging.process", LABELS);
        sent = metrics.counter("messaging.client.sent.messages", "{message}", "messaging.sent", SENT_LABELS);
        consumed = metrics.counter("messaging.client.consumed.messages", "{message}", "messaging.consumed", LABELS);
    }

    /**
     * Declares the four metrics on the given {@code Metrics} (of a Probe Group, or of a Module); a name another
     * Module or group declared the same way is the same metric.
     */
    public static MessagingMetrics declare(Metrics metrics) {
        return new MessagingMetrics(metrics);
    }

    /** {@code messaging.client.operation.duration} (Zabbix family {@code messaging.client}). */
    public CallMetric operationDuration() {
        return operationDuration;
    }

    /** {@code messaging.process.duration} (Zabbix family {@code messaging.process}). */
    public CallMetric processDuration() {
        return processDuration;
    }

    /**
     * {@code messaging.client.sent.messages} (Zabbix family {@code messaging.sent}); its fifth label {@code error.type}
     * is set for a failed send and left out of the Zabbix keys, which sum over it.
     */
    public CounterMetric sent() {
        return sent;
    }

    /** {@code messaging.client.consumed.messages} (Zabbix family {@code messaging.consumed}). */
    public CounterMetric consumed() {
        return consumed;
    }

    /**
     * Records a finished client operation of the record's label fields ({@code Spy.callStats}: error stage,
     * {@code ERROR_TYPE}). Missing label fields leave their labels absent.
     *
     * @param timeField field holding the duration in nanoseconds ({@code Long}), e.g. {@code Tracer.ASYNC_DURATION}
     */
    public SpyProcessor operationStats(Spy spy, String timeField) {
        return nullFilling(spy.callStats(operationDuration, timeField, LABELS), LABELS);
    }

    /** As {@link #operationStats} for {@code messaging.process.duration}. */
    public SpyProcessor processStats(Spy spy, String timeField) {
        return nullFilling(spy.callStats(processDuration, timeField, LABELS), LABELS);
    }

    /**
     * Adds one to {@code messaging.client.sent.messages} per record; a failed send carries {@code error.type} from
     * record field {@code Spy.ERROR_TYPE} (set by {@code asyncEnd} for a {@code Throwable}, or by the Probe), and a
     * record without it counts with the label absent.
     */
    public SpyProcessor countSent(Spy spy) {
        return nullFilling(spy.count(sent, SENT_FIELDS), SENT_FIELDS);
    }

    /** Adds one to {@code messaging.client.consumed.messages} per record. */
    public SpyProcessor countConsumed(Spy spy) {
        return nullFilling(spy.count(consumed, LABELS), LABELS);
    }

    /**
     * The processor given, run with every missing one of the fields put as null (it skips records that lack a field);
     * the fields added are removed again, and nothing escapes.
     */
    private static SpyProcessor nullFilling(final SpyProcessor inner, final String[] fields) {
        return rec -> {
            List<String> added = null;
            try {
                for (String f : fields) {
                    if (!rec.containsKey(f)) {
                        rec.put(f, null);
                        if (added == null) {
                            added = new ArrayList<String>(fields.length);
                        }
                        added.add(f);
                    }
                }
                inner.process(rec);
            } catch (Throwable e) {
                // never into the application
            }
            try {
                if (added != null) {
                    for (String f : added) {
                        rec.remove(f);
                    }
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }
}
