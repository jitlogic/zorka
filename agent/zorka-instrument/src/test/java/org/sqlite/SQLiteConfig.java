package org.sqlite;

import org.sqlite.jdbc3.JDBC3Statement;

import java.sql.SQLException;

/**
 * As sqlite-jdbc's class of this name: {@code apply} sets a new connection up with statements of the driver's own, the
 * key of an encrypted database among them.
 */
public class SQLiteConfig {

    /** @param connection null for one that cannot be set up, as with a wrong key */
    public void apply(Object connection) throws SQLException {
        JDBC3Statement statement = new JDBC3Statement() {
        };
        statement.execute("pragma key = 'e2esecret'");
        if (connection == null) {
            throw new SQLException("file is not a database");
        }
    }

    /** A connection set up and one that fails to be, each followed by a statement of the application. */
    public static void run() throws SQLException {
        SQLiteConfig config = new SQLiteConfig();
        JDBC3Statement statement = new JDBC3Statement() {
        };
        config.apply(config);
        statement.execute("SELECT 1");
        try {
            config.apply(null);
        } catch (SQLException expected) {
            statement.execute("SELECT 2");
        }
    }
}
