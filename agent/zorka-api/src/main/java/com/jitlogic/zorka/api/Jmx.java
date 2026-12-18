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

package com.jitlogic.zorka.api;

import java.util.Map;

/**
 * JMX access of a Module: attribute reads, rates, queries and discovery over the agent's MBean servers.
 *
 * <p>An {@code mbsName} is the name an MBean server is registered under in the agent ({@code java} for the
 * platform MBean server).</p>
 */
public interface Jmx {

    /**
     * Reads a value from an MBean.
     *
     * @param mbsName    MBean server name
     * @param objectName MBean object name, may be a pattern
     * @param path       attribute name, followed by a path into the attribute value (keys, indexes, getters)
     * @return the value, or null when there is none
     */
    Object get(String mbsName, String objectName, Object... path);

    /**
     * Calculates a windowed rate of two associated attributes (such as execution time and number of calls). The
     * Module has to call it periodically to maintain the collected deltas.
     *
     * @param mbsName           MBean server name
     * @param objectName        MBean object name
     * @param pathNomDivHorizon optional path to the statistics object, then the numerator field, the divisor
     *                          field and the time horizon (seconds, or {@code AVGn} for n minutes)
     * @return the rate, or null when it cannot be calculated yet
     */
    Double rate(String mbsName, String objectName, Object... pathNomDivHorizon);

    /**
     * Starts a query over the MBeans matching a pattern.
     *
     * @param mbsName MBean server name
     * @param query   object name pattern
     * @param attrs   key properties of the object name to report for every match; an MBean with more key
     *                properties than listed is skipped by {@link #discovery(JmxQuery...)}
     * @return query to refine and to pass to {@link #discovery(JmxQuery...)}
     */
    JmxQuery query(String mbsName, String query, String... attrs);

    /**
     * Builds a Zabbix low-level discovery document from queries.
     *
     * @param queries queries to merge
     * @return discovery document in JSON
     */
    String discovery(JmxQuery... queries);

    /**
     * Builds a Zabbix low-level discovery document from the MBeans matching a pattern.
     *
     * @param mbsName MBean server name
     * @param filter  object name pattern
     * @param attrs   key properties of the object name to report for every match; an MBean with more key
     *                properties than listed is skipped
     * @return discovery document in JSON
     */
    String discovery(String mbsName, String filter, String... attrs);

    /**
     * Registers method call statistics as an MBean attribute (Zorka stats).
     *
     * @param mbsName          MBean server name
     * @param beanName         MBean object name
     * @param attrName         attribute name
     * @param desc             attribute description
     * @param statDescriptions description of each statistic by its name; null or empty to describe none
     */
    void registerStats(String mbsName, String beanName, String attrName, String desc,
                       Map<String, String> statDescriptions);
}
