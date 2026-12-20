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
package com.jitlogic.zorka.api;

/**
 * A call metric: per label combination, the number of calls, their total duration and the longest duration of the
 * last interval; per metric, the peak number of calls in flight. Calls that ended with an error are kept as separate
 * series, labelled {@code error.type}. Never throws; a call with the wrong number of label values is skipped.
 *
 * @since 1.1
 */
public interface CallMetric {

    /**
     * Records one call.
     *
     * @param durationNanos duration in nanoseconds
     * @param errorType     value of the {@code error.type} attribute for a call that failed, null for a success
     * @param labelValues   one value per declared label attribute, null for an absent label
     */
    void record(long durationNanos, String errorType, String... labelValues);

    /**
     * Replaces the cumulative values of a series, for sources that report totals (such as GC MXBeans). Call it
     * from {@link Metrics#onCollect} only; do not mix it with {@link #record} on the same series.
     */
    void setTotals(long count, long sumNanos, String... labelValues);
}
