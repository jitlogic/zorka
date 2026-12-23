package com.jitlogic.zorka.instrument.db;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/** {@link JdbcUrl}: the connection data of every URL form, never user info or properties, never an exception. */
public class JdbcUrlUnitTest {

    /** Words that must never be found in a result: user names, passwords, property names and values. */
    private static final String[] SECRETS = {"scott", "tiger", "secret", "pw", "password", "user", "ssl", "useSSL", "MODE", "bob", "12345", "4321"};

    private static JdbcUrl check(String url, String address, Integer port, String namespace) {
        JdbcUrl u = JdbcUrl.parse(url);
        assertNotNull(url, u);
        assertEquals(url + " address", address, u.serverAddress());
        assertEquals(url + " port", port, u.serverPort());
        assertEquals(url + " namespace", namespace, u.namespace());
        for (String secret : SECRETS) {
            for (String v : Arrays.asList(u.serverAddress(), u.namespace())) {
                assertFalse(url + " leaks " + secret + " in " + v, v != null && v.toLowerCase().contains(secret.toLowerCase()));
            }
        }
        return u;
    }

    @Test
    public void postgresqlWithUserInfoAndPasswordProperty() {
        check("jdbc:postgresql://scott:tiger@db.example.com:5433/shop?password=secret&user=scott", "db.example.com", 5433, "shop");
    }

    @Test
    public void postgresqlWithoutPortAndDatabase() {
        check("jdbc:postgresql://db.example.com", "db.example.com", null, null);
        check("jdbc:postgresql://db.example.com/", "db.example.com", null, null);
    }

    @Test
    public void passwordWithSpecialCharactersIsDropped() {
        check("jdbc:postgresql://scott:ti%2Fger%40x@db.example.com:5432/shop", "db.example.com", 5432, "shop");
        check("jdbc:postgresql://db.example.com/shop?user=scott&password=se@cret", "db.example.com", null, "shop");
        check("jdbc:sqlserver://sql.example.com;password=se@cret;databaseName=x", "sql.example.com", null, "x");
        // an unescaped reserved character in the password: the user info still ends at the last @
        check("jdbc:postgresql://bob:12345;x@db/app", "db", null, "app");
        check("jdbc:mysql://bob:4321/xy@db:3306/app", "db", 3306, "app");
    }

    @Test
    public void ipv6Address() {
        check("jdbc:postgresql://[::1]:5432/shop", "::1", 5432, "shop");
        check("jdbc:postgresql://[fe80::1]/shop", "fe80::1", null, "shop");
    }

    @Test
    public void mysqlTakesTheFirstHostOfAList() {
        check("jdbc:mysql://h1.example.com:3306,h2.example.com:3307/orders?useSSL=false&password=secret", "h1.example.com", 3306, "orders");
        check("jdbc:mysql:loadbalance://h1.example.com/orders", "h1.example.com", null, "orders");
    }

    @Test
    public void db2DropsColonProperties() {
        check("jdbc:db2://dbhost:50000/SAMPLE:user=scott;password=tiger;", "dbhost", 50000, "SAMPLE");
    }

    @Test
    public void jtdsSqlServerAndSybaseDropSemicolonProperties() {
        check("jdbc:jtds:sqlserver://sql.example.com:1433/master;instance=X;user=scott;password=tiger", "sql.example.com", 1433, "master");
        check("jdbc:jtds:sybase://syb.example.com:5000/pubs;user=scott", "syb.example.com", 5000, "pubs");
    }

    @Test
    public void sqlServerDatabaseNameIsTheOneReadProperty() {
        check("jdbc:sqlserver://sql.example.com:1433;databaseName=inventory;user=scott;password=tiger", "sql.example.com", 1433, "inventory");
        check("jdbc:sqlserver://sql.example.com;user=scott;DatabaseName={inv};password=tiger", "sql.example.com", null, "inv");
        check("jdbc:sqlserver://sql.example.com\\SQLEXPRESS:1434;user=scott", "sql.example.com", 1434, null);
    }

    @Test
    public void oracleSid() {
        check("jdbc:oracle:thin:@ora.example.com:1521:ORCL", "ora.example.com", 1521, "ORCL");
        check("jdbc:oracle:thin:scott/tiger@ora.example.com:1521:ORCL", "ora.example.com", 1521, "ORCL");
    }

    @Test
    public void oracleServiceForms() {
        check("jdbc:oracle:thin:@//ora.example.com:1521/orders.example.com", "ora.example.com", 1521, "orders.example.com");
        check("jdbc:oracle:thin:@ora.example.com:1521/orders.example.com", "ora.example.com", 1521, "orders.example.com");
        check("jdbc:oracle:thin:@//ora.example.com/orders", "ora.example.com", null, "orders");
    }

    @Test
    public void oracleDescription() {
        check("jdbc:oracle:thin:@(DESCRIPTION=(ADDRESS=(PROTOCOL=TCP)(HOST=ora.example.com)(PORT=1522))"
            + "(CONNECT_DATA=(SERVICE_NAME=orders)))", "ora.example.com", 1522, "orders");
        check("jdbc:oracle:thin:scott/tiger@(description=(address_list=(address=(host=a.example.com)(protocol=tcp)(port=1521))"
            + "(address=(host=b.example.com)(port=1521)))(connect_data=(sid=ORCL)))", "a.example.com", 1521, "ORCL");
        check("jdbc:oracle:thin:@(DESCRIPTION=(CONNECT_DATA=(SERVICE_NAME=x)))", null, null, "x");
    }

    @Test
    public void h2MemoryFileAndTcp() {
        check("jdbc:h2:mem:test;DB_CLOSE_DELAY=-1;MODE=MySQL", null, null, "test");
        check("jdbc:h2:mem:", null, null, null);
        check("jdbc:h2:file:~/data/shop;USER=scott;PASSWORD=tiger", null, null, "~/data/shop");
        check("jdbc:h2:~/data/shop", null, null, "~/data/shop");
        check("jdbc:h2:tcp://h2.example.com:9092/~/shop;USER=scott", "h2.example.com", 9092, "~/shop");
        check("jdbc:h2:tcp://h2.example.com/mem:shop", "h2.example.com", null, "mem:shop");
    }

    @Test
    public void unparseableStringsGiveNulls() {
        check("not a jdbc url", null, null, null);
        check("jdbc:postgresql:shop", null, null, null);
        check("jdbc:postgresql://", null, null, null);
        check("jdbc:postgresql://host:notaport/db", null, null, null);
        check("jdbc:postgresql://host:99999/db", null, null, null);
        check("jdbc:postgresql://ho st/db", null, null, null);
        check("jdbc:oracle:thin:@", null, null, null);
        check("jdbc:oracle:thin:@MYTNS", null, null, null);
    }

    @Test
    public void neverThrowsAndNeverReturnsNull() {
        StringBuilder garbage = new StringBuilder("jdbc:postgresql://");
        for (int i = 0; i < 10000; i++) {
            garbage.append((char) ('!' + (i * 7) % 90));
        }
        for (String s : new String[]{null, "", " ", "jdbc:", "jdbc", "jdbc:::", "jdbc:oracle:thin:@(((", "jdbc:h2:", "jdbc:x://@",
            "jdbc:sqlserver://;databaseName=", "jdbc:oracle:thin:@(HOST=", garbage.toString(),
            "jdbc:oracle:thin:@(DESCRIPTION=(HOST=" + garbage + ")", garbage.substring(5),
            "jdbc:firebirdsql:", "jdbc:firebirdsql:[", "jdbc:firebirdsql::", "jdbc:hsqldb:", "jdbc:hsqldb:mem:", "jdbc:derby:", "jdbc:derby://",
            "jdbc:sqlite:/", "jdbc:sqlite:.", "jdbc:sap://?databaseName", "jdbc:informix-sqli://:"}) {
            JdbcUrl u = JdbcUrl.parse(s);
            assertNotNull(u);
            u.serverAddress();
            u.serverPort();
            u.namespace();
        }
        JdbcUrl g = JdbcUrl.parse(garbage.toString());
        assertNull(g.serverAddress());
        assertNull(g.serverPort());
        assertNull(g.namespace());
    }

    @Test
    public void sqliteFileIsNamedWithoutDirectoryAndExtension() {
        check("jdbc:sqlite:/var/data/shop.db?cache=shared&password=secret", null, null, "shop");
        check("jdbc:sqlite:shop.sqlite3", null, null, "shop");
        check("jdbc:sqlite:C:\\data\\shop.db?password=tiger", null, null, "shop");
        check("jdbc:sqlite:file:/var/data/shop.db?mode=ro&key=secret", null, null, "shop");
        check("jdbc:sqlite::memory:", null, null, ":memory:");
        check("jdbc:sqlite:file::memory:?cache=shared&password=secret", null, null, ":memory:");
        check("jdbc:sqlite:", null, null, null);
    }

    @Test
    public void hsqldbInProcessAndServer() {
        check("jdbc:hsqldb:mem:shop;user=scott;password=tiger", null, null, "shop");
        check("jdbc:hsqldb:file:/var/data/shop;user=scott;password=tiger;shutdown=true", null, null, "shop");
        check("jdbc:hsqldb:res:/org/example/catalog;password=secret", null, null, "catalog");
        check("jdbc:hsqldb:/var/data/shop;password=secret", null, null, "shop");
        check("jdbc:hsqldb:hsql://hs.example.com:9001/xdb;user=scott;password=tiger", "hs.example.com", 9001, "xdb");
        check("jdbc:hsqldb:hsqls://hs.example.com/xdb;password=tiger", "hs.example.com", null, "xdb");
    }

    @Test
    public void derbyEmbeddedMemoryAndServer() {
        check("jdbc:derby:memory:shop;create=true;user=scott;password=tiger", null, null, "shop");
        check("jdbc:derby:/var/data/shop;user=scott;password=tiger", null, null, "shop");
        check("jdbc:derby:directory:data/shop;bootPassword=secret", null, null, "shop");
        check("jdbc:derby://derby.example.com:1527/shop;user=scott;password=tiger", "derby.example.com", 1527, "shop");
        check("jdbc:derby://derby.example.com:1527//var/data/shop;password=tiger", "derby.example.com", 1527, "shop");
        check("jdbc:derby://derby.example.com/memory:shop;password=tiger", "derby.example.com", null, "shop");
        check("jdbc:derby:;shutdown=true;password=tiger", null, null, null);
    }

    @Test
    public void firebirdUrlLegacyAndEmbeddedForms() {
        check("jdbc:firebirdsql://fb.example.com:3051//var/data/shop.fdb?user=scott&password=tiger", "fb.example.com", 3051, "shop");
        check("jdbc:firebird://fb.example.com/employee?password=secret", "fb.example.com", null, "employee");
        check("jdbc:firebirdsql://fb.example.com:3050/C:/data/shop.fdb?password=secret", "fb.example.com", 3050, "shop");
        check("jdbc:firebirdsql:fb.example.com/3051:/var/data/shop.fdb?password=secret", "fb.example.com", 3051, "shop");
        check("jdbc:firebirdsql:fb.example.com:C:\\data\\shop.fdb?password=secret", "fb.example.com", null, "shop");
        check("jdbc:firebirdsql:[::1]/3050:employee", "::1", 3050, "employee");
        check("jdbc:firebirdsql:native:fb.example.com/3050:employee?user=scott", "fb.example.com", 3050, "employee");
        check("jdbc:firebirdsql:embedded:/var/data/shop.fdb?password=secret", null, null, "shop");
        check("jdbc:firebirdsql:local:C:\\data\\shop.fdb?password=secret", null, null, "shop");
        check("jdbc:firebirdsql:/var/data/shop.fdb", null, null, "shop");
        check("jdbc:firebirdsql:C:\\data\\shop.fdb", null, null, "shop");
        check("jdbc:firebirdsql:scott:tiger@fb.example.com", null, null, null);
        check("jdbc:firebirdsql:fb.example.com/notaport:employee", null, null, null);
    }

    @Test
    public void informixDropsColonProperties() {
        check("jdbc:informix-sqli://ifx.example.com:9088/stores:INFORMIXSERVER=ol1;user=scott;password=tiger", "ifx.example.com", 9088, "stores");
        check("jdbc:informix-sqli://ifx.example.com/stores", "ifx.example.com", null, "stores");
    }

    @Test
    public void sapHanaDatabaseNameIsTheOneReadProperty() {
        check("jdbc:sap://hana.example.com:30015/?databaseName=HXE&user=scott&password=tiger", "hana.example.com", 30015, "HXE");
        check("jdbc:sap://hana.example.com:30015?user=scott&password=tiger", "hana.example.com", 30015, null);
    }

    @Test
    public void jdbcWrappersAreSkipped() {
        check("jdbc:p6spy:postgresql://scott:tiger@db.example.com:5433/shop?password=secret", "db.example.com", 5433, "shop");
        check("jdbc:log4jdbc:mysql://db.example.com/orders", "db.example.com", null, "orders");
        check("jdbc:otel:oracle:thin:@ora.example.com:1521:ORCL", "ora.example.com", 1521, "ORCL");
        check("jdbc:p6spy:h2:mem:test", null, null, "test");
    }

    @Test
    public void r2dbcAuthorityForm() {
        check("r2dbc:postgresql://scott:tiger@db.example.com:5433/shop?password=secret&user=scott", "db.example.com", 5433, "shop");
        check("r2dbc:mysql://db.example.com/orders", "db.example.com", null, "orders");
        check("r2dbc:mariadb://db.example.com:3306", "db.example.com", 3306, null);
        check("r2dbc:mssql://sql.example.com:1433/inventory;user=scott", "sql.example.com", 1433, "inventory");
        check("r2dbc:oracle:thin://ora.example.com:1521/orders", "ora.example.com", 1521, "orders");
        check("r2dbc:h2:tcp://h2.example.com:9092/~/shop", "h2.example.com", 9092, "~/shop");
        check("R2DBC:PostgreSQL://[::1]:5432/shop", "::1", 5432, "shop");
    }

    @Test
    public void r2dbcWrappersAreSkipped() {
        check("r2dbc:pool:postgresql://scott:tiger@db.example.com:5432/shop?maxSize=20&password=secret", "db.example.com", 5432, "shop");
        check("r2dbc:proxy:mysql://db.example.com/orders", "db.example.com", null, "orders");
        check("r2dbc:proxy:pool:mariadb://db.example.com/orders", "db.example.com", null, "orders");
    }

    @Test
    public void r2dbcH2MemoryAndFile() {
        check("r2dbc:h2:mem:///test", null, null, "test");
        check("r2dbc:h2:mem:///test?options=DB_CLOSE_DELAY=-1;USER=scott", null, null, "test");
        check("r2dbc:h2:file//data/shop", null, null, "data/shop");
        check("r2dbc:h2:file///var/data/shop;USER=scott;PASSWORD=tiger", null, null, "/var/data/shop");
        check("r2dbc:pool:h2:mem:///pooled", null, null, "pooled");
    }

    @Test
    public void r2dbcUnparseableGivesNulls() {
        check("r2dbc:", null, null, null);
        check("r2dbc:postgresql:shop", null, null, null);
        check("r2dbc:postgresql://", null, null, null);
        check("r2dbc:h2:mem:", null, null, null);
        check("r2dbc:pool:", null, null, null);
    }
}
