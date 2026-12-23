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
package com.jitlogic.zorka.instrument.db.jdbc.fake;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;

/** Physical connection of the fake driver. */
class FakeConnection extends ConnectionStub implements Connection {

    /** What an {@code executeUpdate} returns; {@code executeLargeUpdate} adds {@link #LARGE}. */
    static final int ROWS = 3;
    static final long LARGE = 5000000000L;

    /** Thrown by every execution, commit and rollback when set. */
    SQLException failure;

    void executed() throws SQLException {
        if (failure != null) {
            throw failure;
        }
    }

    /** Rows of the result sets of later executions; -1: they return none. */
    int resultRows = -1;

    ResultSet result() {
        return resultRows < 0 ? null : new FakeResultSet(this, resultRows);
    }

    @Override
    public Statement createStatement() {
        return new FakeStatement(this);
    }

    @Override
    public Statement createStatement(int type, int concurrency) {
        return new FakeStatement(this);
    }

    @Override
    public PreparedStatement prepareStatement(String sql) {
        return new FakePreparedStatement(this);
    }

    @Override
    public CallableStatement prepareCall(String sql) {
        return new FakePreparedStatement(this);
    }

    /** As some drivers do, by statements of their own. */
    @Override
    public void commit() throws SQLException {
        createStatement().execute("COMMIT");
    }

    @Override
    public void rollback() throws SQLException {
        createStatement().execute("ROLLBACK");
    }

    @Override
    public void rollback(Savepoint savepoint) {
    }
}
