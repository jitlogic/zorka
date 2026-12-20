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
import java.util.HashSet;
import java.util.Set;

/**
 * What a Module declares: kind, OpenTelemetry name, unit, Zabbix family (or null) and label attributes. Two
 * declarations are equal (and so share one metric) when all five are equal; the order of the labels counts.
 */
public final class MetricDefinition {

    private final MetricKind kind;
    private final String otelName;
    private final String unit;
    private final String zabbixFamily;
    private final String[] labelAttrs;

    /**
     * @throws IllegalArgumentException for a missing kind, name or unit, a call metric whose unit is not
     *                                  {@code s} or {@code ms}, or a label attribute that is missing or repeated
     */
    public MetricDefinition(MetricKind kind, String otelName, String unit, String zabbixFamily, String... labelAttrs) {
        if (kind == null) {
            throw new IllegalArgumentException("Metric kind is missing.");
        }
        if (otelName == null || otelName.trim().isEmpty()) {
            throw new IllegalArgumentException("Metric name is missing.");
        }
        if (unit == null) {
            throw new IllegalArgumentException("Unit of metric '" + otelName + "' is missing.");
        }
        if (kind == MetricKind.CALL && !unit.equals("s") && !unit.equals("ms")) {
            throw new IllegalArgumentException("Unit of call metric '" + otelName + "' must be s or ms, not '" + unit + "'.");
        }
        String[] labels = labelAttrs != null ? labelAttrs.clone() : new String[0];
        Set<String> seen = new HashSet<String>();
        for (String l : labels) {
            if (l == null || l.isEmpty() || !seen.add(l)) {
                throw new IllegalArgumentException("Label attribute of metric '" + otelName + "' is missing or repeated: " + l);
            }
        }
        this.kind = kind;
        this.otelName = otelName;
        this.unit = unit;
        this.zabbixFamily = zabbixFamily == null || zabbixFamily.isEmpty() ? null : zabbixFamily;
        this.labelAttrs = labels;
    }

    public MetricKind kind() {
        return kind;
    }

    public String otelName() {
        return otelName;
    }

    public String unit() {
        return unit;
    }

    /** @return the Zabbix family, or null for Prometheus only */
    public String zabbixFamily() {
        return zabbixFamily;
    }

    /** @return the label attributes in declaration order (a copy) */
    public String[] labelAttrs() {
        return labelAttrs.clone();
    }

    int labelCount() {
        return labelAttrs.length;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MetricDefinition)) {
            return false;
        }
        MetricDefinition d = (MetricDefinition) o;
        return kind == d.kind && otelName.equals(d.otelName) && unit.equals(d.unit)
                && (zabbixFamily == null ? d.zabbixFamily == null : zabbixFamily.equals(d.zabbixFamily))
                && Arrays.equals(labelAttrs, d.labelAttrs);
    }

    @Override
    public int hashCode() {
        return otelName.hashCode() * 31 + kind.hashCode();
    }

    @Override
    public String toString() {
        return kind.text() + " " + otelName + " unit=" + unit + " zabbix=" + (zabbixFamily != null ? zabbixFamily : "-")
                + " labels=" + Arrays.toString(labelAttrs);
    }
}
