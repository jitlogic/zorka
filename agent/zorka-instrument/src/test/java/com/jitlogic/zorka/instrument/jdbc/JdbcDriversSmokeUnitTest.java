package com.jitlogic.zorka.instrument.jdbc;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.test.support.ChainRunner;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Per driver: a statement and a prepared statement record built from fake classes with the member names of the
 * real driver, run through the chains of the driver Module's spy definitions. Shows that the {@code ${...}} paths
 * reach the SQL and the connection data, and that Spans and the metric {@code db.client.operation.duration} get
 * them (and never the raw URL). Bytecode matching is covered by the golden files of ModuleGoldenUnitTest (no
 * instrumentation here).
 */
public class JdbcDriversSmokeUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    /** Starts a fixture with the tracer on and a driver. */
    private void start(String driver, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).modules(driver);
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
    }

    /** What a driver's Probe puts on the Span (and the namespace in the metric) for a connection. */
    private static final class Conn {
        final String system;
        final String address;
        final String port;
        final String namespace;
        final String pool;

        Conn(String system, String address, String port, String namespace, String pool) {
            this.system = system;
            this.address = address;
            this.port = port;
            this.namespace = namespace;
            this.pool = pool;
        }
    }

    private static Conn conn(String system, String address, String port, String namespace) {
        return new Conn(system, address, port, namespace, null);
    }

    /** Runs a statement definition: the SQL is the argument of the executed method. */
    private ChainRunner.Result stmt(String sdef, Object stmt, String sql, Conn expected) {
        return run(sdef, stmt, sql, sql, expected);
    }

    /** Runs a prepared statement definition: the SQL is inside the statement object. */
    private ChainRunner.Result pstmt(String sdef, Object stmt, String sql, Conn expected) {
        return run(sdef, stmt, null, sql, expected);
    }

    /** Runs a spy definition of the started driver and checks what the Span and the metric got. */
    private ChainRunner.Result run(String sdef, Object stmt, String argSql, String sql, Conn expected) {
        String series = expected.system + "," + (expected.namespace != null ? expected.namespace : "");
        long allBefore = calls("");
        long seriesBefore = calls(series);
        ChainRunner.Result r = ChainRunner.run(fixture, sdef, args(stmt, argSql));
        assertNotNull(r.record());
        Map<String, Object> attrs = r.traceAttrs();
        assertEquals(sdef, "db", attrs.get("component"));
        assertEquals(sdef, sql, attrs.get("db.query.text"));
        assertEquals(sdef, expected.system, attrs.get("db.system.name"));
        assertEquals(sdef, expected.address, attrs.get("server.address"));
        assertEquals(sdef, expected.port, attrs.containsKey("server.port") ? String.valueOf(attrs.get("server.port")) : null);
        assertEquals(sdef, expected.namespace, attrs.get("db.namespace"));
        assertEquals(sdef, expected.pool, attrs.get("db.client.connection.pool.name"));
        for (String name : new String[]{"db.statement", "db.url", "db.type", "db.instance", "peer.host", "peer.port"}) {
            assertFalse(sdef + " has " + name, attrs.containsKey(name));
        }
        for (Map.Entry<String, Object> e : attrs.entrySet()) {
            assertFalse(sdef + ": " + e.getKey() + " holds a raw URL: " + e.getValue(),
                String.valueOf(e.getValue()).contains("jdbc:"));
        }
        assertEquals(sdef, allBefore + 1, calls(""));
        assertEquals(sdef, seriesBefore + 1, calls(series));
        String discovery = (String) fixture.zabbix("db.client.discovery");
        assertTrue(sdef + ": " + discovery, discovery.contains(expected.system));
        failing(sdef, stmt, argSql, expected);
        return r;
    }

    private static Map<String, Object> args(Object stmt, String argSql) {
        Map<String, Object> args = new HashMap<String, Object>();
        args.put("THIS", stmt);
        if (argSql != null) {
            args.put("SQL", argSql); // what the probe fetching argument 1 would have put there
        }
        return args;
    }

    /** A call that fails with an exception counts as an error of the system, with the exception class. */
    private void failing(String sdef, Object stmt, String argSql, Conn expected) {
        String key = "db.client.errors[" + expected.system + "]";
        long before = ((Number) fixture.zabbix(key)).longValue();
        Map<String, Object> rec = args(stmt, argSql);
        rec.put("T", 1000000L);
        rec.put("ERR", new java.sql.SQLException("boom"));
        Map<String, Object> r = fixture.run(sdef, rec, Spy.ON_ENTER, Spy.ON_ERROR, Spy.ON_SUBMIT);
        assertNotNull(r);
        assertEquals(sdef, "java.sql.SQLException", r.get(Spy.ERROR_TYPE));
        assertEquals(sdef, before + 1, ((Number) fixture.zabbix(key)).longValue());
    }

    /** Calls of the series {@code labels} (comma separated values of the leading labels; empty: all). */
    private long calls(String labels) {
        return ((Number) fixture.zabbix("db.client.calls[" + labels + "]")).longValue();
    }

    // H2

    /** {@code JdbcConnection.url}. */
    static class H2Conn {
        String url = "jdbc:h2:mem:test";
    }

    static class H2Statement {
        H2Conn conn = new H2Conn();
    }

    /** H2 1.4: {@code JdbcPreparedStatement.sqlStatement}. */
    static class H2PreparedStatement14 extends H2Statement {
        final String sqlStatement;

        H2PreparedStatement14(String sql) {
            sqlStatement = sql;
        }
    }

    /** H2 2.x: {@code JdbcPreparedStatement.command} (protected) is a {@code Command} with a private {@code sql}. */
    static class H2Command {
        private final String sql;

        H2Command(String sql) {
            this.sql = sql;
        }
    }

    static class H2JdbcPreparedStatement2x extends H2Statement {
        protected H2Command command;

        H2JdbcPreparedStatement2x(String sql) {
            command = new H2Command(sql);
        }
    }

    static class H2PreparedStatement2x extends H2JdbcPreparedStatement2x {
        H2PreparedStatement2x(String sql) {
            super(sql);
        }
    }

    private static final Conn H2 = conn("h2database", null, null, "test");

    @Test
    public void h2Statement() {
        start("jdbc/h2");
        stmt("H2_SQL_1", new H2Statement(), "SELECT 1", H2);
    }

    @Test
    public void h2PreparedStatementOf14() {
        start("jdbc/h2");
        pstmt("H2_SQL_2", new H2PreparedStatement14("SELECT 2"), "SELECT 2", H2);
    }

    @Test
    public void h2PreparedStatementOf2x() {
        start("jdbc/h2");
        pstmt("H2_SQL_2", new H2PreparedStatement2x("SELECT 3"), "SELECT 3", H2);
    }
    // DB2 (no database data; SQL in Gb, Uc)

    static class Db2Statement {
    }

    static class Db2PreparedStatementGb {
        String Gb;

        Db2PreparedStatementGb(String sql) {
            Gb = sql;
        }
    }

    static class Db2PreparedStatementUc {
        String Uc;

        Db2PreparedStatementUc(String sql) {
            Uc = sql;
        }
    }

    @Test
    public void db2() {
        start("jdbc/db2");
        Conn db2 = conn("ibm.db2", null, null, null);
        stmt("DB2_SQL_1", new Db2Statement(), "SELECT 1", db2);
        pstmt("DB2_SQL_2", new Db2PreparedStatementGb("SELECT 2"), "SELECT 2", db2);
        pstmt("DB2_SQL_3", new Db2PreparedStatementUc("SELECT 3"), "SELECT 3", db2);
    }

    // jTDS: connection.url, sql

    static class JtdsConnection {
        String url = "jdbc:jtds:sqlserver://host:1433/db;user=sa;password=x";
    }

    static class JtdsStatement {
        JtdsConnection connection = new JtdsConnection();
        String sql;
    }

    @Test
    public void jtds() {
        start("jdbc/jtds");
        Conn jtds = conn("microsoft.sql_server", "host", "1433", "db");
        stmt("JTDS_SQLJDBC_1", new JtdsStatement(), "SELECT 1", jtds);
        JtdsStatement p = new JtdsStatement();
        p.sql = "SELECT 2";
        pstmt("JTDS_SQLJDBC_2", p, "SELECT 2", jtds);
    }

    @Test
    public void jtdsSybaseIsOtherSql() {
        start("jdbc/jtds");
        JtdsStatement s = new JtdsStatement();
        s.connection.url = "jdbc:jtds:sybase://syb:5000/pubs;user=sa;password=x";
        stmt("JTDS_SQLJDBC_1", s, "SELECT 1", conn("other_sql", "syb", "5000", "pubs"));
    }

    // Microsoft SQL Server: connection.sCatalog, sqlCommand

    static class MssqlConnection {
        String sCatalog = "master";
    }

    static class MssqlStatement {
        MssqlConnection connection = new MssqlConnection();
        String sqlCommand;
    }

    @Test
    public void mssql() {
        start("jdbc/mssql");
        Conn mssql = conn("microsoft.sql_server", null, null, "master");
        stmt("MSSQL_SQLJDBC_1", new MssqlStatement(), "SELECT 1", mssql);
        MssqlStatement p = new MssqlStatement();
        p.sqlCommand = "SELECT 2";
        pstmt("MSSQL_SQLJDBC_2", p, "SELECT 2", mssql);
    }

    // MySQL: connection.database, originalSql

    static class MysqlConnection {
        String database = "shop";
    }

    static class MysqlStatement {
        MysqlConnection connection = new MysqlConnection();
        String originalSql;
    }

    @Test
    public void mysql() {
        start("jdbc/mysql");
        Conn mysql = conn("mysql", null, null, "shop");
        stmt("MYSQL_1", new MysqlStatement(), "SELECT 1", mysql);
        MysqlStatement p = new MysqlStatement();
        p.originalSql = "SELECT 2";
        pstmt("MYSQL_2", p, "SELECT 2", mysql);
    }

    // Oracle: connection.metaData.URL, originalSql

    static class OracleMetaData {
        String URL = "jdbc:oracle:thin:scott/tiger@host:1521:orcl";
    }

    static class OracleConnection {
        OracleMetaData metaData = new OracleMetaData();
    }

    static class OracleStatement {
        OracleConnection connection = new OracleConnection();
        String originalSql;
    }

    @Test
    public void oracle() {
        start("jdbc/oracle");
        Conn oracle = conn("oracle.db", "host", "1521", "orcl");
        stmt("ORACLE_OJDBC6_1", new OracleStatement(), "SELECT 1", oracle);
        OracleStatement p = new OracleStatement();
        p.originalSql = "SELECT 2";
        pstmt("ORACLE_OJDBC6_2", p, "SELECT 2", oracle);
    }
    // PostgreSQL: connection.creatingURL, preparedQuery, preparedQuery.query, preparedParameters (protected)

    static class PgConnection {
        String creatingURL = "jdbc:postgresql://scott:tiger@host:5432/db?password=secret";
    }

    /** {@code CachedQuery}, which {@code toString()} gives the SQL of. */
    static class PgPreparedQuery {
        final String query;

        PgPreparedQuery(String query) {
            this.query = query;
        }

        @Override
        public String toString() {
            return query;
        }
    }

    static class PgStatement {
        PgConnection connection = new PgConnection();
    }

    /** {@code PgStatement} has the protected field, {@code PgPreparedStatement} (and the fake) only inherits it. */
    static class PgStatementWithParameters extends PgStatement {
        protected Object preparedParameters;
        PgPreparedQuery preparedQuery;
    }

    static class PgPreparedStatement extends PgStatementWithParameters {
        PgPreparedStatement(String sql, Object parameters) {
            preparedQuery = new PgPreparedQuery(sql);
            preparedParameters = parameters;
        }
    }

    /** Has the methods of pgjdbc's {@code ParameterList} the glue calls, without implementing it. */
    public static class PgParameters {
        public int getParameterCount() {
            return 2;
        }

        public String toString(int index, boolean standardConformingStrings) {
            return "'v" + index + "'";
        }
    }

    private static final Conn PG = conn("postgresql", "host", "5432", "db");

    @Test
    public void pgsql() {
        start("jdbc/pgsql");
        stmt("PGSQL_1", new PgStatement(), "SELECT 1", PG);
        pstmt("PGSQL_2", new PgPreparedStatement("SELECT 2", null), "SELECT 2", PG);
        ChainRunner.Result r = pstmt("PGSQL_3", new PgPreparedStatement("SELECT 3", new PgParameters()), "SELECT 3", PG);
        for (String name : r.traceAttrs().keySet()) {
            assertFalse(name, name.startsWith("db.query.parameter.") || name.startsWith("args."));
        }
    }

    @Test
    public void pgsqlWithParams() {
        start("jdbc/pgsql", "sql.params", "yes");
        ChainRunner.Result r = pstmt("PGSQL_3", new PgPreparedStatement("SELECT 3", new PgParameters()), "SELECT 3", PG);
        assertEquals("'v1'", r.traceAttrs().get("db.query.parameter.0"));
        assertEquals("'v2'", r.traceAttrs().get("db.query.parameter.1"));
        assertFalse(r.traceAttrs().containsKey("db.query.parameter.2"));
        for (String name : r.traceAttrs().keySet()) {
            assertFalse(name, name.startsWith("args."));
        }
    }

    @Test
    public void pgsqlWithParamsAndNoParameterList() {
        start("jdbc/pgsql", "sql.params", "yes");
        ChainRunner.Result r = pstmt("PGSQL_3", new PgPreparedStatement("SELECT 3", null), "SELECT 3", PG);
        for (String name : r.traceAttrs().keySet()) {
            assertFalse(name, name.startsWith("db.query.parameter.") || name.startsWith("args."));
        }
    }

    // WebSphere (the data source's JNDI name is the pool name)

    static class WasDataSourceProperties {
        String jndiName = "jdbc/shopDS";
    }

    static class WasDataSourceConfig {
        WasDataSourceProperties value = new WasDataSourceProperties();
    }

    static class WasStatement {
        WasDataSourceConfig dsConfig = new WasDataSourceConfig();
        String sql;
    }

    @Test
    public void wasjdbc() {
        start("jdbc/wasjdbc");
        Conn was = new Conn("other_sql", null, null, null, "jdbc/shopDS");
        stmt("WASJDBC_SQL_1", new WasStatement(), "SELECT 1", was);
        WasStatement p = new WasStatement();
        p.sql = "SELECT 2";
        pstmt("WASJDBC_SQL_2", p, "SELECT 2", was);
    }
}
