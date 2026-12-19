package com.jitlogic.zorka.instrument.jdbc;

import com.jitlogic.zorka.instrument.test.support.ChainRunner;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

/**
 * Per driver: a statement and a prepared statement record built from fake classes with the member names of the
 * real driver, run through the chains of the driver Module's spy definitions. Shows that the {@code ${...}} paths
 * reach the SQL and the database name, and that traces and stats get them. Bytecode matching is covered by the
 * golden files of ModuleGoldenUnitTest (no instrumentation here).
 */
public class JdbcDriversSmokeUnitTest {

    private static final AtomicInteger SEQ = new AtomicInteger();

    private InstrumentFixture fixture;
    private String mbean;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    /** Starts a fixture with the tracer on, {@code jvm} (registers the {@code java} MBean server) and a driver. */
    private void start(String driver, String... props) {
        mbean = "zorka:type=ZorkaStats,name=SqlStatsSmoke" + SEQ.incrementAndGet(); // stats MBeans are JVM-wide
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).modules("jvm", driver)
            .prop("jvm.hiccup", "no").prop("sql.stats.mbean", mbean);
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
    }

    /** Runs a statement definition: the SQL is the argument of the executed method. */
    private ChainRunner.Result stmt(String sdef, Object stmt, String sql, String db) {
        return run(sdef, stmt, sql, sql, db);
    }

    /** Runs a prepared statement definition: the SQL is inside the statement object. */
    private ChainRunner.Result pstmt(String sdef, Object stmt, String sql, String db) {
        return run(sdef, stmt, null, sql, db);
    }

    /** Runs a spy definition of the started driver and checks what the trace and the stats got. */
    private ChainRunner.Result run(String sdef, Object stmt, String argSql, String sql, String db) {
        Map<String, Object> args = new HashMap<String, Object>();
        args.put("THIS", stmt);
        if (argSql != null) {
            args.put("SQL", argSql); // what the probe fetching argument 1 would have put there
        }
        long allBefore = calls("ALL");
        long dbBefore = calls(db);
        ChainRunner.Result r = ChainRunner.run(fixture, sdef, args);
        assertNotNull(r.record());
        Map<String, Object> attrs = r.traceAttrs();
        assertEquals(sdef, "db", attrs.get("component"));
        assertEquals(sdef, sql, attrs.get("db.statement"));
        assertEquals(sdef, db, attrs.get("db.url"));
        assertEquals(sdef, "sql", attrs.get("db.type"));
        assertEquals(sdef, allBefore + 1, calls("ALL"));
        assertEquals(sdef, dbBefore + 1, calls(db));
        return r;
    }

    private long calls(String key) {
        Object v = fixture.agent().getZorkaLib().jmx("java", mbean, "stats", key, "calls");
        return v != null ? ((Number) v).longValue() : 0;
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

    @Test
    public void h2Statement() {
        start("jdbc/h2");
        stmt("H2_SQL_1", new H2Statement(), "SELECT 1", "jdbc:h2:mem:test");
    }

    @Test
    public void h2PreparedStatementOf14() {
        start("jdbc/h2");
        pstmt("H2_SQL_2", new H2PreparedStatement14("SELECT 2"), "SELECT 2", "jdbc:h2:mem:test");
    }

    @Test
    public void h2PreparedStatementOf2x() {
        start("jdbc/h2");
        pstmt("H2_SQL_2", new H2PreparedStatement2x("SELECT 3"), "SELECT 3", "jdbc:h2:mem:test");
    }
    // DB2 (database name is the constant DB2; SQL in Gb, Uc)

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
        stmt("DB2_SQL_1", new Db2Statement(), "SELECT 1", "DB2");
        pstmt("DB2_SQL_2", new Db2PreparedStatementGb("SELECT 2"), "SELECT 2", "DB2");
        pstmt("DB2_SQL_3", new Db2PreparedStatementUc("SELECT 3"), "SELECT 3", "DB2");
    }

    // jTDS: connection.url, sql

    static class JtdsConnection {
        String url = "jdbc:jtds:sqlserver://host/db";
    }

    static class JtdsStatement {
        JtdsConnection connection = new JtdsConnection();
        String sql;
    }

    @Test
    public void jtds() {
        start("jdbc/jtds");
        stmt("JTDS_SQLJDBC_1", new JtdsStatement(), "SELECT 1", "jdbc:jtds:sqlserver://host/db");
        JtdsStatement p = new JtdsStatement();
        p.sql = "SELECT 2";
        pstmt("JTDS_SQLJDBC_2", p, "SELECT 2", "jdbc:jtds:sqlserver://host/db");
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
        stmt("MSSQL_SQLJDBC_1", new MssqlStatement(), "SELECT 1", "master");
        MssqlStatement p = new MssqlStatement();
        p.sqlCommand = "SELECT 2";
        pstmt("MSSQL_SQLJDBC_2", p, "SELECT 2", "master");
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
        stmt("MYSQL_1", new MysqlStatement(), "SELECT 1", "shop");
        MysqlStatement p = new MysqlStatement();
        p.originalSql = "SELECT 2";
        pstmt("MYSQL_2", p, "SELECT 2", "shop");
    }

    // Oracle: connection.metaData.URL, originalSql

    static class OracleMetaData {
        String URL = "jdbc:oracle:thin:@host:1521:orcl";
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
        stmt("ORACLE_OJDBC6_1", new OracleStatement(), "SELECT 1", "jdbc:oracle:thin:@host:1521:orcl");
        OracleStatement p = new OracleStatement();
        p.originalSql = "SELECT 2";
        pstmt("ORACLE_OJDBC6_2", p, "SELECT 2", "jdbc:oracle:thin:@host:1521:orcl");
    }
    // PostgreSQL: connection.creatingURL, preparedQuery, preparedQuery.query, preparedParameters (protected)

    static class PgConnection {
        String creatingURL = "jdbc:postgresql://host/db";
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

    @Test
    public void pgsql() {
        start("jdbc/pgsql");
        stmt("PGSQL_1", new PgStatement(), "SELECT 1", "jdbc:postgresql://host/db");
        pstmt("PGSQL_2", new PgPreparedStatement("SELECT 2", null), "SELECT 2", "jdbc:postgresql://host/db");
        ChainRunner.Result r = pstmt("PGSQL_3", new PgPreparedStatement("SELECT 3", new PgParameters()), "SELECT 3",
            "jdbc:postgresql://host/db");
        assertFalse(r.traceAttrs().containsKey("args.count"));
    }

    @Test
    public void pgsqlWithParams() {
        start("jdbc/pgsql", "sql.params", "yes");
        ChainRunner.Result r = pstmt("PGSQL_3", new PgPreparedStatement("SELECT 3", new PgParameters()), "SELECT 3",
            "jdbc:postgresql://host/db");
        assertEquals("2", r.traceAttrs().get("args.count"));
        assertEquals("'v1'", r.traceAttrs().get("args.1"));
        assertEquals("'v2'", r.traceAttrs().get("args.2"));
        assertFalse(r.traceAttrs().containsKey("args.3"));
    }

    @Test
    public void pgsqlWithParamsAndNoParameterList() {
        start("jdbc/pgsql", "sql.params", "yes");
        ChainRunner.Result r = pstmt("PGSQL_3", new PgPreparedStatement("SELECT 3", null), "SELECT 3",
            "jdbc:postgresql://host/db");
        assertFalse(r.traceAttrs().containsKey("args.count"));
    }
}
