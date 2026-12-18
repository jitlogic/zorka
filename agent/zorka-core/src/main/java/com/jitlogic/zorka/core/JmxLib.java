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

package com.jitlogic.zorka.core;

import com.jitlogic.zorka.api.Jmx;
import com.jitlogic.zorka.api.JmxQuery;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixLib;
import com.jitlogic.zorka.core.perfmon.QueryDef;

import java.util.Map;

/**
 * Implementation of the {@link Jmx} part of the Extension API: delegates to the JMX functions of
 * {@link ZorkaLib} and {@link ZabbixLib}.
 */
public class JmxLib implements Jmx {

    private final ZorkaLib zorkaLib;
    private final ZabbixLib zabbixLib;

    public JmxLib(ZorkaLib zorkaLib, ZabbixLib zabbixLib) {
        this.zorkaLib = zorkaLib;
        this.zabbixLib = zabbixLib;
    }

    @Override
    public Object get(String mbsName, String objectName, Object... path) {
        return zorkaLib.jmx(withHead(mbsName, objectName, path));
    }

    @Override
    public Double rate(String mbsName, String objectName, Object... pathNomDivHorizon) {
        return zorkaLib.rate(withHead(mbsName, objectName, pathNomDivHorizon));
    }

    @Override
    public JmxQuery query(String mbsName, String query, String... attrs) {
        return zorkaLib.query(mbsName, query, attrs);
    }

    @Override
    public String discovery(JmxQuery... queries) {
        QueryDef[] qdefs = new QueryDef[queries.length];
        for (int i = 0; i < queries.length; i++) {
            qdefs[i] = (QueryDef) queries[i];
        }
        return zabbixLib.discovery(qdefs);
    }

    @Override
    public String discovery(String mbsName, String filter, String... attrs) {
        return zabbixLib.discovery(mbsName, filter, attrs);
    }

    @Override
    public void registerStats(String mbsName, String beanName, String attrName, String desc,
                              Map<String, String> statDescriptions) {
        com.jitlogic.zorka.common.stats.MethodCallStatistics stats =
                zorkaLib.registerZorkaStats(mbsName, beanName, attrName, desc);
        if (statDescriptions != null) {
            for (Map.Entry<String, String> e : statDescriptions.entrySet()) {
                stats.getMethodCallStatistic(e.getKey()).setDescription(e.getValue());
            }
        }
    }

    private static Object[] withHead(String mbsName, String objectName, Object[] rest) {
        Object[] args = new Object[rest.length + 2];
        args[0] = mbsName;
        args[1] = objectName;
        System.arraycopy(rest, 0, args, 2, rest.length);
        return args;
    }
}
