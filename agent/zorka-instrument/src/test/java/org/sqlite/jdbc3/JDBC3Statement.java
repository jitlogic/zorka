package org.sqlite.jdbc3;

import com.jitlogic.zorka.instrument.db.jdbc.fake.StatementStub;
import org.sqlite.jdbc4.JDBC4ResultSet;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * As sqlite-jdbc's class of this name: it declares the calls of a statement that take SQL and {@code getResultSet},
 * and names no {@code java.sql} interface; only its subclass does. One result set serves all executions, and the next
 * execution closes it first.
 */
public abstract class JDBC3Statement extends StatementStub {

    /** Rows of the result set of each execution. */
    protected int rows;

    private final JDBC4ResultSet resultSet = new JDBC4ResultSet();

    /** What every execution does first. */
    protected void run(int rows) throws SQLException {
        resultSet.close();
        resultSet.rewind(rows);
    }

    @Override
    public Connection getConnection() {
        return null;
    }

    @Override
    public ResultSet getResultSet() throws SQLException {
        return resultSet;
    }

    @Override
    public boolean execute(String sql) throws SQLException {
        run(rows);
        return true;
    }

    @Override
    public ResultSet executeQuery(String sql) throws SQLException {
        run(rows);
        return getResultSet();
    }

    @Override
    public int executeUpdate(String sql) throws SQLException {
        return 3;
    }

    @Override
    public void addBatch(String sql) throws SQLException {
    }

    @Override
    public void clearBatch() throws SQLException {
    }

    @Override
    public int[] executeBatch() throws SQLException {
        return new int[]{1, 1};
    }

    /** One plain execution of each method, then a batch of two after a cleared one. */
    public static void run() throws SQLException {
        JDBC3Statement statement = new JDBC3Statement() {
        };
        statement.execute("SELECT 1");
        statement.executeQuery("SELECT a FROM t");
        statement.executeUpdate("UPDATE t SET a = 1");
        statement.addBatch("DELETE FROM t");
        statement.clearBatch();
        statement.addBatch("INSERT INTO t VALUES (1)");
        statement.addBatch("INSERT INTO t VALUES (2)");
        statement.executeBatch();
    }
}
