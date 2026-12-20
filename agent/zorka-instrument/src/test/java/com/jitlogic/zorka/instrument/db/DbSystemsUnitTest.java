package com.jitlogic.zorka.instrument.db;

import org.junit.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Scanner;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** {@link DbSystems}: every row of the JDBC and R2DBC tables, wrappers, case, unknown and foreign schemes. */
public class DbSystemsUnitTest {

    private static final String[][] JDBC = {
        {"postgresql", "postgresql"}, {"pgsql", "postgresql"}, {"mysql", "mysql"}, {"mariadb", "mariadb"},
        {"oracle", "oracle.db"}, {"sqlserver", "microsoft.sql_server"}, {"jtds:sqlserver", "microsoft.sql_server"},
        {"jtds:sybase", "sap.ase"}, {"sybase", "sap.ase"}, {"db2", "ibm.db2"}, {"as400", "ibm.db2"},
        {"sap", "sap.hana"}, {"informix-sqli", "ibm.informix"}, {"firebirdsql", "firebirdsql"},
        {"firebird", "firebirdsql"}, {"sqlite", "sqlite"}, {"h2", "h2database"}, {"derby", "derby"},
        {"hsqldb", "hsqldb"}, {"clickhouse", "clickhouse"}, {"ch", "clickhouse"}, {"trino", "trino"},
        {"teradata", "teradata"}, {"redshift", "aws.redshift"}, {"sapdb", "sap.maxdb"}, {"hive2", "hive"},
    };

    private static final String[][] R2DBC = {
        {"postgresql", "postgresql"}, {"postgres", "postgresql"}, {"mysql", "mysql"}, {"mariadb", "mariadb"},
        {"mssql", "microsoft.sql_server"}, {"sqlserver", "microsoft.sql_server"}, {"oracle", "oracle.db"},
        {"h2", "h2database"},
    };

    private final Set<String> returned = new HashSet<String>();

    private void jdbc(String expected, String url) {
        String v = DbSystems.ofJdbcUrl(url);
        assertEquals(url, expected, v);
        returned.add(v);
    }

    private void r2dbc(String expected, String url) {
        String v = DbSystems.ofR2dbcUrl(url);
        assertEquals(url, expected, v);
        returned.add(v);
    }

    @Test
    public void jdbcTable() {
        for (String[] row : JDBC) {
            jdbc(row[1], "jdbc:" + row[0] + "://h/db");
            jdbc(row[1], "JDBC:" + row[0].toUpperCase() + ":x");
            jdbc(row[1], "jdbc:p6spy:" + row[0] + ":x");
            jdbc(row[1], "jdbc:log4jdbc:" + row[0] + ":x");
            jdbc(row[1], "jdbc:otel:" + row[0] + ":x");
        }
        jdbc("oracle.db", "jdbc:oracle:thin:@h:1521:x");
        jdbc("h2database", "jdbc:h2:mem:t");
        jdbc("postgresql", "  jdbc:postgresql://h/db");
    }

    @Test
    public void r2dbcTable() {
        for (String[] row : R2DBC) {
            r2dbc(row[1], "r2dbc:" + row[0] + "://h/db");
            r2dbc(row[1], "R2DBC:" + row[0].toUpperCase() + "://h/db");
            r2dbc(row[1], "r2dbc:pool:" + row[0] + "://h/db");
            r2dbc(row[1], "r2dbc:proxy:" + row[0] + "://h/db");
            String d = DbSystems.ofR2dbcDriver(row[0]);
            assertEquals(row[0], row[1], d);
            assertEquals(row[1], DbSystems.ofR2dbcDriver(row[0].toUpperCase()));
            returned.add(d);
        }
        r2dbc("h2database", "r2dbc:h2:mem:///test");
        r2dbc("postgresql", "r2dbc:proxy:pool:postgresql://h/db");
    }

    @Test
    public void unknownSubprotocolIsOtherSql() {
        jdbc("other_sql", "jdbc:foo:bar");
        jdbc("other_sql", "jdbc:sapx://h");
        jdbc("other_sql", "jdbc:");
        jdbc("other_sql", "jdbc:p6spy:");
        r2dbc("other_sql", "r2dbc:foo://h/db");
        r2dbc("other_sql", "r2dbc:pool:foo://h/db");
        assertEquals("other_sql", DbSystems.ofR2dbcDriver("foo"));
        assertSame(DbSystems.OTHER_SQL, DbSystems.ofJdbcUrl("jdbc:foo:bar"));
    }

    @Test
    public void foreignSchemesAndNullGiveNull() {
        assertNull(DbSystems.ofJdbcUrl(null));
        assertNull(DbSystems.ofJdbcUrl("http://h/db"));
        assertNull(DbSystems.ofJdbcUrl("r2dbc:postgresql://h/db"));
        assertNull(DbSystems.ofJdbcUrl(""));
        assertNull(DbSystems.ofR2dbcUrl(null));
        assertNull(DbSystems.ofR2dbcUrl("http://h/db"));
        assertNull(DbSystems.ofR2dbcUrl("jdbc:postgresql://h/db"));
        assertNull(DbSystems.ofR2dbcDriver(null));
        assertNull(DbSystems.ofR2dbcDriver(""));
    }

    @Test
    public void everyValueIsOnTheNameLists() {
        jdbcTable();
        r2dbcTable();
        unknownSubprotocolIsOtherSql();
        for (String s : new String[] { DbSystems.REDIS, DbSystems.MONGODB, DbSystems.CASSANDRA,
                DbSystems.ELASTICSEARCH, DbSystems.NEO4J, DbSystems.COUCHBASE, DbSystems.LDAP, DbSystems.HAZELCAST,
                DbSystems.INFINISPAN }) {
            returned.add(s);
        }
        String lists = read("names/otel.txt") + "\n" + read("names/zorka.txt");
        for (String v : returned) {
            assertTrue("db.system.name=" + v + " on otel.txt or zorka.txt",
                    lists.contains("\ndb.system.name=" + v + "\n"));
        }
    }

    private static String read(String resource) {
        InputStream in = DbSystemsUnitTest.class.getClassLoader().getResourceAsStream(resource);
        try (Scanner s = new Scanner(in, StandardCharsets.UTF_8.name()).useDelimiter("\\A")) {
            return s.hasNext() ? s.next() : "";
        }
    }
}
