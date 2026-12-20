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
package com.jitlogic.zorka.instrument.db;

/**
 * {@code db.system.name} values: the URL-prefix table of JDBC and R2DBC URLs, the R2DBC {@code DRIVER} option and the
 * constants of the stores that have no URL. Pure string code: case-insensitive prefix scans returning constants, no
 * allocation, no class loading, never throws. Wrapper prefixes ({@code jdbc:p6spy:}, {@code jdbc:log4jdbc:},
 * {@code jdbc:otel:}, {@code r2dbc:pool:}, {@code r2dbc:proxy:}) are skipped first ({@link #body}, shared with
 * {@link JdbcUrl}).
 */
public final class DbSystems {

    /** An unknown {@code jdbc:} or {@code r2dbc:} subprotocol. */
    public static final String OTHER_SQL = "other_sql";

    public static final String POSTGRESQL = "postgresql";
    public static final String MYSQL = "mysql";
    public static final String MARIADB = "mariadb";
    public static final String ORACLE = "oracle.db";
    public static final String SQL_SERVER = "microsoft.sql_server";
    public static final String SAP_ASE = "sap.ase";
    public static final String DB2 = "ibm.db2";
    public static final String SAP_HANA = "sap.hana";
    public static final String INFORMIX = "ibm.informix";
    public static final String FIREBIRD = "firebirdsql";
    public static final String SQLITE = "sqlite";
    public static final String H2 = "h2database";
    public static final String DERBY = "derby";
    public static final String HSQLDB = "hsqldb";
    public static final String CLICKHOUSE = "clickhouse";
    public static final String TRINO = "trino";
    public static final String TERADATA = "teradata";
    public static final String REDSHIFT = "aws.redshift";
    public static final String MAXDB = "sap.maxdb";
    public static final String HIVE = "hive";

    public static final String REDIS = "redis";
    public static final String MONGODB = "mongodb";
    public static final String CASSANDRA = "cassandra";
    public static final String ELASTICSEARCH = "elasticsearch";
    public static final String NEO4J = "neo4j";
    public static final String COUCHBASE = "couchbase";
    /** zorka-specific (no OpenTelemetry value). */
    public static final String LDAP = "ldap";
    /** zorka-specific (no OpenTelemetry value). */
    public static final String HAZELCAST = "hazelcast";
    /** zorka-specific (no OpenTelemetry value). */
    public static final String INFINISPAN = "infinispan";

    static final String JDBC = "jdbc:";
    static final String R2DBC = "r2dbc:";

    private static final String[] JDBC_WRAPPERS = { "p6spy:", "log4jdbc:", "otel:" };
    private static final String[] R2DBC_WRAPPERS = { "pool:", "proxy:" };

    /** Subprotocol (without the closing colon), value. */
    private static final String[] JDBC_TABLE = {
        "postgresql", POSTGRESQL, "pgsql", POSTGRESQL, "mysql", MYSQL, "mariadb", MARIADB, "oracle", ORACLE,
        "sqlserver", SQL_SERVER, "jtds:sqlserver", SQL_SERVER, "jtds:sybase", SAP_ASE, "sybase", SAP_ASE,
        "db2", DB2, "as400", DB2, "sap", SAP_HANA, "informix-sqli", INFORMIX, "firebirdsql", FIREBIRD,
        "firebird", FIREBIRD, "sqlite", SQLITE, "h2", H2, "derby", DERBY, "hsqldb", HSQLDB,
        "clickhouse", CLICKHOUSE, "ch", CLICKHOUSE, "trino", TRINO, "teradata", TERADATA, "redshift", REDSHIFT,
        "sapdb", MAXDB, "hive2", HIVE,
    };

    private static final String[] R2DBC_TABLE = {
        "postgresql", POSTGRESQL, "postgres", POSTGRESQL, "mysql", MYSQL, "mariadb", MARIADB, "mssql", SQL_SERVER,
        "sqlserver", SQL_SERVER, "oracle", ORACLE, "h2", H2,
    };

    private DbSystems() {
    }

    /** @return the {@code db.system.name} of a JDBC URL; {@link #OTHER_SQL} for an unknown subprotocol, null for null or another scheme */
    public static String ofJdbcUrl(String url) {
        return ofUrl(url, JDBC, JDBC_TABLE);
    }

    /** @return the {@code db.system.name} of an R2DBC URL; {@link #OTHER_SQL} for an unknown driver, null for null or another scheme */
    public static String ofR2dbcUrl(String url) {
        return ofUrl(url, R2DBC, R2DBC_TABLE);
    }

    /** @return the {@code db.system.name} of an R2DBC {@code DRIVER} option; {@link #OTHER_SQL} for an unknown one, null for null or empty */
    public static String ofR2dbcDriver(String driver) {
        if (driver == null || driver.isEmpty()) {
            return null;
        }
        for (int i = 0; i < R2DBC_TABLE.length; i += 2) {
            if (driver.equalsIgnoreCase(R2DBC_TABLE[i])) {
                return R2DBC_TABLE[i + 1];
            }
        }
        return OTHER_SQL;
    }

    private static String ofUrl(String url, String scheme, String[] table) {
        int b = body(url, scheme);
        if (b < 0) {
            return null;
        }
        for (int i = 0; i < table.length; i += 2) {
            String sub = table[i];
            int end = b + sub.length();
            if (end < url.length() && url.charAt(end) == ':' && url.regionMatches(true, b, sub, 0, sub.length())) {
                return table[i + 1];
            }
        }
        return OTHER_SQL;
    }

    /**
     * Finds the subprotocol of a URL: after leading whitespace, the scheme ({@link #JDBC} or {@link #R2DBC}, any
     * case) and any wrapper prefixes of that scheme.
     *
     * @return the index of the subprotocol (may be the end of the URL), or -1 when the URL is null or does not start
     *         with the scheme
     */
    static int body(String url, String scheme) {
        if (url == null) {
            return -1;
        }
        int i = 0;
        while (i < url.length() && url.charAt(i) <= ' ') {
            i++;
        }
        if (!url.regionMatches(true, i, scheme, 0, scheme.length())) {
            return -1;
        }
        i += scheme.length();
        String[] wrappers = JDBC.equals(scheme) ? JDBC_WRAPPERS : R2DBC_WRAPPERS;
        boolean skipped = true;
        while (skipped) {
            skipped = false;
            for (String w : wrappers) {
                if (url.regionMatches(true, i, w, 0, w.length())) {
                    i += w.length();
                    skipped = true;
                }
            }
        }
        return i;
    }
}
