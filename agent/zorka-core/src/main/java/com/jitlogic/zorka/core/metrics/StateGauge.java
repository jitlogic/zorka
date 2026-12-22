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

/** One gauge of a {@link StateGaugeSet}: its metric, Zabbix stat, const labels, getter path and −1 rule. Immutable. */
final class StateGauge {

    final StoredGauge metric;
    final String stat;
    final String[] constNames;
    final String[] constValues;
    final String[] path;
    /** A reading of −1 means "not available": no series for it. */
    final boolean optional;

    StateGauge(StoredGauge metric, String stat, String[] constNames, String[] constValues, String[] path,
               boolean optional) {
        this.metric = metric;
        this.stat = stat;
        this.constNames = constNames;
        this.constValues = constValues;
        this.path = path;
        this.optional = optional;
    }

    /** @return the label values of the series of an instance: the instance name, then the const label values */
    String[] labels(String instance) {
        String[] labels = new String[1 + constValues.length];
        labels[0] = instance;
        System.arraycopy(constValues, 0, labels, 1, constValues.length);
        return labels;
    }
}
