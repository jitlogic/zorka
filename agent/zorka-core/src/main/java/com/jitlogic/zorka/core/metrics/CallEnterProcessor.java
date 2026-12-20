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

/**
 * Counts a call as in flight and marks the record with the metric, so that {@link CallStatsProcessor} ends it, and
 * only it. Never throws.
 */
public final class CallEnterProcessor implements SpyProcessor {

    private final StoredCall metric;

    public CallEnterProcessor(StoredCall metric) {
        this.metric = metric;
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        try {
            metric.enter();
            record.put(metric.enterMark(), metric);
        } catch (Throwable e) {
            // never into the application
        }
        return record;
    }
}
