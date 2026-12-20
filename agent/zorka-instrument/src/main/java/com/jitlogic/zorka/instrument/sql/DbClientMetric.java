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

package com.jitlogic.zorka.instrument.sql;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.Metrics;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

/**
 * Declaration of the call metric {@code db.client.operation.duration} (Zabbix family {@code db.client}). The SQL and
 * the LDAP Modules declare it through here, so every declaration is identical and the metrics API shares one metric.
 */
public final class DbClientMetric {

    public static final String NAME = "db.client.operation.duration";
    public static final String FAMILY = "db.client";

    private DbClientMetric() {
    }

    /**
     * @param metrics the declaring Module's metrics
     * @return the metric, fed with the record fields system, namespace and operation (in this order)
     */
    public static CallMetric declare(Metrics metrics) {
        return metrics.call(NAME, "s", FAMILY, "db.system.name", "db.namespace", "db.operation.name");
    }

    /**
     * Label fields of an LDAP operation, for {@code callStats(metric, "T", "DB_SYSTEM", "DB_NS_LABEL", "DB_OP")}:
     * system {@code ldap}, no namespace (a null label is absent), operation {@code op}.
     *
     * @param spy spy library
     * @param op  {@code db.operation.name}: {@code search}, {@code bind} or {@code connect}
     */
    public static SpyProcessor ldapLabels(Spy spy, String op) {
        return spy.subchain(spy.put("DB_SYSTEM", "ldap"), spy.put("DB_NS_LABEL", null), spy.put("DB_OP", op));
    }

    /** The processor that records a finished call of the {@code DB_*} label fields of {@link #ldapLabels}. */
    public static SpyProcessor callStats(Spy spy, CallMetric metric) {
        return spy.callStats(metric, "T", "DB_SYSTEM", "DB_NS_LABEL", "DB_OP");
    }
}
