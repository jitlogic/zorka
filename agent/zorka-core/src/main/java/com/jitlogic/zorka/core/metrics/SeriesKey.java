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

import java.util.Arrays;

/** Key of a series: the label values and, for call metrics, the error type. The hash is computed once. */
final class SeriesKey {

    private final String[] labels;
    private final String errorType;
    private final int hash;

    SeriesKey(String[] labels, String errorType) {
        this.labels = labels;
        this.errorType = errorType;
        this.hash = 31 * Arrays.hashCode(labels) + (errorType != null ? errorType.hashCode() : 0);
    }

    /** @return a key that does not share the label array with the caller */
    SeriesKey copy() {
        return new SeriesKey(labels.clone(), errorType);
    }

    String[] labels() {
        return labels;
    }

    String errorType() {
        return errorType;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof SeriesKey)) {
            return false;
        }
        SeriesKey k = (SeriesKey) o;
        return hash == k.hash && Arrays.equals(labels, k.labels)
                && (errorType == null ? k.errorType == null : errorType.equals(k.errorType));
    }

    @Override
    public int hashCode() {
        return hash;
    }
}
