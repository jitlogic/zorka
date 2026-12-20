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

import com.jitlogic.zorka.api.SpyProcessor;

import java.util.Map;

/** Adds one to a counter per record, label values from record fields. Never throws, takes no lock. */
public final class CountProcessor implements SpyProcessor {

    private final StoredCounter metric;
    private final String[] labelFields;

    public CountProcessor(StoredCounter metric, String... labelFields) {
        this.metric = metric;
        this.labelFields = labelFields != null ? labelFields.clone() : new String[0];
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        try {
            String[] values = Labels.fetch(record, labelFields);
            if (values != null) {
                metric.add(1, values);
            }
        } catch (Throwable e) {
            // never into the application
        }
        return record;
    }
}
