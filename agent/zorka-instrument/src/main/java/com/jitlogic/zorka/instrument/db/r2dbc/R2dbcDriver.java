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
package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.instrument.db.DbSystems;

import java.util.Map;

/** What the driver-independent part ({@link R2dbcSpans}, {@link R2dbcSpiProbes}) has to know of one driver. */
abstract class R2dbcDriver {

    private final String connectionClass;
    private final String system;

    /**
     * @param connectionClass class of the driver's {@code io.r2dbc.spi.Connection}
     * @param id              the driver's name in R2DBC URLs
     */
    R2dbcDriver(String connectionClass, String id) {
        this.connectionClass = connectionClass;
        this.system = DbSystems.ofR2dbcDriver(id);
    }

    final String connectionClass() {
        return connectionClass;
    }

    /** @return {@code db.system.name} */
    final String system() {
        return system;
    }

    /**
     * Puts {@code db.namespace}, {@code server.address} and {@code server.port} of a connection, those that it knows.
     * Called once per connection; must not throw for an unexpected object.
     */
    abstract void connection(Object connection, Map<String, Object> attrs);

    /** Puts an attribute of a connection that the driver tells; nothing for any other object. */
    static void put(Map<String, Object> attrs, String name, Object value) {
        if (value instanceof String || value instanceof Integer) {
            attrs.put(name, value);
        }
    }

    /** Called on entry of {@code execute} of a statement or batch the driver made; nothing by default. */
    void executing(Object statement, R2dbcSpans.Execution execution) {
    }
}
