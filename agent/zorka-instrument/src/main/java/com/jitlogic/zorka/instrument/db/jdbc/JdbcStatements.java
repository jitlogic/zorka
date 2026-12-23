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

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.instrument.db.DbSystems;
import com.jitlogic.zorka.instrument.db.WeakIdentityMap;

/**
 * What the {@code jdbc} Probes know about live connections, statements and data sources, by object identity and held
 * weakly. Nothing here calls {@code toString()} or {@code getMetaData()} of an application object, and no method
 * fails for an unknown one.
 */
public final class JdbcStatements {

    /** Most entries of each map; objects beyond it are not remembered. */
    static final int MAX_ENTRIES = 100000;

    /** Where a data source or what it wraps has its JDBC URL. */
    private static final String[][] URL_PATHS = {
        {"jdbcUrl"}, {"url"}, {"URL"}, {"dataSource", "jdbcUrl"}, {"dataSource", "url"}, {"dataSource", "URL"}
    };

    private final Dyn dyn;
    private final WeakIdentityMap<ConnectionInfo> connections;
    private final WeakIdentityMap<StatementInfo> statements;
    private final WeakIdentityMap<ConnectionInfo> dataSources;

    JdbcStatements(Dyn dyn, int max) {
        this.dyn = dyn;
        this.connections = new WeakIdentityMap<ConnectionInfo>(max);
        this.statements = new WeakIdentityMap<StatementInfo>(max);
        this.dataSources = new WeakIdentityMap<ConnectionInfo>(max);
    }

    /** @return what is known about a statement, or null when it was never seen */
    public StatementInfo get(Object statement) {
        return statements.get(statement);
    }

    /** @return info of a connection, or null when it is not mapped */
    ConnectionInfo connection(Object connection) {
        return connections.get(connection);
    }

    void mapConnection(Object connection, ConnectionInfo info) {
        connections.put(connection, info);
    }

    /** Maps a statement a connection returned; one of a statement cache keeps its info when the SQL is the same. */
    void mapStatement(Object statement, ConnectionInfo connection, String sql) {
        StatementInfo known = statements.get(statement);
        if (known == null || known.connection() != connection
            || !(sql == null ? known.sql() == null : sql.equals(known.sql()))) {
            statements.put(statement, new StatementInfo(connection, sql));
        }
    }

    /** @return info of a statement; one never seen is mapped through its {@code getConnection()}, asked once */
    StatementInfo resolve(Object statement) {
        StatementInfo info = statements.get(statement);
        if (info == null) {
            ConnectionInfo c = connections.get(dyn.call(statement, "getConnection"));
            info = new StatementInfo(c != null ? c : ConnectionInfo.UNKNOWN, null);
            statements.put(statement, info);
        }
        return info;
    }

    /** @return info of a data source's own JDBC URL, or null when it has none (yet): only a found one is remembered */
    ConnectionInfo dataSource(Object dataSource) {
        ConnectionInfo info = dataSources.get(dataSource);
        if (info != null || dataSource == null) {
            return info;
        }
        for (String[] path : URL_PATHS) {
            Object url = dyn.get(dataSource, path);
            if (url instanceof String && DbSystems.ofJdbcUrl((String) url) != null) {
                info = ConnectionInfo.of((String) url);
                dataSources.put(dataSource, info);
                return info;
            }
        }
        return null;
    }

    int connections() {
        return connections.size();
    }

    int statements() {
        return statements.size();
    }
}
