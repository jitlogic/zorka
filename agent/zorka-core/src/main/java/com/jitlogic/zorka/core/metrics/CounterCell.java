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

/** Value of one series of a counter. */
public final class CounterCell {

    private final LongAdder value = new LongAdder();

    void add(long delta) {
        value.add(delta);
    }

    /** Replaces the total (cumulative source); not to be mixed with {@code add} on one series. */
    void setTotal(long total) {
        value.reset();
        value.add(total);
    }

    public long value() {
        return value.sum();
    }
}
