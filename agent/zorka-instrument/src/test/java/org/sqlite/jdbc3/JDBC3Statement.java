package org.sqlite.jdbc3;

import java.sql.SQLException;

/**
 * As sqlite-jdbc's class of this name: it declares the calls of a statement that take SQL, and names no
 * {@code java.sql} interface; only its subclass does.
 */
public abstract class JDBC3Statement {

    public boolean execute(String sql) throws SQLException {
        return true;
    }

    public Object executeQuery(String sql) throws SQLException {
        return null;
    }

    public int executeUpdate(String sql) throws SQLException {
        return 3;
    }

    public void addBatch(String sql) throws SQLException {
    }

    public void clearBatch() throws SQLException {
    }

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
