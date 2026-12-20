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
 * A monotonic counter. Never throws; an update with the wrong number of label values is skipped.
 *
 * @since 1.1
 */
public interface CounterMetric {

    /** Adds {@code delta} to the series of the label values. */
    void add(long delta, String... labelValues);

    /**
     * Replaces the total of a series, for sources that report totals. Call it from {@link Metrics#onCollect}
     * only; do not mix it with {@link #add} on the same series.
     */
    void setTotal(long total, String... labelValues);
}
