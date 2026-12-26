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

import com.jitlogic.zorka.api.GaugeMetric;
import com.jitlogic.zorka.core.ext.Extension;

/** A gauge. */
public final class StoredGauge extends StoredMetric<GaugeCell> implements GaugeMetric {

    StoredGauge(MetricDefinition definition, Extension owner, int seriesMax, String seriesMaxName) {
        super(definition, owner, seriesMax, seriesMaxName);
    }

    @Override
    GaugeCell newCell() {
        return new GaugeCell();
    }

    @Override
    public void set(double value, String... labelValues) {
        GaugeCell cell = cell(labelValues, null);
        if (cell != null) {
            cell.set(value);
        }
    }

    /** @return the value of the series of exactly these label values, or null when there is none */
    public Double value(String... labelValues) {
        GaugeCell cell = find(labelValues);
        return cell != null ? cell.value() : null;
    }

    @Override
    public void remove(String... labelValues) {
        removeSeries(labelValues);
    }
}
