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

/**
 * One series of a metric as an exporter sees it: label values (in the order of the definition's label attributes,
 * null for an absent label; empty for the overflow series), the error type of a call metric series (null for
 * successful calls and for the overflow series), and the live cell holding its values.
 */
public final class Series<C> {

    private final String[] labelValues;
    private final String errorType;
    private final boolean overflow;
    private final C cell;

    Series(String[] labelValues, String errorType, boolean overflow, C cell) {
        this.labelValues = labelValues;
        this.errorType = errorType;
        this.overflow = overflow;
        this.cell = cell;
    }

    /** @return the label values: do not modify */
    public String[] labelValues() {
        return labelValues;
    }

    public String errorType() {
        return errorType;
    }

    /** @return true for the series that collects what exceeded {@code metrics.series.max} (label {@code otel.metric.overflow=true}) */
    public boolean overflow() {
        return overflow;
    }

    public C cell() {
        return cell;
    }
}
