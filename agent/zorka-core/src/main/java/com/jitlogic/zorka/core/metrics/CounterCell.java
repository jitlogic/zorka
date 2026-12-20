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

import java.util.concurrent.atomic.LongAdder;

/**
 * Value of one series of a counter. Lock free: a {@code LongAdder}, or for cumulative series one volatile write of
 * the total.
 */
public final class CounterCell {

    private final LongAdder value = new LongAdder();
    private volatile Long total; // null: the series is fed by add()

    void add(long delta) {
        value.add(delta);
    }

    /**
     * Replaces the total (cumulative source) with one volatile write, so a concurrent reader sees either the old or
     * the new total, never a reset one. Not to be mixed with {@code add} on one series: once a total is set,
     * {@link #value()} reports it and ignores what {@code add} added.
     */
    void setTotal(long total) {
        this.total = total;
    }

    public long value() {
        Long t = total;
        return t != null ? t : value.sum();
    }
}
