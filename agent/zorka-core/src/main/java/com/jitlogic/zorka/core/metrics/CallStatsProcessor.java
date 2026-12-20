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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.core.metrics;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

import java.util.Map;

/**
 * Records a finished call in a call metric: duration from a {@code Long} nanosecond field, label values from record
 * fields, error from the stages of the record. A record with a missing or wrong time or a missing label field is
 * passed on without an update. Never throws, takes no lock.
 */
public final class CallStatsProcessor implements SpyProcessor {

    private static final String OTHER = "_OTHER";

    private final StoredCall metric;
    private final String timeField;
    private final String[] labelFields;

    public CallStatsProcessor(StoredCall metric, String timeField, String... labelFields) {
        this.metric = metric;
        this.timeField = timeField;
        this.labelFields = labelFields != null ? labelFields.clone() : new String[0];
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        try {
            if (record.get(metric.enterMark()) == metric) {
                metric.exit();
            }
            Object time = record.get(timeField);
            if (!(time instanceof Long)) {
                return record;
            }
            String[] values = Labels.fetch(record, labelFields);
            if (values == null) {
                return record;
            }
            metric.record((Long) time, errorType(record), values);
        } catch (Throwable e) {
            // never into the application
        }
        return record;
    }

    private static String errorType(Map<String, Object> record) {
        Object stages = record.get(".STAGES");
        if (stages instanceof Integer && ((Integer) stages & (1 << Spy.ON_ERROR)) != 0) {
            Object type = record.get(Spy.ERROR_TYPE);
            return type != null ? type.toString() : OTHER;
        }
        return null;
    }
}
