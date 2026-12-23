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
package com.jitlogic.zorka.instrument.db.jdbc;

import com.jitlogic.zorka.instrument.db.DbSystems;
import com.jitlogic.zorka.instrument.db.JdbcUrl;

/** What the Spans and metrics of a connection say about its database. Immutable; never holds the URL itself. */
public final class ConnectionInfo {

    /** A connection nothing is known about: {@code other_sql}. */
    public static final ConnectionInfo UNKNOWN = new ConnectionInfo(DbSystems.OTHER_SQL, JdbcUrl.parse(null));

    private final String system;
    private final String namespace;
    private final String address;
    private final Integer port;

    private ConnectionInfo(String system, JdbcUrl url) {
        this.system = system;
        this.namespace = url.namespace();
        this.address = url.serverAddress();
        this.port = url.serverPort();
    }

    /** @return the data of a JDBC URL; {@link #UNKNOWN} for null and for what is not a JDBC URL */
    public static ConnectionInfo of(String url) {
        String system = DbSystems.ofJdbcUrl(url);
        return system != null ? new ConnectionInfo(system, JdbcUrl.parse(url)) : UNKNOWN;
    }

    /** @return {@code db.system.name}, never null */
    public String system() {
        return system;
    }

    /** @return {@code db.namespace}, or null */
    public String namespace() {
        return namespace;
    }

    /** @return {@code server.address}, or null */
    public String address() {
        return address;
    }

    /** @return {@code server.port}, or null */
    public Integer port() {
        return port;
    }
}
