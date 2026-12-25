package org.sqlite.jdbc3;

import com.jitlogic.zorka.instrument.db.jdbc.fake.ResultSetStub;

import java.sql.SQLException;

/**
 * As sqlite-jdbc's class of this name: it declares {@code next} and names no {@code java.sql} interface; only its
 * subclass does.
 */
public abstract class JDBC3ResultSet extends ResultSetStub {

    /** Rows not read yet. */
    protected int left;

    public void rewind(int rows) {
        left = rows;
    }

    @Override
    public boolean next() throws SQLException {
        if (left == 0) {
            return false;
        }
        left--;
        return true;
    }
}
