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

/**
 * A query over MBeans, created by {@link Jmx#query(String, String, String...)}. Every method returns the
 * refined query.
 */
public interface JmxQuery {

    /**
     * Fetches an attribute (and a path into its value) of every matching MBean.
     *
     * @param path attribute name followed by a path into its value
     * @return refined query
     */
    JmxQuery get(Object... path);

    /**
     * Lists the attributes of the current object that match a mask or regular expression, storing each
     * under a name.
     *
     * @param regex mask ({@code *}, {@code **}) or, after {@code ~}, a regular expression
     * @param name  name of the resulting field
     * @return refined query
     */
    JmxQuery listAs(String regex, String name);

    /**
     * Fetches an attribute and stores its value under a name.
     *
     * @param attr attribute (as in {@link #get(Object...)})
     * @param name name of the resulting field
     * @return refined query
     */
    JmxQuery getValueAs(Object attr, String name);
}
