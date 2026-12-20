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

package com.jitlogic.zorka.core.integ.zabbix;

/**
 * A Zabbix Key answered by code rather than by an annotated method (registered with
 * {@link ZabbixKeyRegistry#register(com.jitlogic.zorka.core.ext.Extension, String, String, ZabbixKeyFunction, int)}).
 */
public interface ZabbixKeyFunction {

    /**
     * @param args the request's arguments as text, possibly none
     * @return the answer (null answers {@code ZBX_NOTSUPPORTED} as for annotated keys)
     */
    Object get(String... args);
}
