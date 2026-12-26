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

import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.core.ext.Extension;

/** A counter. */
public final class StoredCounter extends StoredMetric<CounterCell> implements CounterMetric {

    StoredCounter(MetricDefinition definition, Extension owner, int seriesMax, String seriesMaxName) {
        super(definition, owner, seriesMax, seriesMaxName);
    }

    @Override
    CounterCell newCell() {
        return new CounterCell();
    }

    @Override
    public void add(long delta, String... labelValues) {
        CounterCell cell = cell(labelValues, null);
        if (cell != null) {
            cell.add(delta);
        }
    }

    @Override
    public void setTotal(long total, String... labelValues) {
        CounterCell cell = cell(labelValues, null);
        if (cell != null && !isOverflow(cell)) { // cumulative totals cannot be summed into the overflow series
            cell.setTotal(total);
        }
    }
}
